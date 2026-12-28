use super::*;
use ui::{
    Divider,
    islands::{popup, tokens},
};

pub(super) const SEARCH_HEIGHT: Rems = tokens::scaled(38.);
const MAX_STORE_WIDTH: Rems = tokens::scaled(850.);
const MAX_STORE_HEIGHT: Rems = tokens::scaled(680.);
const STORE_EDGE_MARGIN: Rems = tokens::scaled(tokens::SPACING_LG);

fn store_size(viewport: Size<Pixels>, rem_size: Pixels) -> Size<Pixels> {
    let margin = STORE_EDGE_MARGIN.to_pixels(rem_size);
    // ModalLayer positions standard modals at top_20 (5 rem).
    let modal_top = rems(5.).to_pixels(rem_size);
    size(
        (viewport.width - margin * 2.)
            .max(px(0.))
            .min(MAX_STORE_WIDTH.to_pixels(rem_size)),
        (viewport.height - modal_top - margin)
            .max(px(0.))
            .min(MAX_STORE_HEIGHT.to_pixels(rem_size)),
    )
}

fn plugin_store_frame(bounds: Size<Pixels>, cx: &App) -> Div {
    v_flex()
        .debug_selector(|| "plugin-store".into())
        .w(bounds.width)
        .h(bounds.height)
        .elevation_3(cx)
        .rounded(tokens::scaled(tokens::RADIUS_PANEL))
        .overflow_hidden()
}

const ROW_INSET: Rems = tokens::scaled(10.);
const ROW_GAP: Rems = tokens::scaled(10.);
const ACTION_GAP: Rems = tokens::scaled(6.);
const INSTALL_WIDTH: Rems = tokens::scaled(72.);
const INSTALL_BUSY_WIDTH: Rems = tokens::scaled(80.);
const MIN_INLINE_ROW_WIDTH: Rems = tokens::scaled(620.);
const MIN_DETAILS_PANE_WIDTH: Rems = tokens::scaled(760.);
const DETAILS_INSET: Rems = tokens::scaled(16.);
const DETAILS_METADATA_GAP: Rems = tokens::scaled(8.);
const PLUGIN_TAB_HEIGHT: Rems = tokens::scaled(30.);
const PLUGIN_ICON_CANVAS: Rems = tokens::scaled(40.);

fn details_pane_width(store_width: Pixels, rem: Pixels) -> Option<Pixels> {
    (store_width >= MIN_DETAILS_PANE_WIDTH.to_pixels(rem)).then(|| store_width * 0.34)
}

fn stack_plugin_actions(row_width: Pixels, rem: Pixels) -> bool {
    row_width < MIN_INLINE_ROW_WIDTH.to_pixels(rem)
}

fn plugin_row() -> Div {
    v_flex().w_full().min_w_0().p(ROW_INSET).gap(ROW_GAP)
}

fn plugin_identity(
    icon: IconName,
    name: impl Into<SharedString>,
    subtitle: impl Into<SharedString>,
) -> Div {
    h_flex()
        .min_w_0()
        .gap(ROW_GAP)
        .child(
            h_flex()
                .flex_none()
                .size(PLUGIN_ICON_CANVAS)
                .debug_selector(|| "plugin-row-icon-canvas".into())
                .justify_center()
                .rounded(tokens::scaled(tokens::RADIUS_CONTROL))
                .child(Icon::new(icon).color(Color::Muted)),
        )
        .child(
            v_flex()
                .min_w_0()
                .gap(tokens::scaled(tokens::SPACING_XS))
                .child(
                    Label::new(name)
                        .weight(FontWeight::SEMIBOLD)
                        .single_line()
                        .truncate(),
                )
                .child(
                    Label::new(subtitle)
                        .size(LabelSize::Small)
                        .color(Color::Muted)
                        .single_line()
                        .truncate(),
                ),
        )
}

fn plugin_tabs() -> gpui::Stateful<Div> {
    h_flex()
        .id("plugin-store-tabs")
        .role(Role::TabList)
        .aria_label("Plugin source")
        .w_full()
        .min_w_0()
        .flex_wrap()
}

fn plugin_tab(
    index: usize,
    title: impl Into<SharedString>,
    selected: bool,
    cx: &App,
) -> gpui::Stateful<Div> {
    let focus_color = cx.theme().colors().border_focused;
    popup::scope_tab(("tab", index), title, selected, cx)
        .min_h(PLUGIN_TAB_HEIGHT)
        .tab_index(0isize)
        .border_1()
        .border_color(gpui::transparent_black())
        .focus_visible(|style| style.border_color(focus_color))
        .debug_selector(move || format!("plugin-store-tab-{index}"))
}

fn plugin_actions() -> Div {
    h_flex().min_w_0().gap(ACTION_GAP).flex_wrap().justify_end()
}

fn plugin_row_header(identity: Div, actions: Div, stacked: bool) -> Div {
    h_flex()
        .min_w_0()
        .gap(ACTION_GAP)
        .when(stacked, |header| header.flex_col().items_stretch())
        .child(identity.when(!stacked, |identity| identity.flex_1()))
        .child(actions)
}

fn plugin_operation_button(button: Button, blocked: bool) -> Button {
    button
        .disabled(blocked)
        .when(!blocked, |button| button.tab_index(0isize))
}

fn update_plugin_button(id: impl Into<ElementId>, blocked: bool) -> Button {
    plugin_operation_button(
        Button::new(id, "Update…")
            .style(ButtonStyle::Outlined)
            .width(INSTALL_WIDTH)
            .label_size(LabelSize::Small),
        blocked,
    )
}

fn uninstall_plugin_button(id: impl Into<ElementId>, label: &'static str, blocked: bool) -> Button {
    plugin_operation_button(Button::new(id, label).style(ButtonStyle::Outlined), blocked)
}

fn install_button(
    id: impl Into<ElementId>,
    busy_label: &'static str,
    busy: bool,
    disabled: bool,
    cx: &App,
) -> Button {
    let success = Color::Success.color(cx);
    let colors = cx.theme().colors();
    let background = colors.elevated_surface_background;
    let selected_background = background.blend(colors.ghost_element_selected);
    let color = if [background, selected_background]
        .into_iter()
        .all(|background| ui::utils::calculate_contrast_ratio(success, background) >= 4.5)
    {
        Color::Success
    } else {
        Color::Default
    };
    plugin_operation_button(
        Button::new(id, "Install")
            .loading_label(busy_label, INSTALL_BUSY_WIDTH)
            .loading_label_color(Color::Muted)
            .style(if busy {
                ButtonStyle::Outlined
            } else {
                ButtonStyle::OutlinedCustom(colors.plugin_install_border.unwrap_or(success))
            })
            .color(color)
            .loading(busy)
            .label_size(LabelSize::Small),
        busy || disabled,
    )
}

fn marketplace_metadata(listing: &Listing) -> [Option<String>; 4] {
    [
        Some(
            listing
                .vendor
                .as_ref()
                .map(|vendor| vendor.name.clone())
                .unwrap_or_else(|| "Unknown vendor".to_owned()),
        ),
        Some(format!(
            "{} downloads",
            listing.downloads.unwrap_or_default()
        )),
        listing
            .rating
            .filter(|rating| *rating > 0.)
            .map(|rating| format!("★ {rating:.1}")),
        Some(
            listing
                .pricing
                .clone()
                .unwrap_or_else(|| "Unknown".to_owned()),
        ),
    ]
}

fn marketplace_subtitle(listing: &Listing) -> String {
    marketplace_metadata(listing)
        .into_iter()
        .flatten()
        .collect::<Vec<_>>()
        .join("  ·  ")
}

