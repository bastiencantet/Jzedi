//! Opt-in automation of an installed Services provider in the desktop QA build.
use super::*;
mod clipboard;
use anyhow::Context as _;
pub(super) use clipboard::observe_clipboard;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{cell::Cell, num::NonZeroU64, rc::Rc};

const TOOLS_ARCHIVE: &str = "bc5083e2a1f33a7483a074b281aba59cd9d6de68ca1d61944976a1584bd605b5";
const TOOLS_DEPENDENCY: &str = "ab2ed8195f85fedf2b12ff5edfe25b17b05e24b2ac84b286fd50af9e87fdc4f2";

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct LiveServicesPlan {
    pub window: String,
    pub archive: String,
    pub archive_sha256: String,
    pub challenge: String,
    pub item: String,
    pub steps: Vec<Step>,
    pub java_sha256: Option<String>,
    pub fixture_tools: Option<FixtureTools>,
    pub table_paint: Option<TablePaintPlan>,
    pub clipboard_menu_label: Option<String>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct TablePaintPlan {
    peer: String,
    columns: [String; 2],
    identity_key: String,
    status_key: String,
    initial_status: String,
    updated_status: String,
    return_via: Option<[String; 2]>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct FixtureTools {
    pub dependency: String,
    pub dependency_sha256: String,
    pub kubectl_sha256: String,
    pub java_sha256: String,
    pub jspawnhelper_sha256: String,
    pub api_port: u16,
    pub context: FixtureContext,
    pub bootstrap: Option<Bootstrap>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Bootstrap {
    pub context_prefix: String,
    pub context_depth: u8,
    pub steps: Vec<Step>,
}

#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "snake_case")]
pub enum FixtureContext {
    Primary,
    Backup,
}

impl FixtureContext {
    pub fn is_backup(self) -> bool {
        matches!(self, Self::Backup)
    }

    fn anchor(self) -> &'static str {
        match self {
            Self::Primary => "test-only [fixture-space]",
            Self::Backup => "test-backup [fixture-backup-space]",
        }
    }
}

#[derive(Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case", deny_unknown_fields)]
pub enum Step {
    Expand {
        label: String,
        depth: u8,
        #[serde(default)]
        prefix: bool,
    },
    Select {
        label: String,
        depth: u8,
        #[serde(default)]
        prefix: bool,
    },
    Press {
        label: String,
        alternative: Option<String>,
        dialog: Option<String>,
    },
    Choose {
        menu: String,
        label: String,
        alternative: Option<String>,
    },
    Check {
        dialog: String,
        label: String,
        checked: bool,
    },
}

fn lower_hex(s: &str, len: usize) -> bool {
    s.len() == len
        && s.bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

fn archive_name(name: &str, sha: &str) -> bool {
    lower_hex(sha, 64)
        && name
            .strip_prefix("market-")
            .and_then(|tail| tail.strip_suffix(".zip"))
            .and_then(|tail| tail.split_once('-'))
            .is_some_and(|(id, digest)| {
                !id.is_empty()
                    && id.len() <= 10
                    && id.bytes().all(|b| b.is_ascii_digit())
                    && digest == sha
            })
}

impl LiveServicesPlan {
    pub fn validate(&self) -> Result<()> {
        fn label(s: &str) -> bool {
            !s.is_empty() && s.len() <= 80 && !s.chars().any(char::is_control)
        }
        fn valid_step(step: &Step, tools: bool, bootstrap: bool) -> bool {
            match step {
                Step::Expand {
                    label: text,
                    depth,
                    prefix,
                }
                | Step::Select {
                    label: text,
                    depth,
                    prefix,
                } => *depth < 8 && label(text) && (!*prefix || tools),
                Step::Press {
                    label: text,
                    alternative,
                    dialog,
                } => {
                    label(text)
                        && alternative
                            .as_deref()
                            .is_none_or(|other| tools && other != text && label(other))
                        && dialog
                            .as_deref()
                            .is_none_or(|title| bootstrap && label(title))
                }
                Step::Choose {
                    menu,
                    label: text,
                    alternative,
                } => {
                    bootstrap
                        && label(menu)
                        && label(text)
                        && text != menu
                        && alternative
                            .as_deref()
                            .is_none_or(|other| other != menu && other != text && label(other))
                }
                Step::Check {
                    dialog,
                    label: text,
                    ..
                } => bootstrap && label(dialog) && label(text),
            }
        }
        let profile_valid = if let Some(tools) = &self.fixture_tools {
            self.java_sha256.is_none()
                && self.window == "Services · Kubernetes"
                && self.archive_sha256 == TOOLS_ARCHIVE
                && tools.dependency_sha256 == TOOLS_DEPENDENCY
                && archive_name(&tools.dependency, &tools.dependency_sha256)
                && [
                    &tools.kubectl_sha256,
                    &tools.java_sha256,
                    &tools.jspawnhelper_sha256,
                ]
                .iter()
                .all(|sha| lower_hex(sha, 64))
                && tools.api_port > 1
                && self
                    .challenge
                    .strip_prefix("fixture-qa-")
                    .is_some_and(|id| lower_hex(id, 16))
                && self.item == self.challenge
                && tools.bootstrap.as_ref().is_none_or(|import| {
                    label(&import.context_prefix)
                        && import.context_depth < 8
                        && (1..=6).contains(&import.steps.len())
                        && import.steps.iter().all(|step| valid_step(step, true, true))
                })
        } else {
            lower_hex(&self.challenge, 64)
                && self
                    .java_sha256
                    .as_deref()
                    .is_some_and(|sha| lower_hex(sha, 64))
        };
        if let Some(table) = &self.table_paint {
            ensure!(
                self.fixture_tools.is_some()
                    && table.peer != self.item
                    && table
                        .peer
                        .strip_prefix("fixture-qa-")
                        .is_some_and(|id| lower_hex(id, 16))
                    && table.columns[0] != table.columns[1]
                    && table.identity_key != table.status_key
                    && table.initial_status != table.updated_status
                    && table.return_via.as_ref().is_none_or(|branch| {
                        branch[0] != branch[1] && branch.iter().all(|value| label(value))
                    })
                    && table
                        .columns
                        .iter()
                        .chain([
                            &table.identity_key,
                            &table.status_key,
                            &table.initial_status,
                            &table.updated_status,
                        ])
                        .all(|value| label(value)),
                "Invalid bounded table paint witness"
            );
        }
        ensure!(
            self.window.starts_with("Services · ")
                && label(&self.window)
                && label(&self.item)
                && archive_name(&self.archive, &self.archive_sha256)
                && profile_valid
                && self.clipboard_menu_label.as_deref().is_none_or(|value| {
                    self.fixture_tools.is_none() && self.table_paint.is_none() && label(value)
                })
                && (1..=8).contains(&self.steps.len())
                && self.steps.iter().all(|step| valid_step(
                    step,
                    self.fixture_tools.is_some(),
                    false
                )),
            "Invalid bounded Services QA plan"
        );
        Ok(())
    }
}

type Frame = (u64, u64);
type Witness = (WindowId, EntityId, Frame);

#[derive(Clone, Copy, PartialEq, Eq)]
struct LabelArm {
    witness: Witness,
    tab: usize,
}

impl LabelArm {
    fn new(witness: Witness, tab: usize, exact_name: bool) -> Option<Self> {
        // The private fixture attests the name in Details, not a document with the same text.
        (!exact_name || tab == 0).then_some(Self { witness, tab })
    }
}

#[derive(Clone)]
struct PaintProbe {
    challenge: Rc<str>,
    exact_name: bool,
    armed: Rc<Cell<Option<LabelArm>>>,
    painted: Rc<Cell<Option<LabelArm>>>,
    table_armed: Rc<Cell<Option<TableArm>>>,
    table_painted: Rc<Cell<Option<TableArm>>>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
struct TableArm {
    witness: Witness,
    tab: usize,
    token: u64,
    rows: [usize; 2],
}

impl TableArm {
    fn cell_bit(
        self,
        witness: Witness,
        tab: usize,
        token: u64,
        row: usize,
        column: usize,
    ) -> Option<u8> {
        if self.witness != witness || self.tab != tab || self.token != token || column >= 2 {
            return None;
        }
        let pair = self.rows.iter().position(|index| *index == row)?;
        Some(1 << (pair * 2 + column))
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum TablePhase {
    Initial,
    Peer,
    Updated,
}

impl Global for PaintProbe {}

fn matches_challenge(text: &str, challenge: &str, exact_name: bool) -> bool {
    if exact_name {
        return text.strip_prefix("Name | ") == Some(challenge);
    }
    text.split(|c: char| !c.is_ascii_hexdigit()).any(|token| {
        (8..=64).contains(&token.len())
            && challenge
                .get(..token.len())
                .is_some_and(|start| start.eq_ignore_ascii_case(token))
    })
}

/// Called for a historical label rendered in the selected Services tab.
pub(super) fn observe_label(
    element: AnyElement,
    text: &str,
    frame: Option<Frame>,
    tab: usize,
    window: &Window,
    cx: &Context<PluginPanel>,
) -> AnyElement {
    let Some(frame) = frame else { return element };
    let witness = (window.window_handle().window_id(), cx.entity_id(), frame);
    observe_label_at(element, text, witness, tab, cx)
}

fn observe_label_at(
    element: AnyElement,
    text: &str,
    witness: Witness,
    tab: usize,
    cx: &App,
) -> AnyElement {
    let Some(probe) = cx.try_global::<PaintProbe>() else {
        return element;
    };
    let Some(arm) = LabelArm::new(witness, tab, probe.exact_name) else {
        return element;
    };
    if probe.armed.get() != Some(arm)
        || !matches_challenge(text, &probe.challenge, probe.exact_name)
    {
        return element;
    }
    let probe = probe.clone();
    gpui::div()
        .relative()
        .child(element)
        .child(
            gpui::canvas(
                |_, _, _| (),
                move |bounds, (), window, _| {
                    let clip = window.content_mask().bounds;
                    if probe.armed.get() == Some(arm)
                        && window.is_window_active()
                        && bounds.size.width > px(0.)
                        && bounds.size.height > px(0.)
                        && bounds.left() >= clip.left()
                        && bounds.right() <= clip.right()
                        && bounds.top() >= clip.top()
                        && bounds.bottom() <= clip.bottom()
                    {
                        probe.painted.set(Some(arm));
                    }
                },
            )
            .absolute()
            .top_0()
            .left_0()
            .size_full(),
        )
        .into_any_element()
}

// Called only for a cell built by the native table on the active detail tab.
pub(super) fn observe_table_cell(
    element: AnyElement,
    table: (Option<Frame>, usize, u64),
    cell: (usize, usize),
    painted_in_render: &Rc<Cell<u8>>,
    window: &Window,
    cx: &Context<PluginPanel>,
) -> AnyElement {
    let (Some(probe), (Some(frame), tab, token)) = (cx.try_global::<PaintProbe>(), table) else {
        return element;
    };
    let witness = (window.window_handle().window_id(), cx.entity_id(), frame);
    let Some(arm) = probe.table_armed.get() else {
        return element;
    };
    let Some(bit) = arm.cell_bit(witness, tab, token, cell.0, cell.1) else {
        return element;
    };
    let probe = probe.clone();
    let painted_in_render = painted_in_render.clone();
    div()
        .relative()
        .child(element)
        .child(
            gpui::canvas(
                |_, _, _| (),
                move |bounds, (), window, _| {
                    let clip = window.content_mask().bounds;
                    if probe.table_armed.get() == Some(arm)
                        && window.is_window_active()
                        && bounds.size.width > px(0.)
                        && bounds.size.height > px(0.)
                        && bounds.left() >= clip.left()
                        && bounds.right() <= clip.right()
                        && bounds.top() >= clip.top()
                        && bounds.bottom() <= clip.bottom()
                    {
                        let mask = painted_in_render.get() | bit;
                        painted_in_render.set(mask);
                        if mask == 0b1111 {
                            probe.table_painted.set(Some(arm));
                        }
                    }
                },
            )
            .absolute()
            .top_0()
            .left_0()
            .size_full(),
        )
        .into_any_element()
}

fn projected_detail_table<'a>(
    controls: &[Control],
    tables: &'a [ProjectedTable],
    plan: &TablePaintPlan,
    item: &str,
    status: &str,
) -> Option<(&'a ProjectedTable, [usize; 2])> {
    let details = controls.iter().position(
        |control| matches!(control, Control::Service(row) if row.role == ServiceRole::Details),
    )? + 1;
    let end = controls[details..]
        .iter()
        .position(|control| matches!(control, Control::Tab(_)))
        .map_or(controls.len(), |offset| details + offset);
    let mut matching = tables.iter().filter_map(|table| {
        if table.controls.start < details
            || table.controls.end > end
            || !table
                .columns
                .iter()
                .map(|column| column.label.as_str())
                .eq(plan.columns.iter().map(String::as_str))
        {
            return None;
        }
        let row = |key: &str, value: &str| {
            let mut rows = table
                .rows
                .iter()
                .enumerate()
                .filter(|(_, row)| row.cells.first().is_some_and(|cell| cell == key));
            let (index, row) = rows.next()?;
            (rows.next().is_none() && row.cells.len() == 2 && row.cells[1] == value)
                .then_some(index)
        };
        Some((
            table,
            [
                row(&plan.identity_key, item)?,
                row(&plan.status_key, status)?,
            ],
        ))
    });
    let matching_table = matching.next()?;
    matching.next().is_none().then_some(matching_table)
}

pub enum LiveServicesProgress {
    Waiting,
    TableSelected,
    Matched,
    Closed,
}

pub struct LiveServicesProbe {
    plan: LiveServicesPlan,
    archives: Vec<PathBuf>,
    project: PathBuf,
    owner: Option<EntityId>,
    approval: Rc<Cell<bool>>,
    prompt_installed: bool,
    step: usize,
    imported: usize,
    chose_menu: bool,
    import_form: Option<NonZeroU64>,
    sent_on: Option<Frame>,
    session: Option<u64>,
    closing: bool,
    table_phase: TablePhase,
    clipboard: clipboard::Probe,
}

impl LiveServicesProbe {
    pub fn verify_file(path: &Path, pin: &str, limit: u64) -> Result<()> {
        use std::{fs::File, io::Read as _, os::unix::fs::MetadataExt as _};
        let metadata = path.symlink_metadata()?;
        ensure!(
            metadata.is_file()
                && metadata.nlink() == 1
                && metadata.len() <= limit
                && path.canonicalize()? == path,
            "Invalid pinned Services QA input"
        );
        let file = File::open(path)?;
        let opened = file.metadata()?;
        ensure!(
            opened.dev() == metadata.dev() && opened.ino() == metadata.ino(),
            "Pinned Services QA input was replaced"
        );
        let mut bytes = Vec::new();
        file.take(limit + 1).read_to_end(&mut bytes)?;
        ensure!(
            bytes.len() as u64 <= limit && format!("{:x}", Sha256::digest(&bytes)) == pin,
            "A Services QA input did not match its pin"
        );
        Ok(())
    }

    pub fn new(plan: LiveServicesPlan, archives: Vec<PathBuf>, project: PathBuf) -> Self {
        Self {
            plan,
            archives,
            project,
            owner: None,
            approval: Rc::new(Cell::new(false)),
            prompt_installed: false,
            step: 0,
            imported: 0,
            chose_menu: false,
            import_form: None,
            sent_on: None,
            session: None,
            closing: false,
            table_phase: TablePhase::Initial,
            clipboard: clipboard::Probe::default(),
        }
    }

    pub fn finish(&mut self, cx: &mut App) {
        if self.plan.clipboard_menu_label.is_some() && self.owner.is_some() {
            clipboard::Probe::finish(cx);
        }
        if self.prompt_installed {
            cx.reset_prompt_builder();
            self.prompt_installed = false;
        }
        if cx.has_global::<PaintProbe>() {
            cx.remove_global::<PaintProbe>();
        }
        if cx.has_global::<LaunchGate>() {
            cx.remove_global::<LaunchGate>();
        }
    }

    pub fn tick(
        &mut self,
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Workspace>,
        allow_close: bool,
    ) -> Result<LiveServicesProgress> {
        use LiveServicesProgress::*;
        let owner = cx.entity_id();
        ensure!(
            self.owner.is_none_or(|initial| initial == owner),
            "Services QA workspace changed"
        );
        if self.closing {
            let Some(panel) = workspace.panel::<PluginPanel>(cx) else {
                return Ok(Waiting);
            };
            let panel = panel.read(cx);
            return Ok(
                if panel.closed
                    && !panel.busy
                    && panel.session.is_none()
                    && panel.in_flight_window.is_none()
                {
                    Closed
                } else {
                    Waiting
                },
            );
        }
        if !window.is_window_active() {
            return Ok(Waiting);
        }
        if self.owner.is_none() {
            if window_project_root(workspace.project().read(cx), cx).as_ref() != Some(&self.project)
            {
                return Ok(Waiting);
            }
            let mut matching =
                crate::plugin_store::plugin_menus::service_windows(cx).filter(|action| {
                    action.spec.id == self.plan.window
                        && self.archives.first() == Some(&action.path)
                });
            let Some(action) = matching.next() else {
                return Ok(Waiting);
            };
            ensure!(
                matching.next().is_none(),
                "Ambiguous installed Services QA action"
            );
            drop(matching);
            ensure!(
                workspace
                    .panel::<PluginPanel>(cx)
                    .is_none_or(|panel| panel.read(cx).closed),
                "A Services session was already open"
            );
            ensure!(
                same_archives(
                    &crate::plugin_store::window_dependency_candidates(),
                    &self.archives
                ),
                "Services QA inventory contains unpinned or missing archives"
            );
            let window_id = window.window_handle().window_id();
            let ticket = Rc::new(Cell::new(false));
            cx.set_global(LaunchGate {
                window: window_id,
                title: self.plan.window.clone(),
                project: self.project.clone(),
                archives: self.archives.clone(),
                ticket: ticket.clone(),
                approved: self.approval.clone(),
            });
            install_prompt(
                window_id,
                &self.plan.window,
                self.plan.fixture_tools.is_some(),
                ticket,
                self.approval.clone(),
                cx,
            );
            self.prompt_installed = true;
            cx.set_global(PaintProbe {
                challenge: Rc::from(self.plan.challenge.as_str()),
                exact_name: self.plan.fixture_tools.is_some(),
                armed: Default::default(),
                painted: Default::default(),
                table_armed: Default::default(),
                table_painted: Default::default(),
            });
            if self.plan.clipboard_menu_label.is_some() {
                clipboard::Probe::install(&self.plan.challenge, cx);
            }
            self.owner = Some(owner);
            window.dispatch_action(Box::new(action), cx);
            return Ok(Waiting);
        }

        let Some(panel) = workspace.panel::<PluginPanel>(cx) else {
            return Ok(Waiting);
        };
        if self.session.is_none() {
            workspace.set_panel_size_state::<PluginPanel>(
                workspace::dock::PanelSizeState {
                    size: Some(px(420.)),
                    flex: None,
                },
                window,
                cx,
            );
        }
        let status = panel.update(cx, |panel, cx| -> Result<LiveServicesProgress> {
            if panel.busy {
                return Ok(Waiting);
            }
            ensure!(panel.error.is_none(), "Services QA reported a panel error");
            let Some(session) = panel.session.as_ref() else {
                return Ok(Waiting);
            };
            ensure!(
                self.approval.get()
                    && !panel.closed
                    && !panel.shared
                    && panel.title == self.plan.window
                    && same_archives(&panel.archives, &self.archives)
                    && panel.project_root.as_ref() == Some(&self.project)
                    && panel.others.is_empty()
                    && panel.project_access_is_current(cx)
                    && ensure_archives_enabled(&panel.archives).is_ok(),
                "Unexpected Services QA session"
            );
            let frame = session.control_frame();
            ensure!(
                *self.session.get_or_insert(frame.0) == frame.0,
                "Services QA session was replaced"
            );
            ensure!(!session.controls.iter().any(|control|
                matches!(control, Control::Service(row) if row.role == ServiceRole::Error)),
                "Services QA did not receive a healthy frame");
            if self.sent_on == Some(frame) {
                return Ok(Waiting);
            }
            let tab = panel.tab;
            if self.step == 1
                && let Some(import) = self
                    .plan
                    .fixture_tools
                    .as_ref()
                    .and_then(|tools| tools.bootstrap.as_ref())
                && let Some(step) = import.steps.get(self.imported)
            {
                if self.imported == 0 && context_is_present(&session.controls, import)? {
                    self.imported = import.steps.len();
                } else {
                    if let Some(title) = modal_step_title(step)
                        && !bind_import_form(
                            &mut self.import_form,
                            &session.controls,
                            tab,
                            title,
                            |index| session.modal_field_id(index),
                        )?
                    {
                        return Ok(Waiting);
                    }
                    if matches!(step, Step::Choose { .. } | Step::Press { dialog: None, .. })
                        && !selection_is_current(
                            &import.steps[..self.imported],
                            &session.controls,
                            tab,
                            None,
                        )?
                    {
                        return Ok(Waiting);
                    }
                    if let Some((complete, command)) =
                        bootstrap_command(step, &session.controls, tab, self.chose_menu)?
                    {
                        if complete {
                            self.imported += 1;
                            self.chose_menu = false;
                        } else {
                            self.chose_menu = true;
                        }
                        if let Some((index, activation)) = command {
                            self.sent_on = Some(frame);
                            panel.dispatch_control(index, activation, cx);
                        }
                    }
                    return Ok(Waiting);
                }
            }
            if !is_services_frame(&session.controls) {
                return Ok(Waiting);
            }
            let context_anchor = self
                .plan
                .fixture_tools
                .as_ref()
                .map(|tools| tools.context.anchor());
            if let Some(step) = self.plan.steps.get(self.step) {
                if matches!(step, Step::Press { dialog: None, .. })
                    && !selection_is_current(
                        &self.plan.steps[..self.step],
                        &session.controls,
                        tab,
                        context_anchor,
                    )?
                {
                    return Ok(Waiting);
                }
                let Some(command) = command_for(step, &session.controls, tab, context_anchor)?
                else {
                    return Ok(Waiting);
                };
                self.step += 1;
                if let Some((index, activation)) = command {
                    self.sent_on = Some(frame);
                    panel.dispatch_control(index, activation, cx);
                }
                return Ok(Waiting);
            }
            if let Some(expect) = &self.plan.table_paint {
                let round_trip = expect.return_via.as_ref();
                let item = match (self.table_phase, round_trip) {
                    (TablePhase::Initial, _) | (TablePhase::Updated, Some(_)) => &self.plan.item,
                    _ => &expect.peer,
                };
                let selected = super::services::service_tree_rows(&session.controls)
                    .filter(|row| row.selected)
                    .map(|row| row.label.as_str())
                    .eq([item.as_str()]);
                let scoped = scoped_rows(
                    &session.controls,
                    context_anchor.context("Table paint requires a fixture context")?,
                )?;
                let branch_selected = match round_trip {
                    Some(branch) => {
                        scoped_table_item(&scoped, branch, item)?.is_some_and(|row| row.selected)
                    }
                    None => scoped
                        .iter()
                        .any(|row| row.selected && row.label.as_str() == item.as_str()),
                };
                if tab != 0 || !selected || !branch_selected {
                    return Ok(Waiting);
                }
                let status = match (self.table_phase, round_trip) {
                    (TablePhase::Updated, None) | (TablePhase::Peer, Some(_)) => {
                        &expect.updated_status
                    }
                    _ => &expect.initial_status,
                };
                let Some((table, rows)) = projected_detail_table(
                    &session.controls,
                    session.projected_tables(),
                    expect,
                    item,
                    status,
                ) else {
                    return Ok(Waiting);
                };
                let probe = cx.global::<PaintProbe>();
                let witness = (window.window_handle().window_id(), cx.entity_id(), frame);
                let arm = TableArm {
                    witness,
                    tab,
                    token: table.token,
                    rows,
                };
                if probe.table_armed.get() != Some(arm) {
                    probe.table_armed.set(Some(arm));
                    probe.table_painted.set(None);
                    cx.notify();
                    return Ok(Waiting);
                }
                if !window.is_window_active() || probe.table_painted.get() != Some(arm) {
                    return Ok(Waiting);
                }
                match self.table_phase {
                    TablePhase::Initial => {
                        let command = if let Some(branch) = round_trip {
                            scoped_table_item(&scoped, branch, &expect.peer)?
                                .and_then(|row| row.index)
                                .map(|index| (index, Some(false)))
                        } else {
                            command_for(
                                &Step::Select {
                                    label: expect.peer.clone(),
                                    depth: 4,
                                    prefix: false,
                                },
                                &session.controls,
                                tab,
                                context_anchor,
                            )?
                            .flatten()
                        };
                        let Some((index, activation)) = command else {
                            return Ok(Waiting);
                        };
                        probe.table_armed.set(None);
                        probe.table_painted.set(None);
                        self.table_phase = TablePhase::Peer;
                        self.sent_on = Some(frame);
                        panel.dispatch_control(index, activation, cx);
                        return Ok(Waiting);
                    }
                    TablePhase::Peer => {
                        let return_index = if let Some(branch) = round_trip {
                            let Some(index) = scoped_table_item(&scoped, branch, &self.plan.item)?
                                .and_then(|row| row.index)
                            else {
                                return Ok(Waiting);
                            };
                            Some(index)
                        } else {
                            None
                        };
                        probe.table_armed.set(None);
                        probe.table_painted.set(None);
                        self.table_phase = TablePhase::Updated;
                        self.sent_on = Some(frame);
                        if let Some(index) = return_index {
                            panel.dispatch_control(index, Some(false), cx);
                        }
                        return Ok(TableSelected);
                    }
                    TablePhase::Updated => {
                        if allow_close && panel.control_frame_is_current(Some(frame)) {
                            self.closing = true;
                            panel.close_current(cx);
                        }
                        return Ok(Matched);
                    }
                }
            }

            if !super::services::service_tree_rows(&session.controls)
                .filter(|row| row.selected)
                .map(|row| row.label.as_str())
                .eq([self.plan.item.as_str()])
            {
                return Ok(Waiting);
            }

            if let Some(anchor) = context_anchor
                && !scoped_rows(&session.controls, anchor)?
                    .iter()
                    .any(|row| row.selected && row.label == self.plan.item)
            {
                return Ok(Waiting);
            }

            if !self.clipboard.started() {
                let probe = cx.global::<PaintProbe>();
                let witness = (window.window_handle().window_id(), cx.entity_id(), frame);
                let Some(arm) = LabelArm::new(witness, tab, probe.exact_name) else {
                    probe.armed.set(None);
                    probe.painted.set(None);
                    return Ok(Waiting);
                };
                if probe.armed.get() != Some(arm) {
                    probe.painted.set(None);
                    probe.armed.set(Some(arm));
                    cx.notify();
                    return Ok(Waiting);
                }
                if probe.painted.get() != Some(arm) {
                    return Ok(Waiting);
                }
            }
            if let Some(label) = &self.plan.clipboard_menu_label
                && !self.clipboard.advance(label, frame, panel, window, cx)?
            {
                return Ok(Waiting);
            }
            if allow_close && panel.control_frame_is_current(Some(frame)) {
                self.closing = true;
                panel.close_current(cx);
            }
            Ok(Matched)
        })?;
        if self.session.is_some() && self.prompt_installed {
            cx.reset_prompt_builder();
            self.prompt_installed = false;
        }
        Ok(status)
    }
}

type Command = Option<(usize, Option<bool>)>;

fn row_matches(text: &str, label: &str, prefix: bool) -> bool {
    text == label
        || (prefix
            && text
                .strip_prefix(label)
                .is_some_and(|suffix| suffix.starts_with(' ')))
}

fn context_is_present(controls: &[Control], bootstrap: &Bootstrap) -> Result<bool> {
    let count = super::services::service_tree_rows(controls)
        .filter(|row| {
            row.depth == bootstrap.context_depth
                && row_matches(&row.label, &bootstrap.context_prefix, true)
        })
        .count();
    ensure!(count <= 1, "Ambiguous Services QA imported context");
    Ok(count == 1)
}

fn selection_is_current(
    steps: &[Step],
    controls: &[Control],
    tab: usize,
    context_anchor: Option<&str>,
) -> Result<bool> {
    let Some(selection) = steps
        .iter()
        .rev()
        .find(|step| matches!(step, Step::Select { .. }))
    else {
        return Ok(true);
    };
    let target_selected = matches!(
        command_for(selection, controls, tab, context_anchor)?,
        Some(None)
    );
    let selected_count = super::services::service_tree_rows(controls)
        .filter(|row| row.selected)
        .count();
    Ok(target_selected && selected_count == 1)
}

fn modal_step_title(step: &Step) -> Option<&str> {
    match step {
        Step::Press { dialog, .. } => dialog.as_deref(),
        Step::Check { dialog, .. } => Some(dialog),
        _ => None,
    }
}

fn dialog_body<'a>(controls: &'a [Control], tab: usize, title: &str) -> Option<&'a [Control]> {
    let (Control::Tab(name), body) = controls.split_first()? else {
        return None;
    };
    if name != title || tab != 0 || is_services_frame(controls) {
        return None;
    }
    let end = body
        .iter()
        .position(|control| matches!(control, Control::Tab(_)))
        .unwrap_or(body.len());
    Some(&body[..end])
}

fn bind_import_form(
    saved: &mut Option<NonZeroU64>,
    controls: &[Control],
    tab: usize,
    title: &str,
    field_id: impl Fn(usize) -> Option<NonZeroU64>,
) -> Result<bool> {
    let Some(body) = dialog_body(controls, tab, title) else {
        return Ok(false);
    };
    // Java assigns these IDs to the rendered modal's live text fields.
    // The import dialog has one editable search field, which anchors every click in that form.
    let mut fields = body.iter().filter_map(|control| match control {
        Control::TextField {
            index,
            enabled: true,
            ..
        } => field_id(*index),
        _ => None,
    });
    let Some(identity) = fields.next() else {
        ensure!(saved.is_none(), "Services QA import form lost its identity");
        return Ok(false);
    };
    ensure!(
        fields.next().is_none(),
        "Ambiguous Services QA import form anchor"
    );
    ensure!(
        *saved.get_or_insert(identity) == identity,
        "Services QA import form was replaced"
    );
    Ok(true)
}

fn detail_button(
    controls: &[Control],
    tab: usize,
    label: &str,
    alternative: Option<&str>,
    dialog: Option<&str>,
) -> Result<Option<usize>> {
    let mut section = 0;
    let body =
        if let Some(title) = dialog {
            let Some(body) = dialog_body(controls, tab, title) else {
                return Ok(None);
            };
            body
        } else {
            let Some(index) = controls.iter().position(|control|
            matches!(control, Control::Service(row) if row.role == ServiceRole::Details))
            else { return Ok(None) };
            &controls[index + 1..]
        };
    let mut matches = body.iter().filter_map(|control| match control {
        Control::Tab(_) => {
            section += 1;
            None
        }
        Control::Button {
            index,
            label: text,
            enabled,
        } if section == tab
            && (text == label
                || alternative.is_some_and(|other| other.eq_ignore_ascii_case(text))) =>
        {
            Some((*index, *enabled))
        }
        _ => None,
    });
    let Some((index, enabled)) = matches.next() else {
        return Ok(None);
    };
    ensure!(
        matches.next().is_none(),
        "Ambiguous Services QA detail action"
    );
    Ok(enabled.then_some(index))
}

fn bootstrap_command(
    step: &Step,
    controls: &[Control],
    tab: usize,
    chose_menu: bool,
) -> Result<Option<(bool, Command)>> {
    if let Step::Choose {
        menu,
        label,
        alternative,
    } = step
    {
        if let Some(index) = detail_button(controls, tab, label, alternative.as_deref(), None)? {
            return Ok(Some((true, Some((index, None)))));
        }
        let menu = if chose_menu {
            None
        } else {
            detail_button(controls, tab, menu, None, None)?
        };
        return Ok(menu.map(|index| (false, Some((index, None)))));
    }
    Ok(command_for(step, controls, tab, None)?.map(|command| (true, command)))
}

fn scoped_rows<'a>(
    controls: &'a [Control],
    anchor: &str,
) -> Result<Vec<&'a potpourri::bridge::windows::ServiceRow>> {
    let rows = super::services::service_tree_rows(controls).collect::<Vec<_>>();
    let mut anchors = rows
        .iter()
        .enumerate()
        .filter(|(_, row)| row.depth == 1 && row_matches(&row.label, anchor, true));
    let Some((index, _)) = anchors.next() else {
        return Ok(Vec::new());
    };
    ensure!(
        anchors.next().is_none(),
        "Ambiguous Services QA active fixture context"
    );
    Ok(rows[index + 1..]
        .iter()
        .copied()
        .take_while(|row| row.depth > 1)
        .collect())
}

fn scoped_table_item<'a>(
    mut rows: &[&'a potpourri::bridge::windows::ServiceRow],
    branch: &[String; 2],
    item: &str,
) -> Result<Option<&'a potpourri::bridge::windows::ServiceRow>> {
    for (offset, label) in branch.iter().map(String::as_str).chain([item]).enumerate() {
        let depth = offset + 2;
        let role = if offset == 2 {
            ServiceRole::Item
        } else {
            ServiceRole::Branch
        };
        let mut matches = rows.iter().enumerate().filter(|(_, row)| {
            usize::from(row.depth) == depth && row.role == role && row.label == label
        });
        let Some((index, row)) = matches.next() else {
            return Ok(None);
        };
        ensure!(
            matches.next().is_none(),
            "Ambiguous Services QA table branch"
        );
        if offset == 2 {
            return Ok(Some(*row));
        }
        let children = &rows[index + 1..];
        let end = children
            .iter()
            .position(|row| usize::from(row.depth) <= depth)
            .unwrap_or(children.len());
        rows = &children[..end];
    }
    Ok(None)
}

