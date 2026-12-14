mod dependencies;

use super::{Installed, Store};
use dependencies::{Candidate, Inventory, ProviderState, Requirement};
use gpui::{FocusHandle, FontWeight, Task};
use potpourri::contributions::{LaunchCapability, LaunchCapabilityKind, LaunchCapabilityStatus};
use std::{collections::BTreeMap, path::PathBuf, time::Duration};
use ui::{Tooltip, islands::tokens, prelude::*};

enum Report {
    Checking,
    Unreadable,
    Inspected(Vec<LaunchCapability>),
}

struct ProviderPage {
    key: String,
    provider: Candidate,
}

pub(super) struct LaunchDetails {
    archive: PathBuf,
    id: usize,
    disabled: bool,
    report: Report,
    inventory: Option<Inventory>,
    requirements: Vec<Requirement>,
    provider_page: Option<ProviderPage>,
    summary_focus: FocusHandle,
    back_focus: FocusHandle,
    links: BTreeMap<String, FocusHandle>,
    _inspection: Task<()>,
    navigation: Option<Task<()>>,
    notice: Option<&'static str>,
}

impl Store {
    pub(super) fn toggle_launch_details(
        &mut self,
        item: &Installed,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.busy.is_some() {
            return;
        }
        let archive = item.path();
        if self
            .launch_details
            .as_ref()
            .is_some_and(|(path, _)| path == &archive)
        {
            self.launch_details = None;
        } else {
            let details = cx.new(|cx| LaunchDetails::new(archive.clone(), item, window, cx));
            self.launch_details = Some((archive, details));
        }
        cx.notify();
    }
}

impl LaunchDetails {
    fn new(archive: PathBuf, item: &Installed, window: &Window, cx: &mut Context<Self>) -> Self {
        let id = item.id;
        let inspection = cx.spawn_in(window, {
            let archive = archive.clone();
            async move |this, cx| {
                let mut previous = None;
                loop {
                    let result = cx
                        .background_spawn({
                            let archive = archive.clone();
                            let previous = previous.clone();
                            async move {
                                let inventory = Inventory::read(&archive, id);
                                if previous.as_ref() == Some(&inventory) {
                                    return None;
                                }
                                let inspected = inventory.inspect();
                                Some(if Inventory::read(&archive, id) == inventory {
                                    (Some(inventory), inspected)
                                } else {
                                    (None, None)
                                })
                            }
                        })
                        .await;
                    if let Some((inventory, inspected)) = result {
                        previous.clone_from(&inventory);
                        let alive = cx
                            .update(|window, cx| {
                                let Some(details) = this.upgrade() else {
                                    return false;
                                };
                                details.update(cx, |details, cx| {
                                    details.update_inventory(inventory, inspected, window, cx);
                                });
                                true
                            })
                            .unwrap_or(false);
                        if !alive {
                            return;
                        }
                    }
                    cx.background_executor().timer(Duration::from_secs(2)).await;
                }
            }
        });
        Self {
            archive,
            id,
            disabled: item.disabled,
            report: Report::Checking,
            inventory: None,
            requirements: Vec::new(),
            provider_page: None,
            summary_focus: cx.focus_handle(),
            back_focus: cx.focus_handle(),
            links: BTreeMap::new(),
            _inspection: inspection,
            navigation: None,
            notice: None,
        }
    }

    fn update_inventory(
        &mut self,
        inventory: Option<Inventory>,
        inspected: Option<(Vec<LaunchCapability>, bool, Vec<Requirement>)>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.inventory = inventory;
        self.navigation = None;
        self.notice = None;
        match inspected {
            Some((entries, disabled, requirements)) => {
                self.report = Report::Inspected(entries);
                self.disabled = disabled;
                self.requirements = requirements;
            }
            None => {
                self.report = if self.inventory.is_some() {
                    Report::Unreadable
                } else {
                    Report::Checking
                };
                self.requirements.clear();
            }
        }
        self.links.retain(|key, _| {
            self.requirements.iter().any(|requirement| {
                requirement.key == *key && matches!(requirement.state, ProviderState::Installed(_))
            })
        });
        for requirement in &self.requirements {
            if matches!(requirement.state, ProviderState::Installed(_)) {
                self.links
                    .entry(requirement.key.clone())
                    .or_insert_with(|| cx.focus_handle());
            }
        }
        if self
            .provider_page
            .as_ref()
            .is_some_and(|page| self.installed_provider(&page.key) != Some(&page.provider))
        {
            if self.back_focus.contains_focused(window, cx) {
                self.back(window, cx);
            } else {
                self.provider_page = None;
            }
        }
        cx.notify();
    }