fn plugin_details(listing: &Listing, cx: &App) -> Div {
    let free = listing.pricing.as_deref() == Some("FREE");
    v_flex()
        .w_full()
        .min_w_0()
        .gap(tokens::scaled(tokens::SPACING_MD))
        .when_some(
            listing
                .preview
                .clone()
                .filter(|preview| !preview.trim().is_empty()),
            |details, preview| details.child(div().text_sm().child(preview)),
        )
        .when(!listing.tags.is_empty(), |details| {
            details.child(
                div()
                    .text_sm()
                    .text_color(Color::Muted.color(cx))
                    .child(listing.tags.join(" · ")),
            )
        })
        .child(
            div()
                .text_sm()
                .text_color(Color::Muted.color(cx))
                .child(if free {
                    "Experimental · Imports themes and archives declaring actions or tool windows."
                } else {
                    "See JetBrains Marketplace for licensing and availability."
                }),
        )
}

fn plugin_details_pane(width: Pixels, listing: &Listing, cx: &App) -> impl IntoElement {
    v_flex()
        .id("plugin-details-pane")
        .debug_selector(|| "plugin-details-pane".into())
        .w(width)
        .flex_none()
        .min_h_0()
        .border_l_1()
        .border_color(cx.theme().colors().border_variant)
        .bg(cx.theme().colors().surface_background)
        .overflow_y_scroll()
        .p(DETAILS_INSET)
        .gap(tokens::scaled(tokens::SPACING_LG))
        .child(
            v_flex()
                .min_w_0()
                .gap(tokens::scaled(tokens::SPACING_SM))
                .child(
                    div()
                        .debug_selector(|| "plugin-details-title".into())
                        .min_w_0()
                        .font_ui(cx)
                        .font_weight(FontWeight::BOLD)
                        .text_size(HeadlineSize::Large.rems())
                        .line_height(HeadlineSize::Large.line_height())
                        .text_color(Color::Default.color(cx))
                        .child(listing.name.clone()),
                )
                .child(
                    h_flex()
                        .min_w_0()
                        .items_start()
                        .flex_wrap()
                        .gap_x(DETAILS_METADATA_GAP)
                        .gap_y(tokens::scaled(tokens::SPACING_SM))
                        .text_sm()
                        .text_color(Color::Muted.color(cx))
                        .children(
                            marketplace_metadata(listing)
                                .into_iter()
                                .enumerate()
                                .filter_map(|(index, field)| {
                                    field.map(|field| {
                                        div()
                                            .min_w_0()
                                            .max_w_full()
                                            .debug_selector(move || {
                                                format!("plugin-details-metadata-{index}")
                                            })
                                            .child(field)
                                    })
                                }),
                        ),
                ),
        )
        .child(plugin_details(listing, cx))
}

fn installed_actions(
    is_theme: bool,
    disabled: bool,
    version: &str,
    theme_count: usize,
    inspection: plugin_menus::ArchiveInspection,
) -> (String, &'static str, bool, bool) {
    use plugin_menus::ArchiveInspection::*;
    if is_theme {
        return (
            format!("{theme_count} themes · {version}"),
            "Choose Theme",
            !disabled,
            false,
        );
    }
    if disabled {
        return (format!("Disabled · {version}"), "Unavailable", false, false);
    }
    match inspection {
        Checking => (
            format!("Checking archive · {version}"),
            "Checking…",
            false,
            false,
        ),
        Unreadable => (
            format!("Archive inspection unavailable · {version}"),
            "Unavailable",
            false,
            false,
        ),
        Inspected {
            declared,
            candidates,
            has_window,
        } => {
            let (summary, button, can_run) = match candidates {
                None => (
                    "Action inspection unavailable".to_owned(),
                    "Unavailable",
                    false,
                ),
                Some(0) => (
                    "No archive action candidates".to_owned(),
                    "Unavailable",
                    false,
                ),
                Some(1) => ("1 archive action candidate".to_owned(), "Run…", true),
                Some(count) => (format!("{count} archive action candidates"), "Run…", true),
            };
            (
                format!("{summary} · {declared} declared · {version}"),
                button,
                can_run,
                has_window,
            )
        }
    }
}

impl Store {
    fn row(
        &self,
        entry: Entry,
        installed: bool,
        stack_actions: bool,
        cx: &mut Context<Self>,
    ) -> impl IntoElement {
        let busy = self.busy == Some(entry.id);
        let identity = plugin_identity(
            if entry.native {
                IconName::Code
            } else {
                IconName::Image
            },
            entry.name,
            format!("{} · {}", entry.version, entry.summary),
        );
        let actions =
            plugin_actions()
                .when(installed && !busy, |row| {
                    row.child(
                        Button::new(
                            ("use", entry.id),
                            if Service::from_id(entry.id).is_some() {
                                "Open"
                            } else if entry.native {
                                "Run"
                            } else {
                                "Choose Theme"
                            },
                        )
                        .style(ButtonStyle::Filled)
                        .tab_index(0isize)
                        .on_click(
                            cx.listener(move |this, _, window, cx| this.launch(entry, window, cx)),
                        ),
                    )
                })
                .child(
                    if installed {
                        uninstall_plugin_button(
                            ("install", entry.id),
                            if busy { "Working…" } else { "Uninstall" },
                            self.busy.is_some(),
                        )
                    } else {
                        install_button(
                            ("install", entry.id),
                            "Working…",
                            busy,
                            self.busy.is_some(),
                            cx,
                        )
                    }
                    .on_click(cx.listener(move |this, _, window, cx| {
                        this.change(entry, installed, window, cx)
                    })),
                );
        plugin_row().child(plugin_row_header(identity, actions, stack_actions))
    }