fn command_for(
    step: &Step,
    controls: &[Control],
    tab: usize,
    context_anchor: Option<&str>,
) -> Result<Option<Command>> {
    match step {
        Step::Expand {
            label,
            depth,
            prefix,
        }
        | Step::Select {
            label,
            depth,
            prefix,
        } => {
            let candidates = if let Some(anchor) = context_anchor.filter(|_| *depth > 1) {
                scoped_rows(controls, anchor)?
            } else {
                super::services::service_tree_rows(controls).collect()
            };
            let mut rows = candidates.into_iter().filter(|row| {
                row_matches(&row.label, label, *prefix)
                    && row.depth == *depth
                    && (matches!(step, Step::Select { .. }) || row.role == ServiceRole::Branch)
                    && matches!(row.role, ServiceRole::Branch | ServiceRole::Item)
            });
            let Some(row) = rows.next() else {
                return Ok(None);
            };
            ensure!(
                rows.next().is_none(),
                "Ambiguous Services QA tree occurrence"
            );
            let index = row.index.context("Services QA row has no action")?;
            if matches!(step, Step::Expand { .. }) {
                Ok(Some((!row.expanded).then_some((index, None))))
            } else {
                Ok(Some((!row.selected).then_some((index, Some(false)))))
            }
        }
        Step::Press {
            label,
            alternative,
            dialog,
        } => Ok(detail_button(
            controls,
            tab,
            label,
            alternative.as_deref(),
            dialog.as_deref(),
        )?
        .map(|index| Some((index, None)))),
        Step::Check {
            dialog,
            label,
            checked: target,
        } => {
            let Some(body) = dialog_body(controls, tab, dialog) else {
                return Ok(None);
            };
            let mut options = body.iter().filter_map(|control| match control {
                Control::Toggle {
                    index,
                    label: text,
                    enabled,
                    checked,
                    kind: ToggleKind::CheckBox,
                } if text.trim() == label.as_str() => Some((*index, *enabled, *checked)),
                _ => None,
            });
            let Some((index, enabled, checked)) = options.next() else {
                return Ok(None);
            };
            ensure!(
                options.next().is_none(),
                "Ambiguous Services QA import checkbox"
            );
            Ok(enabled.then_some((checked != *target).then_some((index, None))))
        }
        Step::Choose { .. } => anyhow::bail!("Menu choice is limited to the fixture bootstrap"),
    }
}

