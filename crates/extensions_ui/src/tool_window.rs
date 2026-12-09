//! Generic, consent-gated ToolWindowFactory host.
use anyhow::{Context as _, Result, ensure};
use gpui::*;
use potpourri::{
    bridge::windows::{Control, Session},
    contributions::{self, WindowSpec},
};
use project::trusted_worktrees::TrustedWorktrees;
use std::path::PathBuf;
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
            let (archive,specs)=cx.background_spawn(async move{
                use std::io::Read;
                let file=std::fs::File::open(source)?;
                ensure!(file.metadata()?.is_file(),"Select a JAR or ZIP");
                let mut archive=tempfile::NamedTempFile::new()?;
                ensure!(std::io::copy(&mut file.take(32*1024*1024+1),&mut archive)?<=32*1024*1024,"Plugin archive exceeds 32 MiB");
                let manifest=contributions::inspect(archive.path())?;
                Ok::<_,anyhow::Error>((archive,manifest.windows.into_iter().filter(|s|!s.factory.is_empty()).collect::<Vec<_>>()))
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
            let detail=format!("{}\n{}\n\nThis runs unsandboxed Java with your account permissions. The plugin receives the project name and button clicks until the panel closes. Only open trusted plugins.",path.display(),spec.factory);
            if cx.prompt(PromptLevel::Warning,&format!("Open {}?",spec.id),Some(&detail),&["Cancel","Open Once"]).await?!=1{return Ok(())}
            ensure!(owner.update(cx,|workspace,cx|trusted(workspace,cx))?,"Project trust changed");
            let factory=spec.clone();
            let session=cx.background_spawn(async move{Session::open(archive.path(),&factory,&project)}).await?;
            owner.update_in(cx,|workspace,window,cx|{
                ensure!(trusted(workspace,cx),"Project trust changed");
                if let Some(old)=workspace.panel::<PluginPanel>(cx){workspace.remove_panel(&old,window,cx);}
                let position=match spec.anchor.as_str(){"right"=>DockPosition::Right,"left"=>DockPosition::Left,_=>DockPosition::Bottom};
                let panel=cx.new(|cx|PluginPanel{focus:cx.focus_handle(),position,title:spec.id,session:Some(session),busy:false,closed:false,error:None,tab:0});
                workspace.add_panel(panel,window,cx);
                workspace.focus_panel::<PluginPanel>(window,cx);
                Ok::<_,anyhow::Error>(())
            })??;
            Ok(())
        }.await;
        if let Err(e)=result{drop(cx.prompt(PromptLevel::Warning,"Tool window unavailable",Some(&format!("{e:#}")),&["OK"]));}
    }).detach();
}

pub(crate) struct PluginPanel {
    focus: FocusHandle,
    position: DockPosition,
    title: String,
    session: Option<Session>,
    busy: bool,
    closed: bool,
    error: Option<String>,
    tab: usize,
}
impl PluginPanel {
    fn stop(&mut self, cx: &mut Context<Self>) {
        self.closed = true;
        if let Some(session) = self.session.take() {
            cx.background_spawn(async move { drop(session) }).detach();
        }
        cx.notify();
    }
    fn click(&mut self, index: usize, cx: &mut Context<Self>) {
        let Some(mut session) = self.session.take() else {
            return;
        };
        self.busy = true;
        cx.notify();
        cx.spawn(async move |this, cx| {
            let outcome = cx
                .background_spawn(async move {
                    session.click(index)?;
                    Ok::<_, anyhow::Error>(session)
                })
                .await;
            let _ = this.update(cx, |this, cx| {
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
        (!self.closed).then_some(IconName::Code)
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
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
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
                        IconButton::new("close-plugin-window", IconName::Close).on_click(
                            cx.listener(|this, _, _, cx| {
                                this.stop(cx);
                                cx.emit(PanelEvent::Close)
                            }),
                        ),
                    ),
            )
            .child(tabs)
            .child(Divider::horizontal())
            .child(content)
    }
}
