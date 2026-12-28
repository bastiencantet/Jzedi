//! Dedicated or explicitly shared JVM sessions for interactive plugin windows.
mod frontend;
mod generation;

pub use frontend::{
    BackendAttestation, BackendContract, BackendContractReport, FrontendBlocker,
    FrontendProviderPlan, FrontendProviderReference, FrontendProviderReport,
    FrontendSessionProjection,
};

use super::{HOST, Snapshot, archive_layout, string, worker_command};
use crate::contributions::{Contributions, WindowSpec, inspect};
use anyhow::{Context, Result, bail, ensure};
use std::{
    fs::File,
    io::{self, BufReader, Read, Seek, Write},
    path::{Path, PathBuf},
    process::{Child, ChildStdin, Command, Stdio},
    sync::{
        Arc, Mutex, OnceLock, Weak,
        atomic::{AtomicBool, Ordering},
        mpsc::{self, Receiver},
    },
    time::{Duration, Instant},
};

const WINDOW_REPLY_TIMEOUT: Duration = Duration::from_secs(10);
mod lifecycle;
pub use lifecycle::enable_window_lifecycle_diagnostics;
use lifecycle::{Phase, mark as lifecycle_mark};
mod table;
pub use table::{ProjectedColumn, ProjectedRow, ProjectedTable, TableAction, TableSort};

const OPEN_WINDOW_WITH_LAYOUT: i32 = -8;
const INVOKE_SERVICE_MENU: i32 = -9;
const DISMISS_SERVICE_MENU: i32 = -10;
const PROBE_SERVICE_MENU: i32 = -11;
const LEGACY_SERVICE_MENU_BASE: i32 = 2048;
const NATIVE_SERVICE_MENU_BASE: i32 = 2560;
const SERVICE_MENU_END: i32 = 3072;
const PARK_WINDOW_PROJECTION: i32 = -12;
const RESTORE_WINDOW_PROJECTION: i32 = -13;
const SERVICE_MENU_CHANGES_PENDING: i32 = -14;
const TABLE_ACTION: i32 = -15;
const ENABLE_SETTINGS_CHOICE: i32 = -17;
const FINISH_SETTINGS_CHOICE: i32 = -18;
const CLIPBOARD_TEXT_RECORD: u8 = 25;
const TOGGLE_BUTTON_RECORD: u8 = 26;
const TOOLBAR_START_RECORD: u8 = 27;
const TOOLBAR_END_RECORD: u8 = 28;
const SETTINGS_CHOICE_RECORD: u8 = 29;
const EDITOR_TAB_IDENTITIES_RECORD: u8 = 30;
const EDITOR_TAB_IDENTITY_BYTES: usize = 10;
const TASK_PROGRESS_RECORD: u8 = 32;
const TASK_PROGRESS_TEXT_LIMIT: usize = 3 * 2049;
const CLIPBOARD_TEXT_LIMIT: usize = 16 * 1024;

static SERVER_SETTINGS: OnceLock<PathBuf> = OnceLock::new();

