use super::*;
use anyhow::Context as _;
use potpourri::bridge::windows::{ServiceMenu, ServiceMenuEntry, ServiceMenuIcon};

#[derive(Clone, Copy, PartialEq, Eq)]
enum Observation {
    Pending,
    Exact,
    Rejected,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum PointerMenu {
    Unready,
    Target(usize),
    Opening,
    Captured(u64, u32),
    Armed(u64, u32),
    Invoked,
    Rejected,
}

impl PointerMenu {
    fn open(self, index: usize, positioned: bool) -> Self {
        if positioned && self == Self::Target(index) {
            Self::Opening
        } else {
            Self::Rejected
        }
    }

    fn finish(self, token: u64, command: Option<u32>, keyboard: bool) -> Self {
        match command {
            Some(id) if !keyboard && self == Self::Armed(token, id) => Self::Invoked,
            _ => Self::Rejected,
        }
    }
}

struct Receiver {
    pointer: Cell<Option<PointerMenu>>,
    target: Cell<Option<(EntityId, u64)>>,
    expected: Rc<str>,
    armed: Cell<bool>,
    observed: Cell<Observation>,
}

impl Global for Receiver {}

impl Receiver {
    fn record(&self, owner: EntityId, session: u64, text: &str) {
        let eligible = self.armed.replace(false) && self.target.get() == Some((owner, session));
        self.observed
            .set(if eligible && self.expected.as_ref() == text {
                Observation::Exact
            } else {
                Observation::Rejected
            });
    }
}

// This global exists only during the approved live QA probe in its private instance.
pub(in crate::tool_window) fn observe_clipboard(
    session: u64,
    text: &str,
    cx: &mut Context<PluginPanel>,
) -> bool {
    if !cx.has_global::<Receiver>() {
        return false;
    }
    cx.global::<Receiver>()
        .record(cx.entity_id(), session, text);
    true
}

pub(in crate::tool_window) fn pointer_menu_open(
    index: usize,
    frame: (u64, u64),
    positioned: bool,
    cx: &Context<PluginPanel>,
) -> bool {
    let Some(receiver) = cx.try_global::<Receiver>() else {
        return true;
    };
    let Some(pointer) = receiver.pointer.get() else {
        return true;
    };
    let next = if receiver.target.get() == Some((cx.entity_id(), frame.0)) {
        pointer.open(index, positioned)
    } else {
        PointerMenu::Rejected
    };
    receiver.pointer.set(Some(next));
    next == PointerMenu::Opening
}

pub(in crate::tool_window) fn pointer_menu_finish(
    frame: (u64, u64),
    token: u64,
    command: Option<u32>,
    keyboard: bool,
    cx: &Context<PluginPanel>,
) -> bool {
    let Some(receiver) = cx.try_global::<Receiver>() else {
        return true;
    };
    let Some(pointer) = receiver.pointer.get() else {
        return true;
    };
    let next = if receiver.target.get() == Some((cx.entity_id(), frame.0)) {
        pointer.finish(token, command, keyboard)
    } else {
        PointerMenu::Rejected
    };
    receiver.pointer.set(Some(next));
    let accepted = next == PointerMenu::Invoked;
    receiver.armed.set(accepted);
    accepted
}

#[derive(Default)]
pub(super) enum Probe {
    #[default]
    Idle,
    Opening,
    Awaiting,
}

impl Probe {
    pub(super) fn started(&self) -> bool {
        !matches!(self, Self::Idle)
    }

    pub(super) fn install(expected: &str, pointer: bool, cx: &mut App) {
        cx.set_global(Receiver {
            pointer: Cell::new(pointer.then_some(PointerMenu::Unready)),
            target: Cell::new(None),
            expected: Rc::from(expected),
            armed: Cell::new(false),
            observed: Cell::new(Observation::Pending),
        });
    }

    pub(super) fn finish(cx: &mut App) {
        if cx.has_global::<Receiver>() {
            cx.remove_global::<Receiver>();
        }
    }

