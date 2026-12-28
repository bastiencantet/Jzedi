use anyhow::{Context as _, Result, ensure};
use futures::AsyncReadExt;
use http_client::{HttpClient, HttpRequestExt, RedirectPolicy, Request, Url};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    io::Write,
    path::{Path, PathBuf},
    time::Duration,
};

pub const SIZE: usize = 12;
const API: &str = "https://plugins.jetbrains.com/api";
const LIMIT: usize = 32 * 1024 * 1024;

#[derive(Clone, Deserialize, Default)]
pub struct Page {
    pub plugins: Vec<Listing>,
    pub total: usize,
}

#[derive(Clone, Deserialize)]
pub struct Listing {
    pub id: usize,
    pub name: String,
    pub vendor: Option<Vendor>,
    pub preview: Option<String>,
    pub downloads: Option<u64>,
    pub rating: Option<f64>,
    #[serde(rename = "pricingModel")]
    pub pricing: Option<String>,
    #[serde(default)]
    pub tags: Vec<String>,
}

#[derive(Clone, Deserialize)]
pub struct Vendor {
    pub name: String,
}

#[derive(Deserialize)]
struct Update {
    id: usize,
    #[serde(rename = "pluginId")]
    plugin_id: usize,
    version: String,
    file: String,
    size: usize,
    channel: String,
    approve: bool,
    listed: bool,
    hidden: bool,
}

enum FetchError {
    Request(http_client::http::Error),
    Transport(anyhow::Error),
    Status(http_client::StatusCode),
    Read(std::io::Error),
    TooLarge,
}

async fn fetch_bytes(
    client: &dyn HttpClient,
    url: &str,
    max: usize,
) -> std::result::Result<Vec<u8>, FetchError> {
    let request = Request::get(url)
        .follow_redirects(RedirectPolicy::FollowLimit(5))
        .timeout(Duration::from_secs(30))
        .body(Default::default())
        .map_err(FetchError::Request)?;
    let response = client.send(request).await.map_err(FetchError::Transport)?;
    if !response.status().is_success() {
        return Err(FetchError::Status(response.status()));
    }
    let mut bytes = Vec::new();
    response
        .into_body()
        .take(max as u64 + 1)
        .read_to_end(&mut bytes)
        .await
        .map_err(FetchError::Read)?;
    if bytes.len() > max {
        return Err(FetchError::TooLarge);
    }
    Ok(bytes)
}

async fn fetch(client: &dyn HttpClient, url: &str, max: usize) -> Result<Vec<u8>> {
    fetch_bytes(client, url, max)
        .await
        .map_err(|error| match error {
            FetchError::Request(error) => error.into(),
            FetchError::Transport(error) => error,
            FetchError::Status(status) => anyhow::anyhow!("Marketplace returned {status}"),
            FetchError::Read(error) => error.into(),
            FetchError::TooLarge => anyhow::anyhow!("Marketplace response exceeds the size limit"),
        })
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum SearchError {
    Request,
    Transport,
    Status(u16),
    Read(std::io::ErrorKind),
    TooLarge,
    InvalidResponse { line: usize, column: usize },
}

impl From<FetchError> for SearchError {
    fn from(error: FetchError) -> Self {
        match error {
            FetchError::Request(_) => Self::Request,
            FetchError::Transport(_) => Self::Transport,
            FetchError::Status(status) => Self::Status(status.as_u16()),
            FetchError::Read(error) => Self::Read(error.kind()),
            FetchError::TooLarge => Self::TooLarge,
        }
    }
}

impl SearchError {
    pub(super) fn message(self) -> &'static str {
        match self {
            Self::Transport | Self::Read(_) => {
                "Could not connect to Marketplace. Check your connection."
            }
            Self::Status(401 | 403 | 407) => "Marketplace access was denied.",
            Self::Status(429) => "Too many Marketplace requests. Try again later.",
            Self::Status(500..=599) => "Marketplace is temporarily unavailable.",
            Self::Status(_) => "Marketplace could not load search results.",
            Self::Request => "Could not start the Marketplace search.",
            Self::TooLarge | Self::InvalidResponse { .. } => {
                "Marketplace returned an invalid response."
            }
        }
    }

    /// Diagnostic fields come from the client and decoder, never their error
    /// strings, request URLs, headers, search inputs or response bodies.
    pub(super) fn diagnostics(self) -> String {
        match self {
            Self::Request => "Stage: prepare the search request.".to_owned(),
            Self::Transport => {
                "Stage: send the search request. No HTTP status was received.".to_owned()
            }
            Self::Status(status) => format!("HTTP status: {status}."),
            Self::Read(kind) => format!("Stage: read the response body. I/O category: {kind:?}."),
            Self::TooLarge => "The response body exceeded the search size limit.".to_owned(),
            Self::InvalidResponse { line, column } => {
                format!("Stage: decode the response. JSON error at line {line}, column {column}.")
            }
        }
    }
}