struct Consent(FocusHandle);

impl Focusable for Consent {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.0.clone()
    }
}
impl EventEmitter<PromptResponse> for Consent {}
impl Render for Consent {
    fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
        Label::new("Services QA · Confirm isolated launch")
    }
}

fn approved_answer(message: &str, expected: &str, answers: &[PromptButton]) -> bool {
    message == expected
        && answers.iter().map(|button| button.label().as_str()).eq([
            "Cancel",
            "Open Separately",
            "Share JVM",
            "Open with Commands",
        ])
}

struct LaunchGate {
    window: WindowId,
    title: String,
    project: PathBuf,
    archives: Vec<PathBuf>,
    ticket: Rc<Cell<bool>>,
    approved: Rc<Cell<bool>>,
}

impl Global for LaunchGate {}

fn same_archives(actual: &[PathBuf], expected: &[PathBuf]) -> bool {
    actual.len() == expected.len()
        && expected
            .iter()
            .enumerate()
            .all(|(i, path)| actual.contains(path) && !expected[i + 1..].contains(path))
}

pub(super) fn arm_launch_prompt(
    window: &Window,
    cx: &App,
    title: &str,
    project: Option<&Path>,
    archives: &[PathBuf],
) -> Result<()> {
    let Some(gate) = cx.try_global::<LaunchGate>() else {
        return Ok(());
    };
    if window.window_handle().window_id() != gate.window {
        return Ok(());
    }
    ensure!(
        !gate.approved.get()
            && !gate.ticket.get()
            && gate.title == title
            && project == Some(gate.project.as_path())
            && archives.first() == gate.archives.first()
            && same_archives(archives, &gate.archives),
        "The resolved Services launch did not match the authorized fixture"
    );
    gate.ticket.set(true);
    Ok(())
}