    pub(super) fn advance_pointer(
        &mut self,
        label: &str,
        item: &str,
        frame: Frame,
        capture_ack: bool,
        panel: &PluginPanel,
        window: &Window,
        cx: &Context<PluginPanel>,
    ) -> Result<LiveServicesProgress> {
        use LiveServicesProgress::*;
        let receiver = cx.global::<Receiver>();
        let pointer = receiver
            .pointer
            .get()
            .context("Missing private pointer witness")?;
        ensure!(
            pointer != PointerMenu::Rejected,
            "The fixture menu pointer action was rejected"
        );
        if pointer == PointerMenu::Invoked {
            return match receiver.observed.get() {
                Observation::Pending => Ok(Waiting),
                Observation::Exact => Ok(Matched),
                Observation::Rejected => {
                    anyhow::bail!("The clipboard effect failed its fixture identity check")
                }
            };
        }
        ensure!(
            receiver.observed.get() == Observation::Pending,
            "Unexpected clipboard effect"
        );
        if !window.is_window_active() {
            ensure!(!capture_ack, "The captured fixture menu lost activation");
            return Ok(Waiting);
        }
        let session = panel
            .session
            .as_ref()
            .context("Missing private pointer session")?;
        let mut selected =
            super::super::services::service_tree_rows(&session.controls).filter(|row| row.selected);
        let row = selected.next().context("No selected fixture row")?;
        ensure!(
            row.label == item && selected.next().is_none(),
            "The fixture menu target changed"
        );
        match pointer {
            PointerMenu::Unready => {
                let index = row.index.context("The fixture row has no menu target")?;
                receiver.target.set(Some((cx.entity_id(), frame.0)));
                receiver.pointer.set(Some(PointerMenu::Target(index)));
                *self = Self::Awaiting;
                Ok(MenuTargetReady)
            }
            PointerMenu::Target(_) => Ok(MenuTargetReady),
            PointerMenu::Opening => {
                let Some(token) = panel.focused_native_menu_token(frame, window, cx) else {
                    return Ok(Waiting);
                };
                let menu = session
                    .service_menu_snapshot
                    .as_ref()
                    .filter(|menu| menu.token == token)
                    .context("The fixture pointer menu was replaced")?;
                let id = copy_command(menu, label)?;
                receiver.pointer.set(Some(PointerMenu::Captured(token, id)));
                Ok(MenuOpen)
            }
            PointerMenu::Captured(token, id) | PointerMenu::Armed(token, id) => {
                ensure!(
                    panel.focused_native_menu_token(frame, window, cx) == Some(token),
                    "The fixture menu was dismissed or replaced before the click"
                );
                if capture_ack {
                    receiver.pointer.set(Some(PointerMenu::Armed(token, id)));
                    Ok(MenuClickReady)
                } else {
                    Ok(MenuOpen)
                }
            }
            PointerMenu::Invoked | PointerMenu::Rejected => unreachable!(),
        }
    }

    pub(super) fn advance(
        &mut self,
        label: &str,
        frame: Frame,
        panel: &mut PluginPanel,
        window: &mut Window,
        cx: &mut Context<PluginPanel>,
    ) -> Result<bool> {
        match self {
            Self::Idle => {
                if !window.is_window_active() {
                    return Ok(false);
                }
                let index = panel
                    .session
                    .as_ref()
                    .and_then(|session| {
                        super::super::services::service_tree_rows(&session.controls)
                            .find(|row| row.selected)
                            .and_then(|row| row.index)
                    })
                    .context("The painted Services row has no menu target")?;
                let receiver = cx.global::<Receiver>();
                ensure!(
                    receiver.observed.get() == Observation::Pending,
                    "Unexpected clipboard effect before the fixture menu opened"
                );
                receiver.target.set(Some((cx.entity_id(), frame.0)));
                *self = Self::Opening;
                panel.open_service_menu(index, Some(frame), None, window, cx);
                Ok(false)
            }
            Self::Opening => {
                ensure!(
                    cx.global::<Receiver>().observed.get() == Observation::Pending,
                    "Unexpected clipboard effect before the fixture menu command"
                );
                let Some(token) = panel.focused_native_menu_token(frame, window, cx) else {
                    return Ok(false);
                };
                let data = panel
                    .session
                    .as_ref()
                    .and_then(|session| session.service_menu_snapshot.as_ref())
                    .filter(|data| data.token == token)
                    .context("The clipboard QA menu was replaced")?;
                let command = copy_command(data, label)?;
                ensure!(
                    window.is_window_active(),
                    "The fixture window lost activation"
                );
                cx.global::<Receiver>().armed.set(true);
                *self = Self::Awaiting;
                panel.finish_native_service_menu(frame, token, Some(command), window, cx);
                Ok(false)
            }
            Self::Awaiting => match cx.global::<Receiver>().observed.get() {
                Observation::Pending => Ok(false),
                Observation::Exact => Ok(true),
                Observation::Rejected => {
                    anyhow::bail!("The clipboard effect failed its fixture identity check")
                }
            },
        }
    }
}

fn copy_command(menu: &ServiceMenu, label: &str) -> Result<u32> {
    fn find(entries: &[ServiceMenuEntry], label: &str, candidates: &mut Vec<u32>) {
        for entry in entries {
            match entry {
                ServiceMenuEntry::Group {
                    enabled: true,
                    entries,
                    ..
                } => find(entries, label, candidates),
                ServiceMenuEntry::Action {
                    id,
                    label: name,
                    enabled: true,
                    checked: None,
                } if name == label => candidates.push(*id),
                _ => {}
            }
        }
    }
    let mut candidates = Vec::new();
    find(&menu.entries, label, &mut candidates);
    ensure!(
        candidates.len() == 1,
        "The fixture copy label is missing or ambiguous in the native menu"
    );
    let command = candidates[0];
    ensure!(
        menu.icons.get(&command) == Some(&ServiceMenuIcon::Copy),
        "The fixture command did not expose the expected copy presentation"
    );
    Ok(command)
}

#[cfg(test)]
mod tests {
    use super::{
        Observation, PointerMenu, Probe, Receiver, ServiceMenu, ServiceMenuEntry, ServiceMenuIcon,
        WindowInput, copy_command,
    };
    use gpui::TestAppContext;
    use project::{Project, trusted_worktrees};
    use std::path::Path;
    use util::path;