pub(super) async fn search(
    client: &dyn HttpClient,
    query: &str,
    product: &str,
    page: usize,
) -> std::result::Result<Page, SearchError> {
    let mut url = Url::parse(&format!("{API}/searchPlugins")).map_err(|_| SearchError::Request)?;
    {
        let mut pairs = url.query_pairs_mut();
        pairs
            .append_pair("max", &SIZE.to_string())
            .append_pair("offset", &(page * SIZE).to_string());
        if !product.is_empty() {
            pairs.append_pair("products", product);
        }
        if query.is_empty() {
            pairs.append_pair("orderBy", "downloads");
        } else {
            pairs.append_pair("search", query);
        }
    }
    let bytes = fetch_bytes(client, url.as_str(), 2 * 1024 * 1024).await?;
    serde_json::from_slice(&bytes).map_err(|error| SearchError::InvalidResponse {
        line: error.line(),
        column: error.column(),
    })
}

#[derive(Clone, Debug, Eq, PartialEq, Serialize, Deserialize)]
pub struct Installed {
    pub id: usize,
    pub name: String,
    pub version: String,
    pub theme: bool,
    pub count: usize,
    #[serde(default)]
    pub disabled: bool,
    /// The user agreed to run this plugin. Records from older versions ask once.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    accepted: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    update_id: Option<usize>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    archive_digest: Option<String>,
}

fn receipts() -> PathBuf {
    paths::data_dir().join("potpourri/installed")
}
fn lock_receipt(directory: &Path, id: usize) -> Result<std::fs::File> {
    std::fs::create_dir_all(directory)?;
    let file = std::fs::OpenOptions::new()
        .read(true)
        .write(true)
        .create(true)
        .truncate(false)
        .open(directory.join(format!(".{id}.lock")))?;
    file.try_lock()
        .context("Marketplace plugin is being changed in another window")?;
    Ok(file)
}

#[cfg(unix)]
fn sync_directory(path: &Path) -> Result<()> {
    std::fs::File::open(path)?.sync_all()?;
    Ok(())
}

#[cfg(not(unix))]
fn sync_directory(_: &Path) -> Result<()> {
    Ok(())
}

fn stage(path: &Path, bytes: &[u8]) -> Result<tempfile::NamedTempFile> {
    let dir = path.parent().context("Missing plugin folder")?;
    std::fs::create_dir_all(dir)?;
    let mut file = tempfile::NamedTempFile::new_in(dir)?;
    file.write_all(bytes)?;
    file.as_file().sync_all()?;
    Ok(file)
}

fn publish(receipt: &Path, archive: &Path, record: &Installed, contents: &[u8]) -> Result<()> {
    let archive_dir = archive.parent().context("Missing archive folder")?;
    let receipt_dir = receipt.parent().context("Missing receipt folder")?;
    // Readers already require both files. The archive rename activates this receipt.
    // A previous interruption may have left a receipt without its payload.
    ensure!(
        !archive.try_exists()?,
        "A Marketplace payload already exists"
    );
    let payload = stage(archive, contents)?;
    stage(receipt, &serde_json::to_vec(record)?)?.persist(receipt)?;
    sync_directory(receipt_dir)?;
    payload.persist_noclobber(archive)?;
    if let Err(error) = sync_directory(archive_dir) {
        log::warn!("Could not flush Marketplace payload directory: {error:#}");
    }
    Ok(())
}

fn archive_path(folder: &Path, id: usize, digest: Option<&str>) -> Option<PathBuf> {
    match digest {
        None => Some(folder.join(format!("market-{id}.zip"))),
        Some(digest)
            if digest.len() == 64
                && digest
                    .bytes()
                    .all(|byte| matches!(byte, b'0'..=b'9' | b'a'..=b'f')) =>
        {
            Some(folder.join(format!("market-{id}-{digest}.zip")))
        }
        Some(_) => None,
    }
}