    fn installed_row(
        &self,
        item: &Installed,
        listing: Option<&Listing>,
        stack_actions: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let record = item.clone();
        let path = item.path();
        let is_theme = item.theme;
        let (subtitle, run_label, can_run, has_window) = installed_actions(
            is_theme,
            item.disabled,
            &item.version,
            item.count,
            plugin_menus::archive_inspection(&path, cx),
        );
        let identity = plugin_identity(
            if is_theme {
                IconName::Image
            } else {
                IconName::Code
            },
            item.name.clone(),
            subtitle,
        );
        let expanded = self
            .launch_details
            .as_ref()
            .filter(|(archive, _)| archive == &path)
            .map(|(_, details)| details.clone());
        let details_plugin = item.clone();
        let show_details = expanded.is_some();
        let actions = plugin_actions()
            .when(!item.theme, |row| {
                row.child(
                    Button::new(("plugin-launch-details", item.id), "Launch Details")
                        .style(ButtonStyle::Subtle)
                        .aria_expanded(show_details)
                        .disabled(self.busy.is_some())
                        .tab_index(0isize)
                        .on_click(cx.listener(move |store, _, window, cx| {
                            store.toggle_launch_details(&details_plugin, window, cx);
                        })),
                )
            })
            .when(has_window, |row| {
                let archive = path.clone();
                row.child(
                    Button::new(("plugin-window", item.id), "Tool Window…")
                        .style(ButtonStyle::Filled)
                        .tab_index(0isize)
                        .on_click(cx.listener(move |this, _, window, cx| {
                            let Some(owner) = this.owner.upgrade() else {
                                return;
                            };
                            let archive = archive.clone();
                            cx.emit(DismissEvent);
                            window.defer(cx, move |window, cx| {
                                owner.update(cx, |_, cx| {
                                    crate::tool_window::launch(Some(archive), None, window, cx);
                                })
                            });
                        })),
                )
            })
            .child(
                Button::new(("run-market", item.id), run_label)
                    .disabled(!can_run)
                    .style(ButtonStyle::Filled)
                    .tab_index(0isize)
                    .on_click(cx.listener(move |this, _, window, cx| {
                        let Some(owner) = this.owner.upgrade() else {
                            return;
                        };
                        let path = path.clone();
                        cx.emit(DismissEvent);
                        window.defer(cx, move |window, cx| {
                            if is_theme {
                                window.dispatch_action(
                                    Box::new(zed_actions::theme_selector::Toggle::default()),
                                    cx,
                                );
                            } else {
                                owner.update(cx, |workspace, cx| {
                                    crate::intellij_action::run(
                                        workspace,
                                        true,
                                        Some((path, false)),
                                        window,
                                        cx,
                                    )
                                });
                            }
                        });
                    })),
            )
            .when_some(
                listing.filter(|listing| !is_theme && listing.pricing.as_deref() == Some("FREE")),
                |row, listing| {
                    let listing = listing.clone();
                    let installed = item.clone();
                    row.child(
                        update_plugin_button(("update-market", item.id), self.busy.is_some())
                            .on_click(cx.listener(move |store, _, window, cx| {
                                store.manage(
                                    Operation::Update(listing.clone(), installed.clone()),
                                    window,
                                    cx,
                                )
                            })),
                    )
                },
            )
            .when(!item.theme, |row| {
                let item = item.clone();
                let enable = item.disabled;
                row.child(
                    plugin_operation_button(
                        Button::new(
                            ("activate-market", item.id),
                            if enable { "Enable" } else { "Disable" },
                        )
                        .style(ButtonStyle::Outlined),
                        self.busy.is_some(),
                    )
                    .on_click(cx.listener(move |store, _, window, cx| {
                        store.manage(Operation::SetEnabled(item.clone(), enable), window, cx)
                    })),
                )
            })
            .child(
                uninstall_plugin_button(
                    ("remove-market", item.id),
                    "Uninstall",
                    self.busy.is_some(),
                )
                .on_click(cx.listener(move |this, _, window, cx| {
                    this.manage(Operation::Remove(record.clone()), window, cx)
                })),
            );
        plugin_row()
            .child(plugin_row_header(identity, actions, stack_actions))
            .when_some(expanded, |row, details| {
                row.child(
                    div()
                        .border_t_1()
                        .border_color(cx.theme().colors().border_variant)
                        .pt(tokens::scaled(tokens::SPACING_MD))
                        .child(details),
                )
            })
            .into_any_element()
    }

    fn listing(
        &self,
        listing: &Listing,
        stack_actions: bool,
        display_details_inline: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let id = listing.id;
        if let Some(&known) = CATALOG
            .iter()
            .find(|e| e.id == id && Service::from_id(id).is_none())
        {
            return self
                .row(known, known.path().is_file(), stack_actions, cx)
                .into_any_element();
        }
        if let Some(item) = self.extra.iter().find(|e| e.id == id) {
            return self.installed_row(item, Some(listing), stack_actions, cx);
        }
        let price = listing.pricing.as_deref().unwrap_or("Unknown");
        let free = price == "FREE";
        let expanded = self.expanded == Some(id);
        let item = listing.clone();
        let identity = plugin_identity(
            IconName::Blocks,
            listing.name.clone(),
            marketplace_subtitle(listing),
        );
        let actions = plugin_actions()
            .child(
                Button::new(("details", id), if expanded { "Less" } else { "Details" })
                    .style(ButtonStyle::Subtle)
                    .aria_expanded(expanded)
                    .tab_index(0isize)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.expanded = (!expanded).then_some(id);
                        cx.notify();
                    })),
            )
            .when(free, |actions| {
                let busy = self.busy == Some(id);
                let action = h_flex()
                    .flex_none()
                    .debug_selector(move || format!("marketplace-install-{id}"));
                let button =
                    install_button(("add", id), "Installing…", busy, self.busy.is_some(), cx)
                        .on_click(cx.listener(move |this, _, window, cx| {
                            this.manage(Operation::Install(item.clone()), window, cx)
                        }));
                #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
                if let Some(preview) = self.qa_install.as_ref() {
                    return actions.child(preview.track(
                        id,
                        action,
                        button,
                        !display_details_inline,
                        busy,
                    ));
                }
                actions.child(action.child(button))
            })
            .when(!free || expanded, |actions| {
                actions.child(
                    Button::new(("web", id), "JetBrains ↗")
                        .style(ButtonStyle::Outlined)
                        .tab_index(0isize)
                        .on_click(move |_, _, cx| {
                            cx.open_url(&format!("https://plugins.jetbrains.com/plugin/{id}"))
                        }),
                )
            });
        plugin_row()
            .when(expanded, |row| {
                row.bg(cx.theme().colors().ghost_element_selected)
            })
            .child(plugin_row_header(identity, actions, stack_actions))
            .when(expanded && display_details_inline, |row| {
                row.child(
                    div()
                        .border_t_1()
                        .border_color(cx.theme().colors().border_variant)
                        .pt(tokens::scaled(tokens::SPACING_MD))
                        .child(plugin_details(listing, cx)),
                )
            })
            .into_any_element()
    }

    fn tabs(&self, count: usize, cx: &mut Context<Self>) -> impl IntoElement {
        let tabs = [
            (Tab::Marketplace, "Marketplace".to_string()),
            (Tab::Tested, "Tested".to_string()),
            (Tab::Installed, format!("Installed ({count})")),
        ];
        plugin_tabs().children(tabs.into_iter().enumerate().map(|(index, (tab, title))| {
            plugin_tab(index, title, self.tab == tab, cx).on_click(cx.listener(
                move |this, _, _, cx| {
                    this.tab = tab;
                    this.refresh(0, cx);
                },
            ))
        }))
    }

    fn marketplace_controls(&self, empty: bool, cx: &mut Context<Self>) -> Div {
        let page = self.page;
        let first = page * market::SIZE;
        let last = first + self.results.plugins.len();
        let total = self.results.total;
        let status = if total >= 10000 {
            "10,000+".to_string()
        } else {
            total.to_string()
        };
        h_flex()
            .min_w_0()
            .gap(tokens::scaled(tokens::SPACING_SM))
            .flex_wrap()
            .justify_between()
            .child(
                h_flex()
                    .min_w_0()
                    .gap(tokens::scaled(tokens::SPACING_SM))
                    .flex_wrap()
                    .children(
                        [
                            ("", "All IDEs"),
                            ("WebStorm", "WebStorm"),
                            ("idea", "IntelliJ IDEA"),
                        ]
                        .into_iter()
                        .enumerate()
                        .map(|(i, (product, title))| {
                            Button::new(("product", i), title)
                                .style(ButtonStyle::Subtle)
                                .toggle_state(self.product == product)
                                .when(cx.theme().name.as_ref() == "Islands Dark", |button| {
                                    button.selected_label_color(Color::Default)
                                })
                                .tab_index(0isize)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.product = product;
                                    this.refresh(0, cx);
                                }))
                        }),
                    ),
            )
            .child(
                h_flex()
                    .gap(tokens::scaled(tokens::SPACING_SM))
                    .min_w_0()
                    .flex_wrap()
                    .when(!empty, |line| {
                        line.child(
                            Label::new(format!("{}–{last} of {status}", first + 1))
                                .size(LabelSize::Small)
                                .color(Color::Muted),
                        )
                    })
                    .child(
                        plugin_operation_button(Button::new("previous", "Previous"), page == 0)
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.refresh(page.saturating_sub(1), cx)
                            })),
                    )
                    .child(
                        plugin_operation_button(
                            Button::new("next", "Next"),
                            last >= total || empty,
                        )
                        .on_click(cx.listener(move |this, _, _, cx| this.refresh(page + 1, cx))),
                    ),
            )
    }
}

