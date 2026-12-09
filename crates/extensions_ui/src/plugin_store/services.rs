use super::{services_cli::Target, *};

pub(super) fn open(
    workspace: &mut Workspace,
    service: Service,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    workspace.toggle_modal(window, cx, move |_, cx: &mut Context<Panel>| {
        let mut panel = Panel {
            service,
            target: None,
            tab: 0,
            log: None,
            focus: cx.focus_handle(),
            loading: false,
            data: String::new(),
            error: None,
            scroll: ScrollHandle::new(),
            limit: 150,
        };
        panel.load(0, None, cx);
        panel
    });
}
struct Panel {
    service: Service,
    target: Option<Target>,
    tab: usize,
    log: Option<String>,
    focus: FocusHandle,
    loading: bool,
    data: String,
    error: Option<String>,
    scroll: ScrollHandle,
    limit: usize,
}
impl ModalView for Panel {}
impl EventEmitter<DismissEvent> for Panel {}
impl Focusable for Panel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}
impl Panel {
    fn load(&mut self, tab: usize, log: Option<String>, cx: &mut Context<Self>) {
        if self.loading {
            return;
        }
        self.loading = true;
        self.tab = tab;
        self.log = log.clone();
        self.data.clear();
        self.error = None;
        self.scroll = ScrollHandle::new();
        self.limit = 150;
        let target = self.target.clone();
        let service = self.service;
        cx.notify();
        cx.spawn(async move |this, cx| {
            let (target, result) = cx
                .background_spawn(async move {
                    let target = match target.map(Ok).unwrap_or_else(|| service.connect()) {
                        Ok(t) => t,
                        Err(e) => return (None, Err(e)),
                    };
                    let result = target.query(tab, log.as_deref());
                    (Some(target), result)
                })
                .await;
            let _ = this.update(cx, |this, cx| {
                this.loading = false;
                this.target = target;
                match result {
                    Ok(data) => this.data = data,
                    Err(e) => this.error = Some(e),
                }
                cx.notify();
            });
        })
        .detach();
    }
}
impl Render for Panel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let scope = self
            .target
            .as_ref()
            .map(|t| {
                if t.namespace.is_empty() {
                    t.context.clone()
                } else {
                    format!("{} / {}", t.context, t.namespace)
                }
            })
            .unwrap_or_else(|| "Active context".into());
        let count = self.data.lines().count();
        let status = if self.loading {
            "Loading…".into()
        } else if let Some(e) = &self.error {
            e.clone()
        } else if let Some(id) = &self.log {
            format!("Logs · {id} · {count} lines")
        } else {
            format!("{count} resources")
        };
        let mut list = v_flex()
            .id("services-list")
            .track_scroll(&self.scroll)
            .overflow_y_scroll()
            .max_h(window.viewport_size().height * 0.55);
        for (i, line) in self.data.lines().take(self.limit).enumerate() {
            let mut row = h_flex().w_full().gap_2().px_4().py_1();
            if self.log.is_none()
                && self.tab == 0
                && let Some(id) = line.split_whitespace().next()
            {
                let id = id.to_owned();
                row = row.child(Button::new(("logs", i), "Logs").on_click(
                    cx.listener(move |this, _, _, cx| this.load(0, Some(id.clone()), cx)),
                ));
            }
            let text = line.replace('\t', "    ");
            list = list.child(
                row.child(
                    div()
                        .flex_1()
                        .min_w_0()
                        .child(Label::new(text).size(LabelSize::Small)),
                ),
            );
        }
        if count > self.limit {
            list = list.child(Button::new("more", "Show more").on_click(cx.listener(
                |this, _, _, cx| {
                    this.limit += 150;
                    cx.notify()
                },
            )))
        }
        v_flex()
            .track_focus(&self.focus)
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .on_mouse_down_out(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))
            .w((window.viewport_size().width - px(32.)).min(px(900.)))
            .elevation_3(cx)
            .rounded_lg()
            .overflow_hidden()
            .child(
                h_flex()
                    .p_3()
                    .gap_3()
                    .child(Headline::new(self.service.name()).size(HeadlineSize::Small))
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .child(Label::new(scope).truncate().color(Color::Muted)),
                    )
                    .child(
                        Button::new("refresh", "Refresh")
                            .disabled(self.loading)
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.load(this.tab, this.log.clone(), cx)
                            })),
                    )
                    .child(
                        IconButton::new("close-services", IconName::Close)
                            .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                    ),
            )
            .child(
                h_flex().px_3().pb_2().gap_1().children(
                    self.service
                        .tabs()
                        .into_iter()
                        .enumerate()
                        .map(|(i, name)| {
                            Button::new(("resource", i), name)
                                .style(if i == self.tab && self.log.is_none() {
                                    ButtonStyle::Filled
                                } else {
                                    ButtonStyle::Subtle
                                })
                                .disabled(self.loading)
                                .on_click(cx.listener(move |this, _, _, cx| this.load(i, None, cx)))
                        }),
                ),
            )
            .child(Divider::horizontal())
            .child(
                div()
                    .px_4()
                    .py_2()
                    .child(Label::new(status).size(LabelSize::Small).color(
                        if self.error.is_some() {
                            Color::Error
                        } else {
                            Color::Muted
                        },
                    )),
            )
            .child(list)
    }
}