fn publish_update(
    receipt: &Path,
    archive: &Path,
    record: &Installed,
    contents: &[u8],
) -> Result<bool> {
    let folder = archive.parent().context("Missing archive folder")?;
    let receipt_dir = receipt.parent().context("Missing receipt folder")?;
    if archive.try_exists()? {
        // A previous attempt can leave the verified payload visible before its receipt is published.
        let metadata = std::fs::symlink_metadata(archive)?;
        ensure!(
            metadata.is_file()
                && metadata.len() == contents.len() as u64
                && std::fs::read(archive)? == contents,
            "The staged Marketplace payload does not match the update"
        );
    } else {
        stage(archive, contents)?.persist_noclobber(archive)?;
    }
    sync_directory(folder)?;
    stage(receipt, &serde_json::to_vec(record)?)?.persist(receipt)?;
    if let Err(error) = sync_directory(receipt_dir) {
        log::warn!("Could not flush the Marketplace update receipt: {error:#}");
        return Ok(false);
    }
    Ok(true)
}

impl Installed {
    pub fn path(&self) -> PathBuf {
        if self.theme {
            paths::themes_dir().join(format!("market-{}.json", self.id))
        } else {
            let folder = paths::data_dir().join("potpourri");
            archive_path(&folder, self.id, self.archive_digest.as_deref())
                .unwrap_or_else(|| folder.join(format!("market-{}.invalid", self.id)))
        }
    }
    fn receipt(&self) -> PathBuf {
        receipts().join(format!("{}.json", self.id))
    }
    pub fn list() -> Vec<Self> {
        let mut items = Vec::new();
        if let Ok(files) = std::fs::read_dir(receipts()) {
            for file in files.flatten() {
                if file.path().extension().is_none_or(|e| e != "json")
                    || !file
                        .metadata()
                        .is_ok_and(|m| m.is_file() && m.len() < 65536)
                {
                    continue;
                }
                if let Ok(data) = std::fs::read(file.path())
                    && let Ok(item) = serde_json::from_slice::<Self>(&data)
                    && item.receipt() == file.path()
                    && (item.theme
                        || archive_path(Path::new(""), item.id, item.archive_digest.as_deref())
                            .is_some())
                    && item.path().is_file()
                {
                    items.push(item);
                }
            }
        }
        items.sort_by_cached_key(|i| i.name.to_lowercase());
        items
    }

    fn read_current(&self) -> Result<Self> {
        let current: Self = serde_json::from_slice(&std::fs::read(self.receipt())?)?;
        ensure!(
            current.id == self.id
                && current.version == self.version
                && current.theme == self.theme
                && current.update_id == self.update_id
                && current.archive_digest == self.archive_digest,
            "The installed Marketplace plugin changed"
        );
        Ok(current)
    }

    pub fn set_enabled(&self, enabled: bool) -> Result<()> {
        let _lock = lock_receipt(&receipts(), self.id)?;
        let current = self.read_current()?;
        ensure!(
            !current.theme && current.path().is_file(),
            "The Marketplace archive is unavailable"
        );
        set_activation(&current.receipt(), current, enabled)
    }

    pub fn remove(&self, registry: &theme::ThemeRegistry) -> Result<()> {
        let _lock = lock_receipt(&receipts(), self.id)?;
        let current = self.read_current()?;
        let path = current.path();
        let names = if self.theme {
            theme_settings::deserialize_user_theme(&std::fs::read(&path)?)?
                .themes
                .into_iter()
                .map(|t| t.name.into())
                .collect::<Vec<_>>()
        } else {
            Vec::new()
        };
        std::fs::remove_file(path)?;
        // An interrupted receipt cleanup is harmless and the next install can retry it.
        if let Err(error) = std::fs::remove_file(self.receipt()) {
            log::warn!("Could not remove Marketplace receipt: {error}");
        }
        if self.theme {
            registry.remove_user_themes(&names);
        }
        Ok(())
    }
}

fn set_activation(receipt: &Path, mut record: Installed, enabled: bool) -> Result<()> {
    let directory = receipt.parent().context("Missing receipt folder")?;
    record.disabled = !enabled;
    stage(receipt, &serde_json::to_vec(&record)?)?.persist(receipt)?;
    if let Err(error) = sync_directory(directory) {
        log::warn!("Could not flush Marketplace activation: {error:#}");
    }
    Ok(())
}