impl Store {
    fn status_footer(&self, online: bool, cx: &mut Context<Self>) -> Div {
        let error = self
            .error
            .clone()
            .or_else(|| self.search_error.map(|error| error.message().to_owned()));
        let page = self.page;
        popup::footer(cx)
            .flex_none()
            .debug_selector(|| "plugin-store-footer".into())
            .child(
                div()
                    .id("plugin-store-status-message")
                    .debug_selector(|| "plugin-store-status-message".into())
                    .when(error.is_some(), |message| message.role(Role::Alert))
                    .min_w_0()
                    .flex_1()
                    .max_h(tokens::scaled(68.))
                    .overflow_y_scroll()
                    .text_sm()
                    .text_color(if error.is_some() {
                        Color::Error.color(cx)
                    } else {
                        Color::Muted.color(cx)
                    })
                    .child(error.unwrap_or_else(|| {
                        if online {
                            "Install checks free packages up to 32 MiB. Plugins are experimental and run in trusted projects.".into()
                        } else {
                            "PotPourri  ·  Local library".into()
                        }
                    })),
            )
            .when_some(self.search_error, |line, error| {
                line.child(
                    h_flex()
                        .flex_none()
                        .gap(ACTION_GAP)
                        .child(
                            Button::new("retry", "Retry")
                                .aria_label("Retry Marketplace search")
                                .debug_selector(|| "marketplace-retry".into())
                                .tab_index(0isize)
                                .on_click(cx.listener(move |this, _, _, cx| this.refresh(page, cx))),
                        )
                        .child(
                            Button::new("search-error-details", "Details")
                                .aria_label("Marketplace search error details")
                                .debug_selector(|| "marketplace-error-details".into())
                                .tab_index(0isize)
                                .on_click(move |_, window, cx| {
                                    drop(window.prompt(
                                        gpui::PromptLevel::Warning,
                                        "Marketplace search diagnostics",
                                        Some(&error.diagnostics()),
                                        &["OK"],
                                        cx,
                                    ));
                                }),
                        ),
                )
            })
    }
}

impl Render for Store {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let bounds = store_size(window.viewport_size(), window.rem_size());
        let online = self.tab == Tab::Marketplace;
        let details = if online {
            self.expanded
                .and_then(|id| self.results.plugins.iter().find(|listing| listing.id == id))
                .zip(details_pane_width(bounds.width, window.rem_size()))
        } else {
            None
        };
        let row_width = bounds.width - details.map_or(px(0.), |(_, width)| width);
        let stack_actions = stack_plugin_actions(row_width, window.rem_size());
        let query = self.search.read(cx).text(cx).trim().to_lowercase();
        let count = self.extra.len()
            + if self.catalog_reads_allowed() {
                CATALOG.iter().filter(|e| e.path().is_file()).count()
            } else {
                0
            };
        let mut rows = Vec::new();
        if online {
            for item in &self.results.plugins {
                rows.push(self.listing(item, stack_actions, details.is_none(), cx));
                rows.push(Divider::horizontal().into_any_element());
            }
        } else if self.catalog_reads_allowed() {
            for &entry in CATALOG {
                let installed = entry.path().is_file();
                if self.tab == Tab::Installed && !installed {
                    continue;
                }
                let key = format!("{} {}", entry.name, entry.summary).to_lowercase();
                if !query.split_whitespace().all(|word| key.contains(word)) {
                    continue;
                }
                rows.push(
                    self.row(entry, installed, stack_actions, cx)
                        .into_any_element(),
                );
                rows.push(Divider::horizontal().into_any_element());
            }
            if self.tab == Tab::Installed {
                for item in &self.extra {
                    if item.name.to_lowercase().contains(&query) {
                        rows.push(self.installed_row(item, None, stack_actions, cx));
                        rows.push(Divider::horizontal().into_any_element());
                    }
                }
            }
        }
        let empty = rows.is_empty();
        let empty_text = if self.pending.is_some() {
            "Searching JetBrains Marketplace…"
        } else if self.search_error.is_some() {
            "The Tested and Installed tabs are available offline."
        } else if self.tab == Tab::Installed && count == 0 {
            "No plugins installed yet."
        } else {
            "No matching plugins."
        };
        let insets = tokens::scaled(tokens::SPACING_LG);
        plugin_store_frame(bounds, cx)
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .on_mouse_down_out(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))
            .child(
                v_flex()
                    .flex_none()
                    .px(insets)
                    .py(tokens::scaled(tokens::SPACING_SM))
                    .gap(tokens::scaled(tokens::SPACING_SM))
                    .child(
                        h_flex()
                            .justify_between()
                            .child(Headline::new("Plugins").size(HeadlineSize::Small))
                            .child(
                                ui::islands::toolbar::panel_button("close-store", IconName::Close)
                                    .aria_label("Close Plugins")
                                    .tab_index(0isize)
                                    .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                            ),
                    )
                    .child(self.tabs(count, cx))
                    .child(
                        div()
                            .min_w_0()
                            .debug_selector(|| "plugin-store-search".into())
                            .child(self.search.clone()),
                    )
                    .when(online, |view| {
                        view.child(self.marketplace_controls(empty, cx))
                    }),
            )
            .child(Divider::horizontal())
            .child(
                h_flex()
                    .items_stretch()
                    .min_h_0()
                    .flex_1()
                    .child(
                        v_flex()
                            .id("store-list")
                            .debug_selector(|| "plugin-store-results".into())
                            .track_scroll(&self.scroll)
                            .min_w_0()
                            .min_h_0()
                            .flex_1()
                            .overflow_y_scroll()
                            .children(rows)
                            .when(empty, |list| {
                                list.child(
                                    div()
                                        .p(insets)
                                        .child(Label::new(empty_text).color(Color::Muted)),
                                )
                            }),
                    )
                    .when_some(details, |body, (listing, width)| {
                        body.child(plugin_details_pane(width, listing, cx))
                    }),
            )
            .child(self.status_footer(online, cx))
    }
}

