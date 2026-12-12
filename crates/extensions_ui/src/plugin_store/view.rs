use super::*;
use ui::islands::{popup, tokens};

pub(super) const SEARCH_HEIGHT: Rems = tokens::scaled(38.);
const MAX_STORE_WIDTH: Rems = tokens::scaled(850.);
const MAX_STORE_HEIGHT: Rems = tokens::scaled(680.);

fn store_size(viewport: Size<Pixels>, rem_size: Pixels) -> Size<Pixels> {
    let margin = tokens::scaled(2. * tokens::SPACING_LG).to_pixels(rem_size);
    size(
        (viewport.width - margin)
            .max(px(0.))
            .min(MAX_STORE_WIDTH.to_pixels(rem_size)),
        (viewport.height - margin)
            .max(px(0.))
            .min(MAX_STORE_HEIGHT.to_pixels(rem_size)),
    )
}

impl Store {
    fn tabs(&self, count: usize, cx: &mut Context<Self>) -> impl IntoElement {
        let tabs = [
            (Tab::Marketplace, "Marketplace".to_string()),
            (Tab::Tested, "Tested".to_string()),
            (Tab::Installed, format!("Installed ({count})")),
        ];
        h_flex()
            .id("plugin-store-tabs")
            .role(Role::Group)
            .aria_label("Plugin source")
            .min_w_0()
            .gap(tokens::scaled(tokens::SPACING_SM))
            .flex_wrap()
            .children(tabs.into_iter().enumerate().map(|(i, (tab, title))| {
                Button::new(("tab", i), title)
                    .style(ButtonStyle::Subtle)
                    .toggle_state(self.tab == tab)
                    .tab_index(0isize)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.tab = tab;
                        this.refresh(0, cx);
                    }))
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
                        Button::new("previous", "Previous")
                            .tab_index(0isize)
                            .disabled(page == 0)
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.refresh(page.saturating_sub(1), cx)
                            })),
                    )
                    .child(
                        Button::new("next", "Next")
                            .tab_index(0isize)
                            .disabled(last >= total || empty)
                            .on_click(
                                cx.listener(move |this, _, _, cx| this.refresh(page + 1, cx)),
                            ),
                    ),
            )
    }
}

impl Render for Store {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let query = self.search.read(cx).text(cx).trim().to_lowercase();
        let count = self.extra.len() + CATALOG.iter().filter(|e| e.path().is_file()).count();
        let mut rows = Vec::new();
        let online = self.tab == Tab::Marketplace;
        if online {
            for item in &self.results.plugins {
                rows.push(self.listing(item, cx));
                rows.push(Divider::horizontal().into_any_element());
            }
        } else {
            for &entry in CATALOG {
                let installed = entry.path().is_file();
                if self.tab == Tab::Installed && !installed {
                    continue;
                }
                let key = format!("{} {}", entry.name, entry.summary).to_lowercase();
                if !query.split_whitespace().all(|word| key.contains(word)) {
                    continue;
                }
                rows.push(self.row(entry, installed, cx).into_any_element());
                rows.push(Divider::horizontal().into_any_element());
            }
            if self.tab == Tab::Installed {
                for item in &self.extra {
                    if item.name.to_lowercase().contains(&query) {
                        rows.push(self.installed_row(item, None, cx));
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
        let page = self.page;
        let error = self.error.clone().or_else(|| self.search_error.clone());
        let bounds = store_size(window.viewport_size(), window.rem_size());
        let insets = tokens::scaled(tokens::SPACING_LG);
        v_flex()
            .debug_selector(|| "plugin-store".into())
            .w(bounds.width)
            .h(bounds.height)
            .elevation_3(cx)
            .rounded(tokens::scaled(tokens::RADIUS_PANEL))
            .overflow_hidden()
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
                            .child(ui::islands::toolbar::panel_button("close-store", IconName::Close)
                                .aria_label("Close Plugins")
                                .tab_index(0isize)
                                .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))),
                    )
                    .child(self.tabs(count, cx))
                    .child(div().min_w_0().debug_selector(|| "plugin-store-search".into()).child(self.search.clone()))
                    .when(online, |view| view.child(self.marketplace_controls(empty, cx))),
            )
            .child(Divider::horizontal())
            .child(
                v_flex()
                    .id("store-list")
                    .debug_selector(|| "plugin-store-results".into())
                    .track_scroll(&self.scroll)
                    .min_h_0()
                    .flex_1()
                    .overflow_y_scroll()
                    .children(rows)
                    .when(empty, |list| list.child(div().p(insets).child(Label::new(empty_text).color(Color::Muted)))),
            )
            .child(
                popup::footer(cx)
                    .flex_none()
                    .debug_selector(|| "plugin-store-footer".into())
                    .child(div().min_w_0().flex_1().text_sm()
                        .text_color(if error.is_some() { Color::Error.color(cx) } else { Color::Muted.color(cx) })
                        .child(error.unwrap_or_else(|| {
                            if online {
                                "Install checks free packages up to 32 MiB. Java actions are experimental and require confirmation.".into()
                            } else {
                                "PotPourri  ·  Local library".into()
                            }
                        })))
                    .when(self.search_error.is_some(), |line| line.child(Button::new("retry", "Retry")
                        .tab_index(0isize)
                        .on_click(cx.listener(move |this, _, _, cx| this.refresh(page, cx))))),
            )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn plugin_store_size_fits_narrow_and_zoomed_viewports() {
        for (width, height, rem) in [(390., 420., 13.), (390., 420., 19.5), (1280., 800., 19.5)] {
            let viewport = size(px(width), px(height));
            let bounds = store_size(viewport, px(rem));
            assert!(bounds.width < viewport.width);
            assert!(bounds.height < viewport.height);
        }

        let preferred = store_size(size(px(1800.), px(1400.)), px(13.));
        assert!((preferred.width.0 - 850.).abs() < 0.1);
        assert!((preferred.height.0 - 680.).abs() < 0.1);
    }
}