impl Installed {
    fn with_release(mut self, update: usize) -> Result<()> {
        self.update_id = Some(update);
        let enabled = !self.disabled;
        set_activation(&self.receipt(), self, enabled)
    }
}

pub(crate) fn archive_is_enabled(path: &Path) -> bool {
    archive_is_enabled_in(&plugin_folder(), path)
}

fn archive_is_enabled_in(folder: &Path, path: &Path) -> bool {
    match marketplace_archive(folder, path) {
        Some((archive, id)) => enabled_record(folder, &archive, id).is_some(),
        None => true,
    }
}

/// The canonical path and Marketplace ID of an archive in Jzedi's plugin folder.
fn marketplace_archive(folder: &Path, path: &Path) -> Option<(PathBuf, usize)> {
    let archive = if path.parent() == Some(folder) {
        path.to_owned()
    } else {
        path.canonicalize()
            .ok()
            .filter(|actual| actual.parent() == Some(folder))?
    };
    let id = archive
        .file_name()
        .and_then(|name| name.to_str())
        .and_then(|name| name.strip_prefix("market-")?.strip_suffix(".zip"))
        .and_then(|name| name.split('-').next()?.parse::<usize>().ok())?;
    Some((archive, id))
}

fn enabled_record(folder: &Path, archive: &Path, id: usize) -> Option<Installed> {
    if !archive.is_file() {
        return None;
    }
    let data = std::fs::read(folder.join(format!("installed/{id}.json"))).ok()?;
    serde_json::from_slice::<Installed>(&data)
        .ok()
        .filter(|item| {
            item.id == id
                && !item.theme
                && !item.disabled
                && archive_path(folder, id, item.archive_digest.as_deref()).as_deref()
                    == Some(archive)
        })
}

fn plugin_folder() -> PathBuf {
    let folder = paths::data_dir().join("potpourri");
    folder.canonicalize().unwrap_or(folder)
}

/// True for an enabled plugin from the Marketplace, as opposed to a file the user picked.
pub(crate) fn archive_is_installed(path: &Path) -> bool {
    let folder = plugin_folder();
    marketplace_archive(&folder, path)
        .is_some_and(|(archive, id)| enabled_record(&folder, &archive, id).is_some())
}

pub(crate) fn archive_is_accepted(path: &Path) -> bool {
    archive_is_accepted_in(&plugin_folder(), path)
}

fn archive_is_accepted_in(folder: &Path, path: &Path) -> bool {
    marketplace_archive(folder, path)
        .and_then(|(archive, id)| enabled_record(folder, &archive, id))
        .is_some_and(|record| record.accepted)
}

/// Remember the answer for this plugin. A file picked by the user is accepted once only.
pub(crate) fn accept_archive(path: &Path) -> Result<()> {
    accept_archive_in(&plugin_folder(), path)
}

fn accept_archive_in(folder: &Path, path: &Path) -> Result<()> {
    let Some((archive, id)) = marketplace_archive(folder, path) else {
        return Ok(());
    };
    let receipts = folder.join("installed");
    let _lock = lock_receipt(&receipts, id)?;
    let mut record = enabled_record(folder, &archive, id)
        .context("The Marketplace plugin is disabled or unavailable")?;
    record.accepted = true;
    set_activation(&receipts.join(format!("{id}.json")), record, true)
}

pub async fn install(
    client: &dyn HttpClient,
    item: Listing,
    registry: &theme::ThemeRegistry,
) -> Result<()> {
    replace(client, item, None, registry).await.map(|_| ())
}

pub async fn update(
    client: &dyn HttpClient,
    item: Listing,
    existing: Installed,
    registry: &theme::ThemeRegistry,
) -> Result<Option<PathBuf>> {
    ensure!(
        item.id == existing.id && !existing.theme,
        "Select an installed Marketplace archive"
    );
    replace(client, item, Some(existing), registry).await
}

// The numeric Marketplace ID is checked against the release metadata separately.
fn check_descriptor_identity(
    previous: &super::contributions::Contributions,
    replacement: &super::contributions::Contributions,
) -> Result<()> {
    for identity in previous
        .provides
        .iter()
        .filter(|key| key.starts_with("plugin:"))
    {
        ensure!(
            replacement.provides.contains(identity),
            "The replacement declares a different IntelliJ plugin ID"
        );
    }
    Ok(())
}

