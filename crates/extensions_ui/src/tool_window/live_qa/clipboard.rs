use super::*;
use anyhow::Context as _;
use potpourri::bridge::windows::{ServiceMenu, ServiceMenuEntry, ServiceMenuIcon};

#[derive(Clone, Copy, PartialEq, Eq)]
enum Observation {
    Pending,
    Exact,
    Rejected,
}

struct Receiver {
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

    pub(super) fn install(expected: &str, cx: &mut App) {
        cx.set_global(Receiver {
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
        Observation, Probe, Receiver, ServiceMenu, ServiceMenuEntry, ServiceMenuIcon, WindowInput,
        copy_command,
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
            Probe::install(text, cx);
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
