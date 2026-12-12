use std::cmp::Ordering;

use gpui::{AnyElement, IntoElement, Stateful};
use smallvec::SmallVec;

use crate::{islands::tabs, prelude::*};

/// The position of a [`Tab`] within a list of tabs.
#[derive(Debug, PartialEq, Eq, Clone, Copy)]
pub enum TabPosition {
    /// The tab is first in the list.
    First,

    /// The tab is in the middle of the list (i.e., it is not the first or last tab).
    ///
    /// The [`Ordering`] is where this tab is positioned with respect to the selected tab.
    Middle(Ordering),

    /// The tab is last in the list.
    Last,
}

#[derive(Debug, PartialEq, Eq, Clone, Copy)]
pub enum TabCloseSide {
    Start,
    End,
}

#[derive(IntoElement, RegisterComponent)]
pub struct Tab {
    div: Stateful<Div>,
    selected: bool,
    editor_style: bool,
    deemphasized: bool,
    position: TabPosition,
    close_side: TabCloseSide,
    start_slot: Option<AnyElement>,
    end_slot: Option<AnyElement>,
    children: SmallVec<[AnyElement; 2]>,
}

impl Tab {
    pub fn new(id: impl Into<ElementId>) -> Self {
        let id = id.into();
        Self {
            div: div()
                .id(id.clone())
                .debug_selector(|| format!("TAB-{}", id)),
            selected: false,
            editor_style: false,
            deemphasized: false,
            position: TabPosition::First,
            close_side: TabCloseSide::End,
            start_slot: None,
            end_slot: None,
            children: SmallVec::new(),
        }
    }

    pub fn editor_style(mut self) -> Self {
        self.editor_style = true;
        self
    }

    pub fn deemphasized(mut self, deemphasized: bool) -> Self {
        self.deemphasized = deemphasized;
        self
    }

    pub fn position(mut self, position: TabPosition) -> Self {
        self.position = position;
        self
    }

    pub fn close_side(mut self, close_side: TabCloseSide) -> Self {
        self.close_side = close_side;
        self
    }

    pub fn start_slot<E: IntoElement>(mut self, element: impl Into<Option<E>>) -> Self {
        self.start_slot = element.into().map(IntoElement::into_any_element);
        self
    }

    pub fn end_slot<E: IntoElement>(mut self, element: impl Into<Option<E>>) -> Self {
        self.end_slot = element.into().map(IntoElement::into_any_element);
        self
    }

    pub fn content_height(cx: &App) -> Pixels {
        tabs::content_height(cx)
    }

    pub fn container_height(cx: &App) -> Pixels {
        tabs::strip_height(cx)
    }
}

impl InteractiveElement for Tab {
    fn interactivity(&mut self) -> &mut gpui::Interactivity {
        self.div.interactivity()
    }
}

impl StatefulInteractiveElement for Tab {}

impl Toggleable for Tab {
    fn toggle_state(mut self, selected: bool) -> Self {
        self.selected = selected;
        self
    }
}

impl ParentElement for Tab {
    fn extend(&mut self, elements: impl IntoIterator<Item = AnyElement>) {
        self.children.extend(elements)
    }
}

