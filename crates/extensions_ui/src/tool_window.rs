//! Generic, consent-gated ToolWindowFactory host.
mod services;
use anyhow::{Context as _, Result, ensure};
use gpui::*;
use potpourri::{
    bridge::windows::{Control, Session, WindowDependencies, WindowMode},
    contributions::{self, WindowSpec},
};
use project::trusted_worktrees::TrustedWorktrees;
use std::{path::PathBuf, time::Duration};
use ui::{Divider, prelude::*};
use workspace::{
    Workspace,
    dock::{DockPosition, Panel, PanelEvent},
};

#[derive(Clone, Debug, PartialEq, Action)]
#[action(namespace=zed,no_json,no_register)]
pub(crate) struct Open {
    pub path: PathBuf,
    pub spec: WindowSpec,
}
#[derive(Clone, Debug, PartialEq, Action)]
#[action(namespace=zed,no_json,no_register)]
pub(crate) struct Toggle;

pub(crate) fn open_installed(
    _: &mut Workspace,
    action: &Open,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    launch(
        Some(action.path.clone()),
        Some(action.spec.clone()),
        window,
        cx,
    );
}
pub(crate) fn open_local(
    _: &mut Workspace,
    _: &super::OpenIntelliJToolWindow,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    launch(None, None, window, cx);
}
fn trusted(workspace: &Workspace, cx: &App) -> bool {
    let project = workspace.project().read(cx);
    project.is_local() && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx)
}
pub(crate) fn launch(
    source: Option<PathBuf>,
    request: Option<WindowSpec>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let picker = source.is_none().then(|| {
        cx.prompt_for_paths(PathPromptOptions {
            files: true,
            directories: false,
            multiple: false,
            prompt: Some("Open Plugin JAR or ZIP".into()),
        })
    });
    cx.spawn_in(window, async move |owner, cx| {
        let result: Result<()> = async {
            let path=if let Some(picker)=picker{
                let Some(path)=picker.await??.and_then(|mut paths|paths.pop()) else{return Ok(())};
                path
            }else{source.context("Missing archive")?};
            let source=path.clone();
            let (archive,specs,dependencies)=cx.background_spawn(async move{
                use std::io::Read;
                let file=std::fs::File::open(source)?;
                ensure!(file.metadata()?.is_file(),"Select a JAR or ZIP");
                let mut archive=tempfile::NamedTempFile::new()?;
                ensure!(std::io::copy(&mut file.take(32*1024*1024+1),&mut archive)?<=32*1024*1024,"Plugin archive exceeds 32 MiB");
                let manifest=contributions::inspect(archive.path())?;
                let dependencies = WindowDependencies::resolve(&manifest, crate::plugin_store::window_dependency_candidates())?;
                Ok::<_,anyhow::Error>((archive,manifest.windows.into_iter().filter(|s|!s.factory.is_empty()).collect::<Vec<_>>(),dependencies))
            }).await?;
            ensure!(!specs.is_empty(),"No declarative tool window factory in this archive");
            let spec=if let Some(action)=request{
                ensure!(specs.contains(&action),"The installed window changed. Reopen the menu.");
                action
            }else if specs.len()==1{specs[0].clone()}else{
                let mut choices=vec!["Cancel"];
                choices.extend(specs.iter().map(|s|s.id.as_str()));
                let selected=cx.prompt(PromptLevel::Info,"Open a tool window",None,&choices).await?;
                if selected==0{return Ok(())}
                specs.get(selected-1).context("Invalid window choice")?.clone()
            };
            let project=owner.update(cx,|workspace,cx|{
                ensure!(trusted(workspace,cx),"Java windows require a trusted local project");
                Ok::<_,anyhow::Error>(workspace.project().read(cx).worktree_root_names(cx).next().unwrap_or("Untitled").to_string())
            })??;
            let entry_points = if spec.services.is_empty() && spec.servers.is_empty() {
                spec.factory.clone()
            } else {
                format!("{} service providers, {} server types. Configurations last for this session. Plugin code may contact servers.\n{}",
                    spec.services.len(), spec.servers.len(),
                    spec.services.iter().chain(&spec.servers).cloned().collect::<Vec<_>>().join("\n"))
            };
            let mut dependency_notice = String::new();
            for dependency in dependencies.paths() {
                dependency_notice.push_str(&format!("\nAdditional Java archive: {dependency:?}"));
            }
            let unmatched = dependencies.unmatched_requirements();
            if !unmatched.is_empty() {
                let displayed = unmatched.len().min(12);
                dependency_notice.push_str(&format!(
                    "\nRequired dependencies without an installed archive provider: {}",
                    unmatched[..displayed].join(", ")
                ));
                if unmatched.len() > displayed {
                    dependency_notice.push_str(&format!(" (+{} more)", unmatched.len() - displayed));
                }
            }
            let detail = format!(
                "{}\n{entry_points}{dependency_notice}\n\nJava runs with your account permissions and receives the project name and button clicks. A shared JVM lets other trusted plugins in this app access the same process, including across projects. It stops 60 seconds after the last window closes. Only share plugins you trust together. The commands option allows the plugin and its dependencies to launch local tools in a dedicated JVM. Java itself is not sandboxed.",
                path.display()
            );
            let mode = match cx.prompt(PromptLevel::Warning, &format!("Open {}?", spec.id), Some(&detail),
                &["Cancel", "Open Separately", "Share JVM", "Open with Commands"]).await? {
                1 => WindowMode::Dedicated,
                2 => WindowMode::Shared,
                3 => WindowMode::DedicatedWithCommands,
                _ => return Ok(()),
            };
            ensure!(owner.update(cx,|workspace,cx|trusted(workspace,cx))?,"Project trust changed");
            let shared = mode == WindowMode::Shared;
            let factory=spec.clone();
            let session = cx.background_spawn(async move {
                Session::open_with_dependencies(archive.path(), &factory, &project, mode, dependencies)
            }).await?;
            owner.update_in(cx,|workspace,window,cx|{
                ensure!(trusted(workspace,cx),"Project trust changed");
                if let Some(old) = workspace.panel::<PluginPanel>(cx) {
                    if !old.read(cx).closed {
                        ensure!(!old.read(cx).busy, "Wait for the current plugin to finish");
                        old.update(cx, |panel, cx| {
                            panel.push(spec.id, session, shared, cx);
                        });
                        workspace.focus_panel::<PluginPanel>(window,cx);
                        return Ok::<_,anyhow::Error>(());
                    }
                    workspace.remove_panel(&old,window,cx);
                }
                let position=match spec.anchor.as_str(){"right"=>DockPosition::Right,"left"=>DockPosition::Left,_=>DockPosition::Bottom};
                let panel = cx.new(|cx| PluginPanel {
                    tree_scroll: ScrollHandle::new(),
                    pending: vec![],
                    shared,
                    others: vec![],
                    focus: cx.focus_handle(),
                    position,
                    title: spec.id,
                    session: Some(session),
                    busy: false,
                    closed: false,
                    error: None,
                    tab: 0,
                    watch_task: Some(PluginPanel::watch_services(cx)),
                });
                workspace.add_panel(panel,window,cx);
                workspace.focus_panel::<PluginPanel>(window,cx);
                Ok::<_,anyhow::Error>(())
            })??;
            Ok(())
        }.await;
        if let Err(e)=result{drop(cx.prompt(PromptLevel::Warning,"Tool window unavailable",Some(&format!("{e:#}")),&["OK"]));}
    }).detach();
}

