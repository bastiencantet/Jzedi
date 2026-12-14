//! Non-executable frontend inventory tied to one acknowledged backend window.
use super::{Reply, Request, Session, WindowDependencies, WindowMode, WindowPlan, request_window};
use crate::contributions::{FrontendGraph, WindowSpec};
use anyhow::{Context, Result, ensure};
use std::collections::BTreeSet;
use std::io::Read;
use std::path::Path;
use std::sync::{
    Arc, Weak,
    atomic::{AtomicBool, Ordering},
};

pub(super) const PROBE_BACKEND_CONTRACTS: i32 = -16;
const BACKEND_CONTRACT_MAGIC: [u8; 4] = *b"PPRC";
const BACKEND_CONTRACT_PROTOCOL: u16 = 1;

#[derive(Debug)]
pub struct BackendContract {
    pub provider: String,
    pub descriptor: String,
    pub api: String,
    /// SHA-256 of ordered, erased JVM method signatures, not a Fleet wire schema.
    pub jvm_abi: String,
    pub resolved: bool,
}

#[derive(Debug)]
pub struct BackendContractReport {
    pub version: u16,
    pub incomplete: bool,
    pub contracts: Vec<BackendContract>,
}

/// A local contract receipt with no channel or authority to run frontend code.
pub struct BackendAttestation {
    window_id: u64,
    closing: Weak<AtomicBool>,
    report: BackendContractReport,
}

fn require_owner(window_id: u64, closing: &Weak<AtomicBool>, session: &Session) -> Result<()> {
    let closing = closing.upgrade().context("Backend window ended")?;
    ensure!(
        !closing.load(Ordering::Acquire),
        "Backend window is closing"
    );
    ensure!(
        session.id == window_id && Arc::ptr_eq(&closing, &session.closing),
        "Backend receipt belongs to another window"
    );
    Ok(())
}

impl BackendAttestation {
    pub fn report<'a>(&'a self, session: &'a Session) -> Result<&'a BackendContractReport> {
        require_owner(self.window_id, &self.closing, session)?;
        Ok(&self.report)
    }
}