async fn replace(
    client: &dyn HttpClient,
    item: Listing,
    existing: Option<Installed>,
    registry: &theme::ThemeRegistry,
) -> Result<Option<PathBuf>> {
    ensure!(
        item.pricing.as_deref() == Some("FREE"),
        "Use Marketplace for licensed plugins"
    );
    let metadata = fetch(
        client,
        &format!("{API}/plugins/{}/updates?size=1&channel=", item.id),
        2 * 1024 * 1024,
    )
    .await?;
    let update = serde_json::from_slice::<Vec<Update>>(&metadata)?
        .into_iter()
        .next()
        .context("No stable release available")?;
    ensure!(
        update.plugin_id == item.id
            && update.approve
            && update.listed
            && !update.hidden
            && update.channel.is_empty(),
        "No approved stable release available"
    );
    if let Some(existing) = &existing
        && existing.update_id == Some(update.id)
    {
        return Ok(None);
    }
    ensure!(
        update.size <= LIMIT,
        "This package exceeds the 32 MiB installation limit"
    );
    let prefix = format!("{}/{}/", item.id, update.id);
    let name = update
        .file
        .strip_prefix(&prefix)
        .context("Invalid Marketplace file path")?;
    ensure!(
        !name.contains(['/', '\\', '?', '#', '%'])
            && (name.ends_with(".zip") || name.ends_with(".jar")),
        "Unsupported Marketplace file"
    );
    let mut url = Url::parse(&format!("https://plugins.jetbrains.com/files/{prefix}"))?;
    url.path_segments_mut()
        .map_err(|_| anyhow::anyhow!("Invalid Marketplace URL"))?
        .pop_if_empty()
        .push(name);
    let bytes = fetch(client, url.as_str(), LIMIT).await?;
    ensure!(bytes.len() == update.size, "Incomplete Marketplace archive");
    let mut archive = tempfile::NamedTempFile::new()?;
    archive.write_all(&bytes)?;
    let mut record = Installed {
        id: item.id,
        name: item.name,
        version: update.version,
        theme: false,
        count: 0,
        disabled: false,
        // The store asks before a first installation. An update keeps the earlier answer.
        accepted: true,
        update_id: Some(update.id),
        archive_digest: None,
    };
    let mut java_manifest = None;
    let contents = if let Ok(family) = potpourri::import(archive.path()) {
        theme_settings::deserialize_user_theme(family.json.as_bytes())?;
        record.theme = true;
        record.count = family.names.len();
        family.json.into_bytes()
    } else {
        let manifest = super::contributions::inspect(archive.path())?;
        ensure!(
            manifest.actions > 0 || !manifest.windows.is_empty(),
            "No theme, action or tool window declarations found"
        );
        record.count = manifest.actions;
        java_manifest = Some(manifest);
        bytes
    };
    let _lock = lock_receipt(&receipts(), record.id)?;
    if let Some(existing) = existing {
        ensure!(
            !record.theme,
            "The new version changed the archive contribution type"
        );
        let current = existing.read_current()?;
        let old_archive = current.path();
        ensure!(
            old_archive.is_file(),
            "The current Marketplace archive is unavailable"
        );
        check_descriptor_identity(
            &super::contributions::inspect(&old_archive)?,
            java_manifest
                .as_ref()
                .context("Missing replacement plugin descriptor")?,
        )?;
        if current.update_id.is_none()
            && current.version == record.version
            && std::fs::metadata(&old_archive)?.len() == contents.len() as u64
            && std::fs::read(&old_archive)? == contents
        {
            current.with_release(update.id)?;
            return Ok(None);
        }
        record.disabled = current.disabled;
        record.accepted = current.accepted;
        record.archive_digest = Some(format!("{:x}", Sha256::digest(&contents)));
        let replacement = record.path();
        let durable = publish_update(&record.receipt(), &replacement, &record, &contents)?;
        if old_archive == replacement {
            return Ok(None);
        }
        if durable && let Err(error) = std::fs::remove_file(&old_archive) {
            log::warn!("Could not retire the previous Marketplace payload: {error:#}");
        }
        return Ok(Some(old_archive));
    }
    ensure!(
        !Installed::list().iter().any(|entry| entry.id == record.id),
        "This Marketplace plugin is already installed"
    );
    publish(&record.receipt(), &record.path(), &record, &contents)?;
    if record.theme {
        theme_settings::load_user_theme(registry, &contents)?;
    }
    Ok(None)
}