struct SavedWindow {
    title: String,
    session: Session,
    shared: bool,
    tab: usize,
}

enum WindowInput {
    Snapshot,
    Click {
        index: usize,
        activate: Option<bool>,
    },
}

pub(crate) struct PluginPanel {
    tree_scroll: ScrollHandle,
    pending: Vec<Control>,
    shared: bool,
    others: Vec<SavedWindow>,
    focus: FocusHandle,
    position: DockPosition,
    title: String,
    session: Option<Session>,
    busy: bool,
    closed: bool,
    error: Option<String>,
    tab: usize,
    watch_task: Option<Task<()>>,
}
impl PluginPanel {
    fn push(&mut self, title: String, session: Session, shared: bool, cx: &mut Context<Self>) {
        if let Some(previous) = self.session.take() {
            self.others.push(SavedWindow {
                title: self.title.clone(),
                session: previous,
                shared: self.shared,
                tab: self.tab,
            });
        }
        self.show(
            SavedWindow {
                title,
                session,
                shared,
                tab: 0,
            },
            cx,
        );
    }
    fn show(&mut self, saved: SavedWindow, cx: &mut Context<Self>) {
        self.tree_scroll = ScrollHandle::new();
        self.title = saved.title;
        self.shared = saved.shared;
        self.tab = saved.tab;
        self.session = Some(saved.session);
        self.error = None;
        cx.notify();
    }
    fn select(&mut self, i: usize, cx: &mut Context<Self>) {
        if self.busy || i >= self.others.len() {
            return;
        }
        let saved = self.others.remove(i);
        if let Some(previous) = self.session.take() {
            self.others.insert(
                i,
                SavedWindow {
                    title: self.title.clone(),
                    session: previous,
                    shared: self.shared,
                    tab: self.tab,
                },
            );
        }
        self.show(saved, cx);
    }
    fn close_current(&mut self, cx: &mut Context<Self>) {
        if self.busy {
            return;
        }
        if let Some(previous) = self.others.pop() {
            self.show(previous, cx);
        } else {
            self.stop(cx);
            cx.emit(PanelEvent::Close);
        }
    }
    fn stop(&mut self, cx: &mut Context<Self>) {
        self.closed = true;
        self.watch_task = None;
        self.others.clear();
        if let Some(session) = self.session.take() {
            cx.background_spawn(async move { drop(session) }).detach();
        }
        cx.notify();
    }
    fn click(&mut self, index: usize, cx: &mut Context<Self>) {
        self.dispatch_control(index, None, cx);
    }
    fn watch_services(cx: &mut Context<Self>) -> Task<()> {
        cx.spawn(async move |panel, cx| {
            loop {
                cx.background_executor()
                    .timer(Duration::from_millis(500))
                    .await;
                let Ok(watch) = panel.read_with(cx, |panel, _| {
                    let session = panel.session.as_ref()?;
                    session
                        .controls
                        .iter()
                        .any(|control| matches!(control, Control::Service(_)))
                        .then(|| session.watcher())
                }) else {
                    return;
                };
                let Some(watch) = watch else {
                    continue;
                };
                let (watch, changes) = cx
                    .background_spawn(async move {
                        let changes = watch.changes_pending();
                        (watch, changes)
                    })
                    .await;
                if panel
                    .update(cx, |panel, cx| {
                        if !panel
                            .session
                            .as_ref()
                            .is_some_and(|session| watch.is_for(session))
                        {
                            return;
                        }
                        match changes {
                            Ok(true) => panel.send_input(WindowInput::Snapshot, cx),
                            Ok(false) => {}
                            Err(error) => {
                                panel.session = None;
                                panel.error = Some(format!("{error:#}"));
                                cx.notify();
                            }
                        }
                    })
                    .is_err()
                {
                    return;
                }
            }
        })
    }

