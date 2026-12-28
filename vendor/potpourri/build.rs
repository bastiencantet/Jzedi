use sha2::{Digest, Sha256};
use std::{
    env, fs, io,
    path::{Path, PathBuf},
    process::Command,
};

const PLATFORM_PIN: &str = "platform.sha256";
const BUNDLE_FILES: [&str; 3] = ["java.jar", "demo.jar", "bridge.sha256"];

fn java_sources(source: &Path) -> io::Result<Vec<PathBuf>> {
    let mut files = Vec::new();
    let mut dirs = vec![source.to_owned()];
    while let Some(dir) = dirs.pop() {
        for entry in fs::read_dir(dir)? {
            let entry = entry?;
            let path = entry.path();
            if entry.file_type()?.is_dir() {
                dirs.push(path);
            } else if path.extension().is_some_and(|ext| ext == "java") {
                files.push(path);
            }
        }
    }
    files.sort();
    Ok(files)
}

fn add_bytes(digest: &mut Sha256, bytes: &[u8]) {
    digest.update((bytes.len() as u64).to_le_bytes());
    digest.update(bytes);
}

pub(crate) fn source_digest(root: &Path) -> io::Result<[u8; 32]> {
    let mut files = vec![root.join("build.rs"), root.join("demo/META-INF/plugin.xml")];
    for folder in ["java", "demo"] {
        files.extend(java_sources(&root.join(folder))?);
    }
    let mut digest = Sha256::new();
    for file in files {
        let relative = file
            .strip_prefix(root)
            .expect("Source under the bridge root");
        add_bytes(&mut digest, relative.as_os_str().as_encoded_bytes());
        add_bytes(&mut digest, &fs::read(file)?);
    }
    Ok(digest.finalize().into())
}

pub(crate) fn receipt(source: [u8; 32], java: &[u8], demo: &[u8]) -> String {
    let mut digest = Sha256::new();
    digest.update(source);
    add_bytes(&mut digest, java);
    add_bytes(&mut digest, demo);
    format!("{:x}\n", digest.finalize())
}

pub(crate) fn reuse_bundle(root: &Path, bundle: &Path, out: &Path) -> io::Result<()> {
    if !bundle.is_absolute() || bundle.canonicalize()? == out.canonicalize()? {
        return Err(io::Error::other("Use a separate absolute bridge directory"));
    }
    let [java, demo, manifest] = BUNDLE_FILES.map(|name| bundle.join(name));
    let java = fs::read(java)?;
    let demo = fs::read(demo)?;
    let expected = fs::read_to_string(manifest)?;
    // Hash the same bytes we will embed, even if a different process replaces the bundle.
    if !java.starts_with(b"PK\x03\x04")
        || !demo.starts_with(b"PK\x03\x04")
        || receipt(source_digest(root)?, &java, &demo) != expected
    {
        return Err(io::Error::other(
            "Bridge sources or prepared JARs have changed",
        ));
    }
    let platform = platform_pin(bundle, &java)?;
    fs::write(out.join(PLATFORM_PIN), platform)?;
    fs::write(out.join("java.jar"), java)?;
    fs::write(out.join("demo.jar"), demo)?;
    fs::write(out.join("bridge.sha256"), expected)
}

/// Digest of the platform archive resolved against these exact bridge bytes, if the bundle has one.
pub(crate) fn platform_pin(bundle: &Path, java: &[u8]) -> io::Result<String> {
    let record = match fs::read_to_string(bundle.join(PLATFORM_PIN)) {
        Ok(record) => record,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(String::new()),
        Err(error) => return Err(error),
    };
    let digest = |text: &str| {
        text.len() == 64 && text.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
    };
    match record.split_whitespace().collect::<Vec<_>>()[..] {
        [platform, bridge]
            if digest(platform) && format!("{:x}", Sha256::digest(java)) == bridge =>
        {
            Ok(platform.to_owned())
        }
        _ => Err(io::Error::other(
            "The platform library was resolved against another bridge",
        )),
    }
}