fn install_prompt(
    window_id: WindowId,
    title: &str,
    tools: bool,
    ticket: Rc<Cell<bool>>,
    approval: Rc<Cell<bool>>,
    cx: &mut App,
) {
    let expected = format!("Open {title}?");
    cx.set_prompt_builder(move |level, message, detail, answers, handle, window, cx| {
        if !approval.get()
            && window.window_handle().window_id() == window_id
            && matches!(level, PromptLevel::Warning)
            && approved_answer(message, &expected, answers)
            && ticket.replace(false)
        {
            approval.set(true);
            let mode = if tools { 3 } else { 1 };
            let view = cx.new(|cx| Consent(cx.focus_handle()));
            let response = view.clone();
            window.on_next_frame(move |_, cx| {
                response.update(cx, |_, cx| cx.emit(PromptResponse(mode)))
            });
            handle.with_view(view, window, cx)
        } else {
            gpui::fallback_prompt_renderer(level, message, detail, answers, handle, window, cx)
        }
    });
}

#[cfg(test)]
mod tests {
    use super::{
        Control, FixtureContext, LiveServicesPlan, PromptButton, ServiceRole, Step, TOOLS_ARCHIVE,
        TOOLS_DEPENDENCY, ToggleKind, approved_answer, bind_import_form, command_for,
        detail_button, matches_challenge, same_archives, selection_is_current,
    };
    use std::{num::NonZeroU64, path::PathBuf};