    fn dispatch_control(&mut self, index: usize, activate: Option<bool>, cx: &mut Context<Self>) {
        self.send_input(WindowInput::Click { index, activate }, cx);
    }

    fn send_input(&mut self, input: WindowInput, cx: &mut Context<Self>) {
        let Some(mut session) = self.session.take() else {
            return;
        };
        self.pending = session.controls.clone();
        self.busy = true;
        cx.notify();
        cx.spawn(async move |this, cx| {
            let outcome = cx
                .background_spawn(async move {
                    match input {
                        WindowInput::Snapshot => session.snapshot()?,
                        WindowInput::Click {
                            index,
                            activate: Some(activate),
                        } => {
                            session.service_action(index, activate)?;
                        }
                        WindowInput::Click {
                            index,
                            activate: None,
                        } => session.click(index)?,
                    }
                    Ok::<_, anyhow::Error>(session)
                })
                .await;
            let _ = this.update(cx, |this, cx| {
                this.pending.clear();
                this.busy = false;
                if !this.closed {
                    match outcome {
                        Ok(session) => this.session = Some(session),
                        Err(e) => this.error = Some(format!("{e:#}")),
                    }
                }
                cx.notify();
            });
        })
        .detach();
    }
}
impl EventEmitter<PanelEvent> for PluginPanel {}
impl Focusable for PluginPanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}
impl Panel for PluginPanel {
    fn persistent_name() -> &'static str {
        "PluginToolWindow"
    }
    fn panel_key() -> &'static str {
        "PluginToolWindow"
    }
    fn position(&self, _: &Window, _: &App) -> DockPosition {
        self.position
    }
    fn position_is_valid(&self, p: DockPosition) -> bool {
        self.position == p
    }
    fn set_position(&mut self, _: DockPosition, _: &mut Window, _: &mut Context<Self>) {}
    fn default_size(&self, _: &Window, _: &App) -> Pixels {
        px(350.)
    }
    fn icon(&self, _: &Window, _: &App) -> Option<IconName> {
        (!self.closed).then_some(
            if self
                .session
                .as_ref()
                .map_or(self.pending.as_slice(), |s| s.controls.as_slice())
                .iter()
                .any(|c| matches!(c, Control::Service(_)))
            {
                IconName::ListTree
            } else {
                IconName::Code
            },
        )
    }
    fn icon_tooltip(&self, _: &Window, _: &App) -> Option<&'static str> {
        Some("Plugin Tool Window")
    }
    fn toggle_action(&self) -> Box<dyn Action> {
        Box::new(Toggle)
    }
    fn activation_priority(&self) -> u32 {
        75
    }
    fn set_active(&mut self, active: bool, _: &mut Window, cx: &mut Context<Self>) {
        if !active {
            self.stop(cx)
        }
    }
}
impl Render for PluginPanel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let controls = self
            .session
            .as_ref()
            .map_or(self.pending.as_slice(), |session| {
                session.controls.as_slice()
            });
        if controls.iter().any(|control| {
            matches!(control, Control::Service(row) if row.role == potpourri::bridge::windows::ServiceRole::Details)
        }) {
            return self.services_view(controls, window, cx);
        }
        let mut tabs = h_flex().gap_1().flex_wrap();
        let mut content = v_flex()
            .id("plugin-controls")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .p_3()
            .gap_2();
        if let Some(session) = &self.session {
            let mut section = 0;
            let count = session
                .controls
                .iter()
                .filter(|c| matches!(c, Control::Tab(_)))
                .count();
            self.tab = self.tab.min(count.saturating_sub(1));
            for control in &session.controls {
                if let Control::Tab(name) = control {
                    let i = section;
                    section += 1;
                    if count > 1 || !name.is_empty() {
                        let title = if name.is_empty() {
                            format!("Tab {}", i + 1)
                        } else {
                            name.clone()
                        };
                        tabs = tabs.child(
                            Button::new(("plugin-tab", i), title)
                                .style(if i == self.tab {
                                    ButtonStyle::Filled
                                } else {
                                    ButtonStyle::Subtle
                                })
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.tab = i;
                                    cx.notify()
                                })),
                        );
                    }
                    continue;
                }
                if section != self.tab + 1 {
                    continue;
                }
                content = content.child(match control {
                    Control::Button {
                        index,
                        label,
                        enabled,
                    } => {
                        let i = *index;
                        Button::new(("plugin-button", i), label.clone())
                            .style(ButtonStyle::Outlined)
                            .disabled(!*enabled)
                            .on_click(cx.listener(move |this, _, _, cx| this.click(i, cx)))
                            .into_any_element()
                    }
                    Control::Label(text) => Label::new(text.clone()).into_any_element(),
                    Control::Item(text) => div()
                        .px_2()
                        .py_1()
                        .child(Label::new(text.clone()).truncate())
                        .into_any_element(),
                    Control::Separator => Divider::horizontal().into_any_element(),
                    Control::Unsupported(kind) => {
                        Label::new(format!("Unsupported control · {kind}"))
                            .color(Color::Muted)
                            .into_any_element()
                    }
                    Control::Service(row) => Label::new(row.label.clone())
                        .color(Color::Error)
                        .into_any_element(),
                    Control::Tab(_) => unreachable!("Tabs are handled above"),
                });
            }
        } else {
            content = content.child(Label::new(self.error.clone().unwrap_or_else(|| {
                if self.busy {
                    "Updating…".into()
                } else {
                    "Session closed".into()
                }
            })));
        }
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .child(
                h_flex()
                    .p_2()
                    .gap_1()
                    .child(
                        div().flex_1().min_w_0().child(
                            Label::new(self.title.clone())
                                .weight(FontWeight::SEMIBOLD)
                                .truncate(),
                        ),
                    )
                    .child(
                        Label::new(if self.shared {
                            "Shared JVM"
                        } else {
                            "Dedicated JVM"
                        })
                        .size(LabelSize::Small)
                        .color(Color::Muted),
                    )
                    .child(
                        IconButton::new("close-plugin-window", IconName::Close)
                            .disabled(self.busy)
                            .on_click(cx.listener(|this, _, _, cx| this.close_current(cx))),
                    ),
            )
            .when(!self.others.is_empty(), |panel| {
                panel.child(h_flex().flex_wrap().px_2().gap_1().children(
                    self.others.iter().enumerate().map(|(i, saved)| {
                        Button::new(("switch-plugin", i), saved.title.clone())
                            .style(ButtonStyle::Outlined)
                            .disabled(self.busy)
                            .on_click(cx.listener(move |this, _, _, cx| this.select(i, cx)))
                    }),
                ))
            })
            .child(tabs)
            .child(Divider::horizontal())
            .child(content)
            .into_any_element()
    }
}