    #[test]
    fn copy_fixture_needs_one_enabled_label_and_its_own_copy_presentation() {
        let entry = |id, enabled| ServiceMenuEntry::Action {
            id,
            label: "Fixture command".into(),
            enabled,
            checked: None,
        };
        let mut menu = ServiceMenu {
            token: 1,
            entries: vec![entry(9, true), entry(4, false)],
            icons: [(9, ServiceMenuIcon::Copy), (4, ServiceMenuIcon::Copy)].into(),
        };
        assert_eq!(copy_command(&menu, "Fixture command").unwrap(), 9);
        menu.icons.remove(&9);
        assert!(copy_command(&menu, "Fixture command").is_err());
        menu.icons.insert(9, ServiceMenuIcon::Copy);
        menu.entries.push(entry(4, true));
        assert!(copy_command(&menu, "Fixture command").is_err());
        menu.entries = vec![ServiceMenuEntry::Group {
            label: "Disabled group".into(),
            enabled: false,
            entries: vec![entry(9, true)],
        }];
        assert!(copy_command(&menu, "Fixture command").is_err());
    }

    #[test]
    fn pointer_copy_requires_the_opened_row_captured_token_and_exact_click() {
        use PointerMenu::*;
        assert!(Target(4).open(4, true) == Opening);
        assert!(Target(4).open(5, true) == Rejected);
        assert!(Target(4).open(4, false) == Rejected);
        assert!(Opening.open(4, true) == Rejected);
        assert!(Captured(21, 3).finish(21, Some(3), false) == Rejected);
        assert!(Armed(21, 3).finish(22, Some(3), false) == Rejected);
        assert!(Armed(21, 3).finish(21, Some(4), false) == Rejected);
        assert!(Armed(21, 3).finish(21, Some(3), true) == Rejected);
        assert!(Armed(21, 3).finish(21, None, false) == Rejected);
        assert!(Armed(21, 3).finish(21, Some(3), false) == Invoked);
        assert!(Invoked.finish(21, Some(3), false) == Rejected);
    }

    #[gpui::test]
    async fn private_receiver_checks_exact_identity_only_after_intent(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        let root = Path::new(path!("/workspace"));
        fs.insert_tree(root, serde_json::json!({})).await;
        let project = Project::test(fs, [root], cx).await;
        let panel = cx.update(|cx| crate::tool_window::tests::test_panel(project, cx));
        panel.update(cx, |panel, cx| {
            let activate = WindowInput::FinishServiceMenu {
                token: 5,
                command: Some(9),
            };
            let owner = cx.entity_id();
            let text = "fixture-only";
            Probe::install(text, false, cx);
            let receiver = cx.global::<Receiver>();
            receiver.target.set(Some((owner, 12)));

            assert!(!panel.clipboard_intent.claim(12));
            panel.clipboard_intent.on_input(&activate, 12);
            panel.set_tab(1);
            panel.set_tab(0);
            assert!(!panel.clipboard_intent.claim(12));
            assert!(cx.global::<Receiver>().observed.get() == Observation::Pending);

            panel.clipboard_intent.on_input(&activate, 12);
            panel.clipboard_intent.on_input(&WindowInput::Snapshot, 12);
            cx.global::<Receiver>().armed.set(true);
            assert!(panel.clipboard_intent.claim(12));
            crate::tool_window::deliver_service_clipboard(12, text.to_owned(), cx);
            assert!(cx.global::<Receiver>().observed.get() == Observation::Exact);
            assert!(!panel.clipboard_intent.claim(12));

            let receiver = cx.global::<Receiver>();
            receiver.armed.set(true);
            receiver.record(owner, 13, text);
            assert!(receiver.observed.get() == Observation::Rejected);
            receiver.armed.set(true);
            receiver.record(owner, 12, "fixture");
            assert!(receiver.observed.get() == Observation::Rejected);
            Probe::finish(cx);
        });
    }
}
