use std::{
    env, fs,
    path::{Path, PathBuf},
    process::Command,
};

fn compile(source: &Path, destination: &Path, classpath: &Path) {
    let mut command = Command::new("javac");
    command
        .args(["--release", "17", "-encoding", "UTF-8", "-proc:none", "-d"])
        .arg(destination)
        .arg("-classpath")
        .arg(classpath);
    let mut dirs = vec![source.to_owned()];
    while let Some(dir) = dirs.pop() {
        for entry in fs::read_dir(dir).expect("Java source folder") {
            let path = entry.expect("Java source entry").path();
            if path.is_dir() {
                dirs.push(path);
            } else if path.extension().is_some_and(|ext| ext == "java") {
                command.arg(path);
            }
        }
    }
    assert!(
        command.status().expect("Run javac").success(),
        "Unable to compile IntelliJ bridge"
    );
}

fn main() {
    println!("cargo:rerun-if-changed=java");
    println!("cargo:rerun-if-changed=demo");
    println!("cargo:rerun-if-env-changed=JAVA_HOME");
    let out = PathBuf::from(env::var_os("OUT_DIR").expect("Cargo output directory"));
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
}