#[cfg(test)]
mod tests {
    use super::{
        INSTALL_BUSY_WIDTH, Listing, details_pane_width, install_button, marketplace_subtitle,
        plugin_actions, plugin_details_pane, plugin_identity, plugin_row, plugin_row_header,
        plugin_tab, plugin_tabs, stack_plugin_actions, store_size, tokens, uninstall_plugin_button,
        update_plugin_button,
    };
    use crate::plugin_store::{Page, Store, Tab};
    use gpui::{
        Entity, KeyUpEvent, Keystroke, Modifiers, ScrollHandle, TestAppContext, WeakEntity, size,
    };
    use std::sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    };
    use ui::prelude::*;
    use ui_input::InputField;

    #[test]
    fn marketplace_action_label_reports_only_the_archive_inspection() {
        use super::{installed_actions, plugin_menus::ArchiveInspection::*};
        let row = |status| installed_actions(false, false, "2", 99, status);
        assert_eq!(
            row(Checking),
            ("Checking archive · 2".to_owned(), "Checking…", false, false)
        );
        assert_eq!(row(Unreadable).1, "Unavailable");
        assert_eq!(
            row(Inspected {
                declared: 3,
                candidates: None,
                has_window: true
            }),
            (
                "Action inspection unavailable · 3 declared · 2".to_owned(),
                "Unavailable",
                false,
                true
            )
        );
        assert_eq!(
            row(Inspected {
                declared: 3,
                candidates: Some(0),
                has_window: true
            }),
            (
                "No archive action candidates · 3 declared · 2".to_owned(),
                "Unavailable",
                false,
                true
            )
        );
        let inspected = Inspected {
            declared: 3,
            candidates: Some(1),
            has_window: false,
        };
        assert_eq!(
            row(inspected),
            (
                "1 archive action candidate · 3 declared · 2".to_owned(),
                "Run…",
                true,
                false
            )
        );
        assert!(!installed_actions(false, true, "2", 99, inspected).2);
        assert!(installed_actions(true, false, "2", 4, Unreadable).2);
    }

    struct InstallRowFixture {
        rem_size: Pixels,
        busy: bool,
        blocked: bool,
        activations: usize,
    }

    impl Render for InstallRowFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let width = px(340.);
            let identity = plugin_identity(
                IconName::Blocks,
                "A marketplace plugin with a deliberately long name",
                "Vendor name · 100 downloads · Free",
            )
            .debug_selector(|| "plugin-install-fixture-identity".into());
            let install = install_button(
                "fixture-install",
                "Installing…",
                self.busy,
                self.blocked,
                cx,
            )
            .on_click(cx.listener(|fixture, _, _, _| fixture.activations += 1));
            let actions = plugin_actions()
                .child(
                    h_flex()
                        .flex_none()
                        .debug_selector(|| "plugin-install-fixture-button".into())
                        .child(install),
                )
                .child(
                    Button::new("other-action", "JetBrains ↗")
                        .debug_selector(|| "plugin-install-fixture-neighbor".into())
                        .style(ButtonStyle::Outlined),
                );
            ui::utils::WithRemSize::new(self.rem_size).child(
                v_flex()
                    .items_start()
                    .child(
                        plugin_row()
                            .w(width)
                            .debug_selector(|| "plugin-install-fixture-row".into())
                            .child(plugin_row_header(
                                identity,
                                actions,
                                stack_plugin_actions(width, self.rem_size),
                            )),
                    )
                    .child(
                        Button::new("natural-installing", "Installing…")
                            .style(ButtonStyle::Outlined)
                            .label_size(LabelSize::Small)
                            .loading(true)
                            .debug_selector(|| "plugin-install-fixture-intrinsic".into()),
                    ),
            )
        }
    }

    #[gpui::test]
    fn test_plugin_install_button_fits_narrow_rows_and_keeps_busy_state_disabled(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| InstallRowFixture {
            rem_size: px(13.),
            busy: false,
            blocked: false,
            activations: 0,
        });
        cx.simulate_resize(size(px(390.), px(420.)));

        let mut ready = None;
        for (rem_size, busy, blocked) in [
            (13., false, false),
            (13., true, false),
            (13., false, true),
            (19.5, false, false),
            (19.5, true, false),
            (19.5, false, true),
        ] {
            fixture.update(cx, |fixture, cx| {
                fixture.rem_size = px(rem_size);
                fixture.busy = busy;
                fixture.blocked = blocked;
                fixture.activations = 0;
                cx.notify();
            });
            cx.run_until_parked();
            let row = cx
                .debug_bounds("plugin-install-fixture-row")
                .expect("plugin row");
            let button = cx
                .debug_bounds("plugin-install-fixture-button")
                .expect("install button");
            let natural = cx
                .debug_bounds("plugin-install-fixture-intrinsic")
                .expect("unconstrained loading button");
            let neighbor = cx
                .debug_bounds("plugin-install-fixture-neighbor")
                .expect("adjacent action");
            assert!(
                button.size.width >= natural.size.width,
                "{button:?} vs {natural:?}"
            );
            assert!(button.size.width >= INSTALL_BUSY_WIDTH.to_pixels(px(rem_size)));
            assert!(neighbor.right() <= row.right() && neighbor.bottom() <= row.bottom());
            assert!(button.right() <= neighbor.left() || button.bottom() <= neighbor.top());
            if !busy && !blocked {
                ready = Some((button, neighbor));
            } else {
                assert_eq!(
                    ready,
                    Some((button, neighbor)),
                    "operation state shifted the controls"
                );
            }
            let canvas = cx
                .debug_bounds("plugin-row-icon-canvas")
                .expect("plugin icon canvas");
            let expected_canvas = px(40. * rem_size / 13.);
            assert!((canvas.size.width - expected_canvas).abs() < px(0.1));
            assert_eq!(canvas.size.width, canvas.size.height);
            let expected_height = tokens::scaled(tokens::COMPACT_HEIGHT).to_pixels(px(rem_size));
            assert!((button.size.height - expected_height).abs() < px(0.1));
            assert!(button.left() >= row.left());
            assert!(button.right() <= row.right());
            let identity = cx
                .debug_bounds("plugin-install-fixture-identity")
                .expect("plugin identity");
            assert!(button.top() >= identity.bottom());
            assert!(button.bottom() <= row.bottom());
            let activates = usize::from(!busy && !blocked);
            cx.simulate_click(button.center(), Modifiers::none());
            assert_eq!(
                fixture.read_with(cx, |fixture, _| fixture.activations),
                activates
            );

            // Use the handle that Button creates from its own tab_index, as in the store.
            fixture.update_in(cx, |_, window, cx| {
                window.blur(cx);
                window.focus_next(cx);
                assert_eq!(window.focused(cx).is_some(), !busy && !blocked);
            });
            cx.run_until_parked();
            cx.simulate_keystrokes("enter");
            cx.simulate_event(KeyUpEvent {
                keystroke: Keystroke::parse("enter").unwrap(),
            });
            assert_eq!(
                fixture.read_with(cx, |fixture, _| fixture.activations),
                2 * activates
            );
        }
    }

    #[gpui::test]
    fn test_plugin_install_outline_keeps_keyboard_focus_at_both_zooms(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });
        let (fixture, cx) = cx.add_window_view(|_, _| InstallRowFixture {
            rem_size: px(13.),
            busy: false,
            blocked: false,
            activations: 0,
        });

        for (theme, color) in [("Islands Light", "#55A76A"), ("Islands Dark", "#4E8052")] {
            // The theme parser converts hue via degrees, while gpui::rgb uses a
            // direct ratio. Keep the exact theme representation for scene checks.
            let expected = theme::try_parse_color(color).unwrap();
            for (rem, height) in [(13., 24.), (19.5, 36.)] {
                fixture.update_in(cx, |fixture, window, cx| {
                    window.blur(cx);
                    fixture.rem_size = px(rem);
                    fixture.busy = false;
                    cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                        store.update_user_settings(cx, |settings| {
                            settings.theme.theme = Some(settings::ThemeSelection::Static(
                                settings::ThemeName(theme.into()),
                            ));
                        });
                    });
                    cx.notify();
                });
                cx.run_until_parked();

                let selector = "plugin-install-fixture-button";
                let unfocused = cx.debug_bounds(selector).expect("ready button");
                assert!(unfocused.size.width >= INSTALL_BUSY_WIDTH.to_pixels(px(rem)));
                assert!((unfocused.size.height - px(height)).abs() <= px(0.5));
                cx.update(|_, cx| {
                    assert_eq!(cx.theme().name.as_ref(), theme);
                    assert_eq!(cx.theme().colors().plugin_install_border, Some(expected));
                });
                assert!(
                    cx.painted_quads(selector)
                        .iter()
                        .any(|quad| quad.border_color == expected),
                    "Expected the {color} Install outline in {theme} at {rem} px"
                );

                cx.simulate_keystrokes("tab");
                fixture.update_in(cx, |_, window, cx| {
                    window.blur(cx);
                    window.focus_next(cx);
                    assert!(window.focused(cx).is_some());
                });
                cx.run_until_parked();
                let focus_border = cx.update(|_, cx| cx.theme().colors().border_focused);
                assert_ne!(expected, focus_border);
                assert!(
                    cx.painted_quads(selector)
                        .iter()
                        .any(|quad| quad.border_color == focus_border)
                );
                assert_eq!(cx.debug_bounds(selector), Some(unfocused));

                fixture.update(cx, |fixture, cx| {
                    fixture.busy = true;
                    cx.notify();
                });
                cx.run_until_parked();
                let disabled_border = cx.update(|_, cx| cx.theme().colors().border_disabled);
                assert!(
                    cx.painted_quads(selector)
                        .iter()
                        .any(|quad| quad.border_color == disabled_border)
                );
            }
        }
    }

    struct MarketplaceErrorFixture(Entity<Store>);

    impl Render for MarketplaceErrorFixture {
        fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let frame = store_size(window.viewport_size(), window.rem_size());
            let (controls, footer) = self.0.update(cx, |store, cx| {
                (
                    store.marketplace_controls(store.results.plugins.is_empty(), cx),
                    store.status_footer(true, cx),
                )
            });
            super::plugin_store_frame(frame, cx)
                .child(controls)
                .child(div().min_h_0().flex_1())
                .child(footer)
        }
    }

    #[gpui::test]
    fn test_marketplace_error_retry_by_keyboard_at_zoom(cx: &mut TestAppContext) {
        use super::super::market::SearchError;

        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });

        for (width, theme, expected) in [
            (390., "Islands Light", SearchError::Transport),
            (700., "Islands Dark", SearchError::Status(429)),
        ] {
            let requests = Arc::new(AtomicUsize::new(0));
            let (fixture, cx) = cx.add_window_view({
                let requests = requests.clone();
                move |window, cx| {
                    let fake_client = http_client::FakeHttpClient::create(move |request| {
                        assert_eq!(request.uri().path(), "/api/searchPlugins");
                        let attempt = requests.fetch_add(1, Ordering::SeqCst);
                        async move {
                            if attempt != 0 {
                                return Ok(http_client::Response::new(
                                    r#"{"plugins":[],"total":0}"#.into(),
                                ));
                            }
                            if expected == SearchError::Transport {
                                return Err(anyhow::anyhow!(
                                    "https://private.example/search?token=fixture-only"
                                ));
                            }
                            Ok(http_client::Response::builder()
                                .status(429)
                                .body("fixture-only response".into())
                                .unwrap())
                        }
                    });
                    cx.set_http_client(fake_client);
                    let store = cx.new(|cx: &mut Context<Store>| {
                        let search = cx.new(|cx| InputField::new(window, cx, "Search plugins"));
                        let subscription = cx.observe(&search, |_, _, _| {});
                        Store {
                            owner: WeakEntity::new_invalid(),
                            search,
                            _subscription: subscription,
                            tab: Tab::Marketplace,
                            page: 0,
                            product: "",
                            results: Page::default(),
                            pending: None,
                            search_error: None,
                            scroll: ScrollHandle::new(),
                            extra: Vec::new(),
                            expanded: None,
                            launch_details: None,
                            busy: None,
                            error: None,
                            #[cfg(all(
                                target_os = "macos",
                                debug_assertions,
                                feature = "islands-preview"
                            ))]
                            qa_install: None,
                        }
                    });
                    cx.observe(&store, |_, _, cx| cx.notify()).detach();
                    MarketplaceErrorFixture(store)
                }
            });
            cx.simulate_resize(size(px(width), px(460.)));
            fixture.update_in(cx, |fixture, _, cx| {
                cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                    });
                });
                theme_settings::adjust_ui_font_size(cx, |_| px(19.5));
                fixture.0.update(cx, |store, cx| store.refresh(0, cx));
            });
            cx.run_until_parked();
            fixture.read_with(cx, |fixture, cx| {
                let error = fixture.0.read(cx).search_error.expect("failed request");
                assert_eq!(error, expected);
                assert!(!error.message().contains("fixture-only"));
                assert!(!error.diagnostics().contains("fixture-only"));
            });
            let footer = cx
                .debug_bounds("plugin-store-footer")
                .expect("store footer");
            let message = cx
                .debug_bounds("plugin-store-status-message")
                .expect("concise error");
            let retry = cx.debug_bounds("marketplace-retry").expect("Retry");
            let details = cx
                .debug_bounds("marketplace-error-details")
                .expect("Details");
            for control in [message, retry, details] {
                assert!(
                    control.left() >= footer.left()
                        && control.right() <= footer.right()
                        && control.top() >= footer.top()
                        && control.bottom() <= footer.bottom(),
                    "{theme} {width}pt: {control:?} outside {footer:?}"
                );
            }
            assert!(message.right() <= retry.left() || message.bottom() <= retry.top());
            assert!(retry.right() <= details.left());
            assert_eq!(requests.load(Ordering::SeqCst), 1);

            fixture.update_in(cx, |_, window, cx| {
                window.blur(cx);
                // The three product filters precede Retry. An unavailable page
                // action must not take the fourth stop.
                for _ in 0..4 {
                    window.focus_next(cx);
                }
                assert!(window.focused(cx).is_some());
            });
            cx.run_until_parked();
            cx.simulate_keystrokes("enter");
            cx.simulate_event(KeyUpEvent {
                keystroke: Keystroke::parse("enter").unwrap(),
            });
            cx.run_until_parked();
            assert_eq!(requests.load(Ordering::SeqCst), 2);
            fixture.read_with(cx, |fixture, cx| {
                assert!(fixture.0.read(cx).search_error.is_none());
            });
            assert!(cx.debug_bounds("marketplace-retry").is_none());
        }
    }

    struct MarketplaceListingFixture {
        rem_size: Pixels,
        store: Entity<Store>,
        listing: Listing,
    }

    impl Render for MarketplaceListingFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let row = self
                .store
                .update(cx, |store, cx| store.listing(&self.listing, true, true, cx));
            ui::utils::WithRemSize::new(self.rem_size).child(row)
        }
    }

    #[gpui::test]
    fn test_marketplace_install_dispatches_once_while_request_is_pending(cx: &mut TestAppContext) {
        const LISTING_ID: usize = 987_654_321;

        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });

        for (theme, rem, keyboard) in [
            ("Islands Dark", 13., false),
            ("Islands Dark", 19.5, true),
            ("Islands Light", 13., true),
            ("Islands Light", 19.5, false),
        ] {
            let requests = Arc::new(AtomicUsize::new(0));
            let (fixture, cx) = cx.add_window_view({
                let requests = requests.clone();
                move |window, cx| {
                    let fake_client = http_client::FakeHttpClient::create(move |request| {
                        assert_eq!(request.uri().path(), "/api/plugins/987654321/updates");
                        requests.fetch_add(1, Ordering::SeqCst);
                        // Hold release metadata in flight, before any archive or local file access.
                        std::future::pending()
                    });
                    cx.set_http_client(fake_client);
                    let store = cx.new(|cx: &mut Context<Store>| {
                        let search = cx.new(|cx| InputField::new(window, cx, "Search plugins"));
                        let subscription = cx.observe(&search, |_, _, _| {});
                        Store {
                            owner: WeakEntity::new_invalid(),
                            search,
                            _subscription: subscription,
                            tab: Tab::Marketplace,
                            page: 0,
                            product: "",
                            results: Page::default(),
                            pending: None,
                            search_error: None,
                            scroll: ScrollHandle::new(),
                            extra: Vec::new(),
                            expanded: None,
                            launch_details: None,
                            busy: None,
                            error: None,
                            #[cfg(all(
                                target_os = "macos",
                                debug_assertions,
                                feature = "islands-preview"
                            ))]
                            qa_install: None,
                        }
                    });
                    cx.observe(&store, |_, _, cx| cx.notify()).detach();
                    MarketplaceListingFixture {
                        rem_size: px(rem),
                        store,
                        listing: Listing {
                            id: LISTING_ID,
                            name: "Marketplace test listing".into(),
                            vendor: None,
                            preview: None,
                            downloads: None,
                            rating: None,
                            pricing: Some("FREE".into()),
                            tags: Vec::new(),
                        },
                    }
                }
            });
            cx.simulate_resize(size(px(390.), px(420.)));
            fixture.update_in(cx, |_, _, cx| {
                cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                    });
                });
                cx.notify();
            });
            cx.run_until_parked();

            let ready = cx
                .debug_bounds("marketplace-install-987654321")
                .expect("Install button");
            assert!(ready.size.width >= INSTALL_BUSY_WIDTH.to_pixels(px(rem)));
            let details_focus = fixture.update_in(cx, |_, window, cx| {
                window.focus_next(cx);
                let details = window.focused(cx).expect("Details is a tab stop");
                window.focus_next(cx);
                assert!(!details.is_focused(window), "Install follows Details");
                details
            });
            assert_eq!(requests.load(Ordering::SeqCst), 0);
            if keyboard {
                cx.simulate_keystrokes("enter");
                cx.simulate_event(KeyUpEvent {
                    keystroke: Keystroke::parse("enter").unwrap(),
                });
            } else {
                cx.simulate_click(ready.center(), Modifiers::none());
            }
            cx.run_until_parked();
            assert_eq!(requests.load(Ordering::SeqCst), 0);
            cx.simulate_prompt_answer("Install");
            cx.run_until_parked();
            fixture.read_with(cx, |fixture, cx| {
                assert_eq!(fixture.store.read(cx).busy, Some(LISTING_ID));
            });
            assert_eq!(requests.load(Ordering::SeqCst), 1);

            let pending = cx
                .debug_bounds("marketplace-install-987654321")
                .expect("pending Install button");
            assert_eq!(pending, ready, "the install control moved after activation");
            for _ in 0..3 {
                cx.simulate_click(pending.center(), Modifiers::none());
            }
            fixture.update_in(cx, |_, window, cx| {
                window.blur(cx);
                window.focus_next(cx);
                assert!(details_focus.is_focused(window));
                window.focus_next(cx);
                assert!(
                    details_focus.is_focused(window),
                    "pending Install is skipped"
                );
            });
            cx.simulate_keystrokes("enter");
            cx.simulate_event(KeyUpEvent {
                keystroke: Keystroke::parse("enter").unwrap(),
            });
            cx.run_until_parked();
            assert_eq!(requests.load(Ordering::SeqCst), 1);
        }
    }

    struct InstalledActionsFixture {
        rem_size: Pixels,
        blocked: bool,
        updates: usize,
        uninstalls: usize,
    }

    impl Render for InstalledActionsFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem_size).child(
                plugin_actions()
                    .w(px(340.))
                    .debug_selector(|| "plugin-installed-fixture-actions".into())
                    .child(
                        h_flex()
                            .debug_selector(|| "plugin-update-fixture-button".into())
                            .child(
                                update_plugin_button("fixture-update", self.blocked)
                                    .on_click(cx.listener(|fixture, _, _, _| fixture.updates += 1)),
                            ),
                    )
                    .child(
                        h_flex()
                            .debug_selector(|| "plugin-uninstall-fixture-button".into())
                            .child(
                                uninstall_plugin_button(
                                    "fixture-uninstall",
                                    "Uninstall",
                                    self.blocked,
                                )
                                .on_click(cx.listener(|fixture, _, _, _| fixture.uninstalls += 1)),
                            ),
                    ),
            )
        }
    }

    #[gpui::test]
    fn test_installed_plugin_actions_fit_and_skip_tab_while_blocked(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| InstalledActionsFixture {
            rem_size: px(13.),
            blocked: false,
            updates: 0,
            uninstalls: 0,
        });
        cx.simulate_resize(size(px(390.), px(420.)));

        for (rem_size, blocked, update_width) in [
            (13., false, 72.),
            (13., true, 72.),
            (19.5, false, 108.),
            (19.5, true, 108.),
        ] {
            fixture.update(cx, |fixture, cx| {
                fixture.rem_size = px(rem_size);
                fixture.blocked = blocked;
                fixture.updates = 0;
                fixture.uninstalls = 0;
                cx.notify();
            });
            cx.run_until_parked();

            let actions = cx
                .debug_bounds("plugin-installed-fixture-actions")
                .expect("installed plugin actions");
            for (name, update) in [
                ("plugin-update-fixture-button", true),
                ("plugin-uninstall-fixture-button", false),
            ] {
                let button = cx.debug_bounds(name).expect("installed plugin action");
                assert!(button.left() >= actions.left() && button.right() <= actions.right());
                assert!(button.top() >= actions.top() && button.bottom() <= actions.bottom());
                let height = tokens::scaled(tokens::COMPACT_HEIGHT).to_pixels(px(rem_size));
                assert!((button.size.height - height).abs() < px(0.1));
                if update {
                    assert!((button.size.width - px(update_width)).abs() < px(0.1));
                }
                cx.simulate_click(button.center(), Modifiers::none());
            }
            let expected = usize::from(!blocked);
            assert_eq!(
                fixture.read_with(cx, |fixture, _| (fixture.updates, fixture.uninstalls)),
                (expected, expected)
            );

            fixture.update_in(cx, |_, window, cx| window.blur(cx));
            for counts in [(2 * expected, expected), (2 * expected, 2 * expected)] {
                fixture.update_in(cx, |_, window, cx| {
                    window.focus_next(cx);
                    assert_eq!(window.focused(cx).is_some(), !blocked);
                });
                cx.run_until_parked();
                cx.simulate_keystrokes("enter");
                cx.simulate_event(KeyUpEvent {
                    keystroke: Keystroke::parse("enter").unwrap(),
                });
                assert_eq!(
                    fixture.read_with(cx, |fixture, _| (fixture.updates, fixture.uninstalls)),
                    counts,
                );
            }
        }
    }

    struct PluginDetailsFixture {
        rem_size: Pixels,
        width: Pixels,
        listing: Listing,
    }

    impl Render for PluginDetailsFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem_size).child(
                h_flex()
                    .h(px(370.))
                    .items_stretch()
                    .child(plugin_details_pane(self.width, &self.listing, cx)),
            )
        }
    }

    #[gpui::test]
    fn test_plugin_details_title_and_metadata_fit_at_both_zooms(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| PluginDetailsFixture {
            rem_size: px(13.),
            width: px(270.),
            listing: serde_json::from_value(serde_json::json!({
                "id": 42,
                "name": "Code Tools",
                "vendor": { "name": "Acme Tools" },
                "downloads": 120,
                "rating": 4.5,
                "pricingModel": "FREE",
                "preview": "Language tools for local projects.",
                "tags": ["Formatting"]
            }))
            .unwrap(),
        });
        cx.simulate_resize(size(px(520.), px(420.)));
        assert_eq!(
            fixture.read_with(cx, |fixture, _| marketplace_subtitle(&fixture.listing)),
            "Acme Tools  ·  120 downloads  ·  ★ 4.5  ·  FREE",
        );

        for (rem_size, width, name, line_height, field_gap, wrapped) in [
            (13., 270., "Code Tools", 22., 8., false),
            (
                13.,
                175.,
                "Workspace tools for mixed language repositories",
                22.,
                8.,
                true,
            ),
            (19.5, 405., "Code Tools", 33., 12., false),
            (
                19.5,
                175.,
                "Workspace tools for mixed language repositories",
                33.,
                12.,
                true,
            ),
        ] {
            fixture.update(cx, |fixture, cx| {
                fixture.rem_size = px(rem_size);
                fixture.width = px(width);
                fixture.listing.name = name.to_owned();
                cx.notify();
            });
            cx.run_until_parked();
            let pane = cx
                .debug_bounds("plugin-details-pane")
                .expect("plugin details");
            let title = cx
                .debug_bounds("plugin-details-title")
                .expect("plugin title");
            let metadata = [
                "plugin-details-metadata-0",
                "plugin-details-metadata-1",
                "plugin-details-metadata-2",
                "plugin-details-metadata-3",
            ]
            .map(|selector| cx.debug_bounds(selector).expect("plugin metadata field"));
            assert!((pane.size.width - px(width)).abs() <= px(0.5));
            let inset = px(16. * rem_size / 13.);
            for bounds in std::iter::once(title).chain(metadata.iter().copied()) {
                assert!(bounds.left() >= pane.left() + inset - px(0.5));
                assert!(bounds.right() <= pane.right() - inset + px(0.5));
            }
            assert!(
                metadata
                    .iter()
                    .all(|field| field.top() >= title.bottom() - px(0.5))
            );
            if wrapped {
                assert!(title.size.height > px(line_height + 1.));
                assert!(metadata.last().unwrap().top() > metadata[0].top());
            } else {
                assert!((title.size.height - px(line_height)).abs() <= px(1.));
                assert!(
                    (metadata[1].left() - metadata[0].right() - px(field_gap)).abs() <= px(0.5)
                );
            }
        }
    }

    struct PluginTabsFixture {
        rem: Pixels,
        selected: usize,
    }

    impl Render for PluginTabsFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem).child(
                div().w(px(270.)).child(
                    plugin_tabs().children(
                        ["Marketplace", "Tested", "Installed (100)"]
                            .into_iter()
                            .enumerate()
                            .map(|(index, title)| {
                                plugin_tab(index, title, index == self.selected, cx).on_click(
                                    cx.listener(move |fixture, _, _, cx| {
                                        fixture.selected = index;
                                        cx.notify();
                                    }),
                                )
                            }),
                    ),
                ),
            )
        }
    }

    #[gpui::test]
    fn test_plugin_tabs_keep_scaled_underlined_targets_when_wrapped(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| PluginTabsFixture {
            rem: px(13.),
            selected: 0,
        });

        for (rem, tab_height, marker_height) in [(13., 30., 3.), (19.5, 45., 4.5)] {
            fixture.update(cx, |fixture, cx| {
                fixture.rem = px(rem);
                fixture.selected = 0;
                cx.notify();
            });
            cx.run_until_parked();
            let marketplace = cx
                .debug_bounds("plugin-store-tab-0")
                .expect("Marketplace tab");
            let installed = cx
                .debug_bounds("plugin-store-tab-2")
                .expect("Installed tab");
            assert!((marketplace.size.height - px(tab_height)).abs() <= px(0.5));
            assert!((installed.size.height - px(tab_height)).abs() <= px(0.5));
            if rem > 13. {
                assert!(installed.top() >= marketplace.bottom());
            }

            cx.simulate_click(installed.center(), Modifiers::none());
            cx.run_until_parked();
            assert_eq!(fixture.read_with(cx, |fixture, _| fixture.selected), 2);
            let marker = cx
                .debug_bounds("popup-selected-tab-marker")
                .expect("Installed tab underline");
            assert!((marker.size.height - px(marker_height)).abs() <= px(0.5));
            assert!((installed.right() - marker.right()).abs() <= px(1.5));
            assert!((installed.bottom() - marker.bottom()).abs() <= px(1.5));
        }
    }

    #[test]
    fn plugin_details_stay_inline_until_the_list_and_panel_fit() {
        for rem in [13., 19.5] {
            let rem = px(rem);
            let narrow = tokens::scaled(680.).to_pixels(rem);
            let wide = tokens::scaled(820.).to_pixels(rem);
            assert!(details_pane_width(narrow, rem).is_none());
            let details = details_pane_width(wide, rem).expect("details pane side by side");
            assert!(details > tokens::scaled(270.).to_pixels(rem));
            assert!(wide - details > tokens::scaled(500.).to_pixels(rem));
        }
    }

    #[test]
    fn plugin_row_actions_stack_at_the_same_logical_width_when_zoomed() {
        for rem in [13., 19.5] {
            let rem = px(rem);
            assert!(stack_plugin_actions(
                tokens::scaled(600.).to_pixels(rem),
                rem
            ));
            assert!(!stack_plugin_actions(
                tokens::scaled(640.).to_pixels(rem),
                rem
            ));
        }
    }

    struct PluginStoreBoundsFixture {
        focus: gpui::FocusHandle,
    }

    impl gpui::Focusable for PluginStoreBoundsFixture {
        fn focus_handle(&self, _: &App) -> gpui::FocusHandle {
            self.focus.clone()
        }
    }

    impl gpui::EventEmitter<gpui::DismissEvent> for PluginStoreBoundsFixture {}
    impl workspace::ModalView for PluginStoreBoundsFixture {}

    impl Render for PluginStoreBoundsFixture {
        fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            super::plugin_store_frame(store_size(window.viewport_size(), window.rem_size()), cx)
                .track_focus(&self.focus)
                .child(div().flex_1().min_h_0())
                .child(
                    super::popup::footer(cx)
                        .flex_none()
                        .debug_selector(|| "plugin-store-footer".into())
                        .child(Label::new("PotPourri · Local library")),
                )
        }
    }

    struct ModalBoundsFixture {
        modal_layer: gpui::Entity<workspace::ModalLayer>,
        rem_size: Pixels,
    }

    impl Render for ModalBoundsFixture {
        fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem_size)
                .child(div().size_full().relative().child(self.modal_layer.clone()))
        }
    }

    #[gpui::test]
    fn test_plugin_store_footer_stays_inside_the_real_modal_viewport(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, cx| ModalBoundsFixture {
            modal_layer: cx.new(|_| workspace::ModalLayer::new()),
            rem_size: px(13.),
        });
        fixture.update_in(cx, |fixture, window, cx| {
            fixture.modal_layer.update(cx, |layer, cx| {
                layer.toggle_modal(window, cx, |_, cx| PluginStoreBoundsFixture {
                    focus: cx.focus_handle(),
                });
            });
        });

        for (width, height) in [(1280., 800.), (1000., 700.), (390., 420.)] {
            for (rem_size, margin) in [(13., 12.), (19.5, 18.)] {
                cx.simulate_resize(size(px(width), px(height)));
                fixture.update(cx, |fixture, cx| {
                    fixture.rem_size = px(rem_size);
                    cx.notify();
                });
                cx.run_until_parked();
                let panel = cx.debug_bounds("plugin-store").expect("modal card bounds");
                let footer = cx
                    .debug_bounds("plugin-store-footer")
                    .expect("footer bounds");
                assert!((panel.top() - px(5. * rem_size)).abs() <= px(0.5));
                assert!(panel.left() >= px(margin - 0.5));
                assert!(panel.right() <= px(width - margin + 0.5));
                assert!(panel.bottom() <= px(height - margin + 0.5));
                assert!(footer.size.height > px(0.));
                // elevation_3 draws a one-point border inside the card's outer bounds.
                let border = px(1.);
                assert!(footer.top() >= panel.top() + border - px(0.5));
                assert!((footer.left() - panel.left() - border).abs() <= px(0.5));
                assert!((panel.right() - footer.right() - border).abs() <= px(0.5));
                assert!(
                    (panel.bottom() - footer.bottom() - border).abs() <= px(0.5),
                    "footer {footer:?} should meet the inside of panel {panel:?}",
                );
            }
        }
    }

    #[test]
    fn plugin_store_size_fits_narrow_and_zoomed_viewports() {
        for (width, height, rem) in [(390., 420., 13.), (390., 420., 19.5), (1280., 800., 19.5)] {
            let viewport = size(px(width), px(height));
            let bounds = store_size(viewport, px(rem));
            assert!(bounds.width < viewport.width);
            assert!(bounds.height < viewport.height);
        }

        let preferred = store_size(size(px(1800.), px(1400.)), px(13.));
        assert!((f32::from(preferred.width) - 850.).abs() < 0.1);
        assert!((f32::from(preferred.height) - 680.).abs() < 0.1);
    }
}