    #[gpui::test]
    fn historical_fixture_label_only_attests_details_in_the_current_frame(
        cx: &mut gpui::TestAppContext,
    ) {
        use super::{LabelArm, PaintProbe, observe_label_at};
        use gpui::{IntoElement, ParentElement, Styled, div, point, px, size};
        use std::{cell::Cell, rc::Rc};

        let cx = cx.add_empty_window();
        let witness = cx.update(|window, _| {
            window.activate_window();
            (
                window.window_handle().window_id(),
                gpui::EntityId::from(2),
                (3, 5),
            )
        });
        cx.run_until_parked();
        let probe = PaintProbe {
            challenge: Rc::from("fixture-qa-1234567890abcdef"),
            exact_name: true,
            armed: Rc::new(Cell::new(LabelArm::new(witness, 0, true))),
            painted: Default::default(),
            table_armed: Default::default(),
            table_painted: Default::default(),
        };
        cx.update(|window, cx| {
            assert!(window.is_window_active());
            cx.set_global(probe.clone());
        });
        let mut paint = |seen, tab| {
            cx.draw(
                point(px(10.), px(10.)),
                size(px(100.), px(100.)),
                |_, cx| {
                    let name = "Name | fixture-qa-1234567890abcdef";
                    observe_label_at(
                        div().w(px(100.)).h(px(24.)).child(name).into_any_element(),
                        name,
                        seen,
                        tab,
                        cx,
                    )
                },
            );
        };
        paint(witness, 1);
        assert!(probe.painted.get().is_none());
        paint(witness, 0);
        assert!(probe.painted.get() == LabelArm::new(witness, 0, true));

        let refreshed = (witness.0, witness.1, (3, 6));
        probe.armed.set(LabelArm::new(refreshed, 0, true));
        probe.painted.set(None);
        paint(witness, 0);
        paint(refreshed, 1);
        assert!(probe.painted.get().is_none());
        paint(refreshed, 0);
        assert!(probe.painted.get() == LabelArm::new(refreshed, 0, true));
    }