    fn installed_provider(&self, key: &str) -> Option<&Candidate> {
        self.requirements
            .iter()
            .find_map(|requirement| match &requirement.state {
                ProviderState::Installed(provider) if requirement.key == key => Some(provider),
                _ => None,
            })
    }

    fn open_provider(&mut self, key: String, window: &Window, cx: &mut Context<Self>) {
        let Some(expected) = self.inventory.clone() else {
            return;
        };
        let Some(provider) = self.installed_provider(&key).cloned() else {
            return;
        };
        let archive = self.archive.clone();
        let id = self.id;
        self.navigation = Some(cx.spawn_in(window, async move |this, cx| {
            let observed = cx
                .background_spawn(async move { Inventory::read(&archive, id) })
                .await;
            let _ = cx.update(|window, cx| {
                let Some(details) = this.upgrade() else {
                    return;
                };
                details.update(cx, |details, cx| {
                    if observed == expected
                        && details.inventory.as_ref() == Some(&observed)
                        && details.installed_provider(&key) == Some(&provider)
                    {
                        details.show_provider(key, provider, window, cx);
                    } else {
                        details.notice = Some(
                            "The installed provider changed. Review the refreshed dependencies.",
                        );
                        cx.notify();
                    }
                });
            });
        }));
    }

    fn show_provider(
        &mut self,
        key: String,
        provider: Candidate,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.provider_page = Some(ProviderPage { key, provider });
        self.back_focus.focus(window, cx);
        cx.notify();
    }

    fn back(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        if let Some(page) = self.provider_page.take() {
            self.links
                .get(&page.key)
                .unwrap_or(&self.summary_focus)
                .focus(window, cx);
            cx.notify();
        }
    }
}

fn metadata_line(text: impl Into<SharedString>) -> Label {
    Label::new(text).size(LabelSize::Small).color(Color::Muted)
}

fn kind_label(kind: LaunchCapabilityKind) -> &'static str {
    match kind {
        LaunchCapabilityKind::ConfigurationType => "Configuration type",
        LaunchCapabilityKind::ConfigurationProducer => "Context producer",
        LaunchCapabilityKind::RunLineMarker => "Editor run marker",
        LaunchCapabilityKind::DeploymentTypeProvider => "Deployment type provider",
        LaunchCapabilityKind::DeploymentSource => "Deployment source",
    }
}

fn status_text(entry: &LaunchCapability) -> &'static str {
    match &entry.status {
        LaunchCapabilityStatus::NotVerified => "Host support not verified",
        LaunchCapabilityStatus::DescriptorInactive {
            excluded_frontend: true,
            ..
        } => "Descriptor excluded from the local profile",
        LaunchCapabilityStatus::DescriptorInactive { .. } => {
            "Descriptor inactive in this inspection"
        }
    }
}

fn row(index: usize, entry: &LaunchCapability) -> impl IntoElement {
    let name = entry
        .implementation
        .rsplit('.')
        .next()
        .unwrap_or(&entry.implementation);
    let provenance = match &entry.descriptor {
        Some(descriptor) => format!("{} · {descriptor}", entry.implementation),
        None => format!("{} · Services declaration", entry.implementation),
    };
    let implementation = entry.implementation.clone();
    let kind = kind_label(entry.kind);
    let kind_and_scope = match &entry.language {
        Some(language) => format!("{kind} · {language} · {}", status_text(entry)),
        None => format!("{kind} · {}", status_text(entry)),
    };
    v_flex()
        .id(("launch-declaration", index))
        .debug_selector(move || format!("launch-declaration-{index}"))
        .min_w_0()
        .gap(tokens::scaled(tokens::SPACING_XS))
        .child(
            Label::new(name.to_owned())
                .weight(FontWeight::SEMIBOLD)
                .truncate(),
        )
        .child(
            div()
                .min_w_0()
                .debug_selector(move || format!("launch-provider-{implementation}"))
                .child(metadata_line(provenance.clone()).truncate()),
        )
        .tooltip(move |_, cx| Tooltip::simple(provenance.clone(), cx))
        .child(metadata_line(kind_and_scope))
        .when(entry.class_in_archive == Some(false), |row| {
            row.child(metadata_line("Implementation not found in this archive"))
        })
        .when_some(
            match &entry.status {
                LaunchCapabilityStatus::DescriptorInactive {
                    missing_requirements,
                    ..
                } if !missing_requirements.is_empty() => Some(format!(
                    "Required outside this archive · {}",
                    missing_requirements.join(", ")
                )),
                _ => None,
            },
            |row, requirements| {
                row.child(
                    div()
                        .id("launch-requirements")
                        .debug_selector(move || format!("launch-requirements-{index}"))
                        .min_w_0()
                        .child(metadata_line(requirements.clone()).truncate())
                        .tooltip(move |_, cx| Tooltip::simple(requirements.clone(), cx)),
                )
            },
        )
}

