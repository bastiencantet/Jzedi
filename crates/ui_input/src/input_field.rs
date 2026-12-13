use component::{example_group, single_example};

use gpui::{App, FocusHandle, Focusable, Length};
use std::sync::Arc;

use ui::Tooltip;
use ui::prelude::*;

use crate::ErasedEditor;

pub use ui::islands::input::InputFieldStyle;

/// An Input Field component that can be used to create text fields like search inputs, form fields, etc.
///
/// It wraps a single line [`Editor`] and allows for common field properties like labels, placeholders, icons, etc.
#[derive(RegisterComponent)]
pub struct InputField {
    /// An optional label for the text field.
    ///
    /// Its position is determined by the [`FieldLabelLayout`].
    label: Option<SharedString>,
    /// The size of the label text.
    label_size: LabelSize,
    /// The placeholder text for the text field.
    placeholder: SharedString,

    editor: Arc<dyn ErasedEditor>,
    /// An optional icon that is displayed at the start of the text field.
    ///
    /// For example, a magnifying glass icon in a search field.
    start_icon: Option<IconName>,
    /// The minimum width of for the input
    min_width: Length,
    min_height: Option<DefiniteLength>,
    /// The tab index for keyboard navigation order.
    tab_index: Option<isize>,
    /// Whether this field is a tab stop (can be focused via Tab key).
    tab_stop: bool,
    /// Whether the field content is masked (for sensitive fields like passwords or API keys).
    masked: Option<bool>,
    /// An optional validation error. When set, the field's border turns red
    /// and the message is shown as hint subtext below the field.
    error: Option<SharedString>,
}

impl Focusable for InputField {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.editor.focus_handle(cx)
    }
}

impl InputField {
    pub fn new(window: &mut Window, cx: &mut App, placeholder_text: &str) -> Self {
        let editor_factory = crate::ERASED_EDITOR_FACTORY
            .get()
            .expect("ErasedEditorFactory to be initialized");
        let editor = (editor_factory)(window, cx);
        editor.set_placeholder_text(placeholder_text, window, cx);

        Self {
            label: None,
            label_size: LabelSize::Small,
            placeholder: SharedString::new(placeholder_text),
            editor,
            start_icon: None,
            min_width: px(192.).into(),
            min_height: None,
            tab_index: None,
            tab_stop: true,
            masked: None,
            error: None,
        }
    }

    pub fn start_icon(mut self, icon: IconName) -> Self {
        self.start_icon = Some(icon);
        self
    }

    pub fn label(mut self, label: impl Into<SharedString>) -> Self {
        self.label = Some(label.into());
        self
    }

    pub fn label_size(mut self, size: LabelSize) -> Self {
        self.label_size = size;
        self
    }

    pub fn label_min_width(mut self, width: impl Into<Length>) -> Self {
        self.min_width = width.into();
        self
    }

    /// Overrides the minimum height of the field without changing its label or focus behavior.
    pub fn minimum_height(mut self, height: impl Into<DefiniteLength>) -> Self {
        self.min_height = Some(height.into());
        self
    }

    pub fn tab_index(mut self, index: isize) -> Self {
        self.tab_index = Some(index);
        self
    }

    pub fn tab_stop(mut self, tab_stop: bool) -> Self {
        self.tab_stop = tab_stop;
        self
    }

    /// Sets this field as a masked/sensitive input (e.g., for passwords or API keys).
    pub fn masked(mut self, masked: bool) -> Self {
        self.masked = Some(masked);
        self
    }

    /// Sets a validation error message, turning the field's border red and
    /// showing the message as hint subtext below the field. Pass `None` to
    /// clear the error.
    pub fn set_error(&mut self, error: Option<impl Into<SharedString>>, cx: &mut Context<Self>) {
        self.error = error.map(Into::into);
        cx.notify();
    }

    pub fn is_empty(&self, cx: &App) -> bool {
        self.editor().text(cx).trim().is_empty()
    }

    pub fn editor(&self) -> &Arc<dyn ErasedEditor> {
        &self.editor
    }

    pub fn text(&self, cx: &App) -> String {
        self.editor().text(cx)
    }

    pub fn clear(&self, window: &mut Window, cx: &mut App) {
        self.editor().clear(window, cx)
    }

    pub fn set_text(&self, text: &str, window: &mut Window, cx: &mut App) {
        self.editor().set_text(text, window, cx)
    }

    pub fn set_masked(&self, masked: bool, window: &mut Window, cx: &mut App) {
        self.editor().set_masked(masked, window, cx)
    }
}

impl Render for InputField {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let editor = self.editor.clone();

        if let Some(masked) = self.masked {
            self.editor.set_masked(masked, window, cx);
        }

        let focus_handle = editor.focus_handle(cx);
        let style = InputFieldStyle::new(
            focus_handle.contains_focused(window, cx),
            self.error.is_some(),
            cx,
        );

        let configured_handle = if let Some(tab_index) = self.tab_index {
            focus_handle.tab_index(tab_index).tab_stop(self.tab_stop)
        } else if !self.tab_stop {
            focus_handle.tab_stop(false)
        } else {
            focus_handle
        };

        v_flex()
            .id(self.placeholder.clone())
            .w_full()
            .gap_1()
            .when_some(self.label.clone(), |this, label| {
                this.child(Label::new(label).size(self.label_size))
            })
            .child(
                style
                    .container_with_focus_outline(window)
                    .track_focus(&configured_handle)
                    .min_w(self.min_width)
                    .when_some(self.min_height, |field, height| field.min_h(height))
                    .when_some(self.start_icon, |this, icon| {
                        this.gap_1()
                            .child(Icon::new(icon).size(IconSize::Small).color(Color::Muted))
                    })
                    .child(self.editor.render(window, cx))
                    .when_some(self.masked, |this, is_masked| {
                        this.child(
                            IconButton::new(
                                "toggle-masked",
                                if is_masked {
                                    IconName::Eye
                                } else {
                                    IconName::EyeOff
                                },
                            )
                            .icon_size(IconSize::Small)
                            .icon_color(Color::Muted)
                            .tooltip(Tooltip::text(if is_masked { "Show" } else { "Hide" }))
                            .on_click(cx.listener(
                                |this, _, window, cx| {
                                    if let Some(ref mut masked) = this.masked {
                                        *masked = !*masked;
                                        this.editor.set_masked(*masked, window, cx);
                                        cx.notify();
                                    }
                                },
                            )),
                        )
                    }),
            )
            .when_some(self.error.clone(), |this, error| {
                this.child(Label::new(error).size(LabelSize::Small).color(Color::Error))
            })
    }
}

impl Component for InputField {
    fn scope() -> ComponentScope {
        ComponentScope::Input
    }

    fn description() -> &'static str {
        "A single-line text field used for search inputs, \
        form fields, and similar inputs, supporting labels, placeholders, \
        leading icons, and masked content."
    }

    fn preview(window: &mut Window, cx: &mut App) -> AnyElement {
        let input_small =
            cx.new(|cx| InputField::new(window, cx, "placeholder").label("Small Label"));

        let input_regular = cx.new(|cx| {
            InputField::new(window, cx, "placeholder")
                .label("Regular Label")
                .label_size(LabelSize::Default)
        });

        v_flex()
            .gap_6()
            .children(vec![example_group(vec![
                single_example(
                    "Small Label (Default)",
                    div().child(input_small).into_any_element(),
                ),
                single_example(
                    "Regular Label",
                    div().child(input_regular).into_any_element(),
                ),
            ])])
            .into_any_element()
    }
}
