//! Read-only description of the frontend side of a split plugin.
use super::{BACKEND_ROLE, ContentModule, attr, remote_role};
use anyhow::{Result, ensure};
use std::collections::{BTreeMap, BTreeSet, HashSet};

/// A dependency-ordered projection. No descriptor in it is activated.
#[derive(Debug)]
pub struct FrontendGraph {
    pub modules: Vec<FrontendModule>,
    /// Members of a dependency cycle and modules ordered behind one.
    pub ordering_blocked: Vec<String>,
    /// Repeated extension implementations or competing service implementations.
    pub provider_conflicts: Vec<(String, String)>,
}

#[derive(Debug)]
pub struct FrontendModule {
    pub name: String,
    pub descriptor_present: bool,
    pub required_if_available: Option<String>,
    pub frontend_dependencies: BTreeSet<String>,
    pub required_roles: BTreeSet<String>,
    /// Prerequisites seen in the backend graph. They still need a frontend classpath.
    pub backend_prerequisites: BTreeSet<String>,
    pub unresolved_prerequisites: BTreeSet<String>,
    pub providers: Vec<FrontendProvider>,
}

#[derive(Debug)]
pub struct FrontendProvider {
    pub point: String,
    pub implementation: String,
    /// Service interface, or the implementation for extensions and self-bound services.
    pub binding: String,
    pub order: Option<String>,
}