fn compile(source: &Path, destination: &Path, classpath: &Path) {
    let mut command = Command::new("javac");
    command
        .args(["--release", "17", "-encoding", "UTF-8", "-proc:none", "-d"])
        .arg(destination)
        .arg("-classpath")
        .arg(classpath);
    command.args(java_sources(source).expect("Java sources"));
    assert!(
        command.status().expect("Run javac").success(),
        "Unable to compile IntelliJ bridge"
    );
}

fn main() {
    println!("cargo:rerun-if-changed=java");
    println!("cargo:rerun-if-changed=demo");
    println!("cargo:rerun-if-env-changed=JAVA_HOME");
    println!("cargo:rerun-if-env-changed=POTPOURRI_PREBUILT_BRIDGE");
    let out = PathBuf::from(env::var_os("OUT_DIR").expect("Cargo output directory"));
    let root = Path::new(".");
    if let Some(directory) = env::var_os("POTPOURRI_PREBUILT_BRIDGE") {
        let bundle = PathBuf::from(directory);
        for name in BUNDLE_FILES.into_iter().chain([PLATFORM_PIN]) {
            println!("cargo:rerun-if-changed={}", bundle.join(name).display());
        }
        reuse_bundle(root, &bundle, &out).expect("Cannot reuse the prepared PotPourri bridge");
        return;
    }
    // Only a prepared bundle can name a platform library for its bridge.
    fs::write(out.join(PLATFORM_PIN), "").expect("Write platform placeholder");
    let available = Command::new("javac")
        .arg("-version")
        .output()
        .is_ok_and(|o| {
            o.status.success()
                && String::from_utf8_lossy(&o.stdout)
                    .split_whitespace()
                    .nth(1)
                    .and_then(|v| v.split('.').next()?.parse::<u32>().ok())
                    .is_some_and(|v| v >= 17)
        });
    let source = source_digest(root).expect("Fingerprint Java inputs");
    for name in ["java", "demo"] {
        let jar = out.join(format!("{name}.jar"));
        if !available {
            println!("cargo:warning=JDK 17+ unavailable, skipping {name} bridge archive");
            fs::write(jar, []).expect("Write placeholder");
            continue;
        }
        let classes = out.join(name);
        if classes.exists() {
            fs::remove_dir_all(&classes).expect("Clean generated Java classes");
        }
        fs::create_dir_all(&classes).expect("Create Java output directory");
        compile(Path::new(name), &classes, &out.join("java"));
        if name == "java" {
            // Kotlin must come from the verified runtime, never the compile-only signatures.
            fs::remove_dir_all(classes.join("kotlin")).expect("Remove Kotlin compile stubs");
            fs::remove_dir_all(classes.join("kotlinx")).expect("Remove coroutine compile stubs");
            fs::remove_dir_all(classes.join("com/github/weisj/jsvg"))
                .expect("Remove SVG renderer compile stubs");
        }
        if name == "demo" {
            fs::create_dir_all(classes.join("META-INF")).expect("Create plugin metadata directory");
            fs::copy(
                "demo/META-INF/plugin.xml",
                classes.join("META-INF/plugin.xml"),
            )
            .expect("Copy demo descriptor");
        }
        assert!(
            Command::new("jar")
                .arg("--create")
                .arg("--file")
                .arg(jar)
                .arg("-C")
                .arg(classes)
                .arg(".")
                .status()
                .expect("Run jar")
                .success(),
            "Unable to package Java bridge"
        );
    }
    let manifest = if available {
        assert_eq!(
            source,
            source_digest(root).expect("Recheck Java inputs"),
            "Java inputs changed during preparation"
        );
        let java = fs::read(out.join("java.jar")).expect("Read Java bridge");
        let demo = fs::read(out.join("demo.jar")).expect("Read demo plugin");
        receipt(source, &java, &demo)
    } else {
        String::new()
    };
    fs::write(out.join("bridge.sha256"), manifest).expect("Write bridge receipt");
}
