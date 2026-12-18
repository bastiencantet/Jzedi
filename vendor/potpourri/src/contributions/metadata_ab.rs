use super::{Contributions, MAX_ARCHIVE_BYTES, inspect};
use crate::bridge::windows::{WindowDependencies, WindowMode, WindowPlan, stage_archive_layout};
use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{
    cell::RefCell,
    fs::File,
    io::{self, Read},
    path::Path,
    time::{Duration, Instant},
};

#[derive(Default, Debug)]
pub(super) struct Counts {
    pub(super) source_opens: usize,
    pub(super) temporary_jar_creates: usize,
    pub(super) temporary_jar_reads: usize,
    pub(super) temporary_jar_bytes: u64,
}

thread_local! {
    static COUNTS: RefCell<Option<Counts>> = const { RefCell::new(None) };
}

pub(super) fn update(operation: impl FnOnce(&mut Counts)) {
    COUNTS.with(|counts| {
        if let Some(counts) = counts.borrow_mut().as_mut() {
            operation(counts);
        }
    });
}

pub(super) fn pinned_copy(path: &Path, expected: &str) -> Result<tempfile::TempPath> {
    ensure!(
        expected.len() == 64
            && expected
                .bytes()
                .all(|b| b.is_ascii_hexdigit() && !b.is_ascii_uppercase()),
        "Expected an independently pinned lowercase SHA-256"
    );
    ensure!(
        path.symlink_metadata()?.is_file(),
        "Expected a regular fixture archive"
    );
    let input = File::open(path)?;
    let info = input.metadata()?;
    ensure!(
        info.is_file() && info.len() <= MAX_ARCHIVE_BYTES,
        "Expected a bounded archive file"
    );
    let mut snapshot = tempfile::NamedTempFile::new()?;
    ensure!(
        io::copy(&mut input.take(MAX_ARCHIVE_BYTES + 1), &mut snapshot)? <= MAX_ARCHIVE_BYTES,
        "Archive grew while copying"
    );
    let snapshot = snapshot.into_temp_path();
    let mut hash = Sha256::new();
    io::copy(&mut File::open(&snapshot)?, &mut hash)?;
    ensure!(
        format!("{:x}", hash.finalize()) == expected,
        "Pinned archive mismatch"
    );
    Ok(snapshot)
}

#[derive(Clone, Copy, Debug)]
enum Arm {
    Reinspect,
    UseOperationResult,
}

struct Measurement {
    contributions: Contributions,
    staged_jars: usize,
    metadata: Duration,
    staging: Duration,
    counts: Counts,
}

fn measure(path: &Path, dependencies: &WindowDependencies, arm: Arm) -> Result<Measurement> {
    let output = tempfile::tempdir()?;
    COUNTS.with(|counts| {
        *counts.borrow_mut() = Some(Counts::default());
    });
    let start = Instant::now();
    let inspected = (|| {
        let first = dependencies.inspect(path)?;
        ensure!(!first.windows.is_empty(), "Expected an active window");
        let second = match arm {
            Arm::Reinspect => Some(dependencies.inspect(path)?),
            Arm::UseOperationResult => None,
        };
        Ok::<_, anyhow::Error>((first, second))
    })();
    let metadata = start.elapsed();
    let counts = COUNTS
        .with(|counts| counts.take())
        .expect("Measurement started");
    let (contributions, second) = inspected?;
    if let Some(second) = second {
        same_registry(&contributions, &second)?;
    }

    let start = Instant::now();
    let (_, jars) = stage_archive_layout(path, output.path())?;
    let staging = start.elapsed();
    Ok(Measurement {
        contributions,
        staged_jars: jars.len(),
        metadata,
        staging,
        counts,
    })
}

fn same_registry(a: &Contributions, b: &Contributions) -> Result<()> {
    ensure!(
        a.windows == b.windows && a.provides == b.provides && a.requires == b.requires,
        "The window specifications or dependency identities changed"
    );
    Ok(())
}

fn compare(a: &Measurement, b: &Measurement) -> Result<()> {
    same_registry(&a.contributions, &b.contributions)?;
    ensure!(
        a.staged_jars == b.staged_jars,
        "The staged classpath size changed"
    );
    ensure!(
        a.counts.source_opens == 2
            && b.counts.source_opens == 1
            && b.counts.temporary_jar_reads > 0
            && a.counts.temporary_jar_creates == 2 * b.counts.temporary_jar_creates
            && a.counts.temporary_jar_reads == 2 * b.counts.temporary_jar_reads
            && a.counts.temporary_jar_bytes == 2 * b.counts.temporary_jar_bytes
            && b.counts.temporary_jar_creates == b.counts.temporary_jar_reads,
        "The measured work does not match exactly one repeated inspection"
    );
    Ok(())
}

