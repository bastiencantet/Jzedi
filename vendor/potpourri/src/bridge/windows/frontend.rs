//! Non-executable frontend inventory tied to one acknowledged backend window.
use super::{Session, WindowDependencies, WindowMode, WindowPlan};
use crate::contributions::{FrontendGraph, WindowSpec};
use anyhow::{Context, Result, ensure};
use std::collections::BTreeSet;
use std::path::Path;
use std::sync::{
    Arc, Weak,
    atomic::{AtomicBool, Ordering},
};

const BACKEND_RPC_PROVIDER: &str = "com.intellij.platform.rpc.backend.remoteApiProvider";

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum FrontendBlocker {
    FrontendHostUnavailable,
    BackendTransportUnattested,
    BackendRequirementsMissing,
    FrontendDescriptorMissing,
    FrontendDependenciesMissing,
    FrontendDependencyOrderBlocked,
    FrontendProviderConflict,
}

/// Owns a descriptor graph, but has no loader, sender or executable frontend handle.
pub struct FrontendSessionProjection {
    window_id: u64,
    closing: Weak<AtomicBool>,
    graph: FrontendGraph,
    backend_rpc_providers: BTreeSet<String>,
    backend_missing: BTreeSet<String>,
}

impl FrontendSessionProjection {
    fn attach(
        session: &Session,
        graph: FrontendGraph,
        backend_rpc_providers: BTreeSet<String>,
        backend_missing: BTreeSet<String>,
    ) -> Result<Self> {
        ensure!(
            session.pid != 0 && session.frame != 0 && !session.closing.load(Ordering::Acquire),
            "No live backend window for the frontend projection"
        );
        ensure!(!graph.modules.is_empty(), "No frontend module descriptors");
        ensure!(
            !backend_rpc_providers.is_empty(),
            "No declared backend RPC provider"
        );
        Ok(Self {
            window_id: session.id,
            closing: Arc::downgrade(&session.closing),
            graph,
            backend_rpc_providers,
            backend_missing,
        })
    }

    /// The matching session must still be live; a replacement or peer is a new owner.
    pub fn graph<'a>(&'a self, session: &'a Session) -> Result<&'a FrontendGraph> {
        let closing = self
            .closing
            .upgrade()
            .context("Frontend projection owner ended")?;
        ensure!(
            !closing.load(Ordering::Acquire),
            "Frontend projection owner is closing"
        );
        ensure!(
            session.id == self.window_id && Arc::ptr_eq(&closing, &session.closing),
            "Frontend projection belongs to another window"
        );
        Ok(&self.graph)
    }

    pub fn blockers(&self) -> Vec<FrontendBlocker> {
        let mut blockers = vec![
            FrontendBlocker::FrontendHostUnavailable,
            FrontendBlocker::BackendTransportUnattested,
        ];
        if !self.backend_missing.is_empty() {
            blockers.push(FrontendBlocker::BackendRequirementsMissing);
        }
        if self
            .graph
            .modules
            .iter()
            .any(|module| !module.descriptor_present)
        {
            blockers.push(FrontendBlocker::FrontendDescriptorMissing);
        }
        if self
            .graph
            .modules
            .iter()
            .any(|module| !module.unresolved_prerequisites.is_empty())
        {
            blockers.push(FrontendBlocker::FrontendDependenciesMissing);
        }
        if !self.graph.ordering_blocked.is_empty() {
            blockers.push(FrontendBlocker::FrontendDependencyOrderBlocked);
        }
        if !self.graph.provider_conflicts.is_empty() {
            blockers.push(FrontendBlocker::FrontendProviderConflict);
        }
        blockers
    }

    pub fn backend_rpc_declarations(&self) -> usize {
        self.backend_rpc_providers.len()
    }

    pub fn missing_backend_requirements(&self) -> &BTreeSet<String> {
        &self.backend_missing
    }
}

fn backend_rpc_providers(spec: &WindowSpec) -> Result<BTreeSet<String>> {
    let mut providers = BTreeSet::new();
    for (point, implementation) in &spec.extensions {
        if point == BACKEND_RPC_PROVIDER {
            ensure!(
                providers.insert(implementation.clone()),
                "Duplicate backend RPC provider"
            );
        }
    }
    ensure!(!providers.is_empty(), "No declared backend RPC provider");
    Ok(providers)
}

impl WindowPlan {
    /// Collect the frontend descriptor side from the same private snapshot as the backend plan.
    pub fn read_for_frontend_projection(
        path: &Path,
        dependencies: WindowDependencies,
    ) -> Result<Self> {
        Self::read_impl(path, dependencies, true)
    }

