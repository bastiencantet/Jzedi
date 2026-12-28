use super::*;
use db::kvp::KeyValueStore;
use std::collections::BTreeSet;

pub(super) struct LogView {
    branch_search: Entity<Editor>,
    fields: [Entity<Editor>; 3],
    pub(super) expanded: Option<usize>,
    favorites: BTreeSet<SharedString>,
    favorites_key: Option<String>,
    collapsed: BTreeSet<String>,
    branches_visible: bool,
    branch_width: Pixels,
    files_ratio: f32,
    root_collapsed: bool,
    regex: bool,
    custom: bool,
    pub(super) reload: bool,
    pub(super) loading: bool,
    pub(super) error: Option<SharedString>,
    task: Option<Task<()>>,
}

#[derive(Default)]
struct Filters {
    text: String,
    author: String,
    date: String,
    path: String,
    regex: bool,
    match_case: bool,
}

impl Filters {
    fn active(&self) -> bool {
        !self.text.is_empty()
            || !self.author.is_empty()
            || !self.date.is_empty()
            || !self.path.is_empty()
    }

    fn arguments(&self, source: &LogSource, order: LogOrder) -> Vec<String> {
        let mut args = vec![
            "--literal-pathspecs".into(),
            "log".into(),
            "--no-color".into(),
            "--format=%H%x00%P%x00%D".into(),
            order.as_arg().into(),
        ];
        args.push(
            if self.regex {
                "--extended-regexp"
            } else {
                "--fixed-strings"
            }
            .into(),
        );
        if !self.match_case {
            args.push("--regexp-ignore-case".into());
        }
        if !self.author.is_empty() {
            args.push(format!("--author={}", self.author));
        }
        if !self.date.is_empty() {
            let (after, before) = self.date.split_once("..").unwrap_or((&self.date, ""));
            if !after.trim().is_empty() {
                args.push(format!("--since={}", after.trim()));
            }
            if !before.trim().is_empty() {
                args.push(format!("--until={}", before.trim()));
            }
        }
        let hash = git::repository::commit_hash_search_query(&self.text);
        if !self.text.is_empty() && hash.is_none() {
            args.push(format!("--grep={}", self.text));
        }
        match source {
            LogSource::Branch(name) => args.extend(["--end-of-options".into(), name.to_string()]),
            _ => args.extend(
                [
                    "--ignore-missing",
                    "--branches",
                    "--tags",
                    "--remotes",
                    "HEAD",
                ]
                .map(String::from),
            ),
        }
        args.push("--".into());
        if !self.path.is_empty() {
            args.push(self.path.clone());
        }
        args
    }

    async fn run(
        self,
        directory: Arc<std::path::Path>,
        source: LogSource,
        order: LogOrder,
    ) -> anyhow::Result<Vec<Arc<InitialGraphCommitData>>> {
        let output = log_actions::command(&directory)
            .env("GIT_OPTIONAL_LOCKS", "0")
            .args(self.arguments(&source, order))
            .kill_on_drop(true)
            .output()
            .await?;
        anyhow::ensure!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr).trim()
        );
        let hash =
            git::repository::commit_hash_search_query(&self.text).map(str::to_ascii_lowercase);
        let mut commits = Vec::new();
        for row in String::from_utf8_lossy(&output.stdout).lines() {
            let mut columns = row.split('\0');
            let Some(sha) = columns.next() else { continue };
            if hash.as_ref().is_some_and(|prefix| !sha.starts_with(prefix)) {
                continue;
            }
            let parents = columns
                .next()
                .unwrap_or_default()
                .split_whitespace()
                .map(str::parse)
                .collect::<Result<_, _>>()?;
            let ref_names = columns
                .next()
                .unwrap_or_default()
                .split(", ")
                .filter(|name| !matches!(*name, "" | "grafted" | "replaced"))
                .map(|name| name.to_owned().into())
                .collect();
            commits.push(Arc::new(InitialGraphCommitData {
                sha: sha.parse()?,
                parents,
                ref_names,
            }));
        }
        Ok(commits)
    }
}

// WebStorm DefaultColorGenerator uses a fixed HSB saturation and brightness.
pub(super) fn lane_color(index: usize) -> Hsla {
    let seed = index as u32;
    let channel = |step: u32, offset: u32| seed.wrapping_mul(step).wrapping_add(offset) % 100 + 70;
    let hue = Hsla::from(gpui::rgb(
        channel(200, 30) << 16 | channel(130, 50) << 8 | channel(90, 100),
    ))
    .h;
    let lightness = 0.65 * (1. - 0.4 / 2.);
    gpui::hsla(hue, (0.65 - lightness) / (1. - lightness), lightness, 1.)
}

pub(super) fn log_time(timestamp: i64) -> String {
    OffsetDateTime::from_unix_timestamp(timestamp)
        .map(|time| {
            let time = time.to_offset(UtcOffset::current_local_offset().unwrap_or(UtcOffset::UTC));
            format!(
                "{:02}/{:02}/{}, {:02}:{:02}",
                time.month() as u8,
                time.day(),
                time.year(),
                time.hour(),
                time.minute()
            )
        })
        .unwrap_or_default()
}

enum TreeRow {
    Group(String, usize, String, bool),
    Reference(String, SharedString, usize, IconName, bool),
}

struct BranchDivider;
struct DetailDivider;