#[test]
#[ignore = "read-only experiment on a pinned private fixture; no worker is launched"]
fn window_metadata_ab_pinned_archive() -> Result<()> {
    let input =
        std::env::var_os("POTPOURRI_QA_ARCHIVE").context("Missing private fixture archive")?;
    let pin = std::env::var("POTPOURRI_QA_ARCHIVE_SHA256")?;
    let snapshot = pinned_copy(Path::new(&input), &pin)?;
    let provider = std::env::var_os("POTPOURRI_QA_PROVIDER_ARCHIVE")
        .map(|path| -> Result<_> {
            let pin = std::env::var("POTPOURRI_QA_PROVIDER_SHA256")?;
            pinned_copy(Path::new(&path), &pin)
        })
        .transpose()?;
    let candidates: Vec<_> = provider.iter().map(|path| path.to_path_buf()).collect();
    let modules = std::env::var("POTPOURRI_QA_PLATFORM_MODULES").unwrap_or_default();
    let modules: Vec<_> = modules.split_whitespace().map(str::to_owned).collect();
    let dependencies =
        WindowDependencies::resolve_with_optional(&inspect(&snapshot)?, candidates.clone(), &[])?
            .with_platform_modules(&modules)?;
    // Measure the actual picker, including the snapshot copy. Provider planning
    // is done separately so its archives cannot inflate the main plugin count.
    let selected =
        WindowDependencies::resolve_with_optional(&inspect(&snapshot)?, candidates, &[])?
            .with_platform_modules(&modules)?;
    let expected = dependencies.inspect(&snapshot)?;
    COUNTS.with(|counts| *counts.borrow_mut() = Some(Counts::default()));
    let started = Instant::now();
    let original = WindowPlan::read(&snapshot, WindowDependencies::default())?;
    let plan = original.with_dependencies(selected)?;
    let elapsed = started.elapsed();
    let counts = COUNTS.with(|counts| counts.take()).unwrap();
    same_registry(plan.manifest(), &expected)?;
    ensure!(
        plan.manifest().actions == expected.actions
            && plan.manifest().menus.keys().eq(expected.menus.keys())
            && plan.manifest().optional_dependencies == expected.optional_dependencies
            && plan.manifest().optional_module_requirements
                == expected.optional_module_requirements,
        "Provider selection changed the declarations"
    );
    let legacy = expected
        .optional_dependencies
        .iter()
        .any(|entry| entry.config_file.is_some());
    if !legacy {
        ensure!(
            counts.source_opens == 1,
            "The picker repeated the main archive inspection"
        );
    }
    println!(
        "WINDOW_METADATA_PICKER metadata_ns={} source_opens={} temporary_jar_creates={} temporary_jar_reads={} temporary_jar_bytes={} legacy={}",
        elapsed.as_nanos(),
        counts.source_opens,
        counts.temporary_jar_creates,
        counts.temporary_jar_reads,
        counts.temporary_jar_bytes,
        legacy,
    );
    drop(plan);
    for (pair, reversed) in [false, true, true, false].into_iter().enumerate() {
        let (a, b) = if reversed {
            let b = measure(&snapshot, &dependencies, Arm::UseOperationResult)?;
            (measure(&snapshot, &dependencies, Arm::Reinspect)?, b)
        } else {
            let a = measure(&snapshot, &dependencies, Arm::Reinspect)?;
            (
                a,
                measure(&snapshot, &dependencies, Arm::UseOperationResult)?,
            )
        };
        compare(&a, &b)?;
        if !legacy {
            assert_eq!(counts.temporary_jar_bytes, b.counts.temporary_jar_bytes);
            assert_eq!(counts.temporary_jar_reads, b.counts.temporary_jar_reads);
        }
        for (arm, value) in [("A", a), ("B", b)] {
            println!(
                "WINDOW_METADATA_AB pair={} arm={} metadata_ns={} staging_ns={} source_opens={} temporary_jar_creates={} temporary_jar_reads={} temporary_jar_bytes={} staged_jars={}",
                pair + 1,
                arm,
                value.metadata.as_nanos(),
                value.staging.as_nanos(),
                value.counts.source_opens,
                value.counts.temporary_jar_creates,
                value.counts.temporary_jar_reads,
                value.counts.temporary_jar_bytes,
                value.staged_jars,
            );
        }
    }
    Ok(())
}

