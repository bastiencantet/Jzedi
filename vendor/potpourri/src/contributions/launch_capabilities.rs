use super::{Contributions, inspect_inventory};
use anyhow::Result;
use std::{collections::BTreeSet, path::Path};

#[derive(Clone, Copy, Debug, Eq, Ord, PartialEq, PartialOrd)]
pub enum LaunchCapabilityKind {
    ConfigurationType,
    ConfigurationProducer,
    RunLineMarker,
    DeploymentTypeProvider,
    DeploymentSource,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub enum LaunchCapabilityStatus {
    /// Descriptor selection alone does not establish JVM linkage or host support.
    NotVerified,
    DescriptorInactive {
        missing_requirements: Vec<String>,
        excluded_frontend: bool,
    },
}

/// A declaration, never an executable configuration or a resolved factory.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct LaunchCapability {
    pub kind: LaunchCapabilityKind,
    pub implementation: String,
    /// Absent for deployment contributions already merged into the Services spec.
    pub descriptor: Option<String>,
    pub language: Option<String>,
    /// None means the source was a merged Services binding without a class inventory.
    pub class_in_archive: Option<bool>,
    pub status: LaunchCapabilityStatus,
}

/// Present metadata for the archive alone, without selecting external providers.
/// Missing requirements refer to this inspection, not to the full installation.
pub fn inspect_launch_capabilities(path: &Path) -> Result<Vec<LaunchCapability>> {
    Ok(inspect_inventory(path)?.launch_capabilities())
}

impl Contributions {
    /// Read launch capabilities from the graph already inspected by the caller.
    /// The caller can supply a resolved graph through WindowDependencies.
    pub fn launch_capabilities(&self) -> Vec<LaunchCapability> {
        let mut rows: Vec<_> = self
            .run_declarations
            .iter()
            .filter_map(|declaration| {
                let kind = match declaration.extension_point {
                    "com.intellij.configurationType" => LaunchCapabilityKind::ConfigurationType,
                    "com.intellij.runConfigurationProducer" => {
                        LaunchCapabilityKind::ConfigurationProducer
                    }
                    "com.intellij.runLineMarkerContributor" => LaunchCapabilityKind::RunLineMarker,
                    _ => return None,
                };
                let status = if declaration.descriptor_selected {
                    LaunchCapabilityStatus::NotVerified
                } else {
                    let inactive =
                        declaration
                            .descriptor
                            .strip_prefix("module:")
                            .and_then(|name| {
                                self.inactive_content_modules
                                    .iter()
                                    .find(|module| module.name == name)
                            });
                    LaunchCapabilityStatus::DescriptorInactive {
                        missing_requirements: inactive
                            .into_iter()
                            .flat_map(|module| module.missing_requirements.iter().cloned())
                            .collect(),
                        excluded_frontend: inactive.is_some_and(|module| module.excluded_frontend),
                    }
                };
                Some(LaunchCapability {
                    kind,
                    implementation: declaration.implementation.clone(),
                    descriptor: Some(declaration.descriptor.clone()),
                    language: declaration.language.clone(),
                    class_in_archive: Some(declaration.class_in_archive),
                    status,
                })
            })
            .collect();

        let mut services = BTreeSet::new();
        for window in self
            .windows
            .iter()
            .filter(|window| window.factory == "potpourri.ServicesWindow")
        {
            services.extend(
                window
                    .servers
                    .iter()
                    .map(|name| (LaunchCapabilityKind::DeploymentTypeProvider, name)),
            );
            services.extend(window.extensions.iter().filter_map(|(point, name)| {
                (point == "com.intellij.remoteServer.deploymentSource.type")
                    .then_some((LaunchCapabilityKind::DeploymentSource, name))
            }));
        }
        rows.extend(
            services
                .into_iter()
                .map(|(kind, implementation)| LaunchCapability {
                    kind,
                    implementation: implementation.to_owned(),
                    descriptor: None,
                    language: None,
                    class_in_archive: None,
                    status: LaunchCapabilityStatus::NotVerified,
                }),
        );
        rows
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contributions::{InactiveContentModule, RunDeclaration, WindowSpec};

    #[test]
    fn launch_capabilities_preserve_homonyms_and_report_missing_optional_providers() {
        let declarations = [
            ("first.Launch", "META-INF/plugin.xml", true),
            ("second.Launch", "module:fixture.optional", false),
        ];
        let report = Contributions {
            run_declarations: declarations
                .into_iter()
                .map(|(name, descriptor, selected)| RunDeclaration {
                    extension_point: "com.intellij.configurationType",
                    implementation: name.into(),
                    descriptor: descriptor.into(),
                    language: None,
                    descriptor_selected: selected,
                    class_in_archive: true,
                })
                .collect(),
            inactive_content_modules: vec![InactiveContentModule {
                name: "fixture.optional".into(),
                required_if_available: None,
                missing_requirements: ["plugin:fixture.provider".to_owned()].into(),
                excluded_frontend: false,
                declared_actions: Default::default(),
                declared_bindings: Vec::new(),
                scan_error: None,
            }],
            ..Contributions::default()
        };
        let rows = report.launch_capabilities();
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].implementation, "first.Launch");
        assert_eq!(rows[0].status, LaunchCapabilityStatus::NotVerified);
        assert_eq!(rows[1].implementation, "second.Launch");
        assert_eq!(
            rows[1].status,
            LaunchCapabilityStatus::DescriptorInactive {
                missing_requirements: vec!["plugin:fixture.provider".into()],
                excluded_frontend: false,
            }
        );
    }

    #[test]
    fn merged_services_bindings_are_declarations_without_factory_or_class_verification() {
        let service = WindowSpec {
            id: "Services".into(),
            anchor: "bottom".into(),
            factory: "potpourri.ServicesWindow".into(),
            services: Vec::new(),
            servers: vec!["fixture.Cloud".into()],
            extensions: vec![
                (
                    "com.intellij.remoteServer.deploymentSource.type".into(),
                    "fixture.Source".into(),
                ),
                ("com.intellij.programRunner".into(), "fixture.Runner".into()),
            ],
        };
        let rows = Contributions {
            windows: vec![service.clone(), service],
            ..Contributions::default()
        }
        .launch_capabilities();
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].kind, LaunchCapabilityKind::DeploymentTypeProvider);
        assert_eq!(rows[1].kind, LaunchCapabilityKind::DeploymentSource);
        assert!(
            rows.iter()
                .all(|row| row.status == LaunchCapabilityStatus::NotVerified
                    && row.class_in_archive.is_none()
                    && row.descriptor.is_none())
        );
    }
}
