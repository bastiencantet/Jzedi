use std::collections::BTreeMap;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(super) enum Command {
    Search,
    Changes,
    Terminal,
    Extensions,
    Tasks,
    Debug,
    ConfigureTasks,
    ConfigureDebug,
    Problems,
    Format,
    Imports,
    Rename,
}

#[derive(Clone, Copy)]
pub(super) struct Module {
    pub id: &'static str,
    pub name: &'static str,
    pub description: &'static str,
    pub markers: &'static [&'static str],
    pub commands: &'static [(&'static str, Command)],
}

const fn planned(
    id: &'static str,
    name: &'static str,
    description: &'static str,
    markers: &'static [&'static str],
) -> Module {
    Module {
        id,
        name,
        description,
        markers,
        commands: &[],
    }
}

pub(super) const CORE: Module = Module {
    id: "core",
    name: "IDE Core",
    description: "Navigation, source control and extensions",
    markers: &[],
    commands: &[
        ("Search Everywhere", Command::Search),
        ("Changes", Command::Changes),
        ("Terminal", Command::Terminal),
        ("Extensions", Command::Extensions),
    ],
};

pub(super) const WEB: Module = Module {
    id: "web",
    name: "Web",
    description: "JavaScript, TypeScript and web projects",
    markers: &[
        "package.json",
        "tsconfig.json",
        "jsconfig.json",
        "pnpm-workspace.yaml",
        "deno.json",
        "deno.jsonc",
        "index.html",
    ],
    commands: &[
        ("Inspect Problems", Command::Problems),
        ("Rename Symbol", Command::Rename),
        ("Reformat Code", Command::Format),
        ("Organize Imports", Command::Imports),
        ("Run Task…", Command::Tasks),
        ("Start Debugger", Command::Debug),
        ("Configure Tasks…", Command::ConfigureTasks),
        ("Configure Debugging…", Command::ConfigureDebug),
    ],
};

pub(super) const MODULES: &[Module] = &[
    CORE,
    WEB,
    planned(
        "jvm",
        "JVM",
        "Java, Kotlin, Gradle and Maven",
        &[
            "pom.xml",
            "build.gradle",
            "build.gradle.kts",
            "settings.gradle.kts",
        ],
    ),
    planned(
        "python",
        "Python",
        "Python environments and tests",
        &["pyproject.toml", "requirements.txt", "Pipfile", "setup.py"],
    ),
    planned(
        "rust",
        "Rust",
        "Cargo workspaces and Rust tools",
        &["Cargo.toml"],
    ),
    planned(
        "go",
        "Go",
        "Go modules and workspaces",
        &["go.mod", "go.work"],
    ),
    planned(
        "php",
        "PHP",
        "Composer and PHP projects",
        &["composer.json"],
    ),
    planned("ruby", "Ruby", "Ruby and Rails projects", &["Gemfile"]),
    planned(
        "native",
        "C / C++",
        "CMake and native toolchains",
        &["CMakeLists.txt", "compile_commands.json"],
    ),
    planned(
        "dotnet",
        ".NET",
        "C#, F# and MSBuild",
        &["global.json", "Directory.Build.props"],
    ),
    planned(
        "mobile",
        "Mobile",
        "Android, Apple platforms and Flutter",
        &["AndroidManifest.xml", "Podfile", "pubspec.yaml"],
    ),
    planned(
        "data",
        "Data & SQL",
        "Databases, queries and notebooks",
        &["dbt_project.yml", "jupyter_config.py"],
    ),
    planned(
        "cloud",
        "Cloud & DevOps",
        "Containers, Kubernetes and infrastructure",
        &[
            "Dockerfile",
            "compose.yml",
            "compose.yaml",
            "docker-compose.yml",
            "Chart.yaml",
            "main.tf",
        ],
    ),
];

// Opening a folder explicitly can allocate a new workspace ID. Keep the actual
// checkout paths so linked worktrees retain independent choices.
pub(super) fn local_scope(
    paths: impl IntoIterator<Item = impl AsRef<std::path::Path>>,
) -> Option<String> {
    let roots = paths
        .into_iter()
        .map(|path| path.as_ref().to_str().map(str::to_owned))
        .collect::<Option<std::collections::BTreeSet<_>>>()?;
    if roots.is_empty() {
        return None;
    }
    let mut key = String::from("jzedi.modules.local.v1");
    for path in roots {
        key.push_str(&format!(":{}:{path}", path.len()));
    }
    Some(key)
}

#[derive(Default)]
pub(super) struct WorkspaceModules {
    detected: BTreeMap<&'static str, String>,
    overrides: BTreeMap<&'static str, bool>,
}

