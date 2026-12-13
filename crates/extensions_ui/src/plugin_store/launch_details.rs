use super::Store;
use gpui::{FontWeight, Task};
use potpourri::contributions::{
    LaunchCapability, LaunchCapabilityKind, LaunchCapabilityStatus, inspect_launch_capabilities,
};
use std::path::Path;
use ui::{Tooltip, islands::tokens, prelude::*};

enum Report {
    Checking,
    Unreadable,
    Inspected(Vec<LaunchCapability>),
}

pub(super) struct LaunchDetails {
    disabled: bool,
    report: Report,
    _inspection: Task<()>,
}

impl Store {
    pub(super) fn toggle_launch_details(
        &mut self,
        archive: &Path,
        disabled: bool,
        cx: &mut Context<Self>,
    ) {
        if self.busy.is_some() {
            return;
        }
        if self
            .launch_details
            .as_ref()
            .is_some_and(|(path, _)| path == archive)
        {
            self.launch_details = None;
        } else {
            let path = archive.to_path_buf();
            let details = cx.new(|cx: &mut Context<LaunchDetails>| {
                let archive = path.clone();
                let inspection = cx.spawn(async move |this, cx| {
                    let result = cx
                        .background_spawn(async move { inspect_launch_capabilities(&archive) })
                        .await;
                    this.update(cx, |details, cx| {
                        details.report = match result {
                            Ok(entries) => Report::Inspected(entries),
                            Err(_) => Report::Unreadable,
                        };
                        cx.notify();
                    })
                    .ok();
                });
                LaunchDetails {
                    disabled,
                    report: Report::Checking,
                    _inspection: inspection,
                }
            });
            self.launch_details = Some((path, details));
        }
        cx.notify();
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
    fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
        render_report(&self.report, self.disabled)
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
}