fn render_report(report: &Report, disabled: bool) -> Div {
    let body = v_flex()
        .min_w_0()
        .gap(tokens::scaled(tokens::SPACING_MD))
        .child(Label::new("Run/Debug declarations").weight(FontWeight::SEMIBOLD))
        .child(metadata_line(
            "Archive inspection only. Factory choices and execution are not verified.",
        ))
        .when(disabled, |body| {
            body.child(metadata_line("Plugin disabled"))
        });

    match report {
        Report::Checking => body.child(metadata_line("Checking archive…")),
        Report::Unreadable => body.child(metadata_line("Run/Debug inspection unavailable")),
        Report::Inspected(entries) if entries.is_empty() => body.child(metadata_line(
            "No Run/Debug declarations found in this inspection",
        )),
        Report::Inspected(entries) => body.children(
            entries
                .iter()
                .enumerate()
                .map(|(index, entry)| row(index, entry)),
        ),
    }
}

impl Render for LaunchDetails {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if let Some(page) = &self.provider_page
            && let Some(provider) = &page.provider.installed
        {
            return v_flex()
                .gap(tokens::scaled(tokens::SPACING_SM))
                .child(
                    Button::new("dependency-back", "Back to Dependencies")
                        .style(ButtonStyle::Subtle)
                        .debug_selector(|| "dependency-back".into())
                        .track_focus(&self.back_focus)
                        .tab_index(0isize)
                        .on_click(cx.listener(|details, _, window, cx| details.back(window, cx))),
                )
                .on_action(cx.listener(|details, _: &menu::Cancel, window, cx| {
                    cx.stop_propagation();
                    details.back(window, cx);
                }))
                .child(Label::new(provider.name.clone()).weight(FontWeight::SEMIBOLD))
                .child(metadata_line(format!(
                    "{} · {} · {}",
                    provider.version,
                    if provider.disabled {
                        "Disabled"
                    } else {
                        "Enabled"
                    },
                    page.key,
                )))
                .child(metadata_line("Manage this plugin from the Installed tab."));
        }

        let requirements =
            v_flex()
                .track_focus(&self.summary_focus)
                .min_w_0()
                .gap(tokens::scaled(tokens::SPACING_XS))
                .when(!self.requirements.is_empty(), |body| {
                    body.child(Label::new("Dependencies").weight(FontWeight::SEMIBOLD))
                        .child(metadata_line(
                            "Installed state and descriptor matches. Runtime support is unchecked.",
                        ))
                        .children(self.requirements.iter().enumerate().map(
                            |(index, requirement)| self.requirement_row(index, requirement, cx),
                        ))
                })
                .when_some(self.notice, |body, notice| {
                    body.child(metadata_line(notice))
                });
        v_flex()
            .gap(tokens::scaled(tokens::SPACING_MD))
            .child(requirements)
            .child(render_report(&self.report, self.disabled))
    }
}