    /// Open the normal, approved backend. The frontend side is returned solely as a projection.
    pub fn open_with_frontend_projection(
        mut self,
        spec: &WindowSpec,
        project: &str,
        root: &Path,
        mode: WindowMode,
    ) -> Result<(Session, FrontendSessionProjection)> {
        ensure!(root.is_absolute(), "The project root must be absolute");
        let root = root.canonicalize()?;
        ensure!(
            root.is_dir(),
            "A frontend projection needs a project directory"
        );
        ensure!(
            self.manifest.windows.contains(spec),
            "Backend window is outside the approved plan"
        );
        if let Some(error) = &self.manifest.frontend_scan_error {
            anyhow::bail!("Frontend descriptor projection failed: {error}");
        }
        let graph = self
            .manifest
            .frontend_graph
            .take()
            .context("No frontend module descriptors")?;
        let providers = backend_rpc_providers(spec)?;
        let available = self.dependencies.available();
        let missing = self
            .manifest
            .requires
            .iter()
            .filter(|requirement| !available.contains(*requirement))
            .cloned()
            .chain(self.dependencies.unmatched_requirements().iter().cloned())
            .collect();
        let session = self.open(spec, project, Some(&root), mode)?;
        let projection = FrontendSessionProjection::attach(&session, graph, providers, missing)?;
        Ok((session, projection))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contributions::FrontendModule;
    use std::sync::mpsc;

    fn backend(id: u64) -> Session {
        let (sender, _) = mpsc::channel();
        Session {
            id,
            pid: 7,
            sender: Arc::new(sender),
            closing: Arc::default(),
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            projected_tables: vec![],
            editor_selection: None,
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 1,
        }
    }

    fn graph() -> FrontendGraph {
        FrontendGraph {
            modules: vec![FrontendModule {
                name: "fixture.client".into(),
                descriptor_present: true,
                required_if_available: None,
                frontend_dependencies: BTreeSet::new(),
                required_roles: BTreeSet::new(),
                backend_prerequisites: BTreeSet::new(),
                unresolved_prerequisites: BTreeSet::new(),
                providers: vec![],
            }],
            ordering_blocked: vec![],
            provider_conflicts: vec![],
        }
    }

    #[test]
    fn frontend_projection_rejects_foreign_cancelled_and_replacement_windows() -> Result<()> {
        let a = backend(1);
        let b = backend(2);
        let providers = BTreeSet::from(["fixture.Backend".into()]);
        let first =
            FrontendSessionProjection::attach(&a, graph(), providers.clone(), BTreeSet::new())?;
        let peer =
            FrontendSessionProjection::attach(&b, graph(), providers.clone(), BTreeSet::new())?;
        assert_eq!(first.graph(&a)?.modules.len(), 1);
        assert!(first.graph(&b).is_err());
        assert!(peer.graph(&a).is_err());

        a.watcher().mark_closing();
        assert!(first.graph(&a).is_err());
        assert!(
            FrontendSessionProjection::attach(&a, graph(), providers.clone(), BTreeSet::new())
                .is_err()
        );
        drop(a);
        let replacement = backend(1);
        assert!(first.graph(&replacement).is_err());
        assert!(peer.graph(&b).is_ok());

        let resources = super::super::WindowResources {
            closing: b.closing.clone(),
            _directory: tempfile::tempdir()?,
            _generation: None,
        };
        drop(resources);
        assert!(peer.graph(&b).is_err());
        Ok(())
    }

    #[test]
    fn frontend_projection_requires_a_backend_and_unambiguous_declaration() {
        let session = backend(1);
        assert!(
            FrontendSessionProjection::attach(&session, graph(), BTreeSet::new(), BTreeSet::new())
                .is_err()
        );
        let mut ended = backend(2);
        ended.pid = 0;
        assert!(
            FrontendSessionProjection::attach(
                &ended,
                graph(),
                BTreeSet::from(["fixture.Backend".into()]),
                BTreeSet::new()
            )
            .is_err()
        );
        let duplicate = (BACKEND_RPC_PROVIDER.into(), "fixture.Backend".into());
        let spec = WindowSpec {
            id: "fixture".into(),
            factory: "fixture.Factory".into(),
            anchor: "bottom".into(),
            services: vec![],
            servers: vec![],
            extensions: vec![duplicate.clone(), duplicate],
        };
        assert!(backend_rpc_providers(&spec).is_err());
    }
}
