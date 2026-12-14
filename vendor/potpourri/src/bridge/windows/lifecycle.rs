use std::{
    io::{self, Read, Write},
    sync::atomic::{AtomicBool, AtomicUsize, Ordering},
    time::{SystemTime, UNIX_EPOCH},
};

static ENABLED: AtomicBool = AtomicBool::new(false);
static MARKERS: AtomicUsize = AtomicUsize::new(0);
const MAX_MARKERS: usize = 96;

/// Enable bounded, payload-free lifecycle milestones on the host's stderr.
/// This affects newly launched window workers and is intended for private diagnostics.
pub fn enable_window_lifecycle_diagnostics() {
    ENABLED.store(true, Ordering::Relaxed);
}

pub(super) fn enabled() -> bool {
    ENABLED.load(Ordering::Relaxed)
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(super) enum Phase {
    PreparingWorker,
    Spawned,
    PipesReady,
    JvmMain,
    OpenSending,
    OpenWritten,
    JvmOpenHeader,
    JvmWindowInitialized,
    JvmEdtEntered,
    JvmOpenRendered,
    OpenAcknowledged,
    OpenRejected,
    OpenTimedOut,
    ReplyTimedOut,
    ReplyStreamEnded,
    OrphanedOpen,
    CloseAcknowledged,
    IdleTimeout,
    WorkerReaped,
    JvmLateCallback,
    ReplyDiscarded,
}

pub(super) fn mark(phase: Phase, pid: u32, window: u64) {
    if !enabled()
        || MARKERS
            .fetch_update(Ordering::Relaxed, Ordering::Relaxed, |count| {
                (count < MAX_MARKERS).then_some(count + 1)
            })
            .is_err()
    {
        return;
    }
    let unix_ns = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |time| time.as_nanos());
    let _ = writeln!(
        io::stderr().lock(),
        "WINDOW_LIFECYCLE phase={phase:?} pid={pid} window={window} unix_ns={unix_ns}"
    );
}

fn parse(line: &[u8]) -> Option<(Phase, u64)> {
    let line = line.strip_suffix(b"\r").unwrap_or(line);
    let line = std::str::from_utf8(line.strip_prefix(b"POTPOURRI_WINDOW_MILESTONE ")?).ok()?;
    let (phase, window) = line.split_once(' ')?;
    if window.is_empty() || !window.bytes().all(|byte| byte.is_ascii_digit()) {
        return None;
    }
    let window: u64 = window.parse().ok()?;
    let phase = match (phase, window) {
        ("main", 0) => Phase::JvmMain,
        ("open-header", 1..) => Phase::JvmOpenHeader,
        ("window-initialized", 1..) => Phase::JvmWindowInitialized,
        ("edt-entered", 1..) => Phase::JvmEdtEntered,
        ("open-rendered", 1..) => Phase::JvmOpenRendered,
        ("late-callback", 1..) => Phase::JvmLateCallback,
        _ => return None,
    };
    Some((phase, window))
}

#[derive(Default)]
struct Lines {
    bytes: Vec<u8>,
    overflow: bool,
}

impl Lines {
    fn push(&mut self, chunk: &[u8], mut emit: impl FnMut(Phase, u64)) {
        for &byte in chunk {
            if byte == b'\n' {
                if !self.overflow
                    && let Some((phase, window)) = parse(&self.bytes)
                {
                    emit(phase, window);
                }
                self.bytes.clear();
                self.overflow = false;
            } else if self.bytes.len() < 96 {
                self.bytes.push(byte);
            } else {
                self.overflow = true;
            }
        }
    }
}

/// Tap a strict sideband without changing which bytes feed the existing JVM error parser.
/// Only exact allowlisted phase names and a numeric window key are ever reported.
pub(super) struct DiagnosticInput<R> {
    inner: R,
    trace: Option<(u32, Lines)>,
}

impl<R> DiagnosticInput<R> {
    pub(super) fn new(inner: R, pid: u32) -> Self {
        Self {
            inner,
            trace: enabled().then(|| (pid, Lines::default())),
        }
    }
}

impl<R: Read> Read for DiagnosticInput<R> {
    fn read(&mut self, bytes: &mut [u8]) -> io::Result<usize> {
        let count = self.inner.read(bytes)?;
        if let Some((pid, lines)) = &mut self.trace {
            lines.push(&bytes[..count], |phase, window| mark(phase, *pid, window));
        }
        Ok(count)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn diagnostic_sideband_is_fragment_safe_and_excludes_payloads() {
        let mut lines = Lines::default();
        let mut captured = Vec::new();
        let mut emit = |phase, window| captured.push((phase, window));
        lines.push(b"POTPOURRI_WINDOW_MILESTONE ma", &mut emit);
        lines.push(
            b"in 0\r\nPOTPOURRI_WINDOW_MILESTONE open-header 7\n",
            &mut emit,
        );
        lines.push(
            b"POTPOURRI_WINDOW_MILESTONE open-rendered 7 /private/path\n",
            &mut emit,
        );
        lines.push(b"POTPOURRI_WINDOW_MILESTONE late-callback 0\n", &mut emit);
        lines.push(&[b'x'; 150], &mut emit);
        lines.push(b"POTPOURRI_WINDOW_MILESTONE late-callback 7\n", &mut emit);
        lines.push(b"POTPOURRI_WINDOW_MILESTONE late-callback 7\n", &mut emit);
        assert_eq!(
            captured,
            vec![
                (Phase::JvmMain, 0),
                (Phase::JvmOpenHeader, 7),
                (Phase::JvmLateCallback, 7)
            ]
        );
    }
}
