mod source;

use fs::Fs;
use gpui::{DismissEvent, EventEmitter, FocusHandle, Focusable, Global};
use settings::SettingsStore;
use source::Profile;
use ui::{Checkbox, TintColor, prelude::*};
use util::ResultExt as _;
use workspace::{ModalView, Workspace};

gpui::actions!(jzedi, [ImportIdeProfile]);

struct FirstWorkspace;
impl Global for FirstWorkspace {}

pub(crate) fn offer_on_first_workspace(cx: &mut App) {
    cx.set_global(FirstWorkspace);
}

pub(super) fn register(
    workspace: &mut Workspace,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    workspace.register_action(|_, _: &ImportIdeProfile, window, cx| scan(false, window, cx));
    if cx.has_global::<FirstWorkspace>() && workspace.project().read(cx).is_local() {
        cx.remove_global::<FirstWorkspace>();
        cx.defer_in(window, |_, window, cx| scan(true, window, cx));
    }
}

fn scan(automatic: bool, window: &mut Window, cx: &mut Context<Workspace>) {
    let discovery = cx
        .background_executor()
        .spawn(async { source::discover(paths::home_dir()) });
    cx.spawn_in(window, async move |workspace, cx| {
        let profiles = discovery.await;
        if automatic && profiles.is_empty() {
            return;
        }
        workspace
            .update_in(cx, |workspace, window, cx| {
                if workspace.has_active_modal(window, cx) {
                    return;
                }
                workspace.toggle_modal(window, cx, move |_, cx| {
                    let selections = profiles
                        .iter()
                        .map(|profile| vec![true; profile.preferences.len()])
                        .collect();
                    ImportPanel {
                        focus: cx.focus_handle(),
                        profiles,
                        selections,
                        index: 0,
                        saving: false,
                        error: false,
                    }
                });
            })
            .log_err();
    })
    .detach();
}

struct ImportPanel {
    focus: FocusHandle,
    profiles: Vec<Profile>,
    selections: Vec<Vec<bool>>,
    index: usize,
    saving: bool,
    error: bool,
}

impl ModalView for ImportPanel {
    fn fade_out_background(&self) -> bool {
        true
    }
}
impl EventEmitter<DismissEvent> for ImportPanel {}
impl Focusable for ImportPanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}

impl ImportPanel {
    fn import(&mut self, cx: &mut Context<Self>) {
        if self.saving {
            return;
        }
        let Some(profile) = self.profiles.get(self.index) else {
            return;
        };
        let choices = profile
            .preferences
            .iter()
            .zip(&self.selections[self.index])
            .filter(|(_, checked)| **checked)
            .map(|(setting, _)| setting.clone())
            .collect::<Vec<_>>();
        if choices.is_empty() {
            return;
        }
        self.saving = true;
        self.error = false;
        cx.notify();
        let write = cx
            .global::<SettingsStore>()
            .update_settings_file_with_completion(<dyn Fs>::global(cx), move |settings, _| {
                for setting in choices {
                    setting.apply(settings);
                }
            });
        cx.spawn(async move |panel, cx| {
            let success = write
                .await
                .log_err()
                .and_then(|result| result.log_err())
                .is_some();
            panel
                .update(cx, |panel, cx| {
                    panel.saving = false;
                    if success {
                        cx.emit(DismissEvent);
                    } else {
                        panel.error = true;
                        cx.notify();
                    }
                })
                .log_err();
        })
        .detach();
    }
}

