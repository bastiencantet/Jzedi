use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{
    collections::HashMap,
    io::{self, Read},
    path::{Path, PathBuf},
    sync::{
        Arc, Condvar, Mutex, OnceLock,
        atomic::{AtomicBool, Ordering},
    },
    time::{Duration, Instant},
};

type DigestBytes = [u8; 32];

#[derive(Clone, Debug, Eq, Hash, PartialEq)]
pub(super) struct Identity {
    pub(super) project: PathBuf,
    pub(super) plugin: String,
}

struct Generation {
    digest: DigestBytes,
    closing: Vec<Arc<AtomicBool>>,
}

#[derive(Default)]
pub(super) struct Generations {
    active: Mutex<HashMap<Identity, Generation>>,
    released: Condvar,
}

pub(super) struct Lease {
    owner: Arc<Generations>,
    key: Identity,
    closing: Arc<AtomicBool>,
}

static GENERATIONS: OnceLock<Arc<Generations>> = OnceLock::new();

pub(super) fn acquire(key: Identity, archive: &Path) -> Result<Lease> {
    let source = std::fs::File::open(archive)?;
    let limit = crate::bridge::MAX_PLUGIN_ARCHIVE;
    let mut digest = Sha256::new();
    ensure!(
        io::copy(&mut source.take(limit + 1), &mut digest)? <= limit,
        "Plugin archive too large"
    );
    GENERATIONS.get_or_init(Arc::default).acquire(
        key,
        digest.finalize().into(),
        super::WINDOW_REPLY_TIMEOUT,
    )
}

impl Generations {
    pub(super) fn acquire(
        self: &Arc<Self>,
        key: Identity,
        digest: DigestBytes,
        timeout: Duration,
    ) -> Result<Lease> {
        let start = Instant::now();
        let mut active = self
            .active
            .lock()
            .unwrap_or_else(|error| error.into_inner());
        loop {
            if let Some(lease) = self.try_acquire(&mut active, &key, digest) {
                return Ok(lease);
            }
            let remaining = timeout
                .checked_sub(start.elapsed())
                .context("The previous plugin window is still closing for this project")?;
            let (state, _) = self
                .released
                .wait_timeout(active, remaining)
                .unwrap_or_else(|error| error.into_inner());
            active = state;
        }
    }

    fn try_acquire(
        self: &Arc<Self>,
        active: &mut HashMap<Identity, Generation>,
        key: &Identity,
        digest: DigestBytes,
    ) -> Option<Lease> {
        let running = active.entry(key.clone()).or_insert_with(|| Generation {
            digest,
            closing: Vec::new(),
        });
        if running.digest != digest
            || running
                .closing
                .iter()
                .any(|flag| flag.load(Ordering::Acquire))
        {
            return None;
        }
        let closing = Arc::new(AtomicBool::new(false));
        running.closing.push(closing.clone());
        Some(Lease {
            owner: self.clone(),
            key: key.clone(),
            closing,
        })
    }
}

impl Lease {
    pub(super) fn closing_flag(&self) -> Arc<AtomicBool> {
        self.closing.clone()
    }
}

impl Drop for Lease {
    fn drop(&mut self) {
        let mut active = self
            .owner
            .active
            .lock()
            .unwrap_or_else(|error| error.into_inner());
        if let Some(running) = active.get_mut(&self.key) {
            running
                .closing
                .retain(|flag| !Arc::ptr_eq(flag, &self.closing));
            if running.closing.is_empty() {
                active.remove(&self.key);
            }
        }
        self.owner.released.notify_all();
    }
}
