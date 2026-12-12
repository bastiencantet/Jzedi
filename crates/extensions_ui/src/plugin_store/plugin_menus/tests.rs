use super::{Package, Registry, contributions};
use gpui::MenuItem;
use std::path::{Path, PathBuf};

const V1: &[u8] = include_bytes!("fixture-v1.jar");
const V2: &[u8] = include_bytes!("fixture-v2.jar");
const PEER: &[u8] = include_bytes!("fixture-peer.jar");
const SERVICES: &str = "Services · Fixture plugin";

fn archive(dir: &Path, name: &str, contents: &[u8]) -> PathBuf {
    let path = dir.join(name);
    std::fs::write(&path, contents).unwrap();
    path
}

fn package(path: &Path) -> Package {
    Package::inspect(path.into(), false).expect("valid declarative archive")
}

fn opens(packages: &[Package]) -> Vec<(String, crate::tool_window::Open)> {
    packages
        .iter()
        .flat_map(Package::window_menu_items)
        .map(|item| match item {
            MenuItem::Action {
                name,
                action,
                disabled,
                ..
            } => {
                assert!(!disabled, "declared factory is available in the menu");
                let open = action
                    .as_any()
                    .downcast_ref::<crate::tool_window::Open>()
                    .unwrap();
                (name.to_string(), open.clone())
            }
            _ => panic!("expected a window menu action"),
        })
        .collect()
}

#[test]
fn declares_service_windows_even_when_java_actions_are_missing() {
    let dir = tempfile::tempdir().unwrap();
    let original = archive(dir.path(), "source-v1.jar", V1);
    let peer = archive(dir.path(), "peer.jar", PEER);
    let packages = vec![package(&original), package(&peer)];
    let manifest = contributions::inspect(&original).unwrap();
    assert_eq!(
        manifest
            .windows
            .iter()
            .filter(|spec| spec.id == "Artifacts")
            .count(),
        2
    );
    assert!(potpourri::bridge::Plugin::load(Some(&original)).is_err());
    assert!(packages[0].supported.is_empty());
    let unavailable = &packages[0].manifest.menus["ToolsMenu"][0];
    assert!(packages[0].render(unavailable).is_disabled());

    let targets = opens(&packages);
    assert_eq!(targets.len(), 4);
    assert_eq!(
        targets
            .iter()
            .filter(|(name, _)| name == "Artifacts")
            .count(),
        1
    );
    let parent_targets: Vec<_> = targets
        .iter()
        .filter(|(name, _)| name == SERVICES)
        .map(|(_, open)| (&open.path, open.spec.factory.as_str()))
        .collect();
    assert_eq!(
        parent_targets,
        [
            (&original, "potpourri.ServicesWindow"),
            (&peer, "potpourri.ServicesWindow")
        ]
    );
    assert!(
        targets
            .iter()
            .any(|(name, open)| name == "Neighbors" && open.path == peer)
    );
}

#[test]
fn refresh_cannot_republish_an_archive_retired_after_the_scan() {
    let dir = tempfile::tempdir().unwrap();
    let old = archive(dir.path(), "source-v1.jar", V1);
    let new = archive(dir.path(), "source-v2.jar", V2);
    let peer = archive(dir.path(), "peer.jar", PEER);
    let mut registry = Registry {
        packages: vec![package(&old), package(&peer)],
        rebuild: |_| Vec::new(),
        generation: 1,
    };

    // The receipt now names v2. The old payload is still on disk and the UI has
    // not yet received the operation's completion or incremented the generation.
    let active = |pkg: &Package| pkg.archive == new || pkg.archive == peer;
    assert!(registry.complete_refresh(1, vec![package(&old), package(&peer)], active));
    assert_eq!(registry.packages.len(), 1);
    assert_eq!(registry.packages[0].archive, peer);

    let (generation, removed) = registry.begin_refresh(active);
    assert!(!removed);
    assert!(!registry.complete_refresh(1, vec![package(&old)], active));
    assert!(registry.complete_refresh(generation, vec![package(&new), package(&peer)], active));
    let targets = opens(&registry.packages);
    assert!(
        targets
            .iter()
            .any(|(name, open)| name == "History" && open.path == new)
    );
    assert!(
        targets
            .iter()
            .all(|(name, open)| name != "Artifacts" && open.path != old)
    );

    // The source is disabled, then the remaining peer is uninstalled.
    let (disabled, removed) = registry.begin_refresh(|pkg| pkg.archive == peer);
    assert!(removed);
    assert!(
        opens(&registry.packages)
            .iter()
            .all(|(_, open)| open.path == peer)
    );
    let (uninstalled, removed) = registry.begin_refresh(|_| false);
    assert!(removed);
    assert!(opens(&registry.packages).is_empty());
    assert!(!registry.complete_refresh(disabled, vec![package(&peer)], |_| false));
    assert!(registry.complete_refresh(uninstalled, vec![package(&peer)], |_| false));
    assert!(opens(&registry.packages).is_empty());
}