    #[test]
    fn native_table_round_trip_excludes_a_namesake_in_another_branch() {
        use super::scoped_table_item;
        use potpourri::bridge::windows::ServiceRow;
        let row = |role, depth, label: &str, index, selected| ServiceRow {
            role,
            depth,
            label: label.into(),
            index: Some(index),
            selected,
            expanded: true,
        };
        let network = row(ServiceRole::Branch, 2, "Network", 1, false);
        let service = row(ServiceRole::Branch, 3, "Service", 2, false);
        let item = row(ServiceRole::Item, 4, "fixture", 3, false);
        let other = row(ServiceRole::Branch, 3, "Other", 4, false);
        let selected = row(ServiceRole::Item, 4, "fixture", 5, true);
        let branch = ["Network".into(), "Service".into()];
        let rows = [&network, &service, &item, &other, &selected];
        let current = scoped_table_item(&rows, &branch, "fixture")
            .unwrap()
            .unwrap();
        assert_eq!(current.index, Some(3));
        assert!(!current.selected);
        assert!(
            scoped_table_item(&[&network, &service, &other, &selected], &branch, "fixture")
                .unwrap()
                .is_none()
        );
        assert!(
            scoped_table_item(&[&network, &service, &item, &selected], &branch, "fixture").is_err()
        );
    }