impl LaunchDetails {
    fn requirement_row(&self, index: usize, requirement: &Requirement, cx: &Context<Self>) -> Div {
        let status = match &requirement.state {
            ProviderState::Installed(provider)
                if provider
                    .installed
                    .as_ref()
                    .is_some_and(|item| item.disabled) =>
            {
                "Installed provider disabled"
            }
            ProviderState::Installed(_) => "Enabled installed provider",
            ProviderState::LocalArchive => "Local dependency archive found",
            ProviderState::Multiple => "Multiple matching providers",
            ProviderState::CatalogModule => "Catalog module · local availability unchecked",
            ProviderState::ProductIdentity => "Product capability unavailable in this profile",
            ProviderState::Unverified => "Provider inventory incomplete",
            ProviderState::Missing => "No enabled provider found",
        };
        let mut row = v_flex()
            .min_w_0()
            .gap(tokens::scaled(tokens::SPACING_XS))
            .child(Label::new(requirement.key.clone()).truncate())
            .child(metadata_line(format!(
                "{} · {status}",
                if requirement.optional {
                    "Optional"
                } else {
                    "Required"
                },
            )));
        if let Some(focus) = self.links.get(&requirement.key) {
            let key = requirement.key.clone();
            row = row.child(
                Button::new(("dependency-provider", index), "View Installed Provider")
                    .style(ButtonStyle::Subtle)
                    .debug_selector(move || format!("dependency-provider-{index}"))
                    .track_focus(focus)
                    .tab_index(0isize)
                    .on_click(cx.listener(move |details, _, window, cx| {
                        details.open_provider(key.clone(), window, cx);
                    })),
            );
        }
        row
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::TestAppContext;

    #[gpui::test]
    fn installed_launch_details_render_both_homonyms_when_a_provider_is_missing(
        cx: &mut TestAppContext,
    ) {
        struct Fixture(Report);

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                render_report(&self.0, false)
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| {
            Fixture(Report::Inspected(vec![
                LaunchCapability {
                    kind: LaunchCapabilityKind::ConfigurationType,
                    implementation: "first.Launch".into(),
                    descriptor: Some("META-INF/plugin.xml".into()),
                    language: None,
                    class_in_archive: Some(true),
                    status: LaunchCapabilityStatus::NotVerified,
                },
                LaunchCapability {
                    kind: LaunchCapabilityKind::ConfigurationType,
                    implementation: "second.Launch".into(),
                    descriptor: Some("module:fixture.optional".into()),
                    language: None,
                    class_in_archive: Some(true),
                    status: LaunchCapabilityStatus::DescriptorInactive {
                        missing_requirements: vec!["plugin:fixture.provider".into()],
                        excluded_frontend: false,
                    },
                },
            ]))
        });
        let first = cx.debug_bounds("launch-declaration-0").expect("first type");
        let second = cx
            .debug_bounds("launch-declaration-1")
            .expect("second type");
        assert!(first.center().y < second.center().y);
        assert!(cx.debug_bounds("launch-provider-first.Launch").is_some());
        assert!(cx.debug_bounds("launch-provider-second.Launch").is_some());
        assert!(cx.debug_bounds("launch-requirements-0").is_none());
        assert!(cx.debug_bounds("launch-requirements-1").is_some());
        fixture.read_with(cx, |fixture, _| {
            let Report::Inspected(entries) = &fixture.0 else {
                unreachable!()
            };
            assert_eq!(status_text(&entries[0]), "Host support not verified");
            assert_eq!(
                status_text(&entries[1]),
                "Descriptor inactive in this inspection"
            );
        });
    }

    #[gpui::test]
    fn provider_back_restores_keyboard_focus_and_retired_target_is_closed(cx: &mut TestAppContext) {
        use gpui::{KeyUpEvent, Keystroke};

        const KEY: &str = "plugin:fixture.feature";
        fn requirement(provider: Candidate) -> Requirement {
            Requirement {
                key: KEY.to_owned(),
                optional: false,
                state: ProviderState::Installed(provider),
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (details, cx) = cx.add_window_view(|_, cx| LaunchDetails {
            archive: "source.jar".into(),
            id: 1,
            disabled: false,
            report: Report::Inspected(Vec::new()),
            inventory: None,
            requirements: Vec::new(),
            provider_page: None,
            summary_focus: cx.focus_handle(),
            back_focus: cx.focus_handle(),
            links: BTreeMap::new(),
            _inspection: Task::ready(()),
            navigation: None,
            notice: None,
        });
        let provider = dependencies::fixture_provider("provider-v1.jar", false);
        details.update_in(cx, |details, window, cx| {
            details.update_inventory(
                None,
                Some((Vec::new(), false, vec![requirement(provider.clone())])),
                window,
                cx,
            );
        });
        assert!(cx.debug_bounds("dependency-provider-0").is_some());
        details.update_in(cx, |details, window, cx| {
            details.show_provider(KEY.into(), provider.clone(), window, cx);
            assert!(details.back_focus.is_focused(window));
        });
        assert!(cx.debug_bounds("dependency-back").is_some());
        cx.simulate_keystrokes("enter");
        cx.simulate_event(KeyUpEvent {
            keystroke: Keystroke::parse("enter").unwrap(),
        });
        details.update_in(cx, |details, window, _| {
            assert!(details.provider_page.is_none());
            assert!(details.links[KEY].is_focused(window));
        });

        details.update_in(cx, |details, window, cx| {
            details.show_provider(KEY.into(), provider, window, cx);
            let disabled = dependencies::fixture_provider("provider-v1.jar", true);
            details.update_inventory(
                None,
                Some((Vec::new(), false, vec![requirement(disabled.clone())])),
                window,
                cx,
            );
            assert!(details.provider_page.is_none());
            assert_eq!(details.installed_provider(KEY), Some(&disabled));
            assert!(details.links[KEY].is_focused(window));

            details.show_provider(KEY.into(), disabled, window, cx);
            let replacement = dependencies::fixture_provider("provider-v2.jar", false);
            details.update_inventory(
                None,
                Some((Vec::new(), false, vec![requirement(replacement.clone())])),
                window,
                cx,
            );
            assert!(details.provider_page.is_none());
            assert_eq!(details.installed_provider(KEY), Some(&replacement));
            assert!(details.links[KEY].is_focused(window));
        });
    }
}