pub(super) fn receive_backend_contracts(
    mut frame: &[u8],
    window_id: u64,
) -> Result<BackendContractReport> {
    fn read<const N: usize>(source: &mut &[u8]) -> Result<[u8; N]> {
        let mut bytes = [0; N];
        source.read_exact(&mut bytes)?;
        Ok(bytes)
    }

    fn field(source: &mut &[u8]) -> Result<String> {
        let len = usize::from(u16::from_be_bytes(read(source)?));
        ensure!(
            (1..=512).contains(&len) && len <= source.len(),
            "Invalid RPC contract field length"
        );
        let (value, rest) = source.split_at(len);
        *source = rest;
        let name = std::str::from_utf8(value)?;
        ensure!(
            !name.chars().any(|c| c.is_control() || c.is_whitespace()),
            "Invalid RPC contract field"
        );
        Ok(name.to_owned())
    }

    if frame.first() == Some(&4) {
        super::receive(&mut frame)?;
        anyhow::bail!("Backend contract query failed");
    }
    ensure!(
        read::<4>(&mut frame)? == BACKEND_CONTRACT_MAGIC,
        "Backend contract response unavailable"
    );
    let version = u16::from_be_bytes(read(&mut frame)?);
    ensure!(
        version == BACKEND_CONTRACT_PROTOCOL,
        "Unsupported backend contract protocol"
    );
    ensure!(
        u64::from_be_bytes(read(&mut frame)?) == window_id,
        "Backend contract window mismatch"
    );
    let [flags, count] = read(&mut frame)?;
    ensure!(flags <= 1 && count <= 32, "Invalid backend contract header");
    let mut identities = BTreeSet::new();
    let mut contracts = Vec::with_capacity(usize::from(count));
    for _ in 0..count {
        let [resolved] = read(&mut frame)?;
        ensure!(resolved <= 1, "Invalid backend contract state");
        let provider = field(&mut frame)?;
        let descriptor = field(&mut frame)?;
        let api = field(&mut frame)?;
        let jvm_abi = field(&mut frame)?;
        ensure!(
            jvm_abi.len() == 64
                && jvm_abi
                    .bytes()
                    .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase()),
            "Invalid backend ABI fingerprint"
        );
        ensure!(
            identities.insert((provider.clone(), descriptor.clone(), api.clone())),
            "Duplicate backend contract identity"
        );
        contracts.push(BackendContract {
            provider,
            descriptor,
            api,
            jvm_abi,
            resolved: resolved == 1,
        });
    }
    ensure!(frame.is_empty(), "Trailing backend contract data");
    Ok(BackendContractReport {
        version,
        incomplete: flags == 1,
        contracts,
    })
}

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
        require_owner(self.window_id, &self.closing, session)?;
        Ok(&self.graph)
    }

    pub fn attest_backend(&self, session: &Session) -> Result<BackendAttestation> {
        require_owner(self.window_id, &self.closing, session)?;
        let reply = request_window(
            &session.sender,
            Request {
                id: session.id,
                event: PROBE_BACKEND_CONTRACTS,
                header: BACKEND_CONTRACT_PROTOCOL.to_be_bytes().to_vec(),
                resources: None,
                reply: None,
            },
        )?;
        require_owner(self.window_id, &self.closing, session)?;
        let Reply::BackendContracts(pid, report) = reply else {
            anyhow::bail!("Missing backend contract report");
        };
        ensure!(
            pid == session.pid
                && report
                    .contracts
                    .iter()
                    .all(|contract| self.backend_rpc_providers.contains(&contract.provider)),
            "Backend contract report does not match the approved window"
        );
        Ok(BackendAttestation {
            window_id: self.window_id,
            closing: self.closing.clone(),
            report,
        })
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

    fn contract_frame(window: u64) -> Vec<u8> {
        let mut frame = BACKEND_CONTRACT_MAGIC.to_vec();
        frame.extend(BACKEND_CONTRACT_PROTOCOL.to_be_bytes());
        frame.extend(window.to_be_bytes());
        frame.extend([0, 1, 1]); // complete, one registered contract, already resolved
        for field in [
            "fixture.Backend",
            "fixture.Descriptor",
            "fixture.Updates",
            &"ab".repeat(32),
        ] {
            frame.extend((field.len() as u16).to_be_bytes());
            frame.extend(field.as_bytes());
        }
        frame
    }

    #[test]
    fn backend_contract_protocol_rejects_foreign_unsupported_and_corrupt_replies() -> Result<()> {
        let frame = contract_frame(9);
        let report = receive_backend_contracts(&frame, 9)?;
        assert_eq!(report.version, 1);
        assert!(!report.incomplete);
        assert!(report.contracts[0].resolved);
        assert_eq!(report.contracts[0].api, "fixture.Updates");
        assert!(receive_backend_contracts(&frame, 8).is_err());
        assert!(receive_backend_contracts(&frame[..frame.len() - 1], 9).is_err());
        let mut unsupported = frame.clone();
        unsupported[5] = 2;
        assert!(receive_backend_contracts(&unsupported, 9).is_err());
        let mut duplicate = frame.clone();
        duplicate[15] = 2;
        duplicate.extend_from_slice(&frame[16..]);
        assert!(receive_backend_contracts(&duplicate, 9).is_err());
        let mut invalid_state = frame.clone();
        invalid_state[16] = 2;
        assert!(receive_backend_contracts(&invalid_state, 9).is_err());
        let mut invalid_abi = frame;
        *invalid_abi.last_mut().unwrap() = b'X';
        assert!(receive_backend_contracts(&invalid_abi, 9).is_err());
        Ok(())
    }

    #[test]
    fn backend_attestation_revokes_retired_and_released_owners_without_retiring_peer() -> Result<()>
    {
        let owner = backend(9);
        let peer = backend(10);
        let receipt = |session: &Session| -> Result<BackendAttestation> {
            Ok(BackendAttestation {
                window_id: session.id,
                closing: Arc::downgrade(&session.closing),
                report: receive_backend_contracts(&contract_frame(session.id), session.id)?,
            })
        };
        let old = receipt(&owner)?;
        let other = receipt(&peer)?;
        assert!(old.report(&owner).is_ok());
        assert!(old.report(&peer).is_err());
        assert!(other.report(&owner).is_err());
        owner.watcher().mark_closing();
        assert!(old.report(&owner).is_err());
        drop(owner);
        let replacement = backend(9);
        assert!(old.report(&replacement).is_err());
        assert!(receipt(&replacement)?.report(&replacement).is_ok());
        assert!(other.report(&peer).is_ok());
        drop(peer);
        assert!(other.closing.upgrade().is_none());
        Ok(())
    }

    #[test]
    fn backend_attestation_requires_the_acknowledged_worker_and_provider() -> Result<()> {
        for (pid, provider, accepted) in [
            (7, "fixture.Backend", true),
            (8, "fixture.Backend", false),
            (7, "fixture.Foreign", false),
        ] {
            let (sender, receiver) = mpsc::channel();
            let mut session = backend(9);
            session.sender = Arc::new(sender);
            let projection = FrontendSessionProjection::attach(
                &session,
                graph(),
                BTreeSet::from(["fixture.Backend".into()]),
                BTreeSet::new(),
            )?;
            std::thread::scope(|scope| {
                scope.spawn(move || {
                    let super::super::WindowCommand::Dispatch(request) = receiver.recv().unwrap()
                    else {
                        panic!("Expected a backend contract request");
                    };
                    assert_eq!(request.id, 9);
                    assert_eq!(request.event, PROBE_BACKEND_CONTRACTS);
                    assert_eq!(request.header, BACKEND_CONTRACT_PROTOCOL.to_be_bytes());
                    let mut report = receive_backend_contracts(&contract_frame(9), 9).unwrap();
                    report.contracts[0].provider = provider.into();
                    request
                        .reply
                        .unwrap()
                        .send(Ok(Reply::BackendContracts(pid, report)))
                        .unwrap();
                });
                assert_eq!(projection.attest_backend(&session).is_ok(), accepted);
            });
        }
        Ok(())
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