    #[test]
    fn table_witness_requires_current_window_panel_frame_tab_and_cells() {
        use super::{EntityId, TableArm, WindowId};
        let witness = (WindowId::from(1), EntityId::from(2), (3, 4));
        let arm = TableArm {
            witness,
            tab: 0,
            token: 8,
            rows: [1, 3],
        };
        let same = [(1, 0), (1, 1), (3, 0), (3, 1)];
        assert_eq!(
            same.into_iter().fold(0, |mask, (row, column)| {
                mask | arm.cell_bit(witness, 0, 8, row, column).unwrap()
            }),
            0b1111
        );
        assert_eq!(arm.cell_bit(witness, 0, 8, 2, 0), None);
        assert_eq!(arm.cell_bit(witness, 1, 8, 1, 0), None);
        assert_eq!(arm.cell_bit(witness, 0, 9, 1, 0), None);
        for stale in [
            (WindowId::from(7), witness.1, witness.2),
            (witness.0, EntityId::from(7), witness.2),
            (witness.0, witness.1, (3, 5)),
            (witness.0, witness.1, (9, 4)),
        ] {
            assert_eq!(arm.cell_bit(stale, 0, 8, 1, 0), None);
        }
    }

    #[test]
    fn table_detail_rejects_flattened_stale_duplicate_and_other_tab_data() {
        use super::{ProjectedTable, TablePaintPlan, projected_detail_table};
        use potpourri::bridge::windows::{ProjectedColumn, ProjectedRow, ServiceRow, TableSort};
        let expected = TablePaintPlan {
            peer: "peer".into(),
            columns: ["Name".into(), "Value".into()],
            identity_key: "Name".into(),
            status_key: "Phase".into(),
            initial_status: "Running".into(),
            updated_status: "Succeeded".into(),
            return_via: None,
        };
        let row = |key: &str, value: &str| ProjectedRow {
            cells: vec![key.into(), value.into()],
            selected: false,
            control: None,
        };
        let mut table = ProjectedTable {
            token: 8,
            controls: 2..5,
            columns: expected
                .columns
                .iter()
                .map(|name| ProjectedColumn {
                    label: name.clone(),
                    sortable: false,
                    sort: TableSort::Unsorted,
                })
                .collect(),
            rows: vec![row("Name", "peer"), row("Phase", "Running")],
        };
        let frame = vec![
            Control::Tab("Services".into()),
            Control::Service(ServiceRow {
                role: ServiceRole::Details,
                label: String::new(),
                depth: 0,
                selected: false,
                expanded: false,
                index: None,
            }),
            Control::Item("Name | Value".into()),
            Control::Item("Name | peer".into()),
            Control::Item("Phase | Running".into()),
            Control::Tab("Other".into()),
            Control::Item("Name | Value".into()),
            Control::Item("Name | peer".into()),
            Control::Item("Phase | Running".into()),
        ];
        let visible = |tables: &[ProjectedTable], item: &str, status: &str| {
            projected_detail_table(&frame, tables, &expected, item, status).is_some()
        };
        assert!(visible(std::slice::from_ref(&table), "peer", "Running"));
        assert!(!visible(std::slice::from_ref(&table), "first", "Running"));
        assert!(!visible(std::slice::from_ref(&table), "peer", "Succeeded"));
        assert!(!visible(&[], "peer", "Running"));
        table.rows.push(row("Phase", "Running"));
        assert!(!visible(std::slice::from_ref(&table), "peer", "Running"));
        table.rows.pop();
        table.controls = 6..9;
        assert!(!visible(std::slice::from_ref(&table), "peer", "Running"));
    }

    #[test]
    fn paint_challenge_requires_a_complete_hex_token() {
        let challenge = "12abcd34".repeat(8);
        assert!(matches_challenge("fixture 12ABCD34", &challenge, false));
        assert!(matches_challenge(&challenge, &challenge, false));
        assert!(!matches_challenge("fixture 12abcd3", &challenge, false));
        assert!(!matches_challenge("fixture e12abcd34", &challenge, false));
        assert!(!matches_challenge("fixture 12abcd35", &challenge, false));
    }

    #[test]
    fn tools_identity_requires_the_exact_painted_name_value() {
        let pod = "fixture-qa-1234567890abcdef";
        assert!(matches_challenge(
            "Name | fixture-qa-1234567890abcdef",
            pod,
            true
        ));
        assert!(!matches_challenge(
            "UID | fixture-qa-1234567890abcdef",
            pod,
            true
        ));
        assert!(!matches_challenge(
            "Name | fixture-qa-1234567890abcdef0",
            pod,
            true
        ));
        assert!(!matches_challenge(
            "Name | fixture-qa-1234567890abcdee",
            pod,
            true
        ));
    }

    #[test]
    fn planned_archive_set_rejects_missing_extra_and_duplicate_providers() {
        let app = PathBuf::from("provider.zip");
        let dependency = PathBuf::from("dependency.zip");
        let expected = [app.clone(), dependency.clone()];
        assert!(same_archives(&[dependency.clone(), app.clone()], &expected));
        assert!(!same_archives(std::slice::from_ref(&app), &expected));
        assert!(!same_archives(&[app.clone(), app.clone()], &expected));
        assert!(!same_archives(
            &[app, dependency, PathBuf::from("extra.zip")],
            &expected
        ));
    }

    #[test]
    fn socket_plan_cannot_request_tool_selectors_or_a_second_profile() {
        let sha = "a".repeat(64);
        let mut document = serde_json::json!({
            "window":"Services · Example", "archive":format!("market-2-{sha}.zip"),
            "archive_sha256":sha, "challenge":"b".repeat(64), "item":"fixture",
            "steps":[{"kind":"select","label":"fixture","depth":1}]
        });
        let parse =
            |value: &serde_json::Value| serde_json::from_value::<LiveServicesPlan>(value.clone());
        assert!(parse(&document).unwrap().validate().is_err());
        document["java_sha256"] = serde_json::json!("short");
        assert!(parse(&document).unwrap().validate().is_err());
        document["java_sha256"] = serde_json::json!("c".repeat(64));
        assert!(parse(&document).unwrap().validate().is_ok());
        document["clipboard_menu_label"] = serde_json::json!("Fixture copy");
        assert!(parse(&document).unwrap().validate().is_ok());
        document["clipboard_menu_label"] = serde_json::json!("copy\ninvalid");
        assert!(parse(&document).unwrap().validate().is_err());
        document["clipboard_menu_label"] = serde_json::Value::Null;
        document["steps"][0]["prefix"] = serde_json::Value::Bool(true);
        assert!(parse(&document).unwrap().validate().is_err());
        document["fixture_tools"] = serde_json::json!({
            "dependency":"bad.zip", "dependency_sha256":"a".repeat(64),
            "kubectl_sha256":"a".repeat(64), "java_sha256":"a".repeat(64),
            "jspawnhelper_sha256":"a".repeat(64), "api_port":12345, "context":"primary"
        });
        assert!(parse(&document).unwrap().validate().is_err());
    }