fn fixture(path: &Path, factory: &str, unsafe_entry: bool) -> Result<String> {
    use std::io::{Cursor, Write};
    use zip::{ZipWriter, write::FileOptions};

    let options = FileOptions::default();
    let mut jar = ZipWriter::new(Cursor::new(Vec::new()));
    jar.start_file("META-INF/plugin.xml", options)?;
    write!(
        jar,
        r#"<idea-plugin><id>demo</id><extensions defaultExtensionNs="com.intellij"><toolWindow id="Demo" factoryClass="{factory}"/></extensions></idea-plugin>"#
    )?;
    let mut outer = ZipWriter::new(Cursor::new(Vec::new()));
    outer.start_file("demo/lib/demo.jar", options)?;
    outer.write_all(&jar.finish()?.into_inner())?;
    if unsafe_entry {
        outer.start_file("../escape", options)?;
        outer.write_all(b"forbidden path")?;
    }
    let bytes = outer.finish()?.into_inner();
    std::fs::write(path, &bytes)?;
    Ok(format!("{:x}", Sha256::digest(&bytes)))
}

#[test]
#[ignore = "Opens the bundled Java fixture after replacing its source"]
fn window_plan_opens_the_approved_bytes_without_another_inspection() -> Result<()> {
    let dir = tempfile::tempdir()?;
    let source = dir.path().join("approved.jar");
    std::fs::write(
        &source,
        include_bytes!(concat!(env!("OUT_DIR"), "/demo.jar")),
    )?;
    COUNTS.with(|counts| *counts.borrow_mut() = Some(Counts::default()));
    let launch = WindowPlan::read(&source, WindowDependencies::default())?;
    let spec = launch.manifest().windows[0].clone();
    fixture(&source, "demo.Replacement", false)?;
    let launch = launch.with_dependencies(WindowDependencies::default())?;
    assert_eq!(launch.manifest().windows[0], spec);
    let mut session = launch.open(&spec, "Example", Some(dir.path()), WindowMode::Dedicated)?;
    let counts = COUNTS.with(|counts| counts.take()).unwrap();
    assert_eq!(counts.source_opens, 1);
    assert_eq!(counts.temporary_jar_creates, 1);
    assert_eq!(counts.temporary_jar_reads, 1);
    session.click(0)?;
    assert_eq!(
        session.controls[1],
        crate::bridge::windows::Control::Label("Count 1".into())
    );
    assert_eq!(inspect(&source)?.windows[0].factory, "demo.Replacement");
    Ok(())
}

#[test]
#[ignore = "Checks rejection before Java fixture startup"]
fn window_plan_rejects_foreign_specs_and_invalid_layouts() -> Result<()> {
    let dir = tempfile::tempdir()?;
    let source = dir.path().join("plugin.zip");
    fixture(&source, "demo.Original", false)?;
    let launch = WindowPlan::read(&source, WindowDependencies::default())?;
    let mut forged = launch.manifest().windows[0].clone();
    forged
        .extensions
        .push(("point".into(), "demo.Other".into()));
    let error = launch
        .open(&forged, "Fixture", None, WindowMode::Dedicated)
        .err()
        .context("Accepted a spec from a different plan")?;
    assert!(
        error.to_string().contains("Missing window factory"),
        "{error:#}"
    );
    fixture(&source, "demo.Original", true)?;
    let launch = WindowPlan::read(&source, WindowDependencies::default())?;
    let spec = launch.manifest().windows[0].clone();
    let error = launch
        .open(&spec, "Fixture", None, WindowMode::Dedicated)
        .err()
        .context("Accepted invalid ZIP path")?;
    assert!(
        format!("{error:#}").contains("Invalid plugin ZIP path"),
        "{error:#}"
    );
    Ok(())
}

#[test]
fn window_metadata_ab_pins_operation_and_keeps_layout_checks() -> Result<()> {
    let private = tempfile::tempdir()?;
    let source = private.path().join("plugin.zip");
    let pin = fixture(&source, "demo.Original", false)?;
    let snapshot = pinned_copy(&source, &pin)?;
    fixture(&source, "demo.Replacement", false)?;
    let err = pinned_copy(&source, &pin)
        .err()
        .context("Accepted replacement at the original path")?;
    assert_eq!(err.to_string(), "Pinned archive mismatch");
    let dependencies = WindowDependencies::default();
    assert_eq!(inspect(&source)?.windows[0].factory, "demo.Replacement");
    let a = measure(&snapshot, &dependencies, Arm::Reinspect)?;
    let b = measure(&snapshot, &dependencies, Arm::UseOperationResult)?;
    assert_eq!(a.contributions.windows[0].factory, "demo.Original");
    compare(&a, &b)?;

    let pin = fixture(&source, "demo.Original", true)?;
    let snapshot = pinned_copy(&source, &pin)?;
    assert_eq!(inspect(&snapshot)?.windows.len(), 1);
    for arm in [Arm::Reinspect, Arm::UseOperationResult] {
        let err = measure(&snapshot, &dependencies, arm)
            .err()
            .context("Accepted invalid ZIP path")?;
        assert!(
            format!("{err:#}").contains("Invalid plugin ZIP path"),
            "{err:#}"
        );
    }
    Ok(())
}
