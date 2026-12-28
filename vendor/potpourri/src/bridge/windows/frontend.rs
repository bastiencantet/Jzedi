//! Non-executable frontend inventory tied to one acknowledged backend window.
use super::{Reply, Request, Session, WindowDependencies, WindowMode, WindowPlan, request_window};
use crate::contributions::{FrontendGraph, WindowSpec};
use anyhow::{Context, Result, ensure};
use std::collections::{BTreeMap, BTreeSet};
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
    BackendContractAbsent,
    BackendContractUnconfirmed,
    BackendRequirementsMissing,
    FrontendDescriptorMissing,
    FrontendDependenciesMissing,
    FrontendDependencyOrderBlocked,
    FrontendProviderConflict,
}

/// Prerequisites of one descriptor binding and its declared frontend dependency closure.
#[derive(Clone, Debug)]
pub struct FrontendProviderReport {
    pub module: String,
    pub point: String,
    pub binding: String,
    pub implementation: String,
    pub frontend_modules: BTreeSet<String>,
    pub required_roles: BTreeSet<String>,
    pub backend_prerequisites: BTreeSet<String>,
    pub unresolved_prerequisites: BTreeSet<String>,
    pub missing_descriptors: BTreeSet<String>,
    pub ordering_blocked: bool,
    pub conflicting_bindings: BTreeSet<(String, String)>,
}

impl FrontendProviderReport {
    /// Descriptor inspection provides neither a frontend host nor authenticated transport.
    pub fn registration_blockers(&self) -> [FrontendBlocker; 2] {
        [
            FrontendBlocker::FrontendHostUnavailable,
            FrontendBlocker::BackendTransportUnattested,
        ]
    }
}

struct PreparedProvider {
    window_id: u64,
    closing: Weak<AtomicBool>,
    report: FrontendProviderReport,
}

/// A revocable inspection plan for a declared provider. Dropping it withdraws its reference.
pub struct FrontendProviderPlan(Arc<PreparedProvider>);

impl FrontendProviderPlan {
    pub fn reference(&self) -> FrontendProviderReference {
        FrontendProviderReference(Arc::downgrade(&self.0))
    }
}

/// Opaque reference to a prepared descriptor, with no executable presentation identity.
pub struct FrontendProviderReference(Weak<PreparedProvider>);

impl FrontendProviderReference {
    pub fn inspect(&self, session: &Session) -> Result<FrontendProviderReport> {
        let prepared = self
            .0
            .upgrade()
            .context("Frontend provider plan withdrawn")?;
        require_owner(prepared.window_id, &prepared.closing, session)?;
        Ok(prepared.report.clone())
    }

    /// Diagnose a caller-identified backend dependency of this frontend binding.
    /// Both receipts must belong to this live window. A local registration (including
    /// an already resolved factory) cannot attest a frontend connection or delivery.
    pub fn delivery_blockers(
        &self,
        session: &Session,
        attestation: &BackendAttestation,
        (provider, descriptor, api): (&str, &str, &str),
    ) -> Result<Vec<FrontendBlocker>> {
        let prepared = self
            .0
            .upgrade()
            .context("Frontend provider plan withdrawn")?;
        require_owner(prepared.window_id, &prepared.closing, session)?;
        let inventory = attestation.report(session)?;
        let report = &prepared.report;
        let mut blockers = Vec::from(report.registration_blockers());
        if !report.missing_descriptors.is_empty() {
            blockers.push(FrontendBlocker::FrontendDescriptorMissing);
        }
        if !report.unresolved_prerequisites.is_empty() {
            blockers.push(FrontendBlocker::FrontendDependenciesMissing);
        }
        if report.ordering_blocked {
            blockers.push(FrontendBlocker::FrontendDependencyOrderBlocked);
        }
        if !report.conflicting_bindings.is_empty() {
            blockers.push(FrontendBlocker::FrontendProviderConflict);
        }
        if !inventory.contracts.iter().any(|contract| {
            (
                contract.provider.as_str(),
                contract.descriptor.as_str(),
                contract.api.as_str(),
            ) == (provider, descriptor, api)
        }) {
            blockers.push(if inventory.incomplete {
                FrontendBlocker::BackendContractUnconfirmed
            } else {
                FrontendBlocker::BackendContractAbsent
            });
        }
        require_owner(prepared.window_id, &prepared.closing, session)?;
        Ok(blockers)
    }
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