impl RenderOnce for Tab {
    #[allow(refining_impl_trait)]
    fn render(self, _: &mut Window, cx: &mut App) -> Stateful<Div> {
        let colors = cx.theme().colors();
        let palette = if self.editor_style {
            tabs::editor_colors(cx, self.selected, self.deemphasized)
        } else {
            tabs::colors(cx, self.selected)
        };
        let horizontal_padding: gpui::DefiniteLength = if self.editor_style {
            tabs::EDITOR_TAB_PADDING.into()
        } else {
            DynamicSpacing::Base04.px(cx).into()
        };

        let (start_slot, end_slot) = {
            let has_start_slot = self.start_slot.is_some();
            let start_slot = h_flex()
                .size(tabs::START_SLOT)
                .flex_none()
                .justify_center()
                .children(self.start_slot);

            let start_slot = (!self.editor_style || has_start_slot).then_some(start_slot);
            let action_size = if self.editor_style {
                tabs::EDITOR_ACTION_SIZE
            } else {
                tabs::END_SLOT
            };
            let end_slot = h_flex()
                .size(action_size)
                .flex_none()
                .justify_center()
                .children(self.end_slot);

            match self.close_side {
                TabCloseSide::End => (start_slot, Some(end_slot)),
                TabCloseSide::Start => (Some(end_slot), start_slot),
            }
        };

        self.div
            .when(self.editor_style, |tab| {
                tab.h(tabs::EDITOR_STRIP_HEIGHT)
                    .group("editor-tab")
                    .flex()
                    .items_center()
                    .px(tabs::TAB_INSET)
                    .bg(tabs::strip_background(cx))
            })
            .when(!self.editor_style, |tab| {
                tab.h(Tab::container_height(cx))
                    .bg(palette.background)
                    .border_color(colors.border)
                    .map(|tab| match self.position {
                        TabPosition::First if self.selected => tab.pl_px().border_r_1().pb_px(),
                        TabPosition::First => tab.pl_px().pr_px().border_b_1(),
                        TabPosition::Last if self.selected => tab.border_l_1().border_r_1().pb_px(),
                        TabPosition::Last => tab.pl_px().border_b_1().border_r_1(),
                        TabPosition::Middle(Ordering::Equal) => {
                            tab.border_l_1().border_r_1().pb_px()
                        }
                        TabPosition::Middle(Ordering::Less) => {
                            tab.border_l_1().pr_px().border_b_1()
                        }
                        TabPosition::Middle(Ordering::Greater) => {
                            tab.border_r_1().pl_px().border_b_1()
                        }
                    })
            })
            .cursor_pointer()
            .child(
                h_flex()
                    .group("")
                    .relative()
                    .when(!self.editor_style, |content| {
                        content.h(Tab::content_height(cx))
                    })
                    .when(self.editor_style, |content| {
                        content
                            .debug_selector(|| "editor-tab-face".into())
                            .h(tabs::EDITOR_CONTENT_HEIGHT)
                            .rounded(tabs::TAB_RADIUS)
                            .border_1()
                            .border_color(palette.border)
                            .bg(palette.background)
                            .group_hover("editor-tab", |style| style.bg(palette.hover))
                    })
                    .px(horizontal_padding)
                    .gap(DynamicSpacing::Base04.rems(cx))
                    .text_color(palette.label)
                    .children(start_slot)
                    .children(self.children)
                    .children(end_slot),
            )
    }
}

impl Component for Tab {
    fn scope() -> ComponentScope {
        ComponentScope::Navigation
    }

    fn description() -> &'static str {
        "A tab component that can be used in a tabbed interface, \
        supporting different positions and states."
    }

    fn preview(_window: &mut Window, _cx: &mut App) -> AnyElement {
        v_flex()
            .gap_6()
            .children(vec![example_group_with_title(
                "Variations",
                vec![
                    single_example(
                        "Default",
                        Tab::new("default").child("Default Tab").into_any_element(),
                    ),
                    single_example(
                        "Selected",
                        Tab::new("selected")
                            .toggle_state(true)
                            .child("Selected Tab")
                            .into_any_element(),
                    ),
                    single_example(
                        "First",
                        Tab::new("first")
                            .position(TabPosition::First)
                            .child("First Tab")
                            .into_any_element(),
                    ),
                    single_example(
                        "Middle",
                        Tab::new("middle")
                            .position(TabPosition::Middle(Ordering::Equal))
                            .child("Middle Tab")
                            .into_any_element(),
                    ),
                    single_example(
                        "Last",
                        Tab::new("last")
                            .position(TabPosition::Last)
                            .child("Last Tab")
                            .into_any_element(),
                    ),
                ],
            )])
            .into_any_element()
    }
}