impl Render for ImportPanel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let colors = cx.theme().colors();
        let width = px(680.).min(window.viewport_size().width * 0.94);
        let content_height = self
            .profiles
            .iter()
            .map(|profile| 84. + 30. * profile.preferences.len() as f32)
            .fold(32. * self.profiles.len() as f32 + 16., f32::max);
        let height = px(content_height.clamp(218., 360.)).min(window.viewport_size().height * 0.56);
        let selected = self.profiles.get(self.index);
        let can_apply = self
            .selections
            .get(self.index)
            .is_some_and(|choices| choices.contains(&true));
        let list = v_flex()
            .id("ide-profiles")
            .overflow_y_scroll()
            .w(width * 0.36)
            .h(height)
            .bg(colors.editor_background)
            .border_r_1()
            .border_color(colors.border)
            .p_2()
            .children(self.profiles.iter().enumerate().map(|(index, profile)| {
                let active = index == self.index;
                h_flex()
                    .id(("profile", index))
                    .h(px(32.))
                    .flex_none()
                    .rounded_md()
                    .gap_2()
                    .px_2()
                    .cursor_pointer()
                    .when(active, |row| row.bg(colors.element_selected))
                    .when(!active, |row| {
                        row.hover(|style| style.bg(colors.element_hover))
                    })
                    .child(Icon::new(IconName::Code).color(if active {
                        Color::Accent
                    } else {
                        Color::Muted
                    }))
                    .child(
                        div()
                            .min_w_0()
                            .flex_1()
                            .child(Label::new(profile.name.clone()).truncate()),
                    )
                    .on_click(cx.listener(move |panel, _, _, cx| {
                        if !panel.saving {
                            panel.index = index;
                            cx.notify();
                        }
                    }))
            }));
        let body =
            if let Some(profile) = selected {
                let options =
                    v_flex()
                        .id("import-options")
                        .overflow_y_scroll()
                        .h(height)
                        .flex_1()
                        .min_w_0()
                        .p_4()
                        .child(Label::new("Settings to import").weight(gpui::FontWeight::SEMIBOLD))
                        .child(
                            div().mt_1().mb_2().child(
                                Label::new("Checked values replace your current settings.")
                                    .size(LabelSize::Small)
                                    .color(Color::Muted),
                            ),
                        )
                        .children(profile.preferences.iter().enumerate().map(
                            |(index, setting)| {
                                let (label, value) = setting.preview();
                                let checked = self.selections[self.index][index];
                                let profile_index = self.index;
                                h_flex()
                                    .flex_none()
                                    .h(px(30.))
                                    .gap_2()
                                    .justify_between()
                                    .child(
                                        Checkbox::new(("import", index), checked.into())
                                            .label(label)
                                            .on_click(cx.listener(
                                                move |panel, state: &ui::ToggleState, _, cx| {
                                                    if !panel.saving {
                                                        panel.selections[profile_index][index] =
                                                            state.selected();
                                                        cx.notify();
                                                    }
                                                },
                                            )),
                                    )
                                    .child(
                                        div().min_w_0().child(
                                            Label::new(value).truncate().color(Color::Muted),
                                        ),
                                    )
                            },
                        ));
                h_flex().child(list).child(options)
            } else {
                h_flex().p_5().child(Label::new(
                    "No supported IDE profiles found on this computer.",
                ))
            };
        v_flex()
            .track_focus(&self.focus)
            .key_context("ImportIdeProfile")
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .elevation_3(cx)
            .w(width)
            .overflow_hidden()
            .child(
                h_flex()
                    .h(px(46.))
                    .px_4()
                    .border_b_1()
                    .border_color(colors.border)
                    .child(
                        Label::new("Import IDE Profile")
                            .size(LabelSize::Large)
                            .weight(gpui::FontWeight::SEMIBOLD),
                    ),
            )
            .child(body)
            .child(
                h_flex()
                    .border_t_1()
                    .border_color(colors.border)
                    .px_4()
                    .h(px(52.))
                    .gap_2()
                    .child(
                        div().min_w_0().flex_1().child(
                            if self.error {
                                Label::new(
                                    "Could not save settings. Check settings.json and retry.",
                                )
                                .color(Color::Error)
                            } else {
                                Label::new("Accounts, plugins and custom shortcuts are excluded.")
                                    .color(Color::Muted)
                            }
                            .size(LabelSize::Small)
                            .truncate(),
                        ),
                    )
                    .child(
                        Button::new(
                            "skip-import",
                            if selected.is_some() { "Skip" } else { "Close" },
                        )
                        .disabled(self.saving)
                        .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                    )
                    .when(selected.is_some(), |footer| {
                        footer.child(
                            Button::new(
                                "import-profile",
                                if self.saving { "Saving…" } else { "Import" },
                            )
                            .style(ButtonStyle::Tinted(TintColor::Accent))
                            .width(px(80.))
                            .disabled(!can_apply || self.saving)
                            .on_click(cx.listener(|panel, _, _, cx| panel.import(cx))),
                        )
                    }),
            )
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use source::Preference;

    #[gpui::test]
    async fn import_writes_only_checked_values_and_keeps_comments(cx: &mut gpui::TestAppContext) {
        let fs = fs::FakeFs::new(cx.background_executor.clone());
        fs.create_dir(paths::settings_file().parent().unwrap())
            .await
            .unwrap();
        fs.insert_file(
            paths::settings_file(),
            br#"{
            // My preferences
            "ui_font_size": 18, "buffer_font_size": 12
        }"#
            .to_vec(),
        )
        .await;
        let panel = cx.update(|cx| {
            let store = SettingsStore::new(cx, &settings::default_settings());
            cx.set_global(store);
            <dyn Fs>::set_global(fs.clone(), cx);
            cx.new(|cx| ImportPanel {
                profiles: vec![Profile {
                    name: "IDE".into(),
                    preferences: vec![Preference::Size(20.), Preference::HardTabs(true)],
                }],
                selections: vec![vec![false, true]],
                focus: cx.focus_handle(),
                index: 0,
                saving: false,
                error: false,
            })
        });
        panel.update(cx, |panel, cx| panel.import(cx));
        cx.run_until_parked();
        panel.read_with(cx, |panel, _| assert!(!panel.error && !panel.saving));
        let text = fs.load(paths::settings_file()).await.unwrap();
        assert!(text.contains("// My preferences"));
        let settings: serde_json::Value = settings::parse_json_with_comments(&text).unwrap();
        assert_eq!(settings["ui_font_size"], 18);
        assert_eq!(settings["buffer_font_size"], 12);
        assert_eq!(settings["hard_tabs"], true);
    }
}