    /// Prepare a declared binding without loading the provider or invoking its factory.
    /// The module name is unprefixed. The binding is the declared service interface or
    /// extension implementation, as reported by the frontend descriptor graph.
    pub fn prepare_provider(
        &self,
        session: &Session,
        module: &str,
        point: &str,
        binding: &str,
    ) -> Result<FrontendProviderPlan> {
        let graph = self.graph(session)?;
        let modules: BTreeMap<_, _> = graph
            .modules
            .iter()
            .map(|module| (format!("module:{}", module.name), module))
            .collect();
        let module_id = format!("module:{module}");
        let root = modules.get(&module_id).context("Unknown frontend module")?;
        let mut providers = root
            .providers
            .iter()
            .filter(|provider| provider.point == point && provider.binding == binding);
        let provider = providers
            .next()
            .context("Unknown frontend provider binding")?;
        ensure!(
            providers.next().is_none(),
            "Ambiguous frontend provider binding"
        );

        let mut report = FrontendProviderReport {
            module: module.to_owned(),
            point: point.to_owned(),
            binding: binding.to_owned(),
            implementation: provider.implementation.clone(),
            frontend_modules: BTreeSet::new(),
            required_roles: BTreeSet::new(),
            backend_prerequisites: BTreeSet::new(),
            unresolved_prerequisites: BTreeSet::new(),
            missing_descriptors: BTreeSet::new(),
            ordering_blocked: false,
            conflicting_bindings: BTreeSet::new(),
        };
        let mut pending = vec![module_id.as_str()];
        let mut declared_bindings = BTreeSet::new();
        while let Some(id) = pending.pop() {
            if !report.frontend_modules.insert(id.to_owned()) {
                continue;
            }
            let module = modules.get(id).context("Unknown frontend dependency")?;
            if !module.descriptor_present {
                report.missing_descriptors.insert(id.to_owned());
            }
            report
                .required_roles
                .extend(module.required_roles.iter().cloned());
            report
                .backend_prerequisites
                .extend(module.backend_prerequisites.iter().cloned());
            report
                .unresolved_prerequisites
                .extend(module.unresolved_prerequisites.iter().cloned());
            pending.extend(module.frontend_dependencies.iter().map(String::as_str));
            for provider in &module.providers {
                let key = (&provider.point, &provider.binding);
                if !declared_bindings.insert(key) {
                    report
                        .conflicting_bindings
                        .insert((key.0.clone(), key.1.clone()));
                }
            }
        }
        report.ordering_blocked = graph
            .ordering_blocked
            .iter()
            .any(|id| report.frontend_modules.contains(id));
        require_owner(self.window_id, &self.closing, session)?;
        Ok(FrontendProviderPlan(Arc::new(PreparedProvider {
            window_id: self.window_id,
            closing: self.closing.clone(),
            report,
        })))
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
            settings_choice: None,
            projected_tables: vec![],
            editor_selection: None,
            editor_tab_ids: Default::default(),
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
            installed: None,
            services: false,
            closing: b.closing.clone(),
            _directory: tempfile::tempdir()?,
            _generation: None,
        };
        drop(resources);
        assert!(peer.graph(&b).is_err());
        Ok(())
    }

    fn provider(implementation: &str) -> crate::contributions::FrontendProvider {
        crate::contributions::FrontendProvider {
            point: "com.intellij.projectService".into(),
            binding: "fixture.Service".into(),
            implementation: implementation.into(),
            order: None,
        }
    }

    fn provider_graph() -> FrontendGraph {
        let mut graph = graph();
        graph.modules[0].providers.push(provider("fixture.Client"));
        graph
    }

    #[test]
    fn frontend_delivery_diagnoses_absent_and_partial_receipts_then_accepts_a_fresh_inventory()
    -> Result<()> {
        let session = backend(9);
        let projection = FrontendSessionProjection::attach(
            &session,
            provider_graph(),
            BTreeSet::from(["fixture.Backend".into()]),
            BTreeSet::new(),
        )?;
        let plan = projection.prepare_provider(
            &session,
            "fixture.client",
            "com.intellij.projectService",
            "fixture.Service",
        )?;
        let reference = plan.reference();
        let mut receipt = BackendAttestation {
            window_id: session.id,
            closing: Arc::downgrade(&session.closing),
            report: receive_backend_contracts(&contract_frame(session.id), session.id)?,
        };
        let expected = ("fixture.Backend", "fixture.Descriptor", "fixture.Updates");
        let blocked = [
            FrontendBlocker::FrontendHostUnavailable,
            FrontendBlocker::BackendTransportUnattested,
        ];
        for (incomplete, suffix) in [
            (false, FrontendBlocker::BackendContractAbsent),
            (true, FrontendBlocker::BackendContractUnconfirmed),
        ] {
            receipt.report.incomplete = incomplete;
            for wrong in [
                ("fixture.Peer", expected.1, expected.2),
                (expected.0, "fixture.OtherDescriptor", expected.2),
                (expected.0, expected.1, "fixture.OtherUpdates"),
            ] {
                assert_eq!(
                    reference.delivery_blockers(&session, &receipt, wrong)?,
                    [blocked[0], blocked[1], suffix]
                );
            }
        }
        receipt.report.contracts.clear();
        receipt.report.incomplete = false;
        assert_eq!(
            reference.delivery_blockers(&session, &receipt, expected)?,
            [
                blocked[0],
                blocked[1],
                FrontendBlocker::BackendContractAbsent
            ],
        );
        // A fresh receipt for the exact contract clears only the local inventory failure.
        for resolved in [false, true] {
            let mut fresh = BackendAttestation {
                window_id: session.id,
                closing: Arc::downgrade(&session.closing),
                report: receive_backend_contracts(&contract_frame(session.id), session.id)?,
            };
            fresh.report.contracts[0].resolved = resolved;
            assert_eq!(
                reference.delivery_blockers(&session, &fresh, expected)?,
                blocked
            );
        }
        Ok(())
    }

    #[test]
    fn frontend_delivery_rejects_mixed_receipts_and_retired_owners() -> Result<()> {
        let open = |session: &Session| -> Result<_> {
            let projection = FrontendSessionProjection::attach(
                session,
                provider_graph(),
                BTreeSet::from(["fixture.Backend".into()]),
                BTreeSet::new(),
            )?;
            let plan = projection.prepare_provider(
                session,
                "fixture.client",
                "com.intellij.projectService",
                "fixture.Service",
            )?;
            let receipt = BackendAttestation {
                window_id: session.id,
                closing: Arc::downgrade(&session.closing),
                report: receive_backend_contracts(&contract_frame(session.id), session.id)?,
            };
            Ok((plan, receipt))
        };
        let first = backend(9);
        let peer = backend(10);
        let (first_plan, first_receipt) = open(&first)?;
        let (peer_plan, peer_receipt) = open(&peer)?;
        let expected = ("fixture.Backend", "fixture.Descriptor", "fixture.Updates");

        let old = first_plan.reference();
        assert!(
            old.delivery_blockers(&first, &first_receipt, expected)
                .is_ok()
        );
        assert!(
            old.delivery_blockers(&first, &peer_receipt, expected)
                .is_err()
        );
        assert!(
            old.delivery_blockers(&peer, &peer_receipt, expected)
                .is_err()
        );
        first.watcher().mark_closing();
        assert!(
            old.delivery_blockers(&first, &first_receipt, expected)
                .is_err()
        );
        drop(first);

        let replacement = backend(9);
        let (new_plan, new_receipt) = open(&replacement)?;
        let new_reference = new_plan.reference();
        assert!(
            old.delivery_blockers(&replacement, &new_receipt, expected)
                .is_err()
        );
        assert!(
            new_reference
                .delivery_blockers(&replacement, &first_receipt, expected)
                .is_err()
        );
        assert!(
            new_reference
                .delivery_blockers(&replacement, &new_receipt, expected)
                .is_ok()
        );
        assert!(
            peer_plan
                .reference()
                .delivery_blockers(&peer, &peer_receipt, expected)
                .is_ok()
        );
        drop(new_plan);
        assert!(
            new_reference
                .delivery_blockers(&replacement, &new_receipt, expected)
                .is_err()
        );
        Ok(())
    }

    #[test]
    fn frontend_provider_reference_requires_the_live_owner_and_plan() -> Result<()> {
        let a = backend(1);
        let b = backend(2);
        // Same numeric window id cannot revive an earlier owner.
        let replacement = backend(1);
        let projection = |session: &Session| {
            FrontendSessionProjection::attach(
                session,
                provider_graph(),
                BTreeSet::from(["fixture.Backend".into()]),
                BTreeSet::new(),
            )
        };
        let prepare = |projection: &FrontendSessionProjection, session: &Session| {
            projection.prepare_provider(
                session,
                "fixture.client",
                "com.intellij.projectService",
                "fixture.Service",
            )
        };
        let first = projection(&a)?;
        let peer = projection(&b)?;
        let peer_plan = prepare(&peer, &b)?;
        assert!(prepare(&first, &b).is_err());
        let plan = prepare(&first, &a)?;
        let withdrawn = plan.reference();
        assert_eq!(withdrawn.inspect(&a)?.implementation, "fixture.Client");
        assert!(withdrawn.inspect(&b).is_err());
        assert!(withdrawn.inspect(&replacement).is_err());

        drop(plan);
        let current_plan = prepare(&first, &a)?;
        let current = current_plan.reference();
        assert!(withdrawn.inspect(&a).is_err());
        assert!(current.inspect(&a).is_ok());

        a.watcher().mark_closing();
        assert!(current.inspect(&a).is_err());
        assert!(prepare(&first, &a).is_err());
        let replacement_plan = prepare(&projection(&replacement)?, &replacement)?;
        assert!(current.inspect(&replacement).is_err());
        assert!(replacement_plan.reference().inspect(&replacement).is_ok());
        assert!(peer_plan.reference().inspect(&b).is_ok());
        Ok(())
    }

    #[test]
    fn frontend_provider_preflight_scopes_dependencies_to_the_declared_binding() -> Result<()> {
        let session = backend(1);
        let mut graph = provider_graph();
        let compose = FrontendModule {
            name: "fixture.optional".into(),
            descriptor_present: true,
            required_if_available: None,
            frontend_dependencies: BTreeSet::from(["module:fixture.client".into()]),
            required_roles: BTreeSet::new(),
            backend_prerequisites: BTreeSet::new(),
            unresolved_prerequisites: BTreeSet::from(["module:fixture.unresolved".into()]),
            providers: vec![provider("fixture.Optional")],
        };
        graph.modules[0]
            .required_roles
            .insert("module:intellij.platform.frontend".into());
        graph.modules.push(compose);
        graph.provider_conflicts.push((
            "com.intellij.projectService".into(),
            "fixture.Service".into(),
        ));
        let mut projection = FrontendSessionProjection::attach(
            &session,
            graph,
            BTreeSet::from(["fixture.Backend".into()]),
            BTreeSet::new(),
        )?;
        let point = "com.intellij.projectService";
        let binding = "fixture.Service";
        assert!(
            projection
                .prepare_provider(&session, "fixture.client", point, "fixture.Client")
                .is_err()
        );
        assert!(
            projection
                .prepare_provider(&session, "fixture.unknown", point, binding)
                .is_err()
        );
        let client = projection.prepare_provider(&session, "fixture.client", point, binding)?;
        let client_report = client.reference().inspect(&session)?;
        assert!(client_report.unresolved_prerequisites.is_empty());
        assert!(client_report.conflicting_bindings.is_empty());
        assert_eq!(
            client_report.frontend_modules,
            BTreeSet::from(["module:fixture.client".into()])
        );
        assert_eq!(
            client_report.registration_blockers(),
            [
                FrontendBlocker::FrontendHostUnavailable,
                FrontendBlocker::BackendTransportUnattested
            ]
        );

        let optional = projection.prepare_provider(&session, "fixture.optional", point, binding)?;
        let optional_report = optional.reference().inspect(&session)?;
        assert_eq!(optional_report.implementation, "fixture.Optional");
        assert_eq!(optional_report.required_roles, client_report.required_roles);
        assert!(
            optional_report
                .unresolved_prerequisites
                .contains("module:fixture.unresolved")
        );
        assert!(
            optional_report
                .conflicting_bindings
                .contains(&(point.into(), binding.into()))
        );
        projection.graph.modules[0]
            .providers
            .push(provider("fixture.Duplicate"));
        assert!(
            projection
                .prepare_provider(&session, "fixture.client", point, binding)
                .is_err()
        );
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