#[cfg(test)]
mod tests {
    #[test]
    fn marketplace_search_diagnostics_keep_metadata_without_raw_errors() {
        use super::{FetchError, SearchError};
        let transport = SearchError::from(FetchError::Transport(anyhow::anyhow!(
            "https://private.example/?secret=fixture"
        )));
        assert_eq!(transport, SearchError::Transport);
        assert!(transport.message().contains("Check your connection"));
        assert!(!transport.diagnostics().contains("fixture"));

        let body = SearchError::from(FetchError::Read(std::io::Error::other(
            "private response body",
        )));
        assert_eq!(body, SearchError::Read(std::io::ErrorKind::Other));
        assert!(body.diagnostics().contains("Other"));
        assert!(!body.diagnostics().contains("private"));

        assert!(SearchError::Status(403).message().contains("denied"));
        assert!(SearchError::Status(429).message().contains("Too many"));
        assert!(SearchError::Status(503).message().contains("temporarily"));
        assert_eq!(SearchError::Status(503).diagnostics(), "HTTP status: 503.");
    }

    use super::*;

    #[test]
    fn marketplace_upgrade_requires_the_same_declared_intellij_id() -> Result<()> {
        let folder = tempfile::tempdir()?;
        let previous = folder.path().join("old.jar");
        let replacement = folder.path().join("new.jar");
        let wrong_id = folder.path().join("other.jar");
        std::fs::write(&previous, include_bytes!("plugin_menus/fixture-v1.jar"))?;
        std::fs::write(&replacement, include_bytes!("plugin_menus/fixture-v2.jar"))?;
        std::fs::write(&wrong_id, include_bytes!("plugin_menus/fixture-peer.jar"))?;
        let previous = super::super::contributions::inspect(&previous)?;
        let replacement = super::super::contributions::inspect(&replacement)?;
        let wrong_id = super::super::contributions::inspect(&wrong_id)?;
        check_descriptor_identity(&previous, &replacement)?;
        assert!(check_descriptor_identity(&previous, &wrong_id).is_err());
        assert!(check_descriptor_identity(&previous, &Default::default()).is_err());
        Ok(())
    }

    #[test]
    fn marketplace_activation_preserves_payload_and_legacy_receipts() -> Result<()> {
        let directory = tempfile::tempdir()?;
        let folder = directory.path().canonicalize()?;
        let archive = folder.join("market-42.zip");
        let receipt = folder.join("installed/42.json");
        std::fs::create_dir(folder.join("installed"))?;
        std::fs::write(&archive, b"original bytes")?;
        std::fs::write(
            &receipt,
            br#"{"id":42,"name":"Fixture","version":"1","theme":false,"count":1}"#,
        )?;
        let read =
            || -> Result<Installed> { Ok(serde_json::from_slice(&std::fs::read(&receipt)?)?) };
        assert!(archive_is_enabled_in(&folder, &archive));
        set_activation(&receipt, read()?, false)?;
        assert!(!archive_is_enabled_in(&folder, &archive));
        assert_eq!(std::fs::read(&archive)?, b"original bytes");
        assert_eq!(read()?.version, "1");
        set_activation(&receipt, read()?, true)?;
        assert!(archive_is_enabled_in(&folder, &archive));
        std::fs::remove_file(&receipt)?;
        assert!(!archive_is_enabled_in(&folder, &archive));
        assert!(archive_is_enabled_in(&folder, &folder.join("explicit.jar")));
        Ok(())
    }