impl WorkspaceModules {
    pub fn refresh(&mut self, mut exists: impl FnMut(&str) -> bool) {
        self.detected.clear();
        for module in MODULES {
            if let Some(marker) = module.markers.iter().copied().find(|marker| exists(marker)) {
                self.detected.insert(module.id, marker.to_owned());
            }
        }
    }

    pub fn consider_nested(&mut self, path: &str) {
        let Some((_, name)) = path.rsplit_once('/') else {
            return;
        };
        for module in MODULES {
            if module.markers.contains(&name) {
                self.detected
                    .entry(module.id)
                    .or_insert_with(|| path.to_owned());
            }
        }
    }

    pub fn marker(&self, module: Module) -> Option<&str> {
        self.detected.get(module.id).map(String::as_str)
    }

    pub fn preference(&self, module: Module) -> Option<bool> {
        self.overrides.get(module.id).copied()
    }

    pub fn configure(&mut self, module: Module, preference: Option<bool>) {
        if module.id == CORE.id || module.commands.is_empty() {
            return;
        }
        if let Some(enabled) = preference {
            self.overrides.insert(module.id, enabled);
        } else {
            self.overrides.remove(module.id);
        }
    }

    pub fn enabled(&self, module: Module) -> bool {
        module.id == CORE.id
            || (!module.commands.is_empty()
                && self
                    .preference(module)
                    .unwrap_or_else(|| self.marker(module).is_some()))
    }

    pub fn active(&self) -> impl Iterator<Item = Module> + '_ {
        MODULES
            .iter()
            .copied()
            .filter(|module| self.enabled(*module))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::BTreeSet;
    #[test]
    fn checkout_scope_is_stable_and_separates_worktrees() {
        assert_eq!(
            local_scope(["/app", "/ui"]),
            local_scope(["/ui", "/app", "/ui"])
        );
        assert_ne!(local_scope(["/app"]), local_scope(["/linked/app"]));
        assert_ne!(local_scope(["/app:/ui"]), local_scope(["/app", "/ui"]));
        assert_eq!(local_scope(Vec::<String>::new()), None);
    }
    #[test]
    fn catalog_ids_and_command_names_are_unique() {
        let mut ids = BTreeSet::new();
        for module in MODULES {
            assert!(!module.name.is_empty() && !module.description.is_empty());
            assert!(ids.insert(module.id));
            let names: BTreeSet<_> = module.commands.iter().map(|(name, _)| name).collect();
            assert_eq!(names.len(), module.commands.len());
        }
    }
    #[test]
    fn mixed_project_keeps_planned_modules_inactive() {
        let mut state = WorkspaceModules::default();
        state.refresh(|name| matches!(name, "Cargo.toml" | "tsconfig.json" | "package.json"));
        assert_eq!(state.marker(WEB), Some("package.json"));
        for module in MODULES.iter().copied().filter(|m| m.commands.is_empty()) {
            state.configure(module, Some(true));
            assert!(!state.enabled(module));
        }
        assert_eq!(
            state.active().map(|m| m.id).collect::<Vec<_>>(),
            ["core", "web"]
        );
    }
    #[test]
    fn nested_markers_respect_roots_and_explicit_preferences() {
        let mut state = WorkspaceModules::default();
        state.refresh(|name| name == "tsconfig.json");
        state.consider_nested("apps/site/package.json");
        assert_eq!(state.marker(WEB), Some("tsconfig.json"));
        state.refresh(|_| false);
        state.consider_nested("apps/site/package.json.old");
        assert!(!state.enabled(WEB));
        state.consider_nested("apps/site/package.json");
        assert!(state.enabled(WEB));
        assert_eq!(state.marker(WEB), Some("apps/site/package.json"));
        state.configure(WEB, Some(false));
        state.consider_nested("packages/ui/tsconfig.json");
        assert!(!state.enabled(WEB));
    }

    #[test]
    fn preferences_are_local_and_resettable() {
        let mut state = WorkspaceModules::default();
        state.configure(CORE, Some(false));
        state.configure(WEB, Some(true));
        state.refresh(|_| false);
        assert!(state.enabled(CORE) && state.enabled(WEB));
        assert!(!WorkspaceModules::default().enabled(WEB));
        state.configure(WEB, Some(false));
        state.refresh(|name| name == "pnpm-workspace.yaml");
        assert!(!state.enabled(WEB));
        state.configure(WEB, None);
        assert!(state.enabled(WEB));
        state.refresh(|_| false);
        assert!(!state.enabled(WEB));
    }
}