/// Opt in to storing supported remote-server settings under the host's data directory.
/// The host must provide a private, absolute directory for the current profile.
pub fn configure_server_settings(directory: PathBuf) -> Result<()> {
    ensure!(
        directory.is_absolute(),
        "Server settings need an absolute directory"
    );
    ensure!(
        SERVER_SETTINGS.get_or_init(|| directory.clone()) == &directory,
        "The server settings directory was already configured"
    );
    Ok(())
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ServiceRole {
    Refresh,
    Notice,
    ServerType,
    Add,
    Remove,
    Branch,
    Item,
    Empty,
    Error,
    Details,
}

#[derive(Clone, Debug, PartialEq)]
pub struct ServiceRow {
    pub role: ServiceRole,
    pub depth: u8,
    pub selected: bool,
    pub expanded: bool,
    pub index: Option<usize>,
    pub label: String,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ToggleKind {
    CheckBox,
    RadioButton,
    Button,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Control {
    Service(ServiceRow),
    ToolbarStart,
    ToolbarEnd,
    Tab(String),
    Label(String),
    Progress(WindowProgress),
    Item(String),
    Separator,
    Button {
        index: usize,
        label: String,
        enabled: bool,
    },
    Toggle {
        index: usize,
        label: String,
        enabled: bool,
        checked: bool,
        kind: ToggleKind,
    },
    TextField {
        index: usize,
        label: String,
        value: String,
        enabled: bool,
    },
    Unsupported(String),
    ExternalUrl(String),
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct WindowProgress {
    pub title: String,
    pub text: String,
    pub detail: String,
    pub state: ProgressState,
    pub cancel: Option<ProgressCancel>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ProgressState {
    Running(Option<u8>),
    Cancelling,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ProgressCancel {
    pub index: usize,
    pub label: String,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ServiceMenu {
    pub token: u64,
    pub entries: Vec<ServiceMenuEntry>,
    pub icons: std::collections::BTreeMap<u32, ServiceMenuIcon>,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum ServiceMenuIcon {
    Stop,
    Copy,
}

const SERVICE_MENU_ICON_RECORD: u8 = 24;

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ServiceMenuEntry {
    Separator,
    Action {
        id: u32,
        label: String,
        enabled: bool,
        checked: Option<bool>,
    },
    Group {
        label: String,
        enabled: bool,
        entries: Vec<ServiceMenuEntry>,
    },
}

impl ServiceMenu {
    /// A menu command is available only through its enabled projected ancestors.
    pub fn allows_command(&self, command: u32) -> bool {
        fn allows(entries: &[ServiceMenuEntry], command: u32) -> bool {
            entries.iter().any(|entry| match entry {
                ServiceMenuEntry::Action { id, enabled, .. } => *id == command && *enabled,
                ServiceMenuEntry::Group {
                    enabled: true,
                    entries,
                    ..
                } => allows(entries, command),
                _ => false,
            })
        }
        allows(&self.entries, command)
    }
}

/// A single-file dictionary chooser offered by an opted-in settings session.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct SettingsFilePrompt {
    window: u64,
    token: u64,
    pub title: String,
}

pub struct Session {
    id: u64,
    pid: u32,
    sender: WindowSender,
    closing: Arc<AtomicBool>,
    pub controls: Vec<Control>,
    pub service_menu_snapshot: Option<ServiceMenu>,
    modal_field_ids: std::collections::HashMap<usize, std::num::NonZeroU64>,
    clipboard_text: Option<String>,
    settings_choice: Option<SettingsFilePrompt>,
    projected_tables: Vec<ProjectedTable>,
    editor_selection: Option<EditorSelection>,
    editor_tab_ids: std::collections::BTreeMap<usize, std::num::NonZeroU64>,
    handled_editor_selection: Option<std::num::NonZeroU64>,
    native_menu_capable: Option<bool>,
    frame: u64,
}

struct EditorSelection {
    revision: std::num::NonZeroU64,
    tab: usize,
}

struct ReceivedWindow {
    editor_selection: Option<EditorSelection>,
    editor_tab_ids: std::collections::BTreeMap<usize, std::num::NonZeroU64>,
    controls: Vec<Control>,
    menu: Option<ServiceMenu>,
    modal_field_ids: std::collections::HashMap<usize, std::num::NonZeroU64>,
    clipboard_text: Option<String>,
    settings_choice: Option<(u64, String)>,
    projected_tables: Vec<ProjectedTable>,
}

fn receive_menu(mut data: &[u8]) -> Result<ServiceMenu> {
    fn read<const N: usize>(data: &mut &[u8]) -> Result<[u8; N]> {
        let mut bytes = [0; N];
        data.read_exact(&mut bytes)?;
        Ok(bytes)
    }

    fn entries(
        data: &mut &[u8],
        remaining: &mut usize,
        ids: &mut std::collections::HashSet<u32>,
        depth: usize,
    ) -> Result<Vec<ServiceMenuEntry>> {
        ensure!(depth < 8, "Service menu is too deeply nested");
        let count = usize::from(u16::from_be_bytes(read(data)?));
        ensure!(count <= *remaining, "Too many service menu entries");
        *remaining -= count;
        let mut result = Vec::with_capacity(count);
        for _ in 0..count {
            let [kind, flags] = read(data)?;
            let id = u32::from_be_bytes(read(data)?);
            let size = usize::from(u16::from_be_bytes(read(data)?));
            ensure!(
                size <= 800 && size <= data.len(),
                "Invalid service menu label"
            );
            let (label, rest) = data.split_at(size);
            let label = std::str::from_utf8(label)?;
            *data = rest;
            let enabled = flags & 1 != 0;
            result.push(match kind {
                0 if flags == 0 && label.is_empty() && id == u32::MAX => {
                    ServiceMenuEntry::Separator
                }
                1 if matches!(flags, 0..=3 | 6 | 7)
                    && id < 128
                    && !label.is_empty()
                    && ids.insert(id) =>
                {
                    ServiceMenuEntry::Action {
                        id,
                        label: label.to_owned(),
                        enabled,
                        checked: (flags & 2 != 0).then_some(flags & 4 != 0),
                    }
                }
                2 if flags <= 1 && id == u32::MAX && !label.is_empty() => ServiceMenuEntry::Group {
                    label: label.to_owned(),
                    enabled,
                    entries: entries(data, remaining, ids, depth + 1)?,
                },
                _ => bail!("Invalid service menu entry"),
            });
        }
        Ok(result)
    }

    let token = u64::from_be_bytes(read(&mut data)?);
    ensure!(token != 0, "Invalid service menu token");
    let mut remaining = 128;
    let entries = entries(&mut data, &mut remaining, &mut Default::default(), 0)?;
    ensure!(data.is_empty(), "Unexpected service menu data");
    Ok(ServiceMenu {
        token,
        entries,
        icons: Default::default(),
    })
}

fn receive_service_menu_icons(menu: &mut ServiceMenu, data: &[u8]) -> Result<()> {
    fn collect_actions(entries: &[ServiceMenuEntry], actions: &mut [bool; 128]) {
        for entry in entries {
            match entry {
                ServiceMenuEntry::Action { id, .. } => actions[*id as usize] = true,
                ServiceMenuEntry::Group { entries, .. } => collect_actions(entries, actions),
                ServiceMenuEntry::Separator => {}
            }
        }
    }

    let (header, pairs) = data
        .split_first_chunk::<9>()
        .context("Incomplete service menu icons")?;
    let mut token = [0; 8];
    token.copy_from_slice(&header[..8]);
    ensure!(
        menu.token == u64::from_be_bytes(token),
        "Service menu icons have a different token"
    );
    let count = usize::from(header[8]);
    ensure!(
        (1..=128).contains(&count) && pairs.len() == 2 * count,
        "Invalid service menu icon count"
    );

    let mut available = [false; 128];
    collect_actions(&menu.entries, &mut available);
    for pair in pairs.chunks_exact(2) {
        let id = usize::from(pair[0]);
        ensure!(
            available.get(id).copied() == Some(true),
            "Unknown or repeated service menu icon command"
        );
        available[id] = false;
        let icon = match pair[1] {
            1 => ServiceMenuIcon::Stop,
            2 => ServiceMenuIcon::Copy,
            _ => continue,
        };
        menu.icons.insert(id as u32, icon);
    }
    Ok(())
}

// Optional requests carry no payload so old Java hosts can reject them without losing framing.
fn optional_window_event_ack(frame: &[u8]) -> Result<bool> {
    const LEGACY: &[u8] = b"java.io.IOException: Invalid window event";
    if frame == [1] {
        return Ok(true);
    }
    if frame.first() == Some(&4)
        && frame.get(1..5) == Some((LEGACY.len() as u32).to_be_bytes().as_slice())
        && frame.get(5..) == Some(LEGACY)
    {
        return Ok(false);
    }
    receive(&mut &*frame)?;
    bail!("Invalid optional window event response");
}

fn service_menu_changes_pending(frame: &[u8]) -> Result<bool> {
    if frame == [0] {
        return Ok(false);
    }
    optional_window_event_ack(frame)
}

fn receive_progress(text: &str, index: &mut usize) -> Result<WindowProgress> {
    let state = match text.as_bytes() {
        [0, 0, ..] => ProgressState::Running(None),
        [1, percent @ 0..=100, ..] => ProgressState::Running(Some(*percent)),
        [2, 0, ..] => ProgressState::Cancelling,
        _ => bail!("Invalid task progress state"),
    };
    let mut fields = text[2..].split('\0');
    let mut field = || {
        let value = fields.next().context("Incomplete task progress fields")?;
        ensure!(
            value.len() <= TASK_PROGRESS_TEXT_LIMIT,
            "Task progress text is too large"
        );
        Ok(value.to_owned())
    };
    let title = field()?;
    let text = field()?;
    let detail = field()?;
    let label = field()?;
    ensure!(
        fields.next().is_none() && (label.is_empty() || state != ProgressState::Cancelling),
        "Invalid task progress fields"
    );
    let cancel = (!label.is_empty()).then(|| {
        let entry = ProgressCancel {
            index: *index,
            label,
        };
        *index += 1;
        entry
    });
    Ok(WindowProgress {
        title,
        text,
        detail,
        state,
        cancel,
    })
}

fn receive(reader: &mut impl Read) -> Result<ReceivedWindow> {
    let mut items = Vec::new();
    let mut menu = None;
    let mut editor_selection = None;
    let mut editor_tab_ids = None;
    let mut modal_field_ids = std::collections::HashMap::new();
    let mut clipboard_text = None;
    let mut settings_choice = None;
    let mut remaining = 262144;
    let mut index = 0;
    let mut wire_controls = Vec::new();
    let mut projected_tables = Vec::new();
    let mut table_bytes_left = table::TABLE_PAYLOAD_LIMIT;
    let mut menu_icons_read = false;
    let mut in_details = false;
    let mut toolbar = None;
    let mut progress_count = 0;
    loop {
        let mut kind = [0];
        reader
            .read_exact(&mut kind)
            .context("Java tool window closed")?;
        if toolbar.is_some() {
            ensure!(
                matches!(
                    kind[0],
                    3 | 5 | 6 | 20 | TOGGLE_BUTTON_RECORD | TOOLBAR_END_RECORD
                ),
                "Unexpected control in a service toolbar"
            );
        }
        if kind[0] == 255 {
            ensure!(!items.is_empty(), "Empty window");
            return Ok(ReceivedWindow {
                controls: items,
                menu,
                editor_selection,
                editor_tab_ids: editor_tab_ids.unwrap_or_default(),
                modal_field_ids,
                clipboard_text,
                settings_choice,
                projected_tables,
            });
        }
        ensure!(
            editor_tab_ids.is_none()
                && (!menu_icons_read || kind[0] == EDITOR_TAB_IDENTITIES_RECORD),
            "Unexpected record after final frame metadata"
        );
        let mut size = [0; 4];
        reader.read_exact(&mut size)?;
        let size = u32::from_be_bytes(size) as usize;
        ensure!(
            wire_controls.len() < 512 && size <= remaining,
            "Invalid tool window frame"
        );
        if kind[0] == SERVICE_MENU_ICON_RECORD {
            ensure!(
                size <= 9 + 2 * 128,
                "Service menu icons exceed the size limit"
            );
        }
        if kind[0] == TASK_PROGRESS_RECORD {
            progress_count += 1;
            ensure!(
                progress_count <= 8 && size <= 5 + 4 * TASK_PROGRESS_TEXT_LIMIT,
                "Task progress exceeds the frame budget"
            );
        }
        remaining -= size;
        ensure!(
            (clipboard_text.is_none() || kind[0] == EDITOR_TAB_IDENTITIES_RECORD)
                && (kind[0] != CLIPBOARD_TEXT_RECORD || size <= CLIPBOARD_TEXT_LIMIT),
            "Invalid clipboard text record or order"
        );
        if kind[0] == SETTINGS_CHOICE_RECORD {
            ensure!(
                (9..=520).contains(&size),
                "Invalid settings file prompt size"
            );
        }
        if kind[0] == table::TABLE_RECORD {
            table_bytes_left = table_bytes_left
                .checked_sub(size)
                .context("Table projections exceed the frame budget")?;
        }
        if kind[0] == EDITOR_TAB_IDENTITIES_RECORD {
            ensure!(
                settings_choice.is_none()
                    && size > 0
                    && size % EDITOR_TAB_IDENTITY_BYTES == 0
                    && size / EDITOR_TAB_IDENTITY_BYTES <= wire_controls.len(),
                "Invalid editor tab identity metadata"
            );
        }
        let mut bytes = vec![0; size];
        reader.read_exact(&mut bytes)?;
        if kind[0] == EDITOR_TAB_IDENTITIES_RECORD {
            let mut ids = std::collections::BTreeMap::new();
            let mut seen = std::collections::HashSet::new();
            for entry in bytes.chunks_exact(EDITOR_TAB_IDENTITY_BYTES) {
                let wire = usize::from(u16::from_be_bytes(entry[..2].try_into()?));
                let tab = wire_controls
                    .get(wire)
                    .copied()
                    .flatten()
                    .context("Invalid editor tab reference")?;
                ensure!(
                    matches!(items.get(tab), Some(Control::Tab(_))),
                    "Invalid editor tab reference"
                );
                let id = std::num::NonZeroU64::new(u64::from_be_bytes(entry[2..].try_into()?))
                    .filter(|id| id.get() <= i64::MAX as u64)
                    .context("Invalid editor tab identity")?;
                ensure!(
                    seen.insert(id) && ids.insert(tab, id).is_none(),
                    "Repeated editor tab identity"
                );
            }
            editor_tab_ids = Some(ids);
            wire_controls.push(None);
            continue;
        }
        if kind[0] == SERVICE_MENU_ICON_RECORD {
            let menu = menu.as_mut().context("Service menu icons without a menu")?;
            receive_service_menu_icons(menu, &bytes)?;
            wire_controls.push(None);
            menu_icons_read = true;
            continue;
        }
        if kind[0] == CLIPBOARD_TEXT_RECORD {
            clipboard_text = Some(String::from_utf8(bytes).context("Invalid clipboard text")?);
            wire_controls.push(None);
            continue;
        }
        if kind[0] == SETTINGS_CHOICE_RECORD {
            let token = u64::from_be_bytes(bytes[..8].try_into()?);
            let title = String::from_utf8(bytes[8..].to_vec())?;
            ensure!(
                settings_choice.is_none()
                    && projected_tables.is_empty()
                    && menu.is_none()
                    && token > 0
                    && token <= i64::MAX as u64
                    && !title.trim().is_empty()
                    && !title.chars().any(char::is_control),
                "Invalid settings file prompt"
            );
            settings_choice = Some((token, title));
            wire_controls.push(None);
            continue;
        }
        if kind[0] == table::TABLE_RECORD {
            let projection = table::decode(&bytes, &items, &wire_controls, &projected_tables)?;
            projected_tables.push(projection);
            wire_controls.push(None);
            continue;
        }
        ensure!(
            projected_tables.is_empty(),
            "Non-table control after table metadata"
        );
        wire_controls.push(None);
        if kind[0] == 19 {
            ensure!(
                menu.is_none() && settings_choice.is_none(),
                "Unexpected service menu"
            );
            menu = Some(receive_menu(&bytes)?);
            continue;
        }
        let text = String::from_utf8(bytes)?;
        if kind[0] == 22 {
            ensure!(
                editor_selection.is_none() && matches!(items.last(), Some(Control::Tab(_))),
                "Misplaced or repeated editor selection"
            );
            editor_selection = Some(EditorSelection {
                revision: text.parse().context("Invalid editor selection revision")?,
                tab: items
                    .iter()
                    .filter(|item| matches!(item, Control::Tab(_)))
                    .count()
                    - 1,
            });
            continue;
        }
        *wire_controls.last_mut().expect("an allocated wire ordinal") = Some(items.len());
        items.push(match kind[0] {
            0 => {
                in_details = false;
                Control::Tab(text)
            }
            TOOLBAR_START_RECORD => {
                ensure!(
                    in_details && text.is_empty(),
                    "Invalid service toolbar start"
                );
                toolbar = Some(index);
                Control::ToolbarStart
            }
            TOOLBAR_END_RECORD => {
                ensure!(
                    text.is_empty() && toolbar.take().is_some_and(|first| index > first),
                    "Empty or unmatched service toolbar"
                );
                Control::ToolbarEnd
            }
            1 => Control::Label(text),
            TASK_PROGRESS_RECORD => Control::Progress(receive_progress(&text, &mut index)?),
            2 => Control::Item(text),
            3 => Control::Separator,
            4 => bail!("Tool window unavailable: {text}"),
            5 | 6 => {
                index += 1;
                Control::Button {
                    index: index - 1,
                    label: text,
                    enabled: kind[0] == 5,
                }
            }
            7 => Control::Unsupported(text),
            8..=17 => {
                use ServiceRole::*;
                let role = [
                    Refresh, Notice, ServerType, Add, Remove, Branch, Item, Empty, Error, Details,
                ][usize::from(kind[0] - 8)];
                in_details = role == Details;
                let [depth, flags, ..] = *text.as_bytes() else {
                    bail!("Incomplete service row")
                };
                ensure!(depth <= 13 && flags <= 3, "Invalid service state");
                let action = matches!(role, Refresh | Add | Remove | Branch | Item).then(|| {
                    index += 1;
                    index - 1
                });
                Control::Service(ServiceRow {
                    role,
                    depth,
                    selected: flags & 1 != 0,
                    expanded: flags & 2 != 0,
                    index: action,
                    label: text[2..].to_owned(),
                })
            }
            18 => {
                let (state, payload) = text.split_once('\0').context("Missing text field state")?;
                let (enabled, fields) = match state {
                    "0" => (false, payload),
                    "1" => (true, payload),
                    "2" => {
                        let (id, fields) = payload
                            .split_once('\0')
                            .context("Missing modal field identity")?;
                        let id = id
                            .parse::<std::num::NonZeroU64>()
                            .context("Invalid modal field identity")?;
                        ensure!(
                            !modal_field_ids.values().any(|existing| *existing == id),
                            "Repeated modal field identity"
                        );
                        modal_field_ids.insert(index, id);
                        (true, fields)
                    }
                    _ => bail!("Invalid text field state"),
                };
                let mut fields = fields.splitn(2, '\0');
                let label = fields.next().context("Missing text field label")?;
                let value = fields.next().context("Missing text field value")?;
                index += 1;
                Control::TextField {
                    index: index - 1,
                    label: label.to_owned(),
                    value: value.to_owned(),
                    enabled,
                }
            }
            20 | TOGGLE_BUTTON_RECORD => {
                let [flags, ..] = *text.as_bytes() else {
                    bail!("Incomplete toggle control");
                };
                let button = kind[0] == TOGGLE_BUTTON_RECORD;
                ensure!(flags <= if button { 3 } else { 7 }, "Invalid toggle state");
                index += 1;
                Control::Toggle {
                    index: index - 1,
                    label: text[1..].to_owned(),
                    enabled: flags & 1 != 0,
                    checked: flags & 2 != 0,
                    kind: if button {
                        ToggleKind::Button
                    } else if flags & 4 == 0 {
                        ToggleKind::CheckBox
                    } else {
                        ToggleKind::RadioButton
                    },
                }
            }
            21 => {
                ensure!(
                    text.len() <= 4096
                        && !text.is_empty()
                        && !items
                            .iter()
                            .any(|item| matches!(item, Control::ExternalUrl(_))),
                    "Invalid external URL request"
                );
                Control::ExternalUrl(text)
            }
            _ => bail!("Unknown tool window control"),
        });
    }
}
const IDLE: Duration = Duration::from_secs(60);
static SHARED: OnceLock<WindowSender> = OnceLock::new();
#[cfg(target_os = "macos")]
static SHARED_SERVICES: OnceLock<WindowSender> = OnceLock::new();
/// One process for every installed plugin, as in a JetBrains IDE.
static INSTALLED: Mutex<Option<WindowSender>> = Mutex::new(None);
/// Archives that were active when the common process stopped responding.
/// They run alone until Jzedi restarts.
static QUARANTINED: Mutex<std::collections::BTreeSet<PathBuf>> =
    Mutex::new(std::collections::BTreeSet::new());
static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);

fn uses_service_pool(spec: &WindowSpec) -> bool {
    // macOS loads the additional Services libraries in a separate worker.
    cfg!(target_os = "macos") && (!spec.services.is_empty() || !spec.servers.is_empty())
}

/// How long a shared worker stays warm once all of its windows have closed.
pub fn shared_idle_timeout(spec: &WindowSpec) -> Duration {
    if uses_service_pool(spec) {
        // Providers can leave background subscriptions alive after disposal.
        Duration::ZERO
    } else {
        IDLE
    }
}

/// Open the next installed plugin in a new process, for example after a runtime update.
/// Windows that are already open keep theirs until they close.
pub fn renew_installed_process() {
    INSTALLED
        .lock()
        .unwrap_or_else(|error| error.into_inner())
        .take();
}

fn quarantine(archive: &Path) {
    QUARANTINED
        .lock()
        .unwrap_or_else(|error| error.into_inner())
        .insert(archive.to_owned());
}

fn quarantined(archive: &Path) -> bool {
    QUARANTINED
        .lock()
        .unwrap_or_else(|error| error.into_inner())
        .contains(archive)
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum WorkerProfile {
    Restricted,
    Commands,
    /// Several plugins share the heap. The limits are ceilings, not reservations.
    Installed,
}

impl WorkerProfile {
    fn commands(self) -> bool {
        self != Self::Restricted
    }

    fn limits(self) -> &'static [&'static str] {
        match self {
            Self::Installed => &["-Xmx256m"],
            _ => &[],
        }
    }

    // HotSpot has fixed class and code budgets. OpenJ9 sizes them on demand.
    fn hotspot_limits(self) -> &'static [&'static str] {
        match self {
            Self::Installed => &["-XX:MaxMetaspaceSize=192m", "-XX:ReservedCodeCacheSize=48m"],
            _ => &[],
        }
    }
}

enum Reply {
    Window(u32, ReceivedWindow),
    Opened(u32, ReceivedWindow, OpenDelivery),
    ChangesPending(bool),
    ServiceMenuCapability(bool),
    BackendContracts(u32, frontend::BackendContractReport),
    ProjectionUpdated,
    Closed,
}

struct WindowResources {
    /// Set for a plugin in the common process, so a failure can be attributed.
    installed: Option<PathBuf>,
    /// Service providers can leave background subscriptions alive after disposal.
    services: bool,
    closing: Arc<AtomicBool>,
    _directory: tempfile::TempDir,
    _generation: Option<generation::Lease>,
}

impl Drop for WindowResources {
    fn drop(&mut self) {
        self.closing.store(true, Ordering::Release);
    }
}

struct Request {
    id: u64,
    event: i32,
    header: Vec<u8>,
    resources: Option<WindowResources>,
    reply: Option<mpsc::Sender<Result<Reply>>>,
}

fn ensure_service_menu_is_live(event: i32, closing: bool) -> Result<()> {
    ensure!(
        !closing
            || !(matches!(event, PROBE_SERVICE_MENU | INVOKE_SERVICE_MENU)
                || (LEGACY_SERVICE_MENU_BASE..SERVICE_MENU_END).contains(&event)),
        "The service window is closing"
    );
    Ok(())
}

fn close_request(id: u64) -> Request {
    Request {
        id,
        event: -2,
        header: vec![],
        resources: None,
        reply: None,
    }
}

fn verify_close_reply(frame: &[u8]) -> Result<()> {
    if frame.is_empty() {
        return Ok(());
    }
    receive(&mut &*frame)?;
    bail!("Invalid window close response");
}

enum WindowCommand {
    Dispatch(Request),
    Shutdown,
}

type WindowSender = Arc<mpsc::Sender<WindowCommand>>;

// The acknowledgement may be queued successfully just before its receiver goes away.
struct OpenDelivery {
    sender: Weak<mpsc::Sender<WindowCommand>>,
    id: u64,
    pid: u32,
    closing: Arc<AtomicBool>,
    claimed: bool,
}

impl OpenDelivery {
    fn claim(&mut self) {
        self.claimed = true;
    }
}

impl Drop for OpenDelivery {
    fn drop(&mut self) {
        if self.claimed {
            return;
        }
        self.closing.store(true, Ordering::Release);
        lifecycle_mark(Phase::OrphanedOpen, self.pid, self.id);
        if let Some(sender) = self.sender.upgrade() {
            drop(sender.send(WindowCommand::Dispatch(close_request(self.id))));
        }
    }
}

struct Manager {
    sender: Weak<mpsc::Sender<WindowCommand>>,
    stopped: Receiver<()>,
}

// Weak senders let dedicated managers finish as soon as their last client leaves.
// The receiver also covers managers still processing a final asynchronous close.
static MANAGERS: Mutex<Vec<Manager>> = Mutex::new(Vec::new());
static STOPPING: AtomicBool = AtomicBool::new(false);

/// Permanently stop this process's plugin window managers before the host exits.
/// Call once off the UI thread after the host stops accepting new windows.
/// All workers share the timeout, including dedicated workers draining a close.
pub fn shutdown_window_workers(timeout: Duration) -> Result<()> {
    let start = Instant::now();
    let mut managers = MANAGERS.lock().unwrap_or_else(|error| error.into_inner());
    STOPPING.store(true, Ordering::Release);
    for manager in managers.iter() {
        if let Some(sender) = manager.sender.upgrade() {
            // A disconnected receiver means the worker is already stopping.
            drop(sender.send(WindowCommand::Shutdown));
        }
    }
    while let Some(manager) = managers.last() {
        match manager
            .stopped
            .recv_timeout(timeout.saturating_sub(start.elapsed()))
        {
            Ok(()) | Err(mpsc::RecvTimeoutError::Disconnected) => {
                managers.pop();
            }
            Err(mpsc::RecvTimeoutError::Timeout) => {
                bail!(
                    "Timed out waiting for {} window managers to stop",
                    managers.len()
                );
            }
        }
    }
    Ok(())
}

fn request_window(sender: &WindowSender, mut request: Request) -> Result<Reply> {
    let (reply, response) = mpsc::channel();
    request.reply = Some(reply);
    sender
        .send(WindowCommand::Dispatch(request))
        .map_err(|_| anyhow::anyhow!("Window manager stopped"))?;
    response.recv().context("Window manager stopped")?
}

fn deliver_window_reply(
    reply: Option<mpsc::Sender<Result<Reply>>>,
    result: Result<Reply>,
    retire_unclaimed: impl FnOnce(),
) {
    let undelivered = match reply {
        Some(sender) => sender.send(result).err().map(|error| error.0),
        None => Some(result),
    };
    if let Some(Ok(Reply::Opened(_, _, mut delivery))) = undelivered {
        delivery.claim(); // Retire inline instead of enqueueing a second close from Drop.
        retire_unclaimed();
    }
}

fn wait_window_reply(response: &Receiver<Result<Vec<u8>>>, timeout: Duration) -> Result<Vec<u8>> {
    response
        .recv_timeout(timeout)
        .context("Tool window did not respond within 10 seconds")?
}

struct WorkerIo {
    input: ChildStdin,
    response: Receiver<Result<Vec<u8>>>,
    diagnostics: Receiver<Option<&'static str>>,
}

struct Worker {
    child: Child,
    io: WorkerIo,
    started: bool,
    projection_capable: Option<bool>,
    _directory: tempfile::TempDir,
    sessions: std::collections::HashMap<u64, WindowResources>,
    /// A process that hosted Services is not kept warm.
    hosted_services: bool,
}

fn java_startup_diagnostic(stderr: &[u8]) -> Option<&'static str> {
    let message = String::from_utf8_lossy(stderr);
    if message.contains("Unable to locate a Java Runtime")
        || message.contains("No Java runtime present")
        || message.contains("No Java runtime found")
    {
        Some(
            "Java was not found. Install a native JDK (Java 17 or newer, Java 25 for recent plugins), then reopen the tool window.",
        )
    } else if message.contains("UnsupportedClassVersionError") {
        Some(
            "The Java runtime is too old for this tool window. Install a native Java 25 JDK, then reopen the tool window.",
        )
    } else if message.contains("Could not create the Java Virtual Machine")
        || message.contains("Error occurred during initialization of VM")
        || message.contains("JVMJ9VM")
    {
        Some(
            "The Java runtime could not initialize. Check that java -version succeeds with a native Java 17 or newer JDK.",
        )
    } else if message.contains("Could not find or load main class potpourri.WindowPool") {
        Some(
            "The Java tool window host could not be loaded. Re-extract the full application ZIP and reopen Jzedi.",
        )
    } else {
        None
    }
}

fn collect_window_diagnostics(
    stderr: impl Read + Send + 'static,
    pid: u32,
) -> Result<Receiver<Option<&'static str>>> {
    let (send, receive) = mpsc::sync_channel(1);
    let mut stderr = lifecycle::DiagnosticInput::new(stderr, pid);
    std::thread::Builder::new()
        .spawn(move || {
            let mut prefix = Vec::new();
            let _ = stderr.by_ref().take(8192).read_to_end(&mut prefix);
            let _ = send.send(java_startup_diagnostic(&prefix));
            let _ = io::copy(&mut stderr, &mut io::sink());
        })
        .context("Could not start the Java window diagnostic reader")?;
    Ok(receive)
}

#[cfg(target_os = "macos")]
fn java_home_for_window(minimum: u32) -> Option<std::path::PathBuf> {
    let supports = |home: &Path| {
        home.join("bin/java").is_file()
            && std::fs::read_to_string(home.join("release"))
                .ok()
                .and_then(|release| {
                    let version = release
                        .lines()
                        .find_map(|line| line.strip_prefix("JAVA_VERSION=\""))?;
                    version
                        .split(|c: char| !c.is_ascii_digit())
                        .next()?
                        .parse::<u32>()
                        .ok()
                })
                .is_some_and(|version| version >= minimum)
    };
    if let Some(home) = std::env::var_os("HOME") {
        let runtimes = Path::new(&home).join("Library/Application Support/Jzedi/runtimes");
        for folder in ["openj9-25", "temurin-25"] {
            let runtime = runtimes.join(folder).join("Contents/Home");
            if supports(&runtime) {
                return Some(runtime);
            }
        }
    }

    let architecture = if cfg!(target_arch = "aarch64") {
        "arm64"
    } else {
        "x86_64"
    };
    for version in [Some("25"), None] {
        let mut command = Command::new("/usr/libexec/java_home");
        command.args(["-F", "-a", architecture]);
        if let Some(version) = version {
            command.args(["-v", version]);
        }
        if let Ok(output) = command.output()
            && output.status.success()
            && let Ok(path) = std::str::from_utf8(&output.stdout)
        {
            let home = Path::new(path.trim());
            if home.is_absolute() && supports(home) {
                return Some(home.into());
            }
        }
    }
    None
}

/// Check the registered and application-managed Java runtimes on macOS.
#[cfg(target_os = "macos")]
pub fn window_java_available(minimum: u32) -> bool {
    java_home_for_window(minimum).is_some()
}

#[cfg(all(target_os = "macos", any(test, debug_assertions)))]
fn configure_qa_loopback(command: &mut Command, enabled: Option<&std::ffi::OsStr>) {
    // The test sandbox permits only its two IPv4 loopback endpoints. A mapped
    // IPv6 socket is a different destination to the macOS sandbox.
    command.env_remove("POTPOURRI_QA_LOOPBACK_IPV4");
    if enabled == Some(std::ffi::OsStr::new("1")) {
        command.arg("-Djava.net.preferIPv4Stack=true");
    }
}

/// Recheck the tool-window runtime catalog without invoking the installer.
#[cfg(target_os = "macos")]
pub fn check_tool_window_libraries(services: bool) -> Result<bool> {
    super::runtime::check_tool_window_libraries(services)
}

/// Recheck one declared platform module against its local pinned artifacts.
#[cfg(target_os = "macos")]
pub fn check_platform_module(requirement: &str) -> Result<bool> {
    super::runtime::check_platform_module(requirement)
}

fn window_command(profile: WorkerProfile) -> Command {
    #[cfg(target_os = "macos")]
    if let Some(runtime) = java_home_for_window(17) {
        let mut command = Command::new(runtime.join("bin/java"));
        let openj9 = runtime.ancestors().any(|path| path.ends_with("openj9-25"));
        let options = if openj9 {
            &[
                "-Xms4m",
                "-Xmx48m",
                "-Xss512k",
                "-XX:ActiveProcessorCount=2",
                "-Xquickstart",
            ][..]
        } else {
            super::OPTIONS
        };
        command
            .env("JAVA_HOME", runtime)
            .args(options)
            .args(profile.limits())
            .args(if openj9 {
                &[]
            } else {
                profile.hotspot_limits()
            })
            .env_remove("JAVA_TOOL_OPTIONS")
            .env_remove("_JAVA_OPTIONS")
            .env_remove("JDK_JAVA_OPTIONS")
            .env_remove("IBM_JAVA_OPTIONS")
            .env_remove("OPENJ9_JAVA_OPTIONS");
        super::apply_host_metadata(&mut command);
        return command;
    }
    let mut command = worker_command();
    command
        .args(profile.limits())
        .args(profile.hotspot_limits());
    command
}
fn read_frame(reader: &mut impl Read) -> Result<Vec<u8>> {
    let mut length = [0; 4];
    reader
        .read_exact(&mut length)
        .context("Java window process stopped")?;
    let size = u32::from_be_bytes(length) as usize;
    ensure!(size <= 270_000, "Oversized window frame");
    let mut bytes = vec![0; size];
    reader.read_exact(&mut bytes)?;
    Ok(bytes)
}
fn stop_window_child(child: &mut Child) -> bool {
    let _ = child.kill();
    child.wait().is_ok()
}

impl WorkerIo {
    fn start(child: &mut Child) -> Result<Self> {
        let pid = child.id();
        let result: Result<Self> = (|| {
            let input = child.stdin.take().context("Missing JVM input")?;
            let mut reader = BufReader::new(child.stdout.take().context("Missing JVM output")?);
            let stderr = child.stderr.take().context("Missing JVM diagnostics")?;
            let diagnostics = collect_window_diagnostics(stderr, pid)?;
            let (send, response) = mpsc::sync_channel(1);
            std::thread::Builder::new()
                .spawn(move || {
                    loop {
                        let frame = read_frame(&mut reader);
                        let stop = frame.is_err();
                        if send.send(frame).is_err() {
                            if !stop {
                                lifecycle_mark(Phase::ReplyDiscarded, pid, 0);
                            }
                            break;
                        }
                        if stop {
                            break;
                        }
                    }
                })
                .context("Could not start the Java window reply reader")?;
            Ok(Self {
                input,
                response,
                diagnostics,
            })
        })();
        if result.is_err() {
            // The child has started, but Worker::drop cannot run until startup succeeds.
            if stop_window_child(child) {
                lifecycle_mark(Phase::WorkerReaped, pid, 0);
            }
        }
        result
    }
}

impl Worker {
    fn start(profile: WorkerProfile) -> Result<Self> {
        lifecycle_mark(Phase::PreparingWorker, 0, 0);
        let directory = tempfile::tempdir()?;
        std::fs::write(directory.path().join("host.jar"), HOST)?;
        let mut classpath = vec![directory.path().join("host.jar")];
        classpath.extend(super::runtime::base(directory.path())?);
        super::runtime::add_platform(directory.path(), &mut classpath);
        let mut command = window_command(profile);
        #[cfg(all(target_os = "macos", debug_assertions))]
        configure_qa_loopback(
            &mut command,
            std::env::var_os("POTPOURRI_QA_LOOPBACK_IPV4").as_deref(),
        );
        super::runtime::configure_worker(&mut command, directory.path())?;
        if let Some(settings) = SERVER_SETTINGS.get() {
            let mut property = std::ffi::OsString::from("-Dpotpourri.server.settings=");
            property.push(settings);
            command.arg(property);
            let mut property = std::ffi::OsString::from("-Dpotpourri.component.settings=");
            property.push(settings.join("components"));
            command.arg(property);
        }
        if lifecycle::enabled() {
            command.arg("-Dpotpourri.window.lifecycleDiagnostics=true");
        }
        command
            .current_dir(directory.path())
            .arg(format!("-Dpotpourri.commands={}", profile.commands()))
            .arg(super::runtime::SWING_ACCESS)
            .args([
                "-Djava.awt.headless=true",
                "-Dpotpourri.window.typedToggles=true",
                "-Dpotpourri.window.structuredProgress=true",
                "-Dpotpourri.window.typedToggleButtons=true",
                "-Dpotpourri.window.structuredServiceToolbars=true",
                "-Dpotpourri.window.modalDraftIdentity=true",
                "-Dpotpourri.window.editorSelection=true",
                "-Dpotpourri.window.editorTabIdentity=true",
                "-Dpotpourri.window.structuredTables=true",
                "-Dpotpourri.window.serviceMenuIcons=true",
                "-Dpotpourri.window.clipboardText=true",
                "-cp",
            ])
            .arg(std::env::join_paths(classpath)?)
            .arg("potpourri.WindowPool");
        Self::spawn(&mut command, directory)
    }

    fn spawn(command: &mut Command, directory: tempfile::TempDir) -> Result<Self> {
        let mut child = command
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .spawn()
            .context(
                "Could not start Java. Check that a native Java 17 or newer JDK is installed.",
            )?;
        lifecycle_mark(Phase::Spawned, child.id(), 0);
        let io = WorkerIo::start(&mut child)?;
        lifecycle_mark(Phase::PipesReady, child.id(), 0);
        Ok(Self {
            child,
            io,
            started: false,
            projection_capable: None,
            _directory: directory,
            sessions: Default::default(),
            hosted_services: false,
        })
    }
    fn release_session(&mut self, id: u64, idle: Duration) -> bool {
        if idle.is_zero() && self.sessions.len() == 1 {
            // Keep the remaining window's JARs until Worker::drop reaps the JVM.
            return true;
        }
        self.sessions.remove(&id);
        false
    }

    fn exchange(&mut self, req: &Request) -> Result<Vec<u8>> {
        let opening = matches!(req.event, -1 | -5 | OPEN_WINDOW_WITH_LAYOUT);
        if opening {
            lifecycle_mark(Phase::OpenSending, self.child.id(), req.id);
        }
        self.io.input.write_all(&req.id.to_be_bytes())?;
        self.io.input.write_all(&req.event.to_be_bytes())?;
        self.io.input.write_all(&req.header)?;
        self.io.input.flush()?;
        if opening {
            lifecycle_mark(Phase::OpenWritten, self.child.id(), req.id);
        }
        let frame = match wait_window_reply(&self.io.response, WINDOW_REPLY_TIMEOUT) {
            Ok(frame) => frame,
            Err(error) => {
                if let Some(reason) = error.downcast_ref::<mpsc::RecvTimeoutError>() {
                    let phase = match reason {
                        mpsc::RecvTimeoutError::Timeout if opening => Phase::OpenTimedOut,
                        mpsc::RecvTimeoutError::Timeout => Phase::ReplyTimedOut,
                        mpsc::RecvTimeoutError::Disconnected => Phase::ReplyStreamEnded,
                    };
                    lifecycle_mark(phase, self.child.id(), req.id);
                }
                return Err(error);
            }
        };
        self.started = true;
        Ok(frame)
    }

    fn explain_failure(&mut self, error: anyhow::Error) -> anyhow::Error {
        let status = self.child.try_wait().ok().flatten();
        let closed_pipe = error.chain().any(|cause| {
            cause.downcast_ref::<io::Error>().is_some_and(|error| {
                matches!(
                    error.kind(),
                    io::ErrorKind::UnexpectedEof | io::ErrorKind::BrokenPipe
                )
            })
        });
        if status.is_none() && !closed_pipe {
            return error;
        }
        if !self.started
            && let Ok(Some(message)) = self.io.diagnostics.recv_timeout(Duration::from_millis(100))
        {
            return anyhow::anyhow!(message);
        }
        let status = status.or_else(|| self.child.try_wait().ok().flatten());
        if let Some(status) = status {
            anyhow::anyhow!(
                "The Java tool window process exited ({status}). Check java -version and the plugin's runtime requirements."
            )
        } else {
            error.context("The Java tool window connection closed. Check java -version and the plugin's runtime requirements.")
        }
    }
}
impl Drop for Worker {
    fn drop(&mut self) {
        if stop_window_child(&mut self.child) {
            lifecycle_mark(Phase::WorkerReaped, self.child.id(), 0);
        }
    }
}

fn pool(idle: Duration) -> WindowSender {
    worker_pool(idle, WorkerProfile::Restricted)
}

fn worker_pool(idle: Duration, profile: WorkerProfile) -> WindowSender {
    let (sender, commands) = mpsc::channel::<WindowCommand>();
    let sender = Arc::new(sender);
    let (finished, stopped) = mpsc::channel();
    {
        let mut managers = MANAGERS.lock().unwrap_or_else(|error| error.into_inner());
        if STOPPING.load(Ordering::Acquire) {
            // No thread may be created after the host has shut down.
            return sender;
        }
        managers
            .retain(|manager| matches!(manager.stopped.try_recv(), Err(mpsc::TryRecvError::Empty)));
        managers.push(Manager {
            sender: Arc::downgrade(&sender),
            stopped,
        });
    }
    let delivery_sender = Arc::downgrade(&sender);
    std::thread::spawn(move || {
        let mut worker: Option<Worker> = None;
        while !STOPPING.load(Ordering::Acquire) {
            let idle = if worker.as_ref().is_some_and(|w| w.hosted_services) {
                Duration::ZERO
            } else {
                idle
            };
            let command = if worker.as_ref().is_some_and(|w| w.sessions.is_empty()) {
                match commands.recv_timeout(idle) {
                    Ok(req) => req,
                    Err(mpsc::RecvTimeoutError::Timeout) => {
                        if let Some(current) = &worker {
                            lifecycle_mark(Phase::IdleTimeout, current.child.id(), 0);
                        }
                        worker = None;
                        continue;
                    }
                    Err(_) => break,
                }
            } else {
                let Ok(req) = commands.recv() else { break };
                req
            };
            let WindowCommand::Dispatch(mut request) = command else {
                break;
            };
            if STOPPING.load(Ordering::Acquire) {
                break;
            }
            let opening = matches!(request.event, -1 | -5 | OPEN_WINDOW_WITH_LAYOUT);
            let result = (|| -> Result<Reply> {
                if opening && worker.is_none() {
                    worker = Some(Worker::start(profile)?)
                }
                let current = worker
                    .as_mut()
                    .context("Window session ended. Reopen the plugin.")?;
                ensure!(
                    opening || current.sessions.contains_key(&request.id),
                    "Window session ended. Reopen the plugin."
                );
                if let Some(window) = current.sessions.get(&request.id) {
                    let closing = window.closing.load(Ordering::Acquire);
                    ensure_service_menu_is_live(request.event, closing)?;
                    ensure!(
                        request.event != frontend::PROBE_BACKEND_CONTRACTS || !closing,
                        "The backend window is closing"
                    );
                }
                let projection_event = matches!(
                    request.event,
                    PARK_WINDOW_PROJECTION | RESTORE_WINDOW_PROJECTION
                );
                if projection_event && current.projection_capable == Some(false) {
                    return Ok(Reply::ProjectionUpdated);
                }
                let frame = match current.exchange(&request) {
                    Ok(frame) => frame,
                    Err(error) => {
                        let error = current.explain_failure(error);
                        let culprit = request
                            .resources
                            .as_ref()
                            .or_else(|| current.sessions.get(&request.id))
                            .and_then(|window| window.installed.as_deref());
                        if let Some(archive) = culprit {
                            quarantine(archive);
                        }
                        worker = None;
                        return Err(error);
                    }
                };
                if request.event == -2 {
                    if let Err(error) = verify_close_reply(&frame) {
                        // Without an acknowledged close, reap the worker before releasing its resources.
                        worker = None;
                        return Err(error);
                    }
                    lifecycle_mark(Phase::CloseAcknowledged, current.child.id(), request.id);
                    if current.release_session(request.id, idle) {
                        worker = None;
                    }
                    return Ok(Reply::Closed);
                }
                if request.event == SERVICE_MENU_CHANGES_PENDING {
                    return service_menu_changes_pending(&frame).map(Reply::ChangesPending);
                }
                if request.event == -4 {
                    if let [status @ (0 | 1)] = frame.as_slice() {
                        return Ok(Reply::ChangesPending(*status == 1));
                    }
                    // WindowPool uses the normal error frame if the probe fails.
                    receive(&mut frame.as_slice())?;
                    bail!("Invalid window change status");
                }
                if request.event == frontend::PROBE_BACKEND_CONTRACTS {
                    let report = frontend::receive_backend_contracts(&frame, request.id)?;
                    return Ok(Reply::BackendContracts(current.child.id(), report));
                }
                if request.event == PROBE_SERVICE_MENU {
                    return optional_window_event_ack(&frame).map(Reply::ServiceMenuCapability);
                }
                if projection_event {
                    current.projection_capable = Some(optional_window_event_ack(&frame)?);
                    return Ok(Reply::ProjectionUpdated);
                }
                let window = match receive(&mut frame.as_slice()) {
                    Ok(window) => window,
                    Err(error) => {
                        if opening {
                            lifecycle_mark(Phase::OpenRejected, current.child.id(), request.id);
                            if current
                                .exchange(&close_request(request.id))
                                .and_then(|frame| verify_close_reply(&frame))
                                .is_err()
                            {
                                worker = None;
                            }
                        }
                        return Err(error);
                    }
                };
                let pid = current.child.id();
                if let Some(resources) = request.resources.take() {
                    let delivery = OpenDelivery {
                        sender: delivery_sender.clone(),
                        id: request.id,
                        pid,
                        closing: resources.closing.clone(),
                        claimed: false,
                    };
                    current.hosted_services |= resources.services;
                    current.sessions.insert(request.id, resources);
                    lifecycle_mark(Phase::OpenAcknowledged, pid, request.id);
                    return Ok(Reply::Opened(pid, window, delivery));
                }
                Ok(Reply::Window(pid, window))
            })();
            let idle = if worker.as_ref().is_some_and(|w| w.hosted_services) {
                Duration::ZERO
            } else {
                idle
            };
            // A zero-duration recv_timeout can still return a queued open.
            // Reap the old process first, including on a failed initial open.
            if idle.is_zero() && worker.as_ref().is_some_and(|w| w.sessions.is_empty()) {
                worker = None;
            }
            let id = request.id;
            deliver_window_reply(request.reply, result, || {
                let Some(current) = worker.as_mut() else {
                    return;
                };
                let Some(resources) = current.sessions.get(&id) else {
                    return;
                };
                resources.closing.store(true, Ordering::Release);
                lifecycle_mark(Phase::OrphanedOpen, current.child.id(), id);
                // The manager owns the acknowledged window until a Session receives it.
                // Keep its staging and generation until Java acknowledges close or is reaped.
                if current
                    .exchange(&close_request(id))
                    .and_then(|frame| verify_close_reply(&frame))
                    .is_err()
                {
                    worker = None;
                } else {
                    lifecycle_mark(Phase::CloseAcknowledged, current.child.id(), id);
                    if current.release_session(id, idle) {
                        worker = None;
                    }
                }
            });
        }
        // Release staged plugin archives and the worker runtime before acknowledging.
        drop(commands);
        drop(worker);
        drop(finished);
    });
    sender
}
/// Stage a single archive as a window worker would, for offline validation.
/// The destination must be an existing empty directory. The caller owns its cleanup.
/// Returns the plugin root and the ordered classpath.
pub fn stage_archive_layout(path: &Path, destination: &Path) -> Result<(PathBuf, Vec<PathBuf>)> {
    let destination = destination.canonicalize()?;
    ensure!(
        destination.read_dir()?.next().is_none(),
        "Plugin staging destination must be empty"
    );
    let mut budget = super::MAX_PLUGIN_LIBRARIES_TOTAL;
    stage_window_archive(File::open(path)?, &destination, &mut budget)
}

/// Prepare the parent loader in an empty worker directory for an offline replay.
/// The application and replay workers use the same local catalog and checksums.
pub fn stage_worker_libraries(destination: &Path) -> Result<Vec<PathBuf>> {
    let destination = destination.canonicalize()?;
    ensure!(
        destination.read_dir()?.next().is_none(),
        "Worker staging destination must be empty"
    );
    super::runtime::base(&destination)
}

fn stage_window_archive(
    mut input: File,
    destination: &Path,
    budget: &mut u64,
) -> Result<(PathBuf, Vec<PathBuf>)> {
    input.rewind()?;
    let info = input.metadata()?;
    ensure!(
        info.is_file() && info.len() <= super::MAX_PLUGIN_ARCHIVE,
        "Invalid plugin archive"
    );
    archive_layout::stage(input, destination, budget, 128)
}

type Requirements = std::collections::HashSet<String>;
type ConditionalModules = std::collections::BTreeMap<String, Requirements>;

fn conditional_modules(manifest: &Contributions) -> ConditionalModules {
    manifest
        .optional_module_requirements
        .iter()
        .filter(|(name, needs)| {
            !needs.is_empty() && !manifest.provides.contains(&format!("module:{name}"))
        })
        .map(|(name, needs)| (format!("module:{name}"), needs.iter().cloned().collect()))
        .collect()
}

struct ProviderEntry {
    distribution_bytes: u64,
    library_count: usize,
    path: PathBuf,
    provides: Requirements,
    requires: Requirements,
    conditional: ConditionalModules,
    activated: Requirements,
}

// A legacy alias satisfies a dependency but must never authenticate a Marketplace update.
fn provider_keys(manifest: &Contributions) -> Requirements {
    manifest
        .provides
        .iter()
        .map(|key| match key.strip_prefix("alias:") {
            Some(alias) => format!("plugin:{alias}"),
            None => key.clone(),
        })
        .collect()
}

type ProviderSummary = (Requirements, Requirements, ConditionalModules, usize, u64);

fn provider_summary(path: &Path) -> Result<ProviderSummary> {
    use sha2::{Digest, Sha256};
    let mut file = File::open(path)?;
    let metadata = file.metadata()?;
    ensure!(
        metadata.is_file() && metadata.len() <= super::MAX_PLUGIN_ARCHIVE,
        "Invalid dependency archive"
    );
    // The disk cache is only a search index. Selected archives are opened and
    // inspected again from private snapshots before their capabilities are used.
    let cache = if cfg!(target_os = "macos") && metadata.len() <= 32 * 1024 * 1024 {
        let mut digest = Sha256::new();
        digest.update(b"potpourri-providers-v3");
        std::io::copy(&mut (&mut file).take(metadata.len()), &mut digest)?;
        file.rewind()?;
        std::env::var_os("HOME").map(|home| {
            PathBuf::from(home)
                .join("Library/Caches/Jzedi/PotPourri/providers")
                .join(format!("{:x}.json", digest.finalize()))
        })
    } else {
        None
    };
    const LIMIT: u64 = 256 * 1024;
    if let Some(path) = &cache
        && path
            .symlink_metadata()
            .is_ok_and(|m| m.is_file() && m.len() <= LIMIT)
        && let Ok(reader) = File::open(path)
        && let Ok(summary) = serde_json::from_reader::<_, ProviderSummary>(reader.take(LIMIT))
    {
        return Ok(summary);
    }
    let (manifest, _) = crate::contributions::inspect_file(file, &Requirements::new(), false)?;
    let summary = (
        provider_keys(&manifest),
        manifest.requires.clone(),
        conditional_modules(&manifest),
        manifest.library_count,
        manifest.distribution_bytes,
    );
    if let Some(path) = cache
        && let Some(parent) = path.parent()
        && let Ok(bytes) = serde_json::to_vec(&summary)
        && bytes.len() <= LIMIT as usize
        && std::fs::create_dir_all(parent).is_ok()
        && let Ok(mut stage) = tempfile::NamedTempFile::new_in(parent)
        && stage.write_all(&bytes).is_ok()
    {
        // A read-only or concurrently replaced index must not block launch.
        drop(stage.persist(&path));
    }
    Ok(summary)
}

struct ProviderIndex {
    entries: Vec<ProviderEntry>,
    available: Requirements,
}

impl ProviderIndex {
    fn select(
        &mut self,
        provided: &Requirements,
        remaining: &Requirements,
    ) -> Result<(std::collections::BTreeSet<usize>, Requirements)> {
        for entry in &mut self.entries {
            entry.activated.clear();
        }
        // Discover the whole requested subgraph before staging any archive. A later
        // edge may request another conditional module from an already chosen provider.
        let mut wanted = remaining
            .iter()
            .cloned()
            .collect::<std::collections::BTreeSet<_>>();
        let mut expanded = std::collections::HashSet::new();
        let mut selected = std::collections::BTreeSet::new();
        while let Some(key) = wanted.pop_first() {
            if !expanded.insert(key.clone()) {
                continue;
            }
            if provided.contains(&key) || super::runtime::registered_platform_module(&key) {
                continue;
            }
            let mut matching = self.entries.iter().enumerate().filter(|(_, entry)| {
                entry.provides.contains(&key)
                    || (self.available.contains(&key)
                        && entry.conditional.contains_key(&key)
                        && entry.conditional.get(&key).is_some_and(|needs| {
                            needs.iter().all(|need| {
                                self.available.contains(need)
                                    || super::runtime::platform_module_cached(need)
                            })
                        }))
            });
            let Some((index, _)) = matching.next() else {
                continue;
            };
            ensure!(
                matching.next().is_none(),
                "Multiple installed plugins provide the same required module"
            );
            let entry = &mut self.entries[index];
            if selected.insert(index) {
                ensure!(selected.len() <= 12, "Too many plugin dependencies");
                wanted.extend(entry.requires.iter().cloned());
            }
            if !entry.provides.contains(&key)
                && let Some(needs) = entry.conditional.get(&key)
            {
                wanted.extend(needs.iter().cloned());
                entry.activated.insert(key);
            }
        }
        Ok((selected, expanded))
    }

    // Test the descriptor graph before copying archives. Explicit requests still go
    // through the strict resolver and all final checks on immutable snapshots.
    fn fits(&mut self, root: &Contributions, needed: &Requirements) -> Result<bool> {
        let own = provider_keys(root);
        let (selected, expanded) = self.select(&own, needed)?;
        let mut libraries = root.library_count;
        let mut staged = root.distribution_bytes;
        let mut bytes = 0u64;
        let mut graph = vec![(own.clone(), needed.clone())];
        let mut seen = own;
        for index in selected {
            let item = &self.entries[index];
            libraries = libraries.saturating_add(item.library_count);
            staged = staged.saturating_add(item.distribution_bytes);
            if libraries > 128 || staged > super::MAX_PLUGIN_LIBRARIES_TOTAL {
                return Ok(false);
            }
            let size = item.path.metadata()?.len();
            bytes = bytes.saturating_add(size);
            if size > 32 * 1024 * 1024 || bytes > 64 * 1024 * 1024 {
                return Ok(false);
            }
            let mut keys = item.provides.clone();
            keys.extend(item.activated.iter().cloned());
            if keys.intersection(&seen).any(|key| {
                !key.starts_with("module:")
                    || expanded.contains(key)
                    || super::runtime::registered_platform_module(key)
            }) {
                return Ok(false);
            }
            seen.extend(keys.iter().cloned());
            let mut requires = item.requires.clone();
            for key in &item.activated {
                if let Some(needs) = item.conditional.get(key) {
                    requires.extend(needs.iter().cloned());
                }
            }
            graph.push((keys, requires));
        }
        let mut modules = expanded
            .iter()
            .filter(|key| super::runtime::registered_platform_module(key))
            .cloned()
            .collect::<std::collections::BTreeSet<_>>();
        #[cfg(target_os = "macos")]
        for &(module, runtime) in super::runtime::PLATFORM_RUNTIME_EDGES {
            if expanded.contains(module) && !seen.contains(module) && !seen.contains(runtime) {
                modules.insert(runtime.to_owned());
            }
        }
        if !super::runtime::registered_budget_fits(&modules)
            || !super::runtime::fits_distribution(&modules, libraries, staged)
        {
            return Ok(false);
        }
        while !graph.is_empty() {
            let leaf = graph.iter().enumerate().position(|(index, (_, needs))| {
                graph
                    .iter()
                    .enumerate()
                    .all(|(other, (keys, _))| other == index || needs.is_disjoint(keys))
            });
            let Some(leaf) = leaf else {
                return Ok(false);
            };
            graph.swap_remove(leaf);
        }
        Ok(true)
    }

    fn read(paths: impl IntoIterator<Item = PathBuf>, root: &Contributions) -> Self {
        let mut entries = Vec::new();
        let mut available = provider_keys(root);
        for path in paths {
            if let Ok((provides, requires, conditional, library_count, distribution_bytes)) =
                provider_summary(&path)
            {
                available.extend(provides.iter().cloned());
                entries.push(ProviderEntry {
                    distribution_bytes,
                    library_count,
                    path,
                    provides,
                    requires,
                    conditional,
                    activated: Requirements::new(),
                });
            }
        }
        // Only a concrete provider can seed a chain. A cycle cannot make itself available.
        let mut waiting = std::collections::HashMap::<&str, Vec<usize>>::new();
        let mut counts = Vec::new();
        for entry in &entries {
            for (key, needs) in &entry.conditional {
                let mut missing = 0usize;
                for need in needs.iter().filter(|key| !available.contains(*key)) {
                    if !super::runtime::platform_module_cached(need) {
                        waiting.entry(need).or_default().push(counts.len());
                        missing += 1;
                    }
                }
                counts.push((key, missing));
            }
        }
        let mut ready: Vec<_> = counts
            .iter()
            .filter(|(_, count)| *count == 0)
            .map(|(key, _)| *key)
            .collect();
        while let Some(key) = ready.pop() {
            if available.insert(key.clone()) {
                for index in waiting.remove(key.as_str()).unwrap_or_default() {
                    let (next, count) = &mut counts[index];
                    *count -= 1;
                    if *count == 0 {
                        ready.push(*next);
                    }
                }
            }
        }
        Self { entries, available }
    }
}

/// Immutable copies of matching installed archives, collected before the trust prompt.
#[derive(Default)]
pub struct WindowDependencies {
    archives: Vec<(PathBuf, tempfile::NamedTempFile)>,
    unmatched_requirements: Vec<String>,
    unmatched_archive_requesters: std::collections::BTreeMap<String, Vec<usize>>,
    archive_dependency_depth: usize,
    provider_imports: Vec<Vec<usize>>,
    private_modules: std::collections::BTreeSet<String>,
    platform_modules: std::collections::BTreeSet<String>,
    available: std::collections::HashSet<String>,
}

impl WindowDependencies {
    /// Optional catalog downloads inferred from approved archives. Never add these
    /// hints to descriptor capabilities. Staging repeats ownership and digest checks.
    #[cfg(target_os = "macos")]
    pub fn inferred_library_modules(archives: &[PathBuf]) -> Result<Vec<String>> {
        ensure!(archives.len() <= 13, "Too many plugin archives");
        let work = tempfile::tempdir()?;
        let mut budget = super::MAX_PLUGIN_LIBRARIES_TOTAL;
        let mut jars = Vec::new();
        for (index, path) in archives.iter().enumerate() {
            let folder = work.path().join(index.to_string());
            std::fs::create_dir(&folder)?;
            let file = File::open(path)?;
            let metadata = file.metadata()?;
            ensure!(
                metadata.is_file() && metadata.len() <= super::MAX_PLUGIN_ARCHIVE,
                "Invalid plugin library input"
            );
            jars.extend(super::stage_libraries(
                file,
                &folder,
                &mut budget,
                128 - jars.len(),
            )?);
        }
        super::runtime::inferred_libraries(&jars)
    }

    /// Stage the exact private classpath used in the window opening frame.
    /// The caller owns the empty destination and its lifetime.
    pub fn stage_window_layout(
        &self,
        path: &Path,
        destination: &Path,
    ) -> Result<(PathBuf, Vec<PathBuf>)> {
        self.stage_layout(File::open(path)?, destination, None)
    }

    /// Use the same selected providers and file type associations as a staged action.
    pub fn stage_action_layout(
        &self,
        path: &Path,
        destination: &Path,
        file_types: &mut Vec<(String, String)>,
    ) -> Result<(PathBuf, Vec<PathBuf>)> {
        self.stage_layout(File::open(path)?, destination, Some(file_types))
    }

    fn stage_layout(
        &self,
        archive: File,
        destination: &Path,
        file_types: Option<&mut Vec<(String, String)>>,
    ) -> Result<(PathBuf, Vec<PathBuf>)> {
        let destination = destination.canonicalize()?;
        ensure!(
            destination.read_dir()?.next().is_none(),
            "Window staging destination must be empty"
        );
        let mut remaining = super::MAX_PLUGIN_LIBRARIES_TOTAL;
        let (distribution, mut jars) = stage_window_archive(archive, &destination, &mut remaining)?;
        let providers = self.stage_libraries(
            &destination,
            &mut remaining,
            &mut jars,
            |file, directory, budget, slots| {
                archive_layout::stage(file, directory, budget, slots).map(|(_, jars)| jars)
            },
        )?;
        let fallback_directory = if let Some(bindings) = file_types {
            super::action_file_types::collect_providers(
                &jars,
                &providers,
                self.available(),
                bindings,
            )?;
            destination
        } else {
            // Reserve a separate location for verified catalog archives. Plugin ZIPs and
            // provider archives are staged in independently created distribution roots.
            let fallback = destination.join("catalog-runtime");
            std::fs::create_dir(&fallback)?;
            fallback
        };
        // Keep private fallbacks after the plugin, its providers and requested modules.
        jars.extend(super::runtime::fallbacks(&fallback_directory, &jars)?);
        Ok((distribution, jars))
    }

    /// Add verified-catalog modules explicitly selected by the host for this launch.
    /// Uses the same module identities as descriptor requirements, including the `module:` prefix.
    pub fn with_platform_modules(mut self, modules: &[String]) -> Result<Self> {
        // An explicitly requested batch must fit independently of any installed
        // parent. Descriptor requirements have their own validated closure.
        ensure!(
            modules.len() <= 64
                && super::runtime::host_module_budget_fits(&modules.iter().cloned().collect()),
            "Too many requested platform modules"
        );
        for module in modules {
            ensure!(
                super::runtime::registered_platform_module(module),
                "Unregistered platform module: {module}"
            );
            ensure!(
                !self.available.contains(module) || self.platform_modules.contains(module),
                "An archive already provides the platform module {module}"
            );
            self.platform_modules.insert(module.clone());
        }
        ensure!(
            super::runtime::registered_budget_fits(&self.platform_modules),
            "Too many requested platform modules"
        );
        self.available.extend(self.platform_modules.iter().cloned());
        self.unmatched_requirements
            .retain(|key| !self.platform_modules.contains(key));
        self.unmatched_archive_requesters
            .retain(|key, _| !self.platform_modules.contains(key));
        Ok(self)
    }

    pub fn paths(&self) -> impl Iterator<Item = &Path> {
        self.archives.iter().map(|(path, _)| path.as_path())
    }

    /// Repeated content modules kept local to the archives that bundle them.
    pub fn private_modules(&self) -> impl Iterator<Item = &str> {
        self.private_modules.iter().map(String::as_str)
    }

    /// Mandatory or explicitly requested requirements without an archive provider in this plan.
    pub fn unmatched_requirements(&self) -> &[String] {
        &self.unmatched_requirements
    }

    /// Indices in `paths()` of selected archive descriptors that require the unresolved key.
    /// The root and elected optional requirements are available in the caller's root manifest.
    pub fn unmatched_requirement_archive_indices(&self, requirement: &str) -> &[usize] {
        self.unmatched_archive_requesters
            .get(requirement)
            .map_or(&[], Vec::as_slice)
    }

    /// Longest resolved root-to-provider path through selected plugin archives.
    /// If there are unmatched requirements, this is the depth of the resolved subset only.
    /// Intra-archive and platform runtime module edges are excluded.
    pub fn archive_dependency_depth(&self) -> usize {
        self.archive_dependency_depth
    }

    /// Only catalog-backed dependencies selected by this launch, including transitive ones.
    /// A host can show the exact list for consent and check the cache before staging any jars.
    pub fn platform_modules(&self) -> impl Iterator<Item = &str> {
        self.platform_modules.iter().map(String::as_str)
    }

    /// Validate the complete descriptor identity, not a package prefix or a version range.
    pub fn registered_platform_module(requirement: &str) -> bool {
        super::runtime::registered_platform_module(requirement)
    }

    /// Return optional catalog entries without enabling them or fetching artifacts.
    /// Required, bundled and unregistered descriptor identities are excluded.
    pub fn optional_platform_modules(root: &crate::contributions::Contributions) -> Vec<String> {
        let mut modules: Vec<_> = Self::optional_requirements(root)
            .into_iter()
            .filter(|key| Self::registered_platform_module(key))
            .map(str::to_owned)
            .collect();
        modules.sort();
        modules
    }

    /// Discover contributions with the providers already copied into this plan.
    pub fn inspect(&self, archive: &Path) -> Result<crate::contributions::Contributions> {
        crate::contributions::inspect_with_available(archive, &self.available)
    }

    /// Inspect run declarations with the resolved provider graph, without starting a worker.
    pub fn inspect_inventory(&self, archive: &Path) -> Result<crate::contributions::Contributions> {
        crate::contributions::inspect_inventory_with_available(archive, &self.available)
    }

    pub(super) fn available(&self) -> &std::collections::HashSet<String> {
        &self.available
    }

    pub(super) fn stage_libraries(
        &self,
        directory: &Path,
        budget: &mut u64,
        jars: &mut Vec<PathBuf>,
        stage: impl Fn(std::fs::File, &Path, &mut u64, usize) -> Result<Vec<PathBuf>>,
    ) -> Result<Vec<std::ops::Range<usize>>> {
        let mut providers = Vec::with_capacity(self.archives.len());
        for (index, (_, snapshot)) in self.archives.iter().enumerate() {
            let destination = directory.join(format!("dependency-{index}"));
            std::fs::create_dir(&destination)?;
            let start = jars.len();
            jars.extend(stage(
                snapshot.reopen()?,
                &destination,
                budget,
                128 - jars.len(),
            )?);
            let imports = self
                .provider_imports
                .get(index)
                .context("Missing provider graph")?;
            let mut links = File::create_new(destination.join(".potpourri-links"))?;
            for dependency in imports {
                writeln!(links, "{dependency}")?;
            }
            providers.push(start..jars.len());
        }
        jars.extend(super::runtime::stage_platform_modules(
            directory,
            128usize.saturating_sub(jars.len()),
            budget,
            &self.platform_modules,
        )?);
        Ok(providers)
    }

    pub fn resolve(
        root: &crate::contributions::Contributions,
        candidates: Vec<std::path::PathBuf>,
    ) -> Result<Self> {
        Self::resolve_requirements(root, candidates, root.requires.clone())
    }

    /// Optional descriptor requirements with an archive candidate or a complete local runtime set.
    pub fn available_optional_requirements(
        root: &crate::contributions::Contributions,
        candidates: &[std::path::PathBuf],
    ) -> Vec<String> {
        let declared = Self::optional_requirements(root);
        if declared.is_empty() {
            return Vec::new();
        }
        let mut available = declared
            .iter()
            .copied()
            .filter(|key| super::runtime::platform_module_cached(key))
            .map(str::to_owned)
            .collect::<std::collections::BTreeSet<_>>();
        let mut paths = candidates.to_vec();
        paths.sort();
        paths.dedup();
        let mut catalog = ProviderIndex::read(
            paths.into_iter().filter(|path| {
                path.metadata()
                    .is_ok_and(|m| m.is_file() && m.len() <= 32 * 1024 * 1024)
            }),
            root,
        );
        available.extend(
            declared
                .into_iter()
                .filter(|key| catalog.available.contains(*key))
                .map(str::to_owned),
        );
        let mut needed = root.requires.clone();
        needed.extend(available.iter().cloned());
        if catalog.fits(root, &needed).unwrap_or(false) {
            return available.into_iter().collect();
        }
        // Keep mandatory dependencies and add feasible optional branches in a
        // deterministic order. Never let an optional cycle disable the root.
        let mut chosen = root.requires.clone();
        available
            .into_iter()
            .filter(|key| {
                chosen.insert(key.clone());
                if catalog.fits(root, &chosen).unwrap_or(false) {
                    return true;
                }
                chosen.remove(key);
                false
            })
            .collect()
    }

    /// Resolve the mandatory graph plus the optional requirements selected by the caller.
    pub fn resolve_with_optional(
        root: &crate::contributions::Contributions,
        candidates: Vec<std::path::PathBuf>,
        selected: &[String],
    ) -> Result<Self> {
        let declared = Self::optional_requirements(root);
        ensure!(
            selected.iter().all(|key| declared.contains(key.as_str())),
            "Optional requirements must come from the plugin descriptor"
        );
        let requirements = root.requires.iter().chain(selected).cloned().collect();
        Self::resolve_requirements(root, candidates, requirements)
    }

    fn optional_requirements(
        root: &crate::contributions::Contributions,
    ) -> std::collections::HashSet<&str> {
        root.optional_dependencies
            .iter()
            .map(|dependency| dependency.requirement.as_str())
            .chain(
                root.optional_module_requirements
                    .values()
                    .flatten()
                    .map(String::as_str),
            )
            .filter(|key| !root.provides.contains(*key) && !root.requires.contains(*key))
            .collect()
    }

    fn resolve_platform_requirements(
        &mut self,
        remaining: &mut std::collections::HashSet<String>,
        provided: &mut std::collections::HashSet<String>,
    ) -> Result<()> {
        remaining.retain(|key| {
            if !super::runtime::registered_platform_module(key) {
                return true;
            }
            self.platform_modules.insert(key.clone());
            provided.insert(key.clone());
            false
        });
        ensure!(
            super::runtime::registered_budget_fits(&self.platform_modules),
            "Too many requested platform modules"
        );
        Ok(())
    }

    fn resolve_requirements(
        root: &crate::contributions::Contributions,
        candidates: Vec<std::path::PathBuf>,
        mut remaining: std::collections::HashSet<String>,
    ) -> Result<Self> {
        let mut result = Self::default();
        if remaining.is_empty() {
            return Ok(result);
        }
        let mut provided = provider_keys(root);
        remaining.retain(|key| !provided.contains(key));
        result.resolve_platform_requirements(&mut remaining, &mut provided)?;
        let mut graph = vec![(provider_keys(root), remaining.clone(), 0usize)];
        let mut candidates = candidates;
        candidates.sort();
        candidates.dedup();
        let mut catalog = ProviderIndex::read(candidates, root);
        let mut total = 0;
        let (mut selected, expanded) = catalog.select(&provided, &remaining)?;
        let mut optional_imports = Vec::<Requirements>::new();
        while !selected.is_empty() {
            let index = selected
                .iter()
                .copied()
                .find(|index| {
                    let entry = &catalog.entries[*index];
                    !entry.provides.is_disjoint(&remaining)
                        || !entry.activated.is_disjoint(&remaining)
                })
                .context("Disconnected plugin dependency plan")?;
            selected.remove(&index);
            let entry = &catalog.entries[index];
            let path = entry.path.clone();
            let mut keys = entry.provides.clone();
            keys.extend(entry.activated.iter().cloned());
            // Independently selected archives can each bundle the same content module.
            // Never merge their plugin IDs, shadow host modules, or elect an arbitrary
            // provider for an explicitly requested ambiguous capability.
            for key in keys.intersection(&provided) {
                ensure!(
                    key.starts_with("module:")
                        && !result.platform_modules.contains(key)
                        && !expanded.contains(key),
                    "Conflicting plugin modules in {}: {key}",
                    path.display()
                );
                result.private_modules.insert(key.clone());
            }
            ensure!(result.archives.len() < 12, "Too many plugin dependencies");
            let mut snapshot = tempfile::NamedTempFile::new()?;
            let file = std::fs::File::open(&path)?;
            ensure!(file.metadata()?.is_file(), "Expected a dependency archive");
            let size = std::io::copy(&mut file.take(32 * 1024 * 1024 + 1), &mut snapshot)?;
            total += size;
            ensure!(
                size <= 32 * 1024 * 1024 && total <= 64 * 1024 * 1024,
                "Plugin dependencies exceed size limit"
            );
            let mut manifest = inspect(snapshot.path())?;
            ensure!(
                provider_keys(&manifest) == entry.provides
                    && manifest.requires == entry.requires
                    && conditional_modules(&manifest) == entry.conditional,
                "Plugin dependency changed during inspection"
            );
            for key in &entry.activated {
                if let Some(needs) = entry.conditional.get(key) {
                    manifest.requires.extend(needs.iter().cloned());
                }
            }
            provided.extend(keys.iter().cloned());
            remaining.extend(manifest.requires.iter().cloned());
            optional_imports.push(
                Self::optional_requirements(&manifest)
                    .into_iter()
                    .map(str::to_owned)
                    .collect(),
            );
            graph.push((keys, manifest.requires, 0));
            remaining.retain(|key| !provided.contains(key));
            result.resolve_platform_requirements(&mut remaining, &mut provided)?;
            result.archives.push((path, snapshot));
        }
        for (index, (_, requires, _)) in graph.iter().skip(1).enumerate() {
            let imports = graph
                .iter()
                .skip(1)
                .enumerate()
                .filter_map(|(other, (keys, _, _))| {
                    (index != other && !requires.is_disjoint(keys)).then_some(other)
                })
                .collect();
            result.provider_imports.push(imports);
        }
        // Optional imports can only reference selected providers. Install mandatory edges
        // first so an optional back edge can never invalidate the required graph.
        for (source, optional) in optional_imports.iter().enumerate() {
            for (target, (keys, _, _)) in graph.iter().skip(1).enumerate() {
                if source == target
                    || result.provider_imports[source].contains(&target)
                    || !optional
                        .intersection(keys)
                        .any(|key| !result.private_modules.contains(key))
                {
                    continue;
                }
                let mut pending = vec![target];
                let mut reachable = std::collections::HashSet::new();
                while let Some(node) = pending.pop() {
                    if reachable.insert(node) {
                        pending.extend(result.provider_imports[node].iter().copied());
                    }
                }
                if !reachable.contains(&source) {
                    result.provider_imports[source].push(target);
                }
            }
        }
        // The graph uses the immutable provider manifests and follows archive order.
        // Capture the direct requester for each transitive gap before the depth pass consumes it.
        for (index, (_, requires, _)) in graph.iter().skip(1).enumerate() {
            for requirement in requires.intersection(&remaining) {
                result
                    .unmatched_archive_requesters
                    .entry(requirement.clone())
                    .or_default()
                    .push(index);
            }
        }
        // Checking the selected archive graph preserves classpath precedence.
        while !graph.is_empty() {
            let Some(leaf) = graph
                .iter()
                .enumerate()
                .find_map(|(index, (_, requires, _))| {
                    graph
                        .iter()
                        .enumerate()
                        .all(|(other, (provides, _, _))| {
                            index == other || requires.is_disjoint(provides)
                        })
                        .then_some(index)
                })
            else {
                let mut cycle: Vec<_> = graph
                    .iter()
                    .flat_map(|(provides, _, _)| provides.iter())
                    .collect();
                cycle.sort_unstable();
                let cycle = cycle
                    .into_iter()
                    .map(String::as_str)
                    .collect::<Vec<_>>()
                    .join(", ");
                bail!("Circular plugin archive dependencies among {cycle}");
            };
            let (provides, _, depth) = graph.swap_remove(leaf);
            result.archive_dependency_depth = result.archive_dependency_depth.max(depth);
            for (_, requires, dependant_depth) in &mut graph {
                if !requires.is_disjoint(&provides) {
                    *dependant_depth = (*dependant_depth).max(depth + 1);
                }
            }
        }
        #[cfg(target_os = "macos")]
        {
            // Only fill missing runtime edges after selecting all user archives.
            for &(module, runtime) in super::runtime::PLATFORM_RUNTIME_EDGES {
                if remaining.contains(module) && !provided.contains(runtime) {
                    remaining.insert(runtime.to_owned());
                }
            }
            result.resolve_platform_requirements(&mut remaining, &mut provided)?;
        }
        result.available = provided
            .difference(&provider_keys(root))
            .filter(|key| !result.private_modules.contains(*key))
            .cloned()
            .collect();
        result
            .unmatched_archive_requesters
            .retain(|key, _| remaining.contains(key));
        result.unmatched_requirements.extend(remaining);
        result.unmatched_requirements.sort_unstable();
        Ok(result)
    }
}

/// An owned archive snapshot and the declarations shown for this launch.
/// The caller can inspect the plan while asking for consent. Opening consumes it.
pub struct WindowPlan {
    archive: File,
    manifest: Contributions,
    dependencies: WindowDependencies,
    descriptors: Option<crate::contributions::WindowDescriptors>,
    frontend_inventory: bool,
    source: PathBuf,
}

impl WindowPlan {
    /// Keep a private handle across the picker and consent prompts. Changing or
    /// removing the original pathname cannot change the approved bytes.
    pub fn read(path: &Path, dependencies: WindowDependencies) -> Result<Self> {
        Self::read_impl(path, dependencies, false)
    }

    fn read_impl(
        path: &Path,
        dependencies: WindowDependencies,
        frontend_inventory: bool,
    ) -> Result<Self> {
        let file = File::open(path)?;
        let info = file.metadata()?;
        ensure!(info.is_file(), "Select a JAR or ZIP");
        let limit = super::MAX_PLUGIN_ARCHIVE;
        ensure!(
            info.len() <= limit,
            "Plugin archive exceeds {} MiB",
            limit / (1024 * 1024)
        );
        let mut archive = tempfile::tempfile()?;
        super::copy_bounded(file, &mut archive, limit)?;
        let (manifest, descriptors) =
            Self::inspect(&mut archive, &dependencies, frontend_inventory)?;
        Ok(Self {
            archive,
            manifest,
            dependencies,
            descriptors,
            frontend_inventory,
            source: path.to_owned(),
        })
    }

    fn inspect(
        archive: &mut File,
        dependencies: &WindowDependencies,
        frontend_inventory: bool,
    ) -> Result<(
        Contributions,
        Option<crate::contributions::WindowDescriptors>,
    )> {
        // Duplicated file handles share an offset. Each reader starts at byte zero.
        archive.rewind()?;
        crate::contributions::inspect_file(
            archive.try_clone()?,
            dependencies.available(),
            frontend_inventory,
        )
    }

    /// Re-evaluate conditional declarations only if the set of available
    /// providers changed. The actual dependency snapshots are always replaced.
    pub fn with_dependencies(mut self, dependencies: WindowDependencies) -> Result<Self> {
        let descriptors = self.descriptors.take();
        if self.dependencies.available() != dependencies.available() {
            self.manifest = match descriptors {
                Some(saved) => saved.resolve(dependencies.available())?,
                None => Self::inspect(&mut self.archive, &dependencies, self.frontend_inventory)?.0,
            };
        }
        self.dependencies = dependencies;
        Ok(self)
    }

    pub fn manifest(&self) -> &Contributions {
        &self.manifest
    }

    pub fn dependencies(&self) -> &WindowDependencies {
        &self.dependencies
    }

    /// The caller must obtain consent for this plan, mode and project root.
    pub fn open(
        self,
        spec: &WindowSpec,
        project: &str,
        root: Option<&Path>,
        mode: WindowMode,
    ) -> Result<Session> {
        Session::open_plan(self, spec, project, root, mode)
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum WindowMode {
    Dedicated,
    Shared,
    DedicatedWithCommands,
    /// The archive was accepted at installation. All such plugins use one process,
    /// except one that already made it fail.
    Installed,
}

impl Session {
    /// Start a dedicated JVM. The host must obtain consent for this archive.
    pub fn open(path: &Path, spec: &WindowSpec, project: &str) -> Result<Self> {
        Self::open_with_dependencies(
            path,
            spec,
            project,
            WindowMode::Dedicated,
            WindowDependencies::default(),
        )
    }
    /// Reuse a process across explicitly trusted windows. Class loaders are not a sandbox.
    pub fn open_shared(path: &Path, spec: &WindowSpec, project: &str) -> Result<Self> {
        Self::open_with_dependencies(
            path,
            spec,
            project,
            WindowMode::Shared,
            WindowDependencies::default(),
        )
    }
    /// The caller must obtain consent for the main archive and every dependency path.
    pub fn open_with_dependencies(
        path: &Path,
        spec: &WindowSpec,
        project: &str,
        mode: WindowMode,
        dependencies: WindowDependencies,
    ) -> Result<Self> {
        Self::open_with_project_root(path, spec, project, None, mode, dependencies)
    }

    /// The caller must also obtain consent to provide this local project root.
    pub fn open_with_project_root(
        path: &Path,
        spec: &WindowSpec,
        project: &str,
        root: Option<&Path>,
        mode: WindowMode,
        dependencies: WindowDependencies,
    ) -> Result<Self> {
        ensure!(!STOPPING.load(Ordering::Acquire), "Window manager stopped");
        WindowPlan::read(path, dependencies)?.open(spec, project, root, mode)
    }

    fn open_plan(
        plan: WindowPlan,
        spec: &WindowSpec,
        project: &str,
        root: Option<&Path>,
        mode: WindowMode,
    ) -> Result<Self> {
        ensure!(!STOPPING.load(Ordering::Acquire), "Window manager stopped");
        let common = mode == WindowMode::Installed && !quarantined(&plan.source);
        let sender = if common {
            INSTALLED
                .lock()
                .unwrap_or_else(|error| error.into_inner())
                .get_or_insert_with(|| worker_pool(IDLE, WorkerProfile::Installed))
                .clone()
        } else if mode == WindowMode::Shared {
            let shared = &SHARED;
            #[cfg(target_os = "macos")]
            let shared = if uses_service_pool(spec) {
                &SHARED_SERVICES
            } else {
                shared
            };
            shared
                .get_or_init(|| pool(shared_idle_timeout(spec)))
                .clone()
        } else {
            let profile = if mode == WindowMode::Dedicated {
                WorkerProfile::Restricted
            } else {
                WorkerProfile::Commands
            };
            worker_pool(Duration::ZERO, profile)
        };
        Self::start(plan, spec, project, root, sender, common)
    }

    fn start(
        plan: WindowPlan,
        spec: &WindowSpec,
        project: &str,
        root: Option<&Path>,
        sender: WindowSender,
        common: bool,
    ) -> Result<Self> {
        ensure!(!HOST.is_empty(), "Rebuild with JDK 17+");
        let WindowPlan {
            mut archive,
            manifest,
            dependencies,
            descriptors,
            source,
            ..
        } = plan;
        drop(descriptors);
        ensure!(
            project.len() < 4096 && !spec.factory.is_empty() && manifest.windows.contains(spec),
            "Missing window factory"
        );
        let directory = tempfile::tempdir()?;
        let mut header = vec![];
        string(&mut header, &spec.factory);
        string(&mut header, project);
        if let Some(root) = root {
            ensure!(root.is_absolute(), "The project root must be absolute");
            let root = root.to_str().context("Invalid project root")?;
            ensure!(root.len() <= 4096, "The project root is too long");
            string(&mut header, root);
        } else {
            string(&mut header, "");
        }
        string(&mut header, &spec.id);
        for group in [&spec.services, &spec.servers] {
            header.extend((group.len() as u32).to_be_bytes());
            for provider in group {
                string(&mut header, provider);
            }
        }
        header.extend((spec.extensions.len() as u32).to_be_bytes());
        for (key, class) in &spec.extensions {
            string(&mut header, key);
            string(&mut header, class);
        }
        let generation = root
            .and_then(|root| root.canonicalize().ok())
            .zip(
                manifest
                    .provides
                    .iter()
                    .find_map(|capability| capability.strip_prefix("plugin:")),
            )
            .map(|(project, plugin)| {
                generation::acquire(
                    generation::Identity {
                        project,
                        plugin: plugin.to_owned(),
                    },
                    &mut archive,
                )
            })
            .transpose()?;
        let (distribution, jars) = dependencies.stage_layout(archive, directory.path(), None)?;
        let distribution = distribution.to_str().context("Invalid plugin root")?;
        ensure!(distribution.len() <= 4096, "The plugin root is too long");
        string(&mut header, distribution);
        header.extend((jars.len() as u32).to_be_bytes());
        for name in jars {
            string(&mut header, name.to_str().context("Invalid plugin path")?);
        }
        let closing = generation
            .as_ref()
            .map_or_else(Arc::default, generation::Lease::closing_flag);
        let resources = WindowResources {
            installed: common.then_some(source),
            services: uses_service_pool(spec),
            closing: closing.clone(),
            _directory: directory,
            _generation: generation,
        };
        let mut session = Self {
            sender,
            id: NEXT.fetch_add(1, std::sync::atomic::Ordering::Relaxed),
            pid: 0,
            closing,
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 0,
        };
        session.exchange(OPEN_WINDOW_WITH_LAYOUT, header, Some(resources))?;
        Ok(session)
    }
    pub fn control_frame(&self) -> (u64, u64) {
        (self.id, self.frame)
    }

    /// Identity of an editable field in the current modal instance, when the worker supports it.
    pub fn modal_field_id(&self, index: usize) -> Option<std::num::NonZeroU64> {
        self.modal_field_ids.get(&index).copied()
    }

    /// Consume an editor activation once per session, even across intervening modal frames.
    /// The returned index counts tab headings in the full projection.
    pub fn take_editor_selection(&mut self) -> Option<usize> {
        let selection = self.editor_selection.as_ref()?;
        if self
            .handled_editor_selection
            .is_some_and(|handled| handled >= selection.revision)
        {
            return None;
        }
        self.handled_editor_selection = Some(selection.revision);
        Some(selection.tab)
    }

    /// Consume the text offered by the most recent projected frame, at most once.
    pub fn take_clipboard_text(&mut self) -> Option<String> {
        let text = self.clipboard_text.take();
        text.filter(|_| !self.closing.load(Ordering::Acquire))
    }

    pub fn process_id(&self) -> u32 {
        self.pid
    }
    fn exchange(
        &mut self,
        event: i32,
        header: Vec<u8>,
        resources: Option<WindowResources>,
    ) -> Result<()> {
        self.clipboard_text = None;
        self.settings_choice = None;
        self.ensure_live_menu(event)?;
        let reply = request_window(
            &self.sender,
            Request {
                id: self.id,
                event,
                header,
                resources,
                reply: None,
            },
        );
        let live_menu = self.ensure_live_menu(event);
        let reply = reply?;
        live_menu?;
        let (pid, window, delivery) = match reply {
            Reply::Window(pid, window) => (pid, window, None),
            Reply::Opened(pid, window, delivery) => (pid, window, Some(delivery)),
            _ => bail!("Invalid window response"),
        };
        self.pid = pid;
        if let Some(mut delivery) = delivery {
            delivery.claim();
        }
        self.controls = window.controls;
        let closing = self.closing.load(Ordering::Acquire);
        self.service_menu_snapshot = window.menu.filter(|_| !closing);
        self.editor_selection = window.editor_selection;
        self.editor_tab_ids = window.editor_tab_ids;
        self.modal_field_ids = window.modal_field_ids;
        self.clipboard_text = window.clipboard_text.filter(|_| !closing);
        self.settings_choice = window
            .settings_choice
            .filter(|_| !closing)
            .map(|(token, title)| SettingsFilePrompt {
                window: self.id,
                token,
                title,
            });
        self.projected_tables = window.projected_tables;
        self.frame = self.frame.wrapping_add(1);
        Ok(())
    }
    fn ensure_live_menu(&mut self, event: i32) -> Result<()> {
        let closing = self.closing.load(Ordering::Acquire);
        if closing {
            self.service_menu_snapshot = None;
        }
        ensure_service_menu_is_live(event, closing)
    }

    /// Editor tab identities keyed by the tab header's index in controls.
    pub fn editor_tab_ids(&self) -> &std::collections::BTreeMap<usize, std::num::NonZeroU64> {
        &self.editor_tab_ids
    }

    pub fn projected_tables(&self) -> &[ProjectedTable] {
        &self.projected_tables
    }

    pub fn table_action(
        &mut self,
        frame: (u64, u64),
        token: u64,
        action: TableAction,
    ) -> Result<()> {
        ensure!(frame == self.control_frame(), "The table frame changed");
        let command = self
            .projected_tables
            .iter()
            .find(|table| table.token == token)
            .and_then(|table| table.command(action))
            .context("Unavailable table action")?;
        let mut header = token.to_be_bytes().to_vec();
        header.extend(command.to_be_bytes());
        self.exchange(TABLE_ACTION, header, None)
    }

    pub fn service_action(&mut self, index: usize, activate: bool) -> Result<()> {
        self.dispatch_service_row(index, if activate { 1024 } else { 512 })
    }

    pub fn service_menu(&mut self, index: usize) -> Result<()> {
        if self.native_menu_capable.is_none() {
            self.ensure_live_menu(PROBE_SERVICE_MENU)?;
            let reply = request_window(
                &self.sender,
                Request {
                    id: self.id,
                    event: PROBE_SERVICE_MENU,
                    header: Vec::new(),
                    resources: None,
                    reply: None,
                },
            )?;
            let Reply::ServiceMenuCapability(capable) = reply else {
                bail!("Missing service menu capability");
            };
            self.native_menu_capable = Some(capable);
        }
        let offset = if self.native_menu_capable == Some(true) {
            NATIVE_SERVICE_MENU_BASE
        } else {
            LEGACY_SERVICE_MENU_BASE
        };
        self.dispatch_service_row(index, offset)
    }

    pub fn finish_service_menu(&mut self, token: u64, command: Option<u32>) -> Result<()> {
        let menu = self
            .service_menu_snapshot
            .as_ref()
            .filter(|menu| self.native_menu_capable == Some(true) && menu.token == token)
            .context("The service menu has expired")?;
        if let Some(command) = command {
            ensure!(
                menu.allows_command(command),
                "The service menu command is unavailable"
            );
        }
        let mut header = token.to_be_bytes().to_vec();
        if let Some(command) = command {
            header.extend(command.to_be_bytes());
        }
        let event = if command.is_some() {
            INVOKE_SERVICE_MENU
        } else {
            DISMISS_SERVICE_MENU
        };
        self.exchange(event, header, None)
    }

    fn dispatch_service_row(&mut self, index: usize, offset: i32) -> Result<()> {
        ensure!(
            self.controls
                .iter()
                .any(|c| matches!(c, Control::Service(ServiceRow {
            index: Some(i), role: ServiceRole::Branch | ServiceRole::Item, ..
        }) if *i == index)),
            "Unavailable service"
        );
        self.exchange(index as i32 + offset, vec![], None)
    }

    /// Replaces the read-only editor context in this window. The worker keeps it
    /// until the editor is closed, replaced, or the window ends.
    pub fn attach_editor(&mut self, snapshot: &Snapshot) -> Result<()> {
        ensure!(
            snapshot.data.len() <= 128 * 1024,
            "The editor snapshot exceeds the 128 KiB tool window limit"
        );
        let mut header = Vec::with_capacity(4 + snapshot.data.len());
        header.extend_from_slice(&(snapshot.data.len() as u32).to_be_bytes());
        header.extend_from_slice(&snapshot.data);
        self.exchange(-6, header, None)
    }

    /// Replaces this window's read-only list of changed files. Supply paths
    /// relative to the trusted project root used to open the window.
    pub fn set_changed_files(&mut self, paths: &[std::path::PathBuf]) -> Result<()> {
        ensure!(paths.len() <= 1024, "Too many changed files for the window");
        let mut header = vec![0; 4];
        header.extend_from_slice(&(paths.len() as u32).to_be_bytes());
        for path in paths {
            let path_text = path.to_str().context("Invalid changed-file path")?;
            ensure!(
                !path_text.is_empty()
                    && path_text.len() <= 4096
                    && path
                        .components()
                        .all(|component| matches!(component, std::path::Component::Normal(_))),
                "Changed-file paths must be relative to the window project root"
            );
            string(&mut header, path_text);
            ensure!(
                header.len() - 4 <= 128 * 1024,
                "The changed-file snapshot exceeds the 128 KiB tool window limit"
            );
        }
        let length = (header.len() - 4) as u32;
        header[..4].copy_from_slice(&length.to_be_bytes());
        self.exchange(-7, header, None)
    }

    /// Queue a presentation change before the next snapshot, input or close.
    /// This leaves the window, project and background services open.
    pub fn set_projected(&self, projected: bool) {
        let event = if projected {
            RESTORE_WINDOW_PROJECTION
        } else {
            PARK_WINDOW_PROJECTION
        };
        let _ = self.sender.send(WindowCommand::Dispatch(Request {
            id: self.id,
            event,
            header: Vec::new(),
            resources: None,
            reply: None,
        }));
    }

    pub fn watcher(&self) -> WindowWatcher {
        WindowWatcher {
            id: self.id,
            sender: self.sender.clone(),
            closing: self.closing.clone(),
        }
    }

    /// Enable prompts only for a native client that can supply an explicitly confirmed local file.
    pub fn enable_settings_file_chooser(&mut self) -> Result<()> {
        self.exchange(ENABLE_SETTINGS_CHOICE, Vec::new(), None)
    }

    pub fn settings_file_prompt(&self) -> Option<&SettingsFilePrompt> {
        self.settings_choice
            .as_ref()
            .filter(|_| !self.closing.load(Ordering::Acquire))
    }

    /// Send only the exact path returned by the native chooser. None cancels the offered prompt.
    pub fn finish_settings_file_prompt(
        &mut self,
        prompt: &SettingsFilePrompt,
        confirmed: Option<&Path>,
    ) -> Result<()> {
        ensure!(
            self.settings_file_prompt()
                .is_some_and(|offered| offered == prompt),
            "The settings file prompt has expired"
        );
        let value = match confirmed {
            Some(path) => {
                let value = path
                    .to_str()
                    .context("Unsupported dictionary path encoding")?;
                ensure!(
                    path.is_absolute()
                        && value.len() <= 4096
                        && !value.contains(['\0', '\r', '\n']),
                    "Invalid confirmed dictionary path"
                );
                value
            }
            None => "",
        };
        let mut header = prompt.token.to_be_bytes().to_vec();
        string(&mut header, value);
        self.exchange(FINISH_SETTINGS_CHOICE, header, None)
    }

    pub fn snapshot(&mut self) -> Result<()> {
        self.exchange(-3, vec![], None)
    }

    pub fn set_text(&mut self, index: usize, value: &str) -> Result<()> {
        ensure!(
            self.controls.iter().any(|control| matches!(control,
                Control::TextField { index: field, enabled: true, .. } if *field == index
            )),
            "Unavailable text field"
        );
        ensure!(
            value.len() <= 4096 && !value.contains(['\0', '\r', '\n']),
            "Expected a single-line text field value (maximum 4096 bytes)"
        );
        let mut header = Vec::with_capacity(4 + value.len());
        header.extend_from_slice(&(value.len() as u32).to_be_bytes());
        header.extend_from_slice(value.as_bytes());
        self.exchange(index as i32 + 1536, header, None)
    }

    pub fn click(&mut self, index: usize) -> Result<()> {
        ensure!(
            self.controls.iter().any(
                |c| matches!(c,Control::Button { index: i, enabled: true, .. }
                    | Control::Toggle { index: i, enabled: true, .. }
                    | Control::Service(ServiceRow { index: Some(i), .. })
                    | Control::Progress(WindowProgress {
                        cancel: Some(ProgressCancel { index: i, .. }), ..
                    }) if *i == index)
            ),
            "Unavailable button"
        );
        self.exchange(index as i32, vec![], None)
    }
}
/// Checks for changes without rebuilding controls or keeping the Java window open.
pub struct WindowWatcher {
    id: u64,
    sender: WindowSender,
    closing: Arc<AtomicBool>,
}

impl WindowWatcher {
    /// Mark a window for retirement while it is still processing an input.
    /// This does not wait for Java or acquire the manager lock.
    pub fn mark_closing(&self) {
        self.closing.store(true, Ordering::Release);
    }

    pub fn is_for(&self, session: &Session) -> bool {
        self.id == session.id
    }

    pub fn changes_pending(&self) -> Result<bool> {
        self.poll_changes(-4)
    }

    /// Check for a changed Services model or worker error while a popup is open.
    /// Content-only updates, such as more console output, leave the popup alone.
    pub fn service_menu_changes_pending(&self) -> Result<bool> {
        self.poll_changes(SERVICE_MENU_CHANGES_PENDING)
    }

    fn poll_changes(&self, event: i32) -> Result<bool> {
        let reply = request_window(
            &self.sender,
            Request {
                id: self.id,
                event,
                header: vec![],
                resources: None,
                reply: None,
            },
        )?;
        let Reply::ChangesPending(pending) = reply else {
            bail!("Invalid window change response");
        };
        Ok(pending)
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        self.closing.store(true, Ordering::Release);
        if self.pid != 0 {
            drop(
                self.sender
                    .send(WindowCommand::Dispatch(close_request(self.id))),
            );
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn task_progress_keeps_cancel_indices_distinct_from_labels_and_tabs() {
        let mut frame = Vec::new();
        for (kind, text) in [
            (0, "Details"),
            (5, "Refresh"),
            (0, "Log"),
            (TASK_PROGRESS_RECORD, "\0\0Deploy\0Waiting\0First\0"),
            (
                TASK_PROGRESS_RECORD,
                "\x01\x32Deploy\0Waiting\0Second\0Cancel Deploy",
            ),
            (TASK_PROGRESS_RECORD, "\x02\0Deploy\0Waiting\0Third\0"),
            (5, "Close"),
        ] {
            frame.push(kind);
            frame.extend_from_slice(&(text.len() as u32).to_be_bytes());
            frame.extend_from_slice(text.as_bytes());
        }
        frame.push(255);
        let received = receive(&mut frame.as_slice()).unwrap();
        assert!(matches!(
            received.controls.as_slice(),
            [
                Control::Tab(_),
                Control::Button { index: 0, .. },
                Control::Tab(_),
                Control::Progress(WindowProgress {
                    state: ProgressState::Running(None),
                    cancel: None,
                    ..
                }),
                Control::Progress(WindowProgress {
                    state: ProgressState::Running(Some(50)),
                    cancel: Some(ProgressCancel { index: 1, .. }),
                    ..
                }),
                Control::Progress(WindowProgress {
                    state: ProgressState::Cancelling,
                    cancel: None,
                    ..
                }),
                Control::Button { index: 2, .. },
            ]
        ));
    }

    #[test]
    fn malformed_task_progress_cannot_allocate_a_cancel_target() {
        for invalid in [
            "\x01\x65Title\0Text\0Detail\0Cancel",
            "\x02\0Title\0Text\0Detail\0Cancel",
            "\0\x01Title\0Text\0Detail\0",
            "\0\0Title\0Text",
            "\0\0Title\0Text\0Detail\0\0",
        ] {
            let mut index = 7;
            assert!(receive_progress(invalid, &mut index).is_err());
            assert_eq!(index, 7);
        }
    }

    #[cfg(target_os = "macos")]
    #[test]
    fn only_the_private_loopback_fixture_opts_into_ipv4() {
        use std::ffi::OsStr;

        for value in [None, Some(""), Some("0"), Some("1 -Dextra=true"), Some("1")] {
            let mut command = Command::new("java");
            configure_qa_loopback(&mut command, value.map(OsStr::new));
            let args = command.get_args().collect::<Vec<_>>();
            if value == Some("1") {
                assert_eq!(args, [OsStr::new("-Djava.net.preferIPv4Stack=true")]);
            } else {
                assert!(args.is_empty());
            }
            assert!(command.get_envs().any(|(key, value)| {
                key == OsStr::new("POTPOURRI_QA_LOOPBACK_IPV4") && value.is_none()
            }));
        }
    }

    #[test]
    fn editor_selection_marks_one_specific_homonymous_tab() {
        fn frame(items: &[(u8, &str)]) -> Vec<u8> {
            let mut wire = Vec::new();
            for (kind, text) in items {
                wire.push(*kind);
                wire.extend_from_slice(&(text.len() as u32).to_be_bytes());
                wire.extend_from_slice(text.as_bytes());
            }
            wire.push(255);
            wire
        }
        let legacy = frame(&[(0, "Services"), (0, "Log"), (0, "Log")]);
        assert!(
            receive(&mut legacy.as_slice())
                .unwrap()
                .editor_selection
                .is_none()
        );

        let wire = frame(&[(0, "Services"), (0, "Log"), (22, "4"), (0, "Log")]);
        let result = receive(&mut wire.as_slice()).unwrap();
        let selection = result.editor_selection.unwrap();
        assert_eq!(selection.tab, 1);
        assert_eq!(selection.revision.get(), 4);
        assert_eq!(
            result.controls,
            receive(&mut legacy.as_slice()).unwrap().controls
        );

        for items in [
            vec![(22, "2"), (0, "Log")],
            vec![(0, "Log"), (1, "Other control"), (22, "2")],
            vec![(0, "Log"), (22, "0")],
            vec![(0, "Log"), (22, "2"), (0, "Log"), (22, "3")],
        ] {
            assert!(receive(&mut frame(&items).as_slice()).is_err());
        }
    }

    #[test]
    fn editor_selection_is_consumed_per_session_and_survives_modal_boundaries() {
        let (sender, _commands) = mpsc::channel();
        let sender = Arc::new(sender);
        let activation = |revision, tab| {
            Some(EditorSelection {
                revision: std::num::NonZeroU64::new(revision).unwrap(),
                tab,
            })
        };
        let session = |id| Session {
            id,
            pid: 1,
            sender: sender.clone(),
            closing: Arc::default(),
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: activation(1, 1),
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 0,
        };
        let mut first = session(1);
        let mut peer = session(2);
        assert_eq!(first.take_editor_selection(), Some(1));
        first.editor_selection = None;
        assert_eq!(first.take_editor_selection(), None);
        first.editor_selection = activation(1, 1);
        assert_eq!(first.take_editor_selection(), None);
        first.editor_selection = activation(2, 2);
        assert_eq!(first.take_editor_selection(), Some(2));
        assert_eq!(peer.take_editor_selection(), Some(1));
        assert_eq!(first.take_editor_selection(), None);
        let mut replacement = session(3);
        assert_eq!(replacement.take_editor_selection(), Some(1));
    }

    #[test]
    fn modal_text_field_identity_is_optional_and_unique_in_a_frame() {
        fn frame(fields: &[&str]) -> Vec<u8> {
            let mut wire = Vec::new();
            for field in fields {
                wire.push(18);
                wire.extend_from_slice(&(field.len() as u32).to_be_bytes());
                wire.extend_from_slice(field.as_bytes());
            }
            wire.push(255);
            wire
        }
        let wire = frame(&["1\0Legacy\0old", "2\x0042\0Value\0text"]);
        let received = receive(&mut wire.as_slice()).unwrap();
        assert_eq!(received.modal_field_ids.len(), 1);
        assert_eq!(received.modal_field_ids[&1].get(), 42);
        assert!(
            matches!(&received.controls[1], Control::TextField { index: 1, label, value, enabled: true }
            if label == "Value" && value == "text")
        );
        for fields in [
            vec!["2\x000\0Value\0text"],
            vec!["2\0missing"],
            vec!["2\x0042\0A\0", "2\x0042\0B\0"],
        ] {
            assert!(receive(&mut frame(&fields).as_slice()).is_err());
        }
    }

    #[cfg(unix)]
    #[test]
    fn last_window_keeps_private_jars_until_worker_reap() -> Result<()> {
        let mut command = Command::new("/bin/sh");
        command.args(["-c", "read -r unused"]);
        let mut worker = Worker::spawn(&mut command, tempfile::tempdir()?)?;
        let first = tempfile::tempdir()?;
        let last = tempfile::tempdir()?;
        let first_jar = first.path().join("plugin.jar");
        let last_jar = last.path().join("plugin.jar");
        std::fs::write(&first_jar, b"first window fixture")?;
        std::fs::write(&last_jar, b"last window fixture")?;
        worker.sessions.insert(
            1,
            WindowResources {
                installed: None,
                services: false,
                closing: Arc::default(),
                _directory: first,
                _generation: None,
            },
        );
        worker.sessions.insert(
            2,
            WindowResources {
                installed: None,
                services: false,
                closing: Arc::default(),
                _directory: last,
                _generation: None,
            },
        );

        assert!(!worker.release_session(1, Duration::ZERO));
        assert!(!first_jar.exists());
        assert!(last_jar.is_file());
        assert!(worker.child.try_wait()?.is_none());

        assert!(worker.release_session(2, Duration::ZERO));
        assert!(last_jar.is_file());
        drop(worker);
        assert!(!last_jar.exists());
        Ok(())
    }

    fn ack_window() -> ReceivedWindow {
        ReceivedWindow {
            editor_selection: None,
            editor_tab_ids: Default::default(),
            controls: vec![],
            menu: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: vec![],
        }
    }

    fn opening_reply(sender: &WindowSender, closing: &Arc<AtomicBool>) -> Result<Reply> {
        Ok(Reply::Opened(
            7,
            ack_window(),
            OpenDelivery {
                sender: Arc::downgrade(sender),
                id: 8,
                pid: 7,
                closing: closing.clone(),
                claimed: false,
            },
        ))
    }

    #[test]
    fn startup_timeout_and_reply_reader_disconnect_are_distinct() {
        let (sender, receiver) = mpsc::sync_channel(1);
        let timeout = wait_window_reply(&receiver, Duration::ZERO).unwrap_err();
        assert_eq!(
            timeout.downcast_ref::<mpsc::RecvTimeoutError>(),
            Some(&mpsc::RecvTimeoutError::Timeout)
        );
        assert_eq!(
            timeout.to_string(),
            "Tool window did not respond within 10 seconds"
        );
        drop(sender);
        let closed = wait_window_reply(&receiver, Duration::ZERO).unwrap_err();
        assert_eq!(
            closed.downcast_ref::<mpsc::RecvTimeoutError>(),
            Some(&mpsc::RecvTimeoutError::Disconnected)
        );
    }

    #[test]
    fn late_reply_after_retirement_cannot_be_read_by_fresh_startup() -> Result<()> {
        let (old_sender, old_receiver) = mpsc::sync_channel(1);
        assert!(wait_window_reply(&old_receiver, Duration::ZERO).is_err());
        drop(old_receiver);
        let (fresh_sender, fresh_receiver) = mpsc::sync_channel(1);
        assert!(old_sender.send(Ok(vec![1])).is_err());
        fresh_sender.send(Ok(vec![2]))?;
        assert_eq!(wait_window_reply(&fresh_receiver, Duration::ZERO)?, vec![2]);
        Ok(())
    }

    #[test]
    fn abandoned_open_releases_only_its_resources_and_fresh_reply_has_a_receiver() -> Result<()> {
        let closing = Arc::new(AtomicBool::new(false));
        let peer_closing = Arc::new(AtomicBool::new(false));
        let mut abandoned = Some(WindowResources {
            installed: None,
            services: false,
            closing: closing.clone(),
            _directory: tempfile::tempdir()?,
            _generation: None,
        });
        let peer = WindowResources {
            installed: None,
            services: false,
            closing: peer_closing.clone(),
            _directory: tempfile::tempdir()?,
            _generation: None,
        };
        let (sender, commands) = mpsc::channel();
        let sender = Arc::new(sender);

        let (reply, receiver) = mpsc::channel();
        drop(receiver);
        deliver_window_reply(Some(reply), opening_reply(&sender, &closing), || {
            drop(abandoned.take());
        });
        assert!(closing.load(Ordering::Acquire));
        assert!(abandoned.is_none());
        assert!(!peer_closing.load(Ordering::Acquire));
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));

        let fresh = Arc::default();
        let (reply, receiver) = mpsc::channel();
        deliver_window_reply(Some(reply), opening_reply(&sender, &fresh), || {
            panic!("fresh window was retired");
        });
        let Reply::Opened(7, _, mut delivery) = receiver.recv()?? else {
            panic!("Expected a fresh window");
        };
        delivery.claim();
        drop(delivery);
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));
        assert!(!peer_closing.load(Ordering::Acquire));
        drop(peer);
        assert!(peer_closing.load(Ordering::Acquire));
        Ok(())
    }

    #[test]
    fn buffered_open_acknowledgement_that_is_never_claimed_queues_one_close() -> Result<()> {
        let closing = Arc::new(AtomicBool::new(false));
        let (sender, commands) = mpsc::channel();
        let sender = Arc::new(sender);
        let (reply, receiver) = mpsc::channel();
        deliver_window_reply(Some(reply), opening_reply(&sender, &closing), || {
            panic!("The receiver had not disconnected yet");
        });
        assert!(!closing.load(Ordering::Acquire));
        drop(receiver);
        let WindowCommand::Dispatch(request) = commands.try_recv()? else {
            panic!("Expected a close for the abandoned window");
        };
        assert_eq!((request.id, request.event), (8, -2));
        assert!(closing.load(Ordering::Acquire));
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));
        Ok(())
    }

    #[test]
    fn dropped_non_open_or_rejected_open_does_not_retire_peer() {
        let (reply, receiver) = mpsc::channel();
        drop(receiver);
        deliver_window_reply(Some(reply), Ok(Reply::Window(7, ack_window())), || {
            panic!("existing window was retired");
        });
        deliver_window_reply(
            None,
            Err(anyhow::anyhow!("rejected before acknowledgement")),
            || {
                panic!("rejected open was retired a second time");
            },
        );
    }

    #[cfg(unix)]
    #[test]
    fn worker_io_startup_failure_reaps_its_child() -> Result<()> {
        let mut child = Command::new("/bin/sleep")
            .arg("60")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()?;
        let setup = WorkerIo::start(&mut child);
        let status = child.try_wait();
        if !matches!(&status, Ok(Some(_))) {
            // Clean up this fixture even when the code under test regresses.
            stop_window_child(&mut child);
        }
        let Err(error) = setup else {
            panic!("The missing diagnostic pipe should prevent worker startup");
        };
        assert_eq!(error.to_string(), "Missing JVM diagnostics");
        assert!(
            status?.is_some(),
            "The child was still running after failed startup"
        );
        Ok(())
    }

    #[cfg(unix)]
    #[test]
    fn reports_missing_java_without_forwarding_stderr() -> Result<()> {
        let mut command = Command::new("/bin/sh");
        command.args([
            "-c",
            "dd bs=12 count=1 of=/dev/null 2>/dev/null; printf '%s\\n' 'Unable to locate a Java Runtime' 'private details' >&2; exit 1",
        ]);
        let mut worker = Worker::spawn(&mut command, tempfile::tempdir()?)?;
        let request = Request {
            id: 1,
            event: -1,
            header: Vec::new(),
            resources: None,
            reply: None,
        };
        let error = worker
            .exchange(&request)
            .expect_err("The launcher cannot reply");
        let message = worker.explain_failure(error).to_string();
        assert!(message.starts_with("Java was not found."), "{message}");
        assert!(!message.contains("private details"));
        Ok(())
    }

    #[test]
    #[ignore = "Runs the bundled Java fixture"]
    fn stateful_window() -> Result<()> {
        let mut file = tempfile::NamedTempFile::new()?;
        file.write_all(super::super::DEMO)?;
        let spec = &inspect(file.path())?.windows[0];
        let mut s = Session::open(file.path(), spec, "Example")?;
        assert_eq!(s.controls[0], Control::Tab("Example".into()));
        assert_eq!(s.controls[4], Control::Tab("About".into()));
        assert!(
            matches!(&s.controls[5],Control::Label(text) if text.starts_with("Java callbacks"))
        );
        assert!(s.click(1).is_err());
        assert!(s.click(99).is_err());
        s.click(0)?;
        s.click(0)?;
        assert_eq!(s.controls[1], Control::Label("Count 2".into()));
        s.click(1)?;
        assert_eq!(s.controls[1], Control::Label("Count 0".into()));
        assert!(s.click(1).is_err());
        Ok(())
    }
    #[test]
    fn rejects_oversized_pool_frame() {
        assert!(read_frame(&mut u32::MAX.to_be_bytes().as_slice()).is_err());
    }
    #[test]
    fn only_the_common_process_gets_the_larger_limits() {
        let arguments = |profile| {
            window_command(profile)
                .get_args()
                .map(|argument| argument.to_string_lossy().into_owned())
                .collect::<Vec<_>>()
        };
        let last_heap = |profile| {
            arguments(profile)
                .into_iter()
                .rfind(|argument| argument.starts_with("-Xmx"))
        };
        // The last value wins in both supported virtual machines.
        assert_eq!(
            last_heap(WorkerProfile::Installed).as_deref(),
            Some("-Xmx256m")
        );
        assert_eq!(
            last_heap(WorkerProfile::Commands),
            last_heap(WorkerProfile::Restricted)
        );
        assert_ne!(
            last_heap(WorkerProfile::Commands).as_deref(),
            Some("-Xmx256m")
        );
        assert!(WorkerProfile::Installed.commands() && !WorkerProfile::Restricted.commands());
    }
    #[test]
    #[ignore = "Runs installed plugin windows and stops their common process"]
    fn installed_windows_share_a_process_until_one_breaks_it() -> Result<()> {
        let mut first = tempfile::NamedTempFile::new()?;
        first.write_all(super::super::DEMO)?;
        let mut second = tempfile::NamedTempFile::new()?;
        second.write_all(super::super::DEMO)?;
        let spec = &inspect(first.path())?.windows[0];
        let open = |path: &Path| {
            Session::open_with_dependencies(
                path,
                spec,
                "Demo",
                WindowMode::Installed,
                WindowDependencies::default(),
            )
        };
        let mut a = open(first.path())?;
        let b = open(second.path())?;
        let common = a.process_id();
        assert_eq!(common, b.process_id());
        assert!(
            Command::new("kill")
                .args(["-9", &common.to_string()])
                .status()?
                .success()
        );
        assert!(a.click(0).is_err());
        assert!(quarantined(first.path()) && !quarantined(second.path()));
        drop((a, b));

        let alone = open(first.path())?;
        let other = open(second.path())?;
        let peer = open(second.path())?;
        assert_ne!(alone.process_id(), other.process_id());
        assert_eq!(other.process_id(), peer.process_id());
        renew_installed_process();
        assert_ne!(open(second.path())?.process_id(), other.process_id());
        Ok(())
    }
    #[test]
    #[ignore = "Runs two windows and checks worker reuse and eviction"]
    fn shared_windows() -> Result<()> {
        let mut file = tempfile::NamedTempFile::new()?;
        file.write_all(super::super::DEMO)?;
        let spec = &inspect(file.path())?.windows[0];
        let tx = pool(Duration::from_millis(300));
        let launch = |name| {
            Session::start(
                WindowPlan::read(file.path(), WindowDependencies::default())?,
                spec,
                name,
                None,
                tx.clone(),
                false,
            )
        };
        let mut a = launch("A")?;
        let mut b = launch("B")?;
        let pid = a.process_id();
        assert_eq!(pid, b.process_id());
        a.click(0)?;
        a.click(0)?;
        b.click(0)?;
        assert_eq!(a.controls[1], Control::Label("Count 2".into()));
        assert_eq!(b.controls[1], Control::Label("Count 1".into()));
        drop(a);
        std::thread::sleep(Duration::from_millis(500));
        b.click(0)?;
        assert_eq!(b.controls[1], Control::Label("Count 2".into()));
        drop(b);
        let c = launch("C")?;
        assert_eq!(pid, c.process_id());
        assert_eq!(c.controls[1], Control::Label("Count 0".into()));
        drop(c);
        std::thread::sleep(Duration::from_millis(650));
        let d = launch("D")?;
        assert_ne!(pid, d.process_id());
        Ok(())
    }
    #[test]
    fn typed_toggle_controls_keep_state_and_action_indices() {
        let mut wire = vec![5];
        string(&mut wire, "☑ Legacy button");
        for (flags, name) in [(3u8, "Activé"), (4, "Unavailable"), (7, "Chosen")] {
            wire.push(20);
            string(&mut wire, &format!("{}{name}", char::from(flags)));
        }
        wire.push(5);
        string(&mut wire, "Next");
        wire.push(255);
        let frame = receive(&mut wire.as_slice()).unwrap();
        assert_eq!(
            frame.controls,
            vec![
                Control::Button {
                    index: 0,
                    label: "☑ Legacy button".into(),
                    enabled: true
                },
                Control::Toggle {
                    index: 1,
                    label: "Activé".into(),
                    enabled: true,
                    checked: true,
                    kind: ToggleKind::CheckBox
                },
                Control::Toggle {
                    index: 2,
                    label: "Unavailable".into(),
                    enabled: false,
                    checked: false,
                    kind: ToggleKind::RadioButton
                },
                Control::Toggle {
                    index: 3,
                    label: "Chosen".into(),
                    enabled: true,
                    checked: true,
                    kind: ToggleKind::RadioButton
                },
                Control::Button {
                    index: 4,
                    label: "Next".into(),
                    enabled: true
                },
            ],
        );
        let mut invalid = vec![20];
        string(&mut invalid, "\x08Invalid");
        invalid.push(255);
        assert!(receive(&mut invalid.as_slice()).is_err());
    }

    #[test]
    fn service_toolbars_preserve_button_identity_and_keep_form_controls_outside() {
        let frame = |records: &[(u8, &str)]| {
            let mut wire = Vec::new();
            for &(kind, label) in records {
                wire.push(kind);
                string(&mut wire, label);
            }
            wire.push(255);
            receive(&mut wire.as_slice())
        };
        let details = (17, "\0\0");
        let start = (TOOLBAR_START_RECORD, "");
        let end = (TOOLBAR_END_RECORD, "");
        let inspect = (5, "Inspect");
        let view = frame(&[
            details,
            start,
            inspect,
            (3, ""),
            (TOGGLE_BUTTON_RECORD, "\x03Review ✓"),
            (TOGGLE_BUTTON_RECORD, "\x00Unavailable"),
            end,
            (5, "Apply"),
        ])
        .unwrap();
        assert_eq!(view.controls[1], Control::ToolbarStart);
        assert_eq!(view.controls[6], Control::ToolbarEnd);
        for (row, index, enabled, checked, text) in [
            (4, 1, true, true, "Review ✓"),
            (5, 2, false, false, "Unavailable"),
        ] {
            assert_eq!(
                view.controls[row],
                Control::Toggle {
                    index,
                    label: text.into(),
                    enabled,
                    checked,
                    kind: ToggleKind::Button,
                }
            );
        }
        assert!(matches!(view.controls[7], Control::Button { index: 3, .. }));
        for invalid in [
            vec![start, inspect, end],
            vec![details, start, end],
            vec![details, start, inspect],
            vec![details, end],
            vec![details, start, start, inspect, end, end],
            vec![details, start, (1, "Form"), inspect, end],
            vec![details, (0, "Other tab"), start, inspect, end],
            vec![details, (TOOLBAR_START_RECORD, "invalid"), inspect, end],
            vec![details, start, inspect, (TOOLBAR_END_RECORD, "invalid")],
            vec![(TOGGLE_BUTTON_RECORD, "\x04Invalid")],
            vec![(TOGGLE_BUTTON_RECORD, "")],
        ] {
            assert!(frame(&invalid).is_err(), "{invalid:?}");
        }
    }

    #[test]
    fn typed_toggle_controls_reject_disabled_dispatch_before_the_worker() {
        let (sender, commands) = mpsc::channel();
        let radio = |enabled, checked| Control::Toggle {
            index: 0,
            label: "Option".into(),
            enabled,
            checked,
            kind: ToggleKind::RadioButton,
        };
        let mut session = Session {
            id: 1,
            pid: 1,
            sender: Arc::new(sender),
            closing: Arc::default(),
            controls: vec![radio(false, false)],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 0,
        };
        assert!(session.click(0).is_err());
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));

        session.controls = vec![radio(true, false)];
        std::thread::scope(|scope| {
            scope.spawn(move || {
                let WindowCommand::Dispatch(request) =
                    commands.recv_timeout(Duration::from_secs(2)).unwrap()
                else {
                    panic!("Expected a control event");
                };
                assert_eq!(request.event, 0);
                assert!(request.header.is_empty());
                assert!(
                    request
                        .reply
                        .unwrap()
                        .send(Ok(Reply::Window(
                            1,
                            ReceivedWindow {
                                controls: vec![radio(true, true)],
                                menu: None,
                                editor_selection: None,
                                editor_tab_ids: Default::default(),
                                modal_field_ids: Default::default(),
                                clipboard_text: None,
                                settings_choice: None,
                                projected_tables: Vec::new(),
                            }
                        )))
                        .is_ok()
                );
            });
            session.click(0).unwrap();
        });
        assert_eq!(session.controls, [radio(true, true)]);
    }

    #[test]
    fn settings_file_prompt_is_metadata_and_rejects_duplicate_or_invalid_tickets() {
        let frame = |tickets: &[u64], title: &[u8]| {
            let mut wire = vec![0, 0, 0, 0, 1, b'F'];
            for token in tickets {
                wire.push(SETTINGS_CHOICE_RECORD);
                wire.extend(((8 + title.len()) as u32).to_be_bytes());
                wire.extend(token.to_be_bytes());
                wire.extend(title);
            }
            wire.push(255);
            wire
        };
        let good = receive(&mut frame(&[17], b"Choose dictionary").as_slice()).unwrap();
        assert_eq!(good.controls, [Control::Tab("F".into())]);
        assert_eq!(good.settings_choice, Some((17, "Choose dictionary".into())));
        for (tickets, title) in [
            (&[0][..], &b"Choose"[..]),
            (&[17, 18][..], &b"Choose"[..]),
            (&[17][..], &b"\nChoose"[..]),
            (&[17][..], &b"    "[..]),
        ] {
            assert!(receive(&mut frame(tickets, title).as_slice()).is_err());
        }
    }

    #[test]
    fn settings_file_prompt_is_bound_to_the_native_window_and_consumed_once() -> Result<()> {
        let (sender, commands) = mpsc::channel();
        let mut session = Session {
            id: 8,
            pid: 1,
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
            frame: 0,
        };
        let offered = SettingsFilePrompt {
            window: 8,
            token: 17,
            title: "Choose dictionary".into(),
        };
        let foreign = SettingsFilePrompt {
            window: 9,
            ..offered.clone()
        };
        session.settings_choice = Some(offered.clone());
        assert!(session.finish_settings_file_prompt(&foreign, None).is_err());
        assert!(
            session
                .finish_settings_file_prompt(&offered, Some(Path::new("relative.dic")))
                .is_err()
        );
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));
        std::thread::scope(|scope| {
            scope.spawn(move || {
                let WindowCommand::Dispatch(request) =
                    commands.recv_timeout(Duration::from_secs(2)).unwrap()
                else {
                    panic!("Expected a settings chooser answer");
                };
                assert_eq!((request.id, request.event), (8, FINISH_SETTINGS_CHOICE));
                assert_eq!(
                    request.header,
                    [17_u64.to_be_bytes().as_slice(), &0_u32.to_be_bytes()].concat()
                );
                assert!(
                    request
                        .reply
                        .unwrap()
                        .send(Ok(Reply::Window(1, ack_window())))
                        .is_ok()
                );
            });
            session.finish_settings_file_prompt(&offered, None)
        })?;
        assert!(session.settings_file_prompt().is_none());
        assert!(session.finish_settings_file_prompt(&offered, None).is_err());
        Ok(())
    }

    #[test]
    fn table_commands_keep_the_session_frame_and_opaque_table_identity() -> Result<()> {
        let (sender, commands) = mpsc::channel();
        let mut session = Session {
            id: 8,
            pid: 1,
            sender: Arc::new(sender),
            closing: Arc::default(),
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: vec![ProjectedTable {
                token: 42,
                controls: 0..2,
                columns: vec![ProjectedColumn {
                    label: "Name".into(),
                    sortable: true,
                    sort: TableSort::Unsorted,
                }],
                rows: vec![ProjectedRow {
                    cells: vec!["a | b".into()],
                    selected: false,
                    control: Some(0),
                }],
            }],
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 3,
        };
        assert!(
            session
                .table_action((8, 2), 42, TableAction::SelectRow(0))
                .is_err()
        );
        assert!(
            session
                .table_action((9, 3), 42, TableAction::SelectRow(0))
                .is_err()
        );
        assert!(
            session
                .table_action((8, 3), 43, TableAction::SelectRow(0))
                .is_err()
        );
        assert!(
            session
                .table_action((8, 3), 42, TableAction::SortColumn(1))
                .is_err()
        );
        assert!(matches!(
            commands.try_recv(),
            Err(mpsc::TryRecvError::Empty)
        ));
        std::thread::scope(|scope| {
            scope.spawn(move || {
                let WindowCommand::Dispatch(request) =
                    commands.recv_timeout(Duration::from_secs(2)).unwrap()
                else {
                    panic!("Expected a table action");
                };
                assert_eq!((request.id, request.event), (8, TABLE_ACTION));
                assert_eq!(&request.header[..8], &42u64.to_be_bytes());
                assert_eq!(&request.header[8..], &512i32.to_be_bytes());
                let reply = ReceivedWindow {
                    editor_selection: None,
                    editor_tab_ids: Default::default(),
                    controls: vec![Control::Tab("New frame".into())],
                    menu: None,
                    modal_field_ids: Default::default(),
                    clipboard_text: None,
                    settings_choice: None,
                    projected_tables: Vec::new(),
                };
                assert!(
                    request
                        .reply
                        .unwrap()
                        .send(Ok(Reply::Window(1, reply)))
                        .is_ok()
                );
            });
            session.table_action((8, 3), 42, TableAction::SortColumn(0))
        })?;
        assert!(session.projected_tables().is_empty());
        assert!(
            session
                .table_action((8, 3), 42, TableAction::SelectRow(0))
                .is_err()
        );
        Ok(())
    }

    #[test]
    fn replacement_reads_the_saved_state_after_old_worker_acknowledges_close() -> Result<()> {
        use std::sync::atomic::AtomicUsize;

        let gate = Arc::new(generation::Generations::default());
        let project_a = generation::Identity {
            project: PathBuf::from("fixture/project-a"),
            plugin: "plugin.same-id".into(),
        };
        let project_b = generation::Identity {
            project: PathBuf::from("fixture/project-b"),
            plugin: project_a.plugin.clone(),
        };
        let old_digest = [1; 32];
        let new_digest = [2; 32];
        let old = gate.acquire(project_a.clone(), old_digest, Duration::ZERO)?;
        let same_version = gate.acquire(project_a.clone(), old_digest, Duration::ZERO)?;
        drop(same_version);
        let peer = gate.acquire(project_b.clone(), old_digest, Duration::ZERO)?;
        let (sender, commands) = mpsc::channel();
        let old_session = Session {
            id: 21,
            pid: 1,
            sender: Arc::new(sender),
            closing: old.closing_flag(),
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 0,
        };
        let saved = AtomicUsize::new(1);
        let old_resources = WindowResources {
            installed: None,
            services: false,
            closing: old.closing_flag(),
            _directory: tempfile::tempdir()?,
            _generation: Some(old),
        };

        // The manager has received the close and still owns the old resources.
        drop(old_session);
        let WindowCommand::Dispatch(close) = commands.try_recv()? else {
            bail!("Expected the old session close");
        };
        assert_eq!((close.id, close.event), (21, -2));
        assert!(
            gate.acquire(project_a.clone(), new_digest, Duration::ZERO)
                .is_err()
        );
        assert!(
            gate.acquire(project_a.clone(), old_digest, Duration::ZERO)
                .is_err()
        );
        let peer_reopened = gate.acquire(project_b, old_digest, Duration::ZERO)?;

        std::thread::scope(|scope| -> Result<()> {
            let (started, wait) = mpsc::channel();
            let (notify, reopened) = mpsc::channel();
            let gate = &gate;
            let stored = &saved;
            scope.spawn(move || {
                started.send(()).unwrap();
                let result = gate
                    .acquire(project_a, new_digest, WINDOW_REPLY_TIMEOUT)
                    .map(|_lease| stored.load(Ordering::Acquire));
                notify.send(result).unwrap();
            });
            wait.recv()?;
            assert!(matches!(
                reopened.try_recv(),
                Err(mpsc::TryRecvError::Empty)
            ));

            // Java persists its state before acknowledging. Removing the resources
            // after that acknowledgement permits the replacement manager to open.
            saved.store(2, Ordering::Release);
            verify_close_reply(&[])?;
            drop(old_resources);
            assert_eq!(reopened.recv_timeout(Duration::from_secs(2))??, 2);
            Ok(())
        })?;
        drop((peer, peer_reopened));
        Ok(())
    }

    #[test]
    fn retirement_requested_during_input_blocks_same_archive_until_close() -> Result<()> {
        let gate = Arc::new(generation::Generations::default());
        let key = generation::Identity {
            project: PathBuf::from("fixture/project"),
            plugin: "plugin.same-id".into(),
        };
        let digest = [1; 32];
        let old = gate.acquire(key.clone(), digest, Duration::ZERO)?;
        let (sender, _commands) = mpsc::channel();
        let watcher = WindowWatcher {
            id: 1,
            sender: Arc::new(sender),
            closing: old.closing_flag(),
        };
        watcher.mark_closing();
        assert!(gate.acquire(key.clone(), digest, Duration::ZERO).is_err());
        let mut failure = vec![4];
        string(&mut failure, "fixture close failure");
        assert!(verify_close_reply(&failure).is_err());
        drop(old);
        assert!(gate.acquire(key, digest, Duration::ZERO).is_ok());
        Ok(())
    }

    #[test]
    fn retirement_discards_an_in_flight_menu_and_preserves_its_peer() -> Result<()> {
        let (sender, commands) = mpsc::channel();
        let sender = Arc::new(sender);
        let menu = |token| ServiceMenu {
            token,
            entries: vec![ServiceMenuEntry::Action {
                id: 0,
                label: "Same command".into(),
                enabled: true,
                checked: None,
            }],
            icons: Default::default(),
        };
        let session = |id, menu| Session {
            id,
            pid: 1,
            sender: sender.clone(),
            closing: Arc::default(),
            controls: vec![Control::Service(ServiceRow {
                role: ServiceRole::Item,
                depth: 1,
                selected: true,
                expanded: false,
                index: Some(2),
                label: "Same row".into(),
            })],
            service_menu_snapshot: menu,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: Some(true),
            frame: 0,
        };
        let mut retiring = session(1, None);
        let mut peer = session(2, Some(menu(21)));
        let retired = retiring.watcher();

        std::thread::scope(|scope| -> Result<()> {
            let retired = &retired;
            let controls = peer.controls.clone();
            scope.spawn(move || {
                let WindowCommand::Dispatch(open) =
                    commands.recv_timeout(WINDOW_REPLY_TIMEOUT).unwrap()
                else {
                    panic!("Expected an in-flight menu request");
                };
                assert_eq!((open.id, open.event), (1, NATIVE_SERVICE_MENU_BASE + 2));
                retired.mark_closing();
                for event in [
                    NATIVE_SERVICE_MENU_BASE + 2,
                    LEGACY_SERVICE_MENU_BASE + 2,
                    INVOKE_SERVICE_MENU,
                ] {
                    assert!(
                        ensure_service_menu_is_live(
                            event,
                            retired.closing.load(Ordering::Acquire),
                        )
                        .is_err()
                    );
                }
                assert!(ensure_service_menu_is_live(DISMISS_SERVICE_MENU, true).is_ok());

                let frame = |menu, text: &str| {
                    Reply::Window(
                        1,
                        ReceivedWindow {
                            controls: controls.clone(),
                            menu,
                            editor_selection: None,
                            editor_tab_ids: Default::default(),
                            modal_field_ids: Default::default(),
                            clipboard_text: Some(text.to_owned()),
                            settings_choice: None,
                            projected_tables: Vec::new(),
                        },
                    )
                };
                assert!(
                    open.reply
                        .unwrap()
                        .send(Ok(frame(Some(menu(11)), "old project")))
                        .is_ok()
                );

                let WindowCommand::Dispatch(invoke) =
                    commands.recv_timeout(WINDOW_REPLY_TIMEOUT).unwrap()
                else {
                    panic!("Expected the peer menu invocation");
                };
                assert_eq!((invoke.id, invoke.event), (2, INVOKE_SERVICE_MENU));
                let mut expected = 21u64.to_be_bytes().to_vec();
                expected.extend(0u32.to_be_bytes());
                assert_eq!(invoke.header, expected);
                assert!(
                    invoke
                        .reply
                        .unwrap()
                        .send(Ok(frame(None, "peer project")))
                        .is_ok()
                );

                let WindowCommand::Dispatch(clipboard) =
                    commands.recv_timeout(WINDOW_REPLY_TIMEOUT).unwrap()
                else {
                    panic!("Expected a second peer menu invocation");
                };
                assert_eq!((clipboard.id, clipboard.event), (2, INVOKE_SERVICE_MENU));
                expected[..8].copy_from_slice(&22u64.to_be_bytes());
                assert_eq!(clipboard.header, expected);
                assert!(
                    clipboard
                        .reply
                        .unwrap()
                        .send(Ok(frame(None, "pending peer text")))
                        .is_ok()
                );
            });
            assert!(retiring.service_menu(2).is_err());
            assert_eq!(retiring.control_frame(), (1, 0));
            assert!(retiring.service_menu_snapshot.is_none());
            assert!(retiring.take_clipboard_text().is_none());

            assert!(peer.finish_service_menu(11, Some(0)).is_err());
            assert_eq!(peer.control_frame(), (2, 0));
            peer.finish_service_menu(21, Some(0))?;
            assert_eq!(peer.take_clipboard_text().as_deref(), Some("peer project"));

            peer.service_menu_snapshot = Some(menu(22));
            peer.finish_service_menu(22, Some(0))?;
            peer.watcher().mark_closing();
            assert!(peer.take_clipboard_text().is_none());
            Ok(())
        })
    }

    #[test]
    fn clipboard_effect_is_bounded_unique_and_does_not_consume_a_control_index() {
        fn frame(texts: &[&[u8]]) -> Vec<u8> {
            let mut wire = vec![5, 0, 0, 0, 1, b'A', 5, 0, 0, 0, 1, b'B'];
            for text in texts {
                wire.push(CLIPBOARD_TEXT_RECORD);
                wire.extend_from_slice(&(text.len() as u32).to_be_bytes());
                wire.extend_from_slice(text);
            }
            wire.push(255);
            wire
        }

        let old_worker = receive(&mut frame(&[]).as_slice()).unwrap();
        assert_eq!(old_worker.clipboard_text, None);
        let window = receive(&mut frame(&["é".as_bytes()]).as_slice()).unwrap();
        assert_eq!(window.clipboard_text.as_deref(), Some("é"));
        assert!(matches!(
            window.controls.as_slice(),
            [
                Control::Button { index: 0, .. },
                Control::Button { index: 1, .. }
            ]
        ));
        assert_eq!(
            receive(&mut frame(&[b""]).as_slice())
                .unwrap()
                .clipboard_text
                .as_deref(),
            Some("")
        );
        assert!(receive(&mut frame(&[b"a", b"b"]).as_slice()).is_err());
        assert!(receive(&mut frame(&[&[0xff]]).as_slice()).is_err());
        let mut trailing_button = frame(&[b"a"]);
        trailing_button.pop();
        trailing_button.extend_from_slice(&[5, 0, 0, 0, 1, b'C', 255]);
        assert!(receive(&mut trailing_button.as_slice()).is_err());
        let oversized = vec![b'a'; CLIPBOARD_TEXT_LIMIT + 1];
        assert!(receive(&mut frame(&[&oversized]).as_slice()).is_err());
    }

    #[test]
    fn editor_tab_identity_metadata_keeps_labels_and_action_indices() {
        fn frame(pairs: &[(u16, u64)], trailing_control: bool) -> Vec<u8> {
            fn record(wire: &mut Vec<u8>, kind: u8, value: &[u8]) {
                wire.push(kind);
                wire.extend_from_slice(&(value.len() as u32).to_be_bytes());
                wire.extend_from_slice(value);
            }

            let mut wire = Vec::new();
            record(&mut wire, 0, b"Services");
            record(&mut wire, 0, b"Same editor");
            record(&mut wire, 22, b"3");
            record(&mut wire, 1, "first Ω".as_bytes());
            record(&mut wire, 5, b"Close");
            record(&mut wire, 0, b"Same editor");
            record(&mut wire, 1, b"partial final line");
            record(&mut wire, 5, b"Close");

            if !pairs.is_empty() {
                let mut payload = Vec::new();
                for (ordinal, id) in pairs {
                    payload.extend_from_slice(&ordinal.to_be_bytes());
                    payload.extend_from_slice(&id.to_be_bytes());
                }
                record(&mut wire, EDITOR_TAB_IDENTITIES_RECORD, &payload);
            }
            if trailing_control {
                record(&mut wire, 1, b"unexpected");
            }
            wire.push(255);
            wire
        }

        let legacy = receive(&mut frame(&[], false).as_slice()).unwrap();
        assert!(legacy.editor_tab_ids.is_empty());
        let current = receive(&mut frame(&[(1, 41), (5, 42)], false).as_slice()).unwrap();
        assert_eq!(current.controls.len(), legacy.controls.len());
        assert!(matches!(
            current.controls[3],
            Control::Button { index: 0, .. }
        ));
        assert!(matches!(
            current.controls[6],
            Control::Button { index: 1, .. }
        ));
        assert!(
            matches!(&current.controls[5], Control::Label(text) if text == "partial final line")
        );
        assert_eq!(current.editor_tab_ids.get(&1).unwrap().get(), 41);
        assert_eq!(current.editor_tab_ids.get(&4).unwrap().get(), 42);
        assert_eq!(current.editor_selection.unwrap().revision.get(), 3);
        for pairs in [
            vec![(1, 0)],
            vec![(2, 41)],
            vec![(3, 41)],
            vec![(50, 41)],
            vec![(1, u64::MAX)],
            vec![(1, 41), (5, 41)],
            vec![(1, 41), (1, 42)],
        ] {
            assert!(receive(&mut frame(&pairs, false).as_slice()).is_err());
        }
        assert!(receive(&mut frame(&[(1, 41)], true).as_slice()).is_err());
    }

    #[test]
    fn rejects_invalid_frames() {
        for data in [
            vec![255],
            vec![0, 255, 255, 255, 255],
            vec![8, 0, 0, 0, 0],
            vec![1, 0, 0, 0, 1],
        ] {
            assert!(receive(&mut data.as_slice()).is_err())
        }
    }

    #[test]
    fn optional_window_events_accept_current_and_legacy_hosts() {
        let events = [
            OPEN_WINDOW_WITH_LAYOUT,
            INVOKE_SERVICE_MENU,
            DISMISS_SERVICE_MENU,
            PROBE_SERVICE_MENU,
            PARK_WINDOW_PROJECTION,
            RESTORE_WINDOW_PROJECTION,
            SERVICE_MENU_CHANGES_PENDING,
        ];
        for (index, event) in events.iter().enumerate() {
            assert!(
                !events[..index].contains(event),
                "Window events must be distinct"
            );
        }
        assert!(optional_window_event_ack(&[1]).unwrap());
        let mut legacy = vec![4];
        string(&mut legacy, "java.io.IOException: Invalid window event");
        assert!(!optional_window_event_ack(&legacy).unwrap());
        assert!(optional_window_event_ack(&[0]).is_err());
        assert!(!service_menu_changes_pending(&[0]).unwrap());
        assert!(service_menu_changes_pending(&[1]).unwrap());
        assert!(!service_menu_changes_pending(&legacy).unwrap());
        assert!(service_menu_changes_pending(&[0, 1]).is_err());
        legacy[4] = 0;
        assert!(optional_window_event_ack(&legacy).is_err());
    }

    #[test]
    fn projection_events_precede_the_next_session_close() {
        let (sender, commands) = mpsc::channel();
        let sender = Arc::new(sender);
        let session = |id| Session {
            id,
            pid: 1,
            sender: sender.clone(),
            closing: Arc::default(),
            controls: vec![],
            service_menu_snapshot: None,
            modal_field_ids: Default::default(),
            clipboard_text: None,
            settings_choice: None,
            projected_tables: Vec::new(),
            editor_selection: None,
            editor_tab_ids: Default::default(),
            handled_editor_selection: None,
            native_menu_capable: None,
            frame: 0,
        };
        let a = session(1);
        let b = session(2);
        a.set_projected(false);
        b.set_projected(false);
        a.set_projected(true);
        assert_eq!(a.control_frame(), (1, 0));
        drop(a);
        b.set_projected(true);
        drop(b);
        for (id, event) in [
            (1, PARK_WINDOW_PROJECTION),
            (2, PARK_WINDOW_PROJECTION),
            (1, RESTORE_WINDOW_PROJECTION),
            (1, -2),
            (2, RESTORE_WINDOW_PROJECTION),
            (2, -2),
        ] {
            let WindowCommand::Dispatch(request) = commands.try_recv().unwrap() else {
                panic!("Expected an ordered window event");
            };
            assert_eq!((request.id, request.event), (id, event));
            assert!(request.header.is_empty() && request.reply.is_none());
        }
        assert!(commands.try_recv().is_err());
    }

    #[test]
    fn service_menu_frame_keeps_nested_occurrences_separate_from_controls() {
        fn entry(out: &mut Vec<u8>, kind: u8, flags: u8, id: u32, title: &str) {
            out.extend([kind, flags]);
            out.extend(id.to_be_bytes());
            out.extend((title.len() as u16).to_be_bytes());
            out.extend(title.as_bytes());
        }

        let mut payload = 42u64.to_be_bytes().to_vec();
        payload.extend(1u16.to_be_bytes());
        entry(&mut payload, 2, 1, u32::MAX, "Group");
        payload.extend(2u16.to_be_bytes());
        entry(&mut payload, 1, 1, 1, "Same");
        entry(&mut payload, 1, 6, 2, "Same");
        let mut wire = vec![19];
        wire.extend((payload.len() as u32).to_be_bytes());
        wire.extend(&payload);
        wire.push(5);
        string(&mut wire, "Details button");
        wire.push(255);
        let frame = receive(&mut wire.as_slice()).unwrap();
        assert_eq!(
            frame.controls,
            [Control::Button {
                index: 0,
                label: "Details button".into(),
                enabled: true
            }]
        );
        let menu = frame.menu.unwrap();
        assert_eq!(menu.token, 42);
        assert!(menu.icons.is_empty());
        assert!(menu.allows_command(1));
        assert!(
            !menu.allows_command(2),
            "Disabled occurrence with the same label"
        );
        assert!(!menu.allows_command(3), "Unknown or hidden occurrence");
        let mut hidden_parent = payload.clone();
        hidden_parent[11] = 0;
        assert!(
            !receive_menu(&hidden_parent).unwrap().allows_command(1),
            "An enabled child of a disabled group must never be selectable"
        );
        wire.pop();
        let decorated_frame = |token: u64, pairs: &[u8], count: u8, repeat: bool| {
            let mut decorated = wire.clone();
            let mut icons = token.to_be_bytes().to_vec();
            icons.push(count);
            icons.extend_from_slice(pairs);
            let records = if repeat { 2 } else { 1 };
            for _ in 0..records {
                decorated.push(SERVICE_MENU_ICON_RECORD);
                decorated.extend((icons.len() as u32).to_be_bytes());
                decorated.extend(&icons);
            }
            decorated.push(255);
            receive(&mut decorated.as_slice())
        };
        let decorated = decorated_frame(42, &[1, 1, 2, 2], 2, false).unwrap();
        assert_eq!(decorated.controls, frame.controls);
        let decorated = decorated.menu.unwrap();
        assert_eq!(decorated.entries, menu.entries);
        assert_eq!(decorated.icons.get(&1), Some(&ServiceMenuIcon::Stop));
        assert_eq!(decorated.icons.get(&2), Some(&ServiceMenuIcon::Copy));
        let unknown = decorated_frame(42, &[1, 99], 1, false)
            .unwrap()
            .menu
            .unwrap();
        assert!(unknown.icons.is_empty());
        assert!(decorated_frame(41, &[1, 1], 1, false).is_err());
        assert!(decorated_frame(42, &[3, 1], 1, false).is_err());
        assert!(decorated_frame(42, &[128, 1], 1, false).is_err());
        assert!(decorated_frame(42, &[1, 99, 1, 2], 2, false).is_err());
        assert!(decorated_frame(42, &[1, 1], 2, false).is_err());
        assert!(decorated_frame(42, &[1, 1], 1, true).is_err());
        let [
            ServiceMenuEntry::Group {
                enabled: true,
                entries,
                ..
            },
        ] = menu.entries.as_slice()
        else {
            panic!("Missing nested menu")
        };
        assert!(matches!(
            entries.as_slice(),
            [
                ServiceMenuEntry::Action {
                    id: 1,
                    enabled: true,
                    ..
                },
                ServiceMenuEntry::Action {
                    id: 2,
                    enabled: false,
                    checked: Some(true),
                    ..
                },
            ]
        ));
        let mut duplicate = payload[..payload.len() - 12].to_vec();
        entry(&mut duplicate, 1, 1, 1, "Same");
        assert!(receive_menu(&duplicate).is_err());
    }
}