    #[test]
    fn tools_plan_rejects_a_second_java_pin() {
        let mut document = serde_json::json!({
            "window":"Services · Kubernetes", "archive":format!("market-10485-{TOOLS_ARCHIVE}.zip"),
            "archive_sha256":TOOLS_ARCHIVE,
            "challenge":"fixture-qa-1234567890abcdef", "item":"fixture-qa-1234567890abcdef",
            "steps":[{"kind":"select","label":"fixture","depth":1}],
            "fixture_tools": {
                "dependency":format!("market-13126-{TOOLS_DEPENDENCY}.zip"),
                "dependency_sha256":TOOLS_DEPENDENCY, "kubectl_sha256":"a".repeat(64),
                "java_sha256":"b".repeat(64), "jspawnhelper_sha256":"c".repeat(64),
                "api_port":12345, "context":"primary"
            }
        });
        let parse =
            |value: &serde_json::Value| serde_json::from_value::<LiveServicesPlan>(value.clone());
        assert!(parse(&document).unwrap().validate().is_ok());
        document["java_sha256"] = serde_json::json!("d".repeat(64));
        assert!(parse(&document).unwrap().validate().is_err());
    }

    #[test]
    fn tools_row_lookup_refuses_a_peer_context_even_when_the_child_is_unique_globally() {
        let row = |index, depth, label: &str| {
            Control::Service(potpourri::bridge::windows::ServiceRow {
                role: ServiceRole::Branch,
                index: Some(index),
                depth,
                label: label.to_owned(),
                selected: false,
                expanded: false,
            })
        };
        let controls = [
            row(0, 0, "root"),
            row(1, 1, "test-only [fixture-space]"),
            row(2, 1, "test-backup [fixture-backup-space]"),
            row(3, 2, "Workloads"),
        ];
        let expand = Step::Expand {
            label: "Workloads".into(),
            depth: 2,
            prefix: false,
        };
        assert_eq!(
            command_for(
                &expand,
                &controls,
                0,
                Some(FixtureContext::Primary.anchor())
            )
            .unwrap(),
            None
        );
        assert_eq!(
            command_for(&expand, &controls, 0, Some(FixtureContext::Backup.anchor())).unwrap(),
            Some(Some((3, None)))
        );
    }

    #[test]
    fn detail_press_requires_the_latest_selected_occurrence_not_a_peer() {
        let row = |index, name: &str, selected| {
            Control::Service(potpourri::bridge::windows::ServiceRow {
                role: ServiceRole::Branch,
                index: Some(index),
                depth: 1,
                label: name.to_owned(),
                selected,
                expanded: false,
            })
        };
        let steps = [Step::Select {
            label: "fixture-a".into(),
            depth: 1,
            prefix: true,
        }];
        let peer = [
            row(3, "fixture-a [ns]", false),
            row(4, "fixture-a-backup [other]", true),
        ];
        let own = [
            row(7, "fixture-a [ns]", true),
            row(4, "fixture-a-backup [other]", false),
        ];
        assert!(!selection_is_current(&steps, &peer, 0, None).unwrap());
        assert!(selection_is_current(&steps, &own, 0, None).unwrap());
        let two_selected = [
            row(7, "fixture-a [ns]", true),
            row(4, "fixture-a-backup [other]", true),
        ];
        assert!(!selection_is_current(&steps, &two_selected, 0, None).unwrap());
        let duplicate = [
            row(7, "fixture-a [ns]", true),
            row(8, "fixture-a [ns]", false),
        ];
        assert!(selection_is_current(&steps, &duplicate, 0, None).is_err());
    }

    #[test]
    fn import_anchor_rejects_replaced_dialog_even_if_title_label_and_index_match() {
        let form = |index| {
            [
                Control::Tab("Import".into()),
                Control::TextField {
                    index,
                    label: "Search".into(),
                    value: String::new(),
                    enabled: true,
                },
            ]
        };
        let original = NonZeroU64::new(45);
        let replacement = NonZeroU64::new(46);
        let mut saved = None;
        assert!(!bind_import_form(&mut saved, &form(2), 0, "Import", |_| None).unwrap());
        assert!(bind_import_form(&mut saved, &form(2), 0, "Import", |_| original).unwrap());
        assert!(bind_import_form(&mut saved, &form(5), 0, "Import", |_| original).unwrap());
        assert!(bind_import_form(&mut saved, &form(5), 0, "Import", |_| replacement).is_err());
        assert!(bind_import_form(&mut saved, &form(5), 0, "Import", |_| None).is_err());
    }

    #[test]
    fn a_matching_button_in_an_unprojected_import_tab_cannot_be_chosen() {
        let frame = [
            Control::Tab("Import".into()),
            Control::Tab("Other".into()),
            Control::Button {
                index: 3,
                label: "Add".into(),
                enabled: true,
            },
        ];
        assert_eq!(
            detail_button(&frame, 0, "Add", None, Some("Import")).unwrap(),
            None
        );
        assert_eq!(
            detail_button(&frame, 1, "Add", None, Some("Import")).unwrap(),
            None
        );
    }

    #[test]
    fn import_checkbox_ignores_a_like_named_control_in_another_dialog() {
        let step = Step::Check {
            dialog: "Add Clusters".into(),
            label: "local".into(),
            checked: true,
        };
        let row = |checked| Control::Toggle {
            index: 1,
            label: "  local".into(),
            enabled: true,
            checked,
            kind: ToggleKind::CheckBox,
        };
        let unrelated = [Control::Tab("Another dialog".into()), row(false)];
        assert_eq!(command_for(&step, &unrelated, 0, None).unwrap(), None);
        let unchecked = [Control::Tab("Add Clusters".into()), row(false)];
        assert_eq!(
            command_for(&step, &unchecked, 0, None).unwrap(),
            Some(Some((1, None)))
        );
        let checked = [Control::Tab("Add Clusters".into()), row(true)];
        assert_eq!(command_for(&step, &checked, 0, None).unwrap(), Some(None));
    }

    #[test]
    fn approval_rejects_other_prompts_or_changed_choices() {
        let title = "Open Services · Example?";
        let choices = [
            "Cancel",
            "Open Separately",
            "Share JVM",
            "Open with Commands",
        ]
        .map(PromptButton::from);
        assert!(approved_answer(title, title, &choices));
        assert!(!approved_answer(
            "Install plugin platform libraries?",
            title,
            &choices
        ));
        assert!(!approved_answer(title, title, &choices[..3]));
    }

    #[test]
    fn action_matches_only_one_enabled_occurrence_in_the_rendered_tab() {
        let details = Control::Service(potpourri::bridge::windows::ServiceRow {
            role: ServiceRole::Details,
            label: String::new(),
            depth: 0,
            selected: false,
            expanded: false,
            index: None,
        });
        let button = |index, enabled| Control::Button {
            index,
            enabled,
            label: "Inspect".into(),
        };
        let frame = [
            details,
            button(1, false),
            Control::Tab("Another".into()),
            button(2, true),
        ];
        let press = Step::Press {
            label: "Inspect".into(),
            alternative: None,
            dialog: None,
        };
        assert_eq!(command_for(&press, &frame, 0, None).unwrap(), None);
        assert_eq!(
            command_for(&press, &frame, 1, None).unwrap(),
            Some(Some((2, None)))
        );
        let mut duplicate = frame.to_vec();
        duplicate.push(button(3, true));
        assert!(command_for(&press, &duplicate, 1, None).is_err());
    }
}
