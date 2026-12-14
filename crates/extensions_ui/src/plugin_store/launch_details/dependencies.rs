use super::super::{Installed, local_dependency_archives};
use potpourri::{
    bridge::windows::WindowDependencies,
    contributions::{Contributions, LaunchCapability, inspect, inspect_inventory},
};
use std::{
    collections::{BTreeMap, HashSet},
    path::{Path, PathBuf},
    time::SystemTime,
};

#[derive(Clone, Debug, Eq, PartialEq)]
struct Stamp {
    size: u64,
    modified: SystemTime,
    #[cfg(unix)]
    device: u64,
    #[cfg(unix)]
    inode: u64,
}

impl Stamp {
    fn read(path: &Path) -> Option<Self> {
        #[cfg(unix)]
        use std::os::unix::fs::MetadataExt as _;
        let entry = std::fs::symlink_metadata(path).ok()?;
        if !entry.is_file() {
            return None;
        }
        Some(Self {
            size: entry.len(),
            modified: entry.modified().ok()?,
            #[cfg(unix)]
            device: entry.dev(),
            #[cfg(unix)]
            inode: entry.ino(),
        })
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub(super) struct Candidate {
    pub(super) path: PathBuf,
    pub(super) installed: Option<Installed>,
    stamp: Option<Stamp>,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub(super) struct Inventory {
    source: Option<Candidate>,
    providers: Vec<Candidate>,
}

impl Inventory {
    pub(super) fn read(archive: &Path, id: usize) -> Self {
        let mut source = None;
        let mut providers = BTreeMap::new();
        for installed in Installed::list().into_iter().filter(|item| !item.theme) {
            let path = installed.path();
            let candidate = Candidate {
                path: path.clone(),
                stamp: Stamp::read(&path),
                installed: Some(installed),
            };
            if candidate
                .installed
                .as_ref()
                .is_some_and(|item| item.id == id)
            {
                if path == archive {
                    source = Some(candidate);
                }
            } else {
                providers.insert(path, candidate);
            }
        }
        for path in local_dependency_archives().filter(|path| path != archive) {
            providers.entry(path.clone()).or_insert_with(|| Candidate {
                stamp: Stamp::read(&path),
                path,
                installed: None,
            });
        }
        Self {
            source,
            providers: providers.into_values().collect(),
        }
    }

    pub(super) fn inspect(&self) -> Option<(Vec<LaunchCapability>, bool, Vec<Requirement>)> {
        let source = self.source.as_ref()?;
        source.stamp.as_ref()?;
        let root = inspect_inventory(&source.path).ok()?;
        let requirements = declared_requirements(&root);
        let providers = if requirements.is_empty() {
            Vec::new()
        } else {
            self.providers
                .iter()
                .map(|provider| {
                    let provides = provider
                        .stamp
                        .as_ref()
                        .and_then(|_| inspect(&provider.path).ok())
                        .map(|manifest| manifest.provides);
                    (provider, provides)
                })
                .collect::<Vec<_>>()
        };
        let details = requirements
            .into_iter()
            .map(|(key, optional)| {
                let state = classify(&key, &providers);
                Requirement {
                    key,
                    optional,
                    state,
                }
            })
            .collect();
        Some((
            root.launch_capabilities(),
            source.installed.as_ref()?.disabled,
            details,
        ))
    }
}

#[derive(Clone)]
pub(super) struct Requirement {
    pub(super) key: String,
    pub(super) optional: bool,
    pub(super) state: ProviderState,
}

#[derive(Clone)]
pub(super) enum ProviderState {
    Installed(Candidate),
    LocalArchive,
    Multiple,
    CatalogModule,
    ProductIdentity,
    Unverified,
    Missing,
}

fn declared_requirements(root: &Contributions) -> Vec<(String, bool)> {
    let optional = root
        .optional_dependencies
        .iter()
        .map(|dependency| &dependency.requirement);
    let optional_content = root
        .optional_module_requirements
        .iter()
        .filter(|(name, _)| {
            !root
                .inactive_content_modules
                .iter()
                .any(|module| module.excluded_frontend && &module.name == *name)
        });
    let mut keys = BTreeMap::new();
    for key in optional.chain(optional_content.flat_map(|(_, keys)| keys)) {
        keys.insert(key.clone(), true);
    }
    for key in &root.requires {
        keys.insert(key.clone(), false);
    }
    let mut requirements: Vec<_> = keys
        .into_iter()
        .filter(|(key, _)| !root.provides.contains(key))
        .collect();
    requirements.sort_by_key(|(_, optional)| *optional);
    requirements
}

fn classify(key: &str, providers: &[(&Candidate, Option<HashSet<String>>)]) -> ProviderState {
    // The dependency planner selects exact catalog modules before archive candidates.
    if WindowDependencies::registered_platform_module(key) {
        return ProviderState::CatalogModule;
    }
    let enabled = |provider: &Candidate| {
        provider
            .installed
            .as_ref()
            .is_none_or(|item| !item.disabled)
    };
    let matches: Vec<_> = providers
        .iter()
        .filter_map(|(provider, provides)| provides.as_ref()?.contains(key).then_some(*provider))
        .collect();
    let mut active = matches.iter().filter(|provider| enabled(provider));
    if let Some(first) = active.next() {
        if active.next().is_some() {
            return ProviderState::Multiple;
        }
        return if first.installed.is_some() {
            ProviderState::Installed((**first).clone())
        } else {
            ProviderState::LocalArchive
        };
    }
    match matches.as_slice() {
        [provider] => ProviderState::Installed((**provider).clone()),
        [_, _, ..] => ProviderState::Multiple,
        [] if key.starts_with("plugin:com.intellij.modules.") => ProviderState::ProductIdentity,
        [] if providers
            .iter()
            .any(|(provider, provides)| enabled(provider) && provides.is_none()) =>
        {
            ProviderState::Unverified
        }
        [] => ProviderState::Missing,
    }
}

#[cfg(test)]
pub(super) fn fixture_provider(path: &str, disabled: bool) -> Candidate {
    let installed = serde_json::from_value(serde_json::json!({
        "id": 321,
        "name": "Fixture Provider",
        "version": "1",
        "theme": false,
        "count": 0,
        "disabled": disabled,
    }))
    .unwrap();
    Candidate {
        path: path.into(),
        installed: Some(installed),
        stamp: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exact_enabled_disabled_product_and_ambiguous_providers() {
        let enabled = fixture_provider("enabled.jar", false);
        let disabled = fixture_provider("disabled.jar", true);
        let unrelated = fixture_provider("same-label.jar", false);
        let key = "plugin:fixture.feature";
        let offered = || Some(HashSet::from([key.to_owned()]));
        let same_text_wrong_kind = Some(HashSet::from(["module:fixture.feature".to_owned()]));

        assert!(matches!(
            classify(key, &[(&enabled, offered()), (&disabled, offered())]),
            ProviderState::Installed(candidate) if candidate == enabled
        ));
        assert!(matches!(
            classify(key, &[(&disabled, offered()), (&unrelated, same_text_wrong_kind.clone())]),
            ProviderState::Installed(candidate) if candidate == disabled
        ));
        assert!(matches!(
            classify(key, &[(&unrelated, same_text_wrong_kind)]),
            ProviderState::Missing
        ));
        assert!(matches!(
            classify(key, &[(&enabled, offered()), (&unrelated, offered())]),
            ProviderState::Multiple
        ));
        assert!(matches!(
            classify("plugin:com.intellij.modules.platform", &[]),
            ProviderState::ProductIdentity
        ));
        assert!(matches!(
            classify("module:intellij.platform.syntax.psi", &[]),
            ProviderState::CatalogModule
        ));
        assert!(matches!(
            classify(key, &[(&unrelated, None)]),
            ProviderState::Unverified
        ));
    }
}