    #[test]
    fn marketplace_update_keeps_the_old_receipt_until_the_new_payload_is_ready() -> Result<()> {
        let directory = tempfile::tempdir()?;
        let folder = directory.path().canonicalize()?;
        let old_archive = folder.join("market-42.zip");
        let receipt = folder.join("installed/42.json");
        std::fs::create_dir(folder.join("installed"))?;
        let previous = br#"{"id":42,"name":"Fixture","version":"1","theme":false,"count":1}"#;
        std::fs::write(&receipt, previous)?;
        std::fs::write(&old_archive, b"old content")?;
        let mut next: Installed = serde_json::from_slice(previous)?;
        next.version = "2".into();
        next.update_id = Some(7);
        let digest = format!("{:x}", Sha256::digest(b"new content"));
        let archive =
            archive_path(&folder, next.id, Some(&digest)).context("Invalid test archive")?;
        next.archive_digest = Some(digest);
        std::fs::write(&archive, b"partial")?;
        assert!(publish_update(&receipt, &archive, &next, b"new content").is_err());
        assert_eq!(std::fs::read(&receipt)?, previous);
        assert!(archive_is_enabled_in(&folder, &old_archive));
        std::fs::write(&archive, b"new content")?;
        assert!(publish_update(&receipt, &archive, &next, b"new content")?);
        assert!(archive_is_enabled_in(&folder, &archive));
        assert!(!archive_is_enabled_in(&folder, &old_archive));
        assert_eq!(std::fs::read(&old_archive)?, b"old content");
        assert_eq!(std::fs::read(&archive)?, b"new content");
        assert!(archive_path(&folder, next.id, Some("../malformed")).is_none());
        Ok(())
    }

    #[test]
    fn acceptance_is_stored_once_and_only_for_the_installed_archive() -> Result<()> {
        let directory = tempfile::tempdir()?;
        let folder = directory.path().canonicalize()?;
        let archive = folder.join("market-42.zip");
        let receipt = folder.join("installed/42.json");
        let picked = folder.join("elsewhere.zip");
        std::fs::create_dir_all(folder.join("installed"))?;
        std::fs::write(&archive, b"fixture")?;
        std::fs::write(&picked, b"fixture")?;
        std::fs::write(
            &receipt,
            br#"{"id":42,"name":"Fixture","version":"1","theme":false,"count":1}"#,
        )?;
        assert!(!archive_is_accepted_in(&folder, &archive));

        accept_archive_in(&folder, &archive)?;
        assert!(archive_is_accepted_in(&folder, &archive));
        accept_archive_in(&folder, &picked)?;
        assert!(!archive_is_accepted_in(&folder, &picked));
        assert!(!archive_is_accepted_in(&folder, &folder.join("market-7.zip")));

        let record: Installed = serde_json::from_slice(&std::fs::read(&receipt)?)?;
        set_activation(&receipt, record, false)?;
        assert!(!archive_is_accepted_in(&folder, &archive));
        assert!(accept_archive_in(&folder, &archive).is_err());
        let record: Installed = serde_json::from_slice(&std::fs::read(&receipt)?)?;
        set_activation(&receipt, record, true)?;
        assert!(archive_is_accepted_in(&folder, &archive));
        Ok(())
    }

    #[test]
    fn marketplace_install_recovers_an_interrupted_publication() -> Result<()> {
        let directory = tempfile::tempdir()?;
        let path = directory.path();
        let receipt = path.join("installed/42.json");
        let archive = path.join("market-42.zip");
        let record = Installed {
            id: 42,
            name: "Fixture".to_string(),
            version: "2".to_string(),
            theme: false,
            count: 1,
            disabled: false,
            accepted: false,
            update_id: None,
            archive_digest: None,
        };
        let lock = lock_receipt(receipt.parent().unwrap(), record.id)?;
        assert!(lock_receipt(receipt.parent().unwrap(), record.id).is_err());
        std::fs::write(
            &receipt,
            br#"{"id":42,"name":"Fixture","version":"1","theme":false,"count":1}"#,
        )?;
        assert!(!archive.exists());

        publish(&receipt, &archive, &record, b"fixture")?;
        assert_eq!(std::fs::read(&archive)?, b"fixture");
        assert_eq!(
            serde_json::from_slice::<Installed>(&std::fs::read(&receipt)?)?.version,
            "2"
        );
        assert!(publish(&receipt, &archive, &record, b"second attempt").is_err());
        assert_eq!(std::fs::read(&archive)?, b"fixture");

        std::fs::remove_file(&archive)?;
        assert!(receipt.exists());
        publish(&receipt, &archive, &record, b"reinstalled")?;
        assert_eq!(std::fs::read(&archive)?, b"reinstalled");
        drop(lock);
        assert!(lock_receipt(receipt.parent().unwrap(), record.id).is_ok());
        Ok(())
    }
}