pub(super) fn project(
    modules: &[ContentModule<'_>],
    local: &HashSet<String>,
    external: &HashSet<String>,
) -> Result<Option<FrontendGraph>> {
    let frontend: BTreeMap<_, _> = modules
        .iter()
        .filter(|module| !module.local)
        .map(|module| (format!("module:{}", module.name), module))
        .collect();
    if frontend.is_empty() {
        return Ok(None);
    }

    let mut pending = BTreeMap::new();
    let mut seen = BTreeSet::new();
    let mut conflicts = BTreeSet::new();
    let mut provider_count = 0;
    for (id, module) in &frontend {
        let mut projection = FrontendModule {
            name: module.name.to_owned(),
            descriptor_present: module.descriptor.is_some(),
            required_if_available: module.required_if_available.clone(),
            frontend_dependencies: BTreeSet::new(),
            required_roles: BTreeSet::new(),
            backend_prerequisites: BTreeSet::new(),
            unresolved_prerequisites: BTreeSet::new(),
            providers: Vec::new(),
        };
        if remote_role(id) {
            projection.required_roles.insert(id.clone());
        }
        for key in module
            .required
            .iter()
            .chain(module.required_if_available.iter())
        {
            if remote_role(key) || key == BACKEND_ROLE {
                projection.required_roles.insert(key.clone());
            } else if frontend.contains_key(key) {
                projection.frontend_dependencies.insert(key.clone());
            } else if local.contains(key) || external.contains(key) {
                projection.backend_prerequisites.insert(key.clone());
            } else {
                projection.unresolved_prerequisites.insert(key.clone());
            }
        }
        if let Some(descriptor) = &module.descriptor {
            for group in descriptor
                .root_element()
                .children()
                .filter(|n| n.has_tag_name("extensions"))
            {
                let namespace = attr(group, "defaultExtensionNs");
                for node in group.children().filter(roxmltree::Node::is_element) {
                    let tag = node.tag_name().name();
                    let point = if namespace.is_empty() {
                        tag.to_owned()
                    } else {
                        format!("{namespace}.{tag}")
                    };
                    let service = matches!(
                        point.as_str(),
                        "com.intellij.applicationService"
                            | "com.intellij.projectService"
                            | "com.intellij.moduleService"
                    );
                    let implementation = if service {
                        attr(node, "serviceImplementation")
                    } else {
                        attr(node, "implementation")
                    };
                    if implementation.is_empty() {
                        continue;
                    }
                    provider_count += 1;
                    let contract = attr(node, "serviceInterface");
                    let key = if service && !contract.is_empty() {
                        contract
                    } else {
                        implementation
                    };
                    let order = node.attribute("order");
                    ensure!(
                        provider_count <= 512
                            && [point.as_str(), key, implementation].iter().all(|value| {
                                value.len() <= 512 && !value.chars().any(char::is_control)
                            })
                            && order
                                .is_none_or(|value| value.len() <= 512
                                    && !value.chars().any(char::is_control)),
                        "Invalid or excessive frontend provider declarations"
                    );
                    let pair = (point.clone(), key.to_owned());
                    if !seen.insert(pair.clone()) {
                        conflicts.insert(pair);
                    }
                    projection.providers.push(FrontendProvider {
                        point,
                        implementation: implementation.to_owned(),
                        binding: key.to_owned(),
                        order: order.map(str::to_owned),
                    });
                }
            }
        }
        pending.insert(id.clone(), projection);
    }

    let mut ordered = Vec::new();
    let mut emitted = BTreeSet::new();
    while let Some(id) = pending.iter().find_map(|(id, module)| {
        module
            .frontend_dependencies
            .is_subset(&emitted)
            .then(|| id.clone())
    }) {
        ordered.push(pending.remove(&id).expect("Selected from pending"));
        emitted.insert(id);
    }
    let ordering_blocked = pending.keys().cloned().collect();
    ordered.extend(pending.into_values());
    Ok(Some(FrontendGraph {
        modules: ordered,
        ordering_blocked,
        provider_conflicts: conflicts.into_iter().collect(),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contributions::local_content_modules;
    use anyhow::Context;
    use roxmltree::Document;
    use std::collections::HashMap;

    #[test]
    fn frontend_projection_orders_declared_dependencies_without_activating_them() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin><id>example</id><content>
                <module name="a.view"/><module name="z.front"/>
                <module name="local.shared" loading="required"/>
                <module name="absent.front" required-if-available="intellij.platform.frontend.split"/>
               </content></idea-plugin>"#,
        )?;
        let descriptors = HashMap::from([
            (
                "z.front.xml".into(),
                br#"<idea-plugin><dependencies>
                    <module name="intellij.platform.frontend"/><module name="local.shared"/>
                   </dependencies><extensions defaultExtensionNs="com.intellij">
                    <example.proxy implementation="example.ProjectProxy" order="first"/>
                    <projectService serviceInterface="example.ProjectContract"
                                    serviceImplementation="example.ProjectService"/>
                   </extensions></idea-plugin>"#
                    .to_vec(),
            ),
            (
                "a.view.xml".into(),
                br#"<idea-plugin><dependencies>
                    <module name="z.front"/><module name="missing.client"/>
                   </dependencies></idea-plugin>"#
                    .to_vec(),
            ),
            ("local.shared.xml".into(), b"<idea-plugin/>".to_vec()),
        ]);
        let external = HashSet::from([
            "module:intellij.platform.frontend".into(),
            "module:intellij.platform.frontend.split".into(),
            "module:z.front".into(),
        ]);
        let (modules, local) = local_content_modules(&root, &descriptors, "example", &external)?;
        assert!(!local.contains("module:z.front"));
        assert!(!local.contains("module:a.view"));
        assert!(local.contains("module:local.shared"));
        let graph = project(&modules, &local, &external)?.context("Missing frontend graph")?;
        assert_eq!(
            graph
                .modules
                .iter()
                .map(|module| module.name.as_str())
                .collect::<Vec<_>>(),
            ["absent.front", "z.front", "a.view"],
        );
        assert!(!graph.modules[0].descriptor_present);
        assert!(
            graph.modules[1]
                .required_roles
                .contains("module:intellij.platform.frontend")
        );
        assert!(
            graph.modules[1]
                .backend_prerequisites
                .contains("module:local.shared")
        );
        assert!(
            graph.modules[2]
                .unresolved_prerequisites
                .contains("module:missing.client")
        );
        assert_eq!(
            graph.modules[1].providers[0].order.as_deref(),
            Some("first")
        );
        let providers = &graph.modules[1].providers;
        assert_eq!(providers[0].binding, "example.ProjectProxy");
        assert_eq!(providers[1].binding, "example.ProjectContract");
        assert_eq!(providers[1].implementation, "example.ProjectService");
        assert!(graph.ordering_blocked.is_empty());
        Ok(())
    }

    #[test]
    fn frontend_projection_reports_cycles_and_duplicate_bindings() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin><content><module name="a"/><module name="b"/></content></idea-plugin>"#,
        )?;
        let descriptor = |dependency: &str| {
            format!(
            r#"<idea-plugin><dependencies><module name="{dependency}"/>
                <module name="intellij.platform.frontend"/></dependencies>
                <extensions defaultExtensionNs="com.intellij">
                  <projectService serviceInterface="example.Client" serviceImplementation="example.{dependency}"/>
                  <example.proxy implementation="example.Common"/>
                </extensions></idea-plugin>"#
        ).into_bytes()
        };
        let descriptors = HashMap::from([
            ("a.xml".into(), descriptor("b")),
            ("b.xml".into(), descriptor("a")),
        ]);
        let (modules, local) = local_content_modules(&root, &descriptors, "", &HashSet::new())?;
        let graph =
            project(&modules, &local, &HashSet::new())?.context("Missing frontend graph")?;
        assert_eq!(graph.ordering_blocked, ["module:a", "module:b"]);
        assert_eq!(
            graph.provider_conflicts,
            [
                (
                    "com.intellij.example.proxy".to_owned(),
                    "example.Common".to_owned()
                ),
                (
                    "com.intellij.projectService".to_owned(),
                    "example.Client".to_owned()
                )
            ],
        );
        Ok(())
    }

    #[test]
    fn content_named_like_a_platform_frontend_role_does_not_provide_it() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin><content><module name="intellij.platform.frontend" loading="required"/></content></idea-plugin>"#,
        )?;
        let descriptors = HashMap::from([(
            "intellij.platform.frontend.xml".into(),
            b"<idea-plugin/>".to_vec(),
        )]);
        let (modules, local) = local_content_modules(&root, &descriptors, "", &HashSet::new())?;
        assert!(!local.contains("module:intellij.platform.frontend"));
        let graph =
            project(&modules, &local, &HashSet::new())?.context("Missing frontend graph")?;
        assert!(
            graph.modules[0]
                .required_roles
                .contains("module:intellij.platform.frontend")
        );
        Ok(())
    }

    #[test]
    fn external_role_metadata_cannot_create_a_frontend_graph() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin><content><module name="frontend.by.name"/></content></idea-plugin>"#,
        )?;
        let descriptors =
            HashMap::from([("frontend.by.name.xml".into(), b"<idea-plugin/>".to_vec())]);
        let external = HashSet::from(["module:intellij.platform.frontend".into()]);
        let (modules, local) = local_content_modules(&root, &descriptors, "", &external)?;
        assert!(project(&modules, &local, &external)?.is_none());
        Ok(())
    }
}
