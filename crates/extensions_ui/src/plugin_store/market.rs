use anyhow::{Context as _, Result, ensure};
use futures::AsyncReadExt;
use http_client::{HttpClient, HttpRequestExt, RedirectPolicy, Request, Url};
use serde::{Deserialize, Serialize};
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

async fn fetch(client: &dyn HttpClient, url: &str, max: usize) -> Result<Vec<u8>> {
    let request = Request::get(url)
        .follow_redirects(RedirectPolicy::FollowLimit(5))
        .timeout(Duration::from_secs(30))
        .body(Default::default())?;
    let response = client.send(request).await?;
    ensure!(
        response.status().is_success(),
        "Marketplace returned {}",
        response.status()
    );
    let mut bytes = Vec::new();
    response
        .into_body()
        .take(max as u64 + 1)
        .read_to_end(&mut bytes)
        .await?;
    ensure!(
        bytes.len() <= max,
        "Marketplace response exceeds the size limit"
    );
    Ok(bytes)
}

pub async fn search(
    client: &dyn HttpClient,
    query: &str,
    product: &str,
    page: usize,
) -> Result<Page> {
    let mut url = Url::parse(&format!("{API}/searchPlugins"))?;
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
    Ok(serde_json::from_slice(
        &fetch(client, url.as_str(), 2 * 1024 * 1024).await?,
    )?)
}

#[derive(Clone, Serialize, Deserialize)]
pub struct Installed {
    pub id: usize,
    pub name: String,
    pub version: String,
    pub theme: bool,
    pub count: usize,
}

fn receipts() -> PathBuf {
    paths::data_dir().join("potpourri/installed")
}
fn save(path: &Path, bytes: &[u8]) -> Result<()> {
    let dir = path.parent().context("Missing plugin folder")?;
    std::fs::create_dir_all(dir)?;
    let mut file = tempfile::NamedTempFile::new_in(dir)?;
    file.write_all(bytes)?;
    file.persist_noclobber(path)?;
    Ok(())
}

impl Installed {
    pub fn path(&self) -> PathBuf {
        if self.theme {
            paths::themes_dir().join(format!("market-{}.json", self.id))
        } else {
            paths::data_dir().join(format!("potpourri/market-{}.zip", self.id))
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
                    && item.path().is_file()
                {
                    items.push(item);
                }
            }
        }
        items.sort_by_cached_key(|i| i.name.to_lowercase());
        items
    }

    pub fn remove(&self, registry: &theme::ThemeRegistry) -> Result<()> {
        let path = self.path();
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
        std::fs::remove_file(self.receipt())?;
        if self.theme {
            registry.remove_user_themes(&names);
        }
        Ok(())
    }
}

pub async fn install(
    client: &dyn HttpClient,
    item: Listing,
    registry: &theme::ThemeRegistry,
) -> Result<()> {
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
    };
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
        bytes
    };
    let receipt = serde_json::to_vec(&record)?;
    save(&record.path(), &contents)?;
    if let Err(error) = save(&record.receipt(), &receipt) {
        std::fs::remove_file(record.path())?;
        return Err(error);
    }
    if record.theme {
        theme_settings::load_user_theme(registry, &contents)?;
    }
    Ok(())
}