impl GitGraph {
    pub(super) fn enable_log_view(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let mut field = |hint: &'static str| {
            cx.new(|cx| {
                let mut input = Editor::single_line(window, cx);
                input.set_placeholder_text(hint, window, cx);
                input
            })
        };
        let branch_search = field("Branch or tag");
        let fields = [
            "Author name or email",
            "Since or from..to (YYYY-MM-DD)",
            "Repository-relative path",
        ]
        .map(field);
        self.search_state.editor.update(cx, |input, cx| {
            input.set_placeholder_text("Text or hash", window, cx)
        });
        cx.subscribe(&branch_search, |_, _, event, cx| {
            if matches!(event, editor::EditorEvent::BufferEdited) {
                cx.notify()
            }
        })
        .detach();
        for input in fields.iter().chain([&self.search_state.editor]) {
            cx.subscribe(input, |this, _, event, cx| {
                if matches!(event, editor::EditorEvent::BufferEdited) {
                    this.invalidate_state(cx);
                }
            })
            .detach();
        }
        self.commit_details_split_state.update(cx, |state, _| {
            state.visible_left_ratio = 0.7;
            state.commit_ratio();
        });
        self.column_widths.update(cx, |columns, _| {
            columns.update_default_widths(
                [0.07, 0.44, 0.15, 0.24, 0.10]
                    .map(DefiniteLength::Fraction)
                    .to_vec(),
            );
        });
        self.toggle_column_visibility(4, cx);
        let favorites_key = self.get_repository(cx).and_then(|repo| {
            let repo = repo.read(cx);
            repo.is_trusted()
                .then(|| format!("git-log-favorites:{}", repo.common_dir_abs_path.display()))
        });
        let favorites = favorites_key
            .as_ref()
            .and_then(|key| KeyValueStore::global(cx).read_kvp(key).log_err().flatten())
            .and_then(|json| serde_json::from_str::<Vec<String>>(&json).log_err())
            .unwrap_or_default()
            .into_iter()
            .map(SharedString::from)
            .collect();
        self.log_actions = Some(log_actions::ActionBar::new(window, cx));
        self.dock = Some(LogView {
            branch_search,
            fields,
            expanded: None,
            favorites,
            favorites_key,
            collapsed: BTreeSet::new(),
            branches_visible: true,
            branch_width: px(242.),
            files_ratio: 0.7,
            root_collapsed: false,
            regex: false,
            custom: false,
            reload: false,
            loading: false,
            error: None,
            task: None,
        });
    }

    pub(super) fn has_custom_log(&self) -> bool {
        self.dock.as_ref().is_some_and(|view| view.custom)
    }

    pub(super) fn reload_log(&mut self, cx: &mut Context<Self>) {
        let repository = self.get_repository(cx);
        let Some(view) = self.dock.as_mut() else {
            return;
        };
        view.reload = false;
        view.task = None;
        view.error = None;
        view.loading = false;
        let [author, date, path] = view
            .fields
            .each_ref()
            .map(|field| field.read(cx).text(cx).trim().to_owned());
        let filters = Filters {
            text: self.search_state.editor.read(cx).text(cx).trim().to_owned(),
            author,
            date,
            path,
            regex: view.regex,
            match_case: self.search_state.case_sensitive,
        };
        view.custom = filters.active();
        if !view.custom {
            return;
        }
        self.graph_data.clear();
        let Some(repo) = repository else { return };
        if !repo.read(cx).is_trusted() {
            view.error = Some("Advanced filters require a trusted local repository.".into());
            return;
        }
        let path = repo.read(cx).work_directory_abs_path.clone();
        let source = self.log_source.clone();
        let order = self.log_order;
        view.loading = true;
        view.task = Some(cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(Duration::from_millis(220))
                .await;
            let result = cx
                .background_executor()
                .spawn(filters.run(path, source, order))
                .await;
            this.update(cx, |this, cx| {
                let Some(view) = this.dock.as_mut() else {
                    return;
                };
                if view.reload {
                    return;
                }
                view.loading = false;
                match result {
                    Ok(commits) => {
                        this.graph_data.clear();
                        this.graph_data.add_commits(&commits);
                        this.graph_data.max_commit_count =
                            AllCommitCount::FullyLoaded(commits.len());
                    }
                    Err(error) => view.error = Some(error.to_string().into()),
                }
                cx.notify();
            })
            .ok();
        }));
    }

    fn filter_branch(&mut self, branch: Option<SharedString>, cx: &mut Context<Self>) {
        self.log_source = branch.map_or(LogSource::All, LogSource::Branch);
        self.invalidate_state(cx);
    }

    fn toggle_favorite(&mut self, reference: &SharedString, cx: &mut Context<Self>) {
        let Some(view) = &mut self.dock else { return };
        if !view.favorites.remove(reference) {
            view.favorites.insert(reference.clone());
        }
        cx.notify();
        if let Some(key) = view.favorites_key.clone() {
            let values = view
                .favorites
                .iter()
                .map(|reference| reference.as_str())
                .collect::<Vec<_>>();
            if let Some(json) = serde_json::to_string(&values).log_err() {
                let store = KeyValueStore::global(cx);
                db::write_and_log(cx, move || async move { store.write_kvp(key, json).await });
            }
        }
    }

    fn compare_reference(
        &self,
        reference: SharedString,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(repository) = self.get_repository(cx) else {
            return;
        };
        self.workspace
            .update(cx, |workspace, cx| {
                crate::branch_diff::BranchDiff::deploy_branch_diff_with_base_ref(
                    workspace,
                    workspace.project().clone(),
                    repository,
                    reference,
                    None,
                    window,
                    cx,
                );
            })
            .log_err();
    }

    fn set_log_field(
        &mut self,
        index: usize,
        value: &str,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(view) = &mut self.dock {
            view.expanded = None;
            view.fields[index].update(cx, |field, cx| field.set_text(value, window, cx));
            self.invalidate_state(cx);
        }
    }

    fn containing_branches(
        &self,
        revision: SharedString,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(repository) = self.get_repository(cx) else {
            return;
        };
        if !repository.read(cx).is_trusted() {
            return;
        }
        let root = repository.read(cx).work_directory_abs_path.clone();
        let graph = cx.weak_entity();
        let workspace = self.workspace.clone();
        window
            .spawn(cx, async move |cx| {
                let args = vec![
                    "for-each-ref".into(),
                    format!("--contains={revision}"),
                    "--format=%(refname)".into(),
                    "refs/heads".into(),
                    "refs/remotes".into(),
                ];
                let result = log_actions::execute(&root, args).await;
                match result {
                    Ok(output) if !output.trim().is_empty() => {
                        let references = output
                            .lines()
                            .map(|name| SharedString::from(name.to_owned()))
                            .collect::<Vec<_>>();
                        let mut options = vec![SharedString::from("All Branches")];
                        options.extend(references.iter().map(|name| {
                            SharedString::from(
                                name.trim_start_matches("refs/heads/")
                                    .trim_start_matches("refs/remotes/")
                                    .to_owned(),
                            )
                        }));
                        let Ok(picker) = cx.update(|window, cx| {
                            crate::picker_prompt::prompt(
                                "Filter by Containing Branch",
                                options,
                                workspace,
                                window,
                                cx,
                            )
                        }) else {
                            return;
                        };
                        if let Some(index) = picker.await {
                            let reference = index
                                .checked_sub(1)
                                .and_then(|i| references.get(i))
                                .cloned();
                            graph
                                .update(cx, |this, cx| this.filter_branch(reference, cx))
                                .log_err();
                        }
                    }
                    Ok(_) => {
                        graph
                            .update(cx, |this, cx| {
                                this.filter_warning("No branches contain this commit.", cx)
                            })
                            .log_err();
                    }
                    Err(error) => {
                        graph
                            .update(cx, |this, cx| this.filter_warning(&error.to_string(), cx))
                            .log_err();
                    }
                }
            })
            .detach();
    }

    fn filter_menu(
        &mut self,
        index: usize,
        position: Point<Pixels>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(repository) = self.get_repository(cx) else {
            return;
        };
        let repo = repository.read(cx);
        let root = repo.work_directory_abs_path.clone();
        let local = repo.is_trusted();
        let graph = cx.weak_entity();
        let menu = ContextMenu::build(window, cx, |mut menu, _, _| {
            let clear = graph.clone();
            menu = menu.entry(
                ["All Users", "Any Date", "All Paths"][index],
                None,
                move |window, cx| {
                    clear
                        .update(cx, |this, cx| this.set_log_field(index, "", window, cx))
                        .log_err();
                },
            );
            let custom = graph.clone();
            menu = menu
                .entry(
                    ["Enter Name or Email…", "Select Date Range…", "Edit Path…"][index],
                    None,
                    move |window, cx| {
                        custom
                            .update(cx, |this, cx| {
                                if let Some(view) = &mut this.dock {
                                    view.expanded = Some(index);
                                    view.fields[index].focus_handle(cx).focus(window, cx);
                                    cx.notify();
                                }
                            })
                            .log_err();
                    },
                )
                .separator();
            if index == 1 {
                for (title, value) in [
                    ("Last Day", "1 day ago"),
                    ("Last Week", "7 days ago"),
                    ("Last Month", "1 month ago"),
                ] {
                    let graph = graph.clone();
                    menu = menu.entry(title, None, move |window, cx| {
                        graph
                            .update(cx, |this, cx| this.set_log_field(index, value, window, cx))
                            .log_err();
                    });
                }
            } else if local {
                let options = if index == 0 {
                    vec![
                        ("Me", vec!["config", "--get", "user.email"]),
                        ("Select User…", vec!["log", "--all", "--format=%aN <%aE>"]),
                    ]
                } else {
                    vec![("Select File or Directory…", vec!["ls-files", "-z"])]
                };
                for (title, args) in options {
                    let graph = graph.clone();
                    let root = root.clone();
                    let workspace = self.workspace.clone();
                    menu=menu.entry(title,None,move|window,cx|{
                        let root=root.clone();
                        let args=args.iter().map(|arg|arg.to_string()).collect();
                        let graph=graph.clone();
                        let workspace=workspace.clone();
                        window.spawn(cx,async move|cx|{
                            let result=super::log_actions::execute(&root,args).await;
                            let Ok(output)=result else {
                                graph.update(cx,|this,cx|this.filter_warning("Git could not load filter values. Check the repository and Git identity.",cx)).log_err();
                                return;
                            };
                            let mut values=BTreeSet::<SharedString>::new();
                            if index==0{
                                values.extend(output.lines().filter(|v|!v.is_empty()).map(|v|SharedString::from(v.to_owned())));
                            }else{
                                for path in output.split('\0').filter(|v|!v.is_empty()){
                                    values.insert(path.to_owned().into());
                                    for (slash,_) in path.match_indices('/'){values.insert(path[..slash].to_owned().into());}
                                }
                            }
                            if values.is_empty(){
                                graph.update(cx,|this,cx|this.filter_warning("No matching values in this repository.",cx)).log_err();
                                return;
                            }
                            let values=values.into_iter().collect::<Vec<_>>();
                            let Ok(pick)=cx.update(|window,cx|crate::picker_prompt::prompt(title,values.clone(),workspace,window,cx))else{return};
                            if let Some(choice)=pick.await.and_then(|selected|values.get(selected)){
                                let value=if index==0 {choice.rsplit_once('<').map(|(_,email)|email.trim_end_matches('>')).unwrap_or(choice)}else{choice};
                                graph.update_in(cx,|this,window,cx|this.set_log_field(index,value,window,cx)).log_err();
                            }
                        }).detach();
                    });
                }
            }
            menu
        });
        self.set_context_menu(menu, position, None, window, cx);
    }

    fn sort_menu(&mut self, position: Point<Pixels>, window: &mut Window, cx: &mut Context<Self>) {
        let graph = cx.weak_entity();
        let menu = ContextMenu::build(window, cx, |mut menu, _, _| {
            menu = menu.header("Sort Commits");
            for (name, order) in [
                ("Date", LogOrder::DateOrder),
                ("Topology", LogOrder::TopoOrder),
                ("Author Date", LogOrder::AuthorDateOrder),
            ] {
                let owner = graph.clone();
                menu = menu.toggleable_entry_disabled_when(
                    name,
                    self.log_order == order,
                    false,
                    IconPosition::End,
                    None,
                    move |_, cx| {
                        owner
                            .update(cx, |this, cx| {
                                this.log_order = order;
                                this.invalidate_state(cx);
                            })
                            .log_err();
                    },
                );
            }
            menu
        });
        self.set_context_menu(menu, position, None, window, cx);
    }

    fn reference_menu(
        &mut self,
        reference: SharedString,
        position: Point<Pixels>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let graph = cx.weak_entity();
        let name = reference
            .strip_prefix("refs/heads/")
            .or_else(|| reference.strip_prefix("refs/remotes/"))
            .or_else(|| reference.strip_prefix("refs/tags/"))
            .unwrap_or(&reference)
            .to_owned();
        let trusted = self
            .get_repository(cx)
            .filter(|repo| repo.read(cx).is_trusted());
        let current = reference == "HEAD"
            || trusted.as_ref().is_some_and(|repo| {
                repo.read(cx)
                    .branch
                    .as_ref()
                    .is_some_and(|head| head.ref_name == reference)
            });
        let menu = ContextMenu::build(window, cx, |menu, _, _| {
            let filter = graph.clone();
            let target = reference.clone();
            let compare = graph.clone();
            let base = reference.clone();
            let menu = menu
                .header(name.clone())
                .when(trusted.is_some(), |menu| {
                    Self::extend_log_menu(menu, graph.clone(), reference.clone(), None, current)
                })
                .entry("Filter Log", None, move |_, cx| {
                    filter
                        .update(cx, |this, cx| this.filter_branch(Some(target.clone()), cx))
                        .log_err();
                })
                .entry("Compare with Current", None, move |window, cx| {
                    compare
                        .update(cx, |this, cx| {
                            this.compare_reference(base.clone(), window, cx)
                        })
                        .log_err();
                })
                .entry("Copy Reference Name", None, move |_, cx| {
                    cx.write_to_clipboard(ClipboardItem::new_string(name.clone()))
                });
            if reference.starts_with("refs/heads/") || reference.starts_with("refs/remotes/") {
                let favorite = self
                    .dock
                    .as_ref()
                    .is_some_and(|view| view.favorites.contains(&reference));
                menu.entry(
                    if favorite {
                        "Remove from Favorites"
                    } else {
                        "Add to Favorites"
                    },
                    None,
                    move |_, cx| {
                        graph
                            .update(cx, |this, cx| this.toggle_favorite(&reference, cx))
                            .log_err();
                    },
                )
            } else {
                menu
            }
        });
        self.set_context_menu(menu, position, None, window, cx);
    }

    fn branch_menu(
        &mut self,
        position: Point<Pixels>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(repo) = self.get_repository(cx) else {
            return;
        };
        let branches = repo.read(cx).branch_list.clone();
        let graph = cx.weak_entity();
        let menu = ContextMenu::build(window, cx, |mut menu, _, _| {
            let all = graph.clone();
            menu = menu.entry("All Branches", None, move |_, cx| {
                all.update(cx, |this, cx| this.filter_branch(None, cx))
                    .log_err();
            });
            let search = graph.clone();
            menu = menu.entry("Find Branch or Tag…", None, move |window, cx| {
                search
                    .update(cx, |this, cx| {
                        if let Some(view) = &mut this.dock {
                            view.branches_visible = true;
                            view.branch_search.focus_handle(cx).focus(window, cx);
                            cx.notify();
                        }
                    })
                    .log_err();
            });
            for (remote, title) in [(false, "Local"), (true, "Remote")] {
                let mut entries = branches
                    .iter()
                    .filter(|branch| branch.is_remote() == remote)
                    .peekable();
                if entries.peek().is_none() {
                    continue;
                }
                menu = menu.header(title);
                for branch in entries {
                    let graph = graph.clone();
                    let reference = branch.ref_name.clone();
                    menu = menu.entry(branch.name().to_owned(), None, move |_, cx| {
                        graph
                            .update(cx, |this, cx| {
                                this.filter_branch(Some(reference.clone()), cx)
                            })
                            .log_err();
                    });
                }
            }
            menu
        });
        self.set_context_menu(menu, position, None, window, cx);
    }

    fn branch_row(
        &self,
        name: String,
        reference: SharedString,
        depth: usize,
        icon: IconName,
        head: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let selected = matches!(&self.log_source,LogSource::Branch(branch) if branch==&reference);
        let colors = cx.theme().colors().clone();
        h_flex()
            .id(SharedString::from(format!("branch-{}", reference)))
            .w_full()
            .h(rems(1.6))
            .flex_none()
            .pl(rems(0.5 + depth as f32 * 1.1))
            .gap_1()
            .rounded_sm()
            .cursor_pointer()
            .when(selected, |row| row.bg(colors.element_selected))
            .hover(|row| row.bg(colors.element_hover))
            .child(Icon::new(icon).size(IconSize::Small).color(if head {
                Color::Warning
            } else {
                Color::Muted
            }))
            .child(Label::new(name).truncate())
            .on_mouse_down(MouseButton::Right, {
                let reference = reference.clone();
                cx.listener(move |this, event: &MouseDownEvent, window, cx| {
                    this.reference_menu(reference.clone(), event.position, window, cx);
                    cx.stop_propagation();
                })
            })
            .on_click(cx.listener(move |this, _, _, cx| {
                this.filter_branch((!selected).then(|| reference.clone()), cx)
            }))
            .into_any_element()
    }

    fn branch_group(
        &self,
        name: String,
        depth: usize,
        key: String,
        open: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        h_flex()
            .id(SharedString::from(format!("branch-group-{key}")))
            .w_full()
            .h(rems(1.6))
            .flex_none()
            .pl(rems(0.25 + depth as f32 * 1.1))
            .gap_1()
            .cursor_pointer()
            .hover(|row| row.bg(cx.theme().colors().element_hover))
            .child(
                Icon::new(if open {
                    IconName::ChevronDown
                } else {
                    IconName::ChevronRight
                })
                .size(IconSize::Small)
                .color(Color::Muted),
            )
            .when(depth > 0, |row| {
                row.child(
                    Icon::new(IconName::Folder)
                        .size(IconSize::Small)
                        .color(Color::Muted),
                )
            })
            .child(Label::new(name).truncate())
            .on_click(cx.listener(move |this, _, _, cx| {
                if let Some(view) = &mut this.dock {
                    if !view.collapsed.remove(&key) {
                        view.collapsed.insert(key.clone());
                    }
                    cx.notify();
                }
            }))
            .into_any_element()
    }

    fn branch_tree(&self, view: &LogView, cx: &mut Context<Self>) -> AnyElement {
        let Some(repository) = self.get_repository(cx) else {
            return Empty.into_any_element();
        };
        let repo = repository.read(cx).snapshot();
        let query = view.branch_search.read(cx).text(cx).to_lowercase();
        let mut rows = Vec::new();
        if query.is_empty() || "head".contains(&query) {
            rows.push(TreeRow::Reference(
                "HEAD (Current Branch)".into(),
                "HEAD".into(),
                0,
                IconName::GitCommit,
                false,
            ));
        }
        let mut groups = BTreeMap::<String, Vec<_>>::new();
        for branch in repo
            .branch_list
            .iter()
            .filter(|branch| query.is_empty() || branch.name().to_lowercase().contains(&query))
        {
            let (group, name) = if branch.is_remote() {
                branch
                    .name()
                    .split_once('/')
                    .unwrap_or(("Remote", branch.name()))
            } else {
                ("", branch.name())
            };
            groups
                .entry(group.to_owned())
                .or_default()
                .push((name, branch));
        }
        let expanded = |key: &str| !query.is_empty() || !view.collapsed.contains(key);
        for (remote, title) in [(false, "Local"), (true, "Remote")] {
            let subset = groups
                .iter()
                .filter(|(group, _)| group.is_empty() != remote);
            if subset.clone().next().is_none() {
                continue;
            }
            rows.push(TreeRow::Group(
                title.into(),
                0,
                title.into(),
                expanded(title),
            ));
            if !expanded(title) {
                continue;
            }
            for (group, branches) in subset {
                if remote {
                    let key = format!("remote/{group}");
                    rows.push(TreeRow::Group(
                        group.clone(),
                        1,
                        key.clone(),
                        expanded(&key),
                    ));
                    if !expanded(&key) {
                        continue;
                    }
                }
                let mut branches = branches.clone();
                branches.sort_by_key(|(_, branch)| {
                    (!branch.is_head, !view.favorites.contains(&branch.ref_name))
                });
                for (name, branch) in branches {
                    let pinned = view.favorites.contains(&branch.ref_name);
                    rows.push(TreeRow::Reference(
                        name.to_string(),
                        branch.ref_name.clone(),
                        if remote { 2 } else { 1 },
                        if pinned {
                            IconName::StarFilled
                        } else if branch.is_head {
                            IconName::GitCommit
                        } else {
                            IconName::GitBranch
                        },
                        branch.is_head || pinned,
                    ));
                }
            }
        }
        let mut tags = Vec::new();
        if expanded("Tags") {
            tags.extend(
                self.graph_data
                    .tags
                    .iter()
                    .filter(|tag| query.is_empty() || tag.to_lowercase().contains(&query)),
            );
        }
        if !tags.is_empty() || !expanded("Tags") {
            rows.push(TreeRow::Group(
                "Tags".into(),
                0,
                "Tags".into(),
                expanded("Tags"),
            ));
            for tag in tags {
                rows.push(TreeRow::Reference(
                    tag.to_string(),
                    format!("refs/tags/{tag}").into(),
                    1,
                    IconName::GitCommit,
                    false,
                ));
            }
        }
        let weak = cx.weak_entity();
        v_flex()
            .flex_1()
            .min_h_0()
            .child(
                uniform_list("log-branches", rows.len(), move |range, _, cx| {
                    weak.update(cx, |this, cx| {
                        range
                            .filter_map(|index| rows.get(index))
                            .map(|row| match row {
                                TreeRow::Reference(name, reference, depth, icon, head) => this
                                    .branch_row(
                                        name.clone(),
                                        reference.clone(),
                                        *depth,
                                        *icon,
                                        *head,
                                        cx,
                                    ),
                                TreeRow::Group(name, depth, key, open) => {
                                    this.branch_group(name.clone(), *depth, key.clone(), *open, cx)
                                }
                            })
                            .collect()
                    })
                    .unwrap_or_default()
                })
                .size_full(),
            )
            .when_some(repo.branch_list_error, |tree, error| {
                tree.child(Label::new(error).color(Color::Error))
            })
            .into_any_element()
    }

    fn branch_pane(&self, view: &LogView, cx: &mut Context<Self>) -> AnyElement {
        let colors = cx.theme().colors().clone();
        h_flex()
            .h_full()
            .flex_none()
            .w(view.branch_width)
            .max_w(relative(0.36))
            .overflow_hidden()
            .child(
                v_flex()
                    .w(rems(2.))
                    .flex_none()
                    .h_full()
                    .pt_1()
                    .items_center()
                    .gap_1()
                    .border_r_1()
                    .border_color(colors.border_variant)
                    .child(
                        IconButton::new("log-hide-branches", IconName::ChevronLeft)
                            .tooltip(Tooltip::text("Hide Git Branches"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                if let Some(view) = &mut this.dock {
                                    view.branches_visible = false;
                                    cx.notify();
                                }
                            })),
                    )
                    .child(Divider::horizontal())
                    .child(
                        IconButton::new("log-manage-branches", IconName::Plus)
                            .tooltip(Tooltip::text("Create or Switch Branch"))
                            .on_click(|_, window, cx| {
                                window.dispatch_action(Box::new(zed_actions::git::Branch), cx)
                            }),
                    )
                    .child(
                        IconButton::new("log-fetch", IconName::ArrowDown)
                            .tooltip(Tooltip::text("Fetch"))
                            .on_click(|_, window, cx| {
                                window.dispatch_action(Box::new(git::Fetch), cx)
                            }),
                    )
                    .child(
                        ui::islands::toolbar::asset_button("log-compare","show_diff","jzedi_changes",false,cx)
                            .tooltip(Tooltip::text("Compare with Current"))
                            .on_click(cx.listener(|this,_,window,cx|{
                                let LogSource::Branch(reference)=&this.log_source else{
                                    window.dispatch_action(Box::new(crate::project_diff::CompareWithBranch),cx);
                                    return;
                                };
                                this.compare_reference(reference.clone(),window,cx);
                            })),
                    )
                    .child(
                        IconButton::new("log-find-branch", IconName::MagnifyingGlass)
                            .tooltip(Tooltip::text("Find Branch or Tag"))
                            .on_click(cx.listener(|this, _, window, cx| {
                                if let Some(view) = &this.dock {
                                    view.branch_search.focus_handle(cx).focus(window, cx)
                                }
                            })),
                    )
                    .child(
                        IconButton::new("log-favorite", IconName::Star)
                            .disabled(!matches!(&self.log_source,LogSource::Branch(name) if name.starts_with("refs/heads/") || name.starts_with("refs/remotes/")))
                            .toggle_state(matches!(&self.log_source,LogSource::Branch(name) if view.favorites.contains(name)))
                            .tooltip(Tooltip::text("Toggle Favorite Branch"))
                            .on_click(cx.listener(|this,_,_,cx|{
                                if let LogSource::Branch(name)=this.log_source.clone(){this.toggle_favorite(&name,cx);}
                            })),
                    )
                    .child(
                        IconButton::new("log-head", IconName::Crosshair)
                            .tooltip(Tooltip::text("Go to HEAD"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.filter_branch(Some("HEAD".into()), cx)
                            })),
                    )
                    .child(
                        IconButton::new("log-all", IconName::ListTree)
                            .tooltip(Tooltip::text("Show All Branches"))
                            .on_click(cx.listener(|this, _, _, cx| this.filter_branch(None, cx))),
                    ),
            )
            .child(
                v_flex()
                    .h_full()
                    .flex_1()
                    .min_w_0()
                    .overflow_hidden()
                    .child(
                        h_flex()
                            .flex_none()
                            .mx_1()
                            .my_1()
                            .px_1()
                            .gap_1()
                            .h(rems(1.85))
                            .rounded_md()
                            .border_1()
                            .border_color(colors.border)
                            .child(
                                Icon::new(IconName::MagnifyingGlass)
                                    .size(IconSize::Small)
                                    .color(Color::Muted),
                            )
                            .child(div().flex_1().min_w_0().child(view.branch_search.clone())),
                    )
                    .child(self.branch_tree(view, cx)),
            )
            .into_any_element()
    }

    pub(super) fn render_log_layout(
        &self,
        content: impl IntoElement,
        empty: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let Some(view) = &self.dock else {
            return content.into_any_element();
        };
        h_flex()
            .size_full()
            .overflow_hidden()
            .border_t_1()
            .border_color(cx.theme().colors().border_variant)
            .on_drag_move::<BranchDivider>(cx.listener(
                |this, event: &DragMoveEvent<BranchDivider>, _, cx| {
                    if let Some(view) = &mut this.dock {
                        view.branch_width = (event.event.position.x - event.bounds.left())
                            .clamp(px(140.), px(600.));
                        cx.notify();
                    }
                },
            ))
            .when(view.branches_visible, |layout| {
                layout.child(self.branch_pane(view, cx)).child(
                    div()
                        .relative()
                        .flex_none()
                        .h_full()
                        .w(px(1.))
                        .bg(cx.theme().colors().border_variant)
                        .child(
                            div()
                                .id("log-branch-divider")
                                .absolute()
                                .left(px(-3.))
                                .w(px(7.))
                                .h_full()
                                .cursor_col_resize()
                                .on_drag(BranchDivider, |_, _, _, cx| cx.new(|_| Empty)),
                        ),
                )
            })
            .child(
                v_flex()
                    .flex_1()
                    .min_w_0()
                    .h_full()
                    .overflow_hidden()
                    .when(empty, |area| area.child(self.render_log_filters(cx)))
                    .child(div().min_h_0().flex_1().child(content)),
            )
            .into_any_element()
    }

    pub(super) fn render_log_filters(&self, cx: &mut Context<Self>) -> AnyElement {
        let Some(view) = &self.dock else {
            return Empty.into_any_element();
        };
        let colors = cx.theme().colors().clone();
        let branch = match &self.log_source {
            LogSource::Branch(name) => name
                .strip_prefix("refs/heads/")
                .or_else(|| name.strip_prefix("refs/remotes/"))
                .or_else(|| name.strip_prefix("refs/tags/"))
                .unwrap_or(name),
            _ => "Branch",
        };
        v_flex()
            .flex_none()
            .w_full()
            .border_b_1()
            .border_color(colors.border_variant)
            .child(
                h_flex()
                    .w_full()
                    .flex_wrap()
                    .p_1()
                    .gap_0p5()
                    .when(!view.branches_visible, |bar| {
                        bar.child(
                            IconButton::new("log-show-branches", IconName::ChevronRight)
                                .tooltip(Tooltip::text("Show Git Branches"))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    if let Some(view) = &mut this.dock {
                                        view.branches_visible = true;
                                        cx.notify();
                                    }
                                })),
                        )
                    })
                    .child(
                        h_flex()
                            .flex_1()
                            .min_w(rems(10.))
                            .h(rems(1.85))
                            .pl_1()
                            .gap_1()
                            .rounded_md()
                            .border_1()
                            .border_color(colors.border)
                            .key_context("GitGraphSearchBar")
                            .on_action(cx.listener(Self::confirm_search))
                            .child(
                                Icon::new(IconName::MagnifyingGlass)
                                    .size(IconSize::Small)
                                    .color(Color::Muted),
                            )
                            .child(
                                div()
                                    .min_w_0()
                                    .flex_1()
                                    .child(self.search_state.editor.clone()),
                            )
                            .child(
                                IconButton::new("log-regex", IconName::Regex)
                                    .toggle_state(view.regex)
                                    .tooltip(Tooltip::text("Regular Expression"))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        if let Some(view) = &mut this.dock {
                                            view.regex = !view.regex;
                                            this.invalidate_state(cx);
                                        }
                                    })),
                            )
                            .child(
                                IconButton::new("log-case", IconName::CaseSensitive)
                                    .toggle_state(self.search_state.case_sensitive)
                                    .tooltip(Tooltip::text("Match Case"))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.search_state.case_sensitive =
                                            !this.search_state.case_sensitive;
                                        this.invalidate_state(cx);
                                    })),
                            ),
                    )
                    .child(
                        Button::new("log-branch-filter", branch.to_owned())
                            .label_size(LabelSize::Small)
                            .end_icon(
                                Icon::new(if self.log_source == LogSource::All {
                                    IconName::ChevronDown
                                } else {
                                    IconName::Close
                                })
                                .size(IconSize::XSmall),
                            )
                            .on_click(cx.listener(|this, event: &ClickEvent, window, cx| {
                                if this.log_source != LogSource::All {
                                    this.filter_branch(None, cx);
                                } else {
                                    this.branch_menu(event.position(), window, cx);
                                }
                            })),
                    )
                    .children(["User", "Date", "Path"].into_iter().enumerate().map(
                        |(index, name)| {
                            let value = view.fields[index].read(cx).text(cx);
                            let active = !value.is_empty();
                            let label = if active {
                                let mut short = value.chars().take(16).collect::<String>();
                                if short.len() < value.len() {
                                    short.push('…');
                                }
                                short
                            } else {
                                name.to_owned()
                            };
                            Button::new(name, label)
                                .tooltip(Tooltip::text(if active {
                                    value
                                } else {
                                    name.to_owned()
                                }))
                                .label_size(LabelSize::Small)
                                .color(if active { Color::Accent } else { Color::Muted })
                                .end_icon(
                                    Icon::new(if view.expanded == Some(index) {
                                        IconName::ChevronUp
                                    } else {
                                        IconName::ChevronDown
                                    })
                                    .size(IconSize::XSmall),
                                )
                                .on_click(cx.listener(
                                    move |this, event: &ClickEvent, window, cx| {
                                        this.filter_menu(index, event.position(), window, cx);
                                    },
                                ))
                        },
                    ))
                    .child(
                        ui::islands::toolbar::asset_button(
                            "log-refresh",
                            "refresh",
                            "jzedi_changes",
                            false,
                            cx,
                        )
                        .tooltip(Tooltip::text("Refresh"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            if let Some(repo) = this.get_repository(cx) {
                                repo.update(cx, |repo, cx| repo.refresh_local_status(cx));
                            }
                            this.invalidate_state(cx);
                        })),
                    )
                    .child(
                        IconButton::new("log-sort", IconName::ArrowDown10)
                            .tooltip(Tooltip::text("Sort Commits"))
                            .on_click(cx.listener(|this, event: &ClickEvent, window, cx| {
                                this.sort_menu(event.position(), window, cx)
                            })),
                    )
                    .child(
                        IconButton::new("log-columns", IconName::Eye)
                            .tooltip(Tooltip::text("View Options"))
                            .on_click(cx.listener(|this, event: &ClickEvent, window, cx| {
                                this.deploy_header_context_menu(event.position(), window, cx)
                            })),
                    )
                    .when(view.custom, |bar| {
                        bar.child(
                            IconButton::new("log-reset", IconName::XCircle)
                                .tooltip(Tooltip::text("Clear Filters"))
                                .on_click(cx.listener(|this, _, window, cx| {
                                    if let Some(view) = &mut this.dock {
                                        for field in
                                            view.fields.iter().chain([&this.search_state.editor])
                                        {
                                            field.update(cx, |input, cx| {
                                                input.set_text("", window, cx)
                                            });
                                        }
                                        view.expanded = None;
                                    }
                                    this.filter_branch(None, cx);
                                })),
                        )
                    }),
            )
            .child(self.action_row(cx))
            .when_some(view.expanded, |bar, index| {
                bar.child(
                    h_flex()
                        .px_2()
                        .py_1()
                        .gap_2()
                        .child(Label::new(["User", "Date", "Path"][index]).color(Color::Muted))
                        .child(div().flex_1().child(view.fields[index].clone()))
                        .child(
                            IconButton::new("log-clear-field", IconName::Close).on_click(
                                cx.listener(move |this, _, window, cx| {
                                    if let Some(view) = &mut this.dock {
                                        view.fields[index]
                                            .update(cx, |input, cx| input.set_text("", window, cx));
                                        view.expanded = None;
                                        cx.notify();
                                    }
                                }),
                            ),
                        ),
                )
            })
            .into_any_element()
    }

    pub(super) fn render_log_inspector(
        &self,
        files: impl IntoElement,
        toggle: impl IntoElement,
        count: usize,
        sha: SharedString,
        author: SharedString,
        email: SharedString,
        timestamp: String,
        refs: String,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let Some(view) = &self.dock else {
            return Empty.into_any_element();
        };
        let root = self
            .get_repository(cx)
            .and_then(|repo| {
                repo.read(cx)
                    .work_directory_abs_path
                    .file_name()
                    .map(|name| name.to_string_lossy().into_owned())
            })
            .unwrap_or_default();
        let revision = sha.clone();
        let trusted = self
            .get_repository(cx)
            .is_some_and(|repo| repo.read(cx).is_trusted());
        let short = sha.chars().take(8).collect::<String>();
        let colors = cx.theme().colors().clone();
        let ratio = self.commit_details_split_state.read(cx).right_ratio();
        v_flex()
            .h_full()
            .min_w(rems(12.))
            .max_w(relative(0.65))
            .w(relative(ratio))
            .flex_none()
            .overflow_hidden()
            .on_drag_move::<DetailDivider>(cx.listener(
                |this, event: &DragMoveEvent<DetailDivider>, _, cx| {
                    if let Some(view) = &mut this.dock {
                        view.files_ratio = ((event.event.position.y - event.bounds.top())
                            / event.bounds.size.height.max(px(1.)))
                        .clamp(0.2, 0.85);
                        cx.notify();
                    }
                },
            ))
            .child(
                v_flex()
                    .w_full()
                    .min_h_0()
                    .h(relative(view.files_ratio))
                    .flex_none()
                    .overflow_hidden()
                    .child(
                        h_flex()
                            .flex_none()
                            .h(rems(2.35))
                            .w_full()
                            .px_1()
                            .gap_1()
                            .child(
                                ui::islands::toolbar::asset_button(
                                    "log-diff",
                                    "show_diff",
                                    "jzedi_changes",
                                    false,
                                    cx,
                                )
                                .tooltip(Tooltip::text("Show Diff"))
                                .on_click(cx.listener(
                                    |this, _, window, cx| {
                                        this.open_selected_commit_view(window, cx)
                                    },
                                )),
                            )
                            .child(toggle)
                            .child(
                                ui::islands::toolbar::asset_button(
                                    "log-expand",
                                    "expand_all",
                                    "jzedi_changes",
                                    !self.changed_files_view_mode.is_tree(),
                                    cx,
                                )
                                .tooltip(Tooltip::text("Expand All"))
                                .on_click(cx.listener(
                                    |this, _, _, cx| {
                                        if let Some(view) = &mut this.dock {
                                            view.root_collapsed = false;
                                        }
                                        this.changed_files_expanded_dirs.clear();
                                        cx.notify();
                                    },
                                )),
                            )
                            .child(
                                ui::islands::toolbar::asset_button(
                                    "log-collapse",
                                    "collapse_all",
                                    "jzedi_changes",
                                    !self.changed_files_view_mode.is_tree(),
                                    cx,
                                )
                                .tooltip(Tooltip::text("Collapse All"))
                                .on_click(cx.listener(
                                    |this, _, _, cx| {
                                        if let Some(diff) = &this.selected_commit_diff {
                                            let files = diff
                                                .files
                                                .iter()
                                                .map(|file| {
                                                    ChangedFileEntry::from_commit_file(file, cx)
                                                })
                                                .collect();
                                            for entry in build_changed_file_tree_entries(
                                                files,
                                                &HashMap::default(),
                                            ) {
                                                if let ChangedFileTreeEntry::Directory(dir) = entry
                                                {
                                                    this.changed_files_expanded_dirs
                                                        .insert(dir.path, false);
                                                }
                                            }
                                            cx.notify();
                                        }
                                    },
                                )),
                            ),
                    )
                    .when(self.changed_files_view_mode.is_tree(), |area| {
                        area.child(
                            h_flex()
                                .id("log-file-root")
                                .flex_none()
                                .w_full()
                                .h(rems(1.65))
                                .px_1()
                                .gap_1()
                                .cursor_pointer()
                                .hover(|row| row.bg(colors.element_hover))
                                .child(
                                    Icon::new(if view.root_collapsed {
                                        IconName::ChevronRight
                                    } else {
                                        IconName::ChevronDown
                                    })
                                    .size(IconSize::Small)
                                    .color(Color::Muted),
                                )
                                .child(
                                    div()
                                        .size(px(11.))
                                        .flex_none()
                                        .rounded_sm()
                                        .bg(lane_color(0)),
                                )
                                .child(Label::new(root).truncate())
                                .child(
                                    Label::new(format!(
                                        "{count} {}",
                                        if count == 1 { "file" } else { "files" }
                                    ))
                                    .size(LabelSize::Small)
                                    .color(Color::Muted),
                                )
                                .on_click(cx.listener(|this, _, _, cx| {
                                    if let Some(view) = &mut this.dock {
                                        view.root_collapsed = !view.root_collapsed;
                                        cx.notify();
                                    }
                                })),
                        )
                    })
                    .when(
                        !view.root_collapsed || !self.changed_files_view_mode.is_tree(),
                        |area| area.child(v_flex().min_h_0().flex_1().pl_3().child(files)),
                    ),
            )
            .child(
                div()
                    .relative()
                    .flex_none()
                    .h(px(1.))
                    .w_full()
                    .bg(colors.border_variant)
                    .child(
                        div()
                            .id("log-details-divider")
                            .absolute()
                            .top(px(-3.))
                            .w_full()
                            .h(px(7.))
                            .cursor_row_resize()
                            .on_drag(DetailDivider, |_, _, _, cx| cx.new(|_| Empty)),
                    ),
            )
            .child(
                v_flex()
                    .id("log-details")
                    .flex_1()
                    .min_h_0()
                    .overflow_y_scroll()
                    .pb_2()
                    .child(self.render_commit_message(window, cx))
                    .child(
                        h_flex()
                            .px_2()
                            .gap_1()
                            .flex_wrap()
                            .child(
                                div()
                                    .id("log-copy-sha")
                                    .cursor_pointer()
                                    .child(Label::new(short).color(Color::Accent))
                                    .tooltip(Tooltip::text("Copy Commit Hash"))
                                    .on_click(move |_, _, cx| {
                                        cx.write_to_clipboard(ClipboardItem::new_string(
                                            sha.to_string(),
                                        ))
                                    }),
                            )
                            .child(Label::new(author).size(LabelSize::Small))
                            .when(!email.is_empty(), |row| {
                                row.child(
                                    Label::new(format!("<{email}>"))
                                        .size(LabelSize::Small)
                                        .color(Color::Accent),
                                )
                            }),
                    )
                    .child(
                        div()
                            .px_2()
                            .child(Label::new(timestamp).color(Color::Muted)),
                    )
                    .child(
                        h_flex()
                            .px_2()
                            .gap_1()
                            .when(!refs.is_empty(), |row| {
                                row.child(Label::new(refs.replace("HEAD -> ", "")).truncate())
                            })
                            .when(trusted, |row| {
                                row.child(
                                    Button::new("log-containing", "Show All Branches")
                                        .label_size(LabelSize::Small)
                                        .color(Color::Accent)
                                        .on_click(cx.listener(move |this, _, window, cx| {
                                            this.containing_branches(revision.clone(), window, cx)
                                        })),
                                )
                            }),
                    ),
            )
            .into_any_element()
    }
}
#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_log_filters_on_real_repository() -> anyhow::Result<()> {
        let tree = util::test::TempTree::new(serde_json::json!({"src":{"a b.ts":"a"},"notes":"b"}));
        let git = |args: &[&str]| -> anyhow::Result<String> {
            let result = util::command::new_std_command("git")
                .current_dir(tree.path())
                .env_remove("GIT_DIR")
                .env_remove("GIT_WORK_TREE")
                .env_remove("GIT_INDEX_FILE")
                .env(
                    "GIT_CONFIG_GLOBAL",
                    if cfg!(windows) { "NUL" } else { "/dev/null" },
                )
                .env("GIT_AUTHOR_DATE", "2024-01-03T11:00:00Z")
                .env("GIT_COMMITTER_DATE", "2024-01-03T11:00:00Z")
                .args([
                    "-c",
                    "user.name=Ada",
                    "-c",
                    "user.email=ada@example.invalid",
                    "-c",
                    "commit.gpgSign=false",
                ])
                .args(args)
                .output()?;
            anyhow::ensure!(
                result.status.success(),
                "{}",
                String::from_utf8_lossy(&result.stderr)
            );
            Ok(String::from_utf8(result.stdout)?.trim().to_owned())
        };
        git(&["init", "--template=", "-b", "main"])?;
        git(&["add", "src"])?;
        git(&["commit", "-m", "Fix checkout"])?;
        let first = git(&["rev-parse", "HEAD"])?;
        git(&["branch", "topic"])?;
        git(&["add", "notes"])?;
        git(&[
            "commit",
            "-m",
            "Notes",
            "--author=Bob <bob@example.invalid>",
        ])?;
        let run = |filters: Filters, source| {
            futures_lite::future::block_on(filters.run(
                tree.path().into(),
                source,
                LogOrder::default(),
            ))
        };
        let filters = Filters {
            text: "fix".into(),
            author: "ada".into(),
            date: "2024-01-01..2024-01-04".into(),
            path: "src/a b.ts".into(),
            ..Default::default()
        };
        let found = run(filters, LogSource::Branch("refs/heads/main".into()))?;
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].sha.to_string(), first);
        let all = LogSource::All;
        for filters in [
            Filters {
                author: "Bob".into(),
                path: "src".into(),
                ..Default::default()
            },
            Filters {
                date: "2025-01-01".into(),
                ..Default::default()
            },
            Filters {
                path: "--all".into(),
                ..Default::default()
            },
            Filters {
                text: "fix".into(),
                match_case: true,
                ..Default::default()
            },
        ] {
            assert!(run(filters, all.clone())?.is_empty());
        }
        assert!(
            run(
                Filters {
                    text: "Notes".into(),
                    ..Default::default()
                },
                LogSource::Branch("refs/heads/topic".into())
            )?
            .is_empty()
        );
        assert_eq!(
            run(
                Filters {
                    text: first[..10].to_owned(),
                    ..Default::default()
                },
                all.clone()
            )?
            .len(),
            1
        );
        assert_eq!(
            run(
                Filters {
                    text: "^F.x".into(),
                    regex: true,
                    ..Default::default()
                },
                all
            )?
            .len(),
            1
        );
        Ok(())
    }
}
