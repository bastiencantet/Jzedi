use std::{cell::RefCell, cmp, ops::Range, rc::Rc};

use buffer_diff::{DiffHunkStatus, DiffHunkStatusKind};
use settings::Settings;
use util::ResultExt;

use collections::{HashMap, HashSet};
use gpui::{
    AbsoluteLength, AnyElement, App, AvailableSpace, Bounds, ClickEvent, Context, DragMoveEvent,
    Element, Entity, EntityId, Focusable, GlobalElementId, Hsla, InspectorElementId, IntoElement,
    LayoutId, Length, MouseButton, ParentElement, Pixels, StatefulInteractiveElement, Styled,
    TextStyleRefinement, Window, div, fill, linear_color_stop, linear_gradient, point, px, size,
};
use multi_buffer::{Anchor, ExcerptBoundaryInfo};
use smallvec::smallvec;
use text::BufferId;
use theme::ActiveTheme;
use ui::{
    ButtonLike, Tooltip, h_flex,
    islands::tokens::{COMPACT_HEIGHT, RADIUS_SMALL, scaled},
    prelude::*,
    v_flex,
};

use gpui::ContentMask;

use crate::{
    DisplayRow, Editor, EditorSettings, EditorSnapshot, EditorStyle, FILE_HEADER_HEIGHT,
    MULTI_BUFFER_EXCERPT_HEADER_HEIGHT, RowExt, StickyHeaderExcerpt, column_pixels,
    display_map::Block,
    element::{
        EditorElement, SplitSide, diff_gutter_digit_advance, gutter_line_number_font_size,
        header_jump_data, render_buffer_header, split_change_color, split_line_number_color,
    },
    scroll::ScrollOffset,
    split::SplittableEditor,
};

const DIFF_DIVIDER_WIDTH: gpui::Rems = scaled(COMPACT_HEIGHT);
const DIFF_RESTORE_SIZE: gpui::Rems = scaled(18.);
const DIFF_RESTORE_ICON_RATIO: f32 = 14. / 18.;
const DIFF_RESTORE_GUTTER: gpui::Rems = scaled(20.);
const DIFF_RESTORE_NUMBER_PADDING: gpui::Rems = scaled(25.);

#[derive(Debug, Clone)]
struct DraggedSplitHandle;

#[derive(Clone, PartialEq, Eq)]
struct GutterRestoreTarget {
    source: EntityId,
    working: EntityId,
    working_version: clock::Global,
    file: Option<(
        std::path::PathBuf,
        std::mem::Discriminant<language::DiskState>,
    )>,
    diff: EntityId,
    base_revision: (BufferId, clock::Global),
    index_revision: Option<(BufferId, clock::Global)>,
    range: Range<Anchor>,
    base_range: Range<usize>,
    status: DiffHunkStatus,
}

impl GutterRestoreTarget {
    fn new(
        source: &Entity<Editor>,
        target: &Entity<Editor>,
        range: Range<Anchor>,
        base_range: Range<usize>,
        status: DiffHunkStatus,
        cx: &App,
    ) -> Option<Self> {
        let target = target.read(cx);
        if target.read_only(cx) {
            return None;
        }
        let diff = source
            .read(cx)
            .buffer()
            .read(cx)
            .diff_for(range.start.buffer_id()?)?;
        let diff_state = diff.read(cx);
        if !diff_state.operations()?.supports_restore() {
            return None;
        }
        let snapshot = diff_state.snapshot(cx);
        let working_copy = target.buffer().read(cx);
        if working_copy.diff_for(snapshot.buffer_id()).as_ref() != Some(&diff) {
            return None;
        }
        let working = working_copy.buffer(snapshot.buffer_id())?;
        let buffer = working.read(cx);
        let working_version = buffer.version();
        // The visible base-side hunk can survive a working-copy edit before diff recomputation.
        if snapshot.buffer_version() != &working_version {
            return None;
        }
        let revision = |snapshot: &buffer_diff::BufferDiffSnapshot| {
            let buffer = snapshot.base_text();
            (buffer.remote_id(), buffer.version().clone())
        };

        Some(Self {
            source: source.entity_id(),
            working: working.entity_id(),
            working_version,
            file: buffer.file().map(|file| {
                (
                    file.full_path(cx),
                    std::mem::discriminant(&file.disk_state()),
                )
            }),
            diff: diff.entity_id(),
            base_revision: revision(&snapshot),
            index_revision: snapshot.secondary_diff().map(revision),
            range,
            base_range,
            status,
        })
    }
}

pub struct SplitEditorState {
    pressed_restore: Rc<RefCell<Option<GutterRestoreTarget>>>,
    left_ratio: f32,
    visible_left_ratio: f32,
    cached_width: Pixels,
}

impl SplitEditorState {
    pub fn new(_cx: &mut App) -> Self {
        Self {
            pressed_restore: Rc::default(),
            left_ratio: 0.5,
            visible_left_ratio: 0.5,
            cached_width: px(0.),
        }
    }

    #[allow(clippy::misnamed_getters)]
    pub fn left_ratio(&self) -> f32 {
        self.visible_left_ratio
    }

    pub fn right_ratio(&self) -> f32 {
        1.0 - self.visible_left_ratio
    }

    fn on_drag_move(
        &mut self,
        drag_event: &DragMoveEvent<DraggedSplitHandle>,
        number_width: Pixels,
        divider_width: Pixels,
        cx: &mut Context<Self>,
    ) {
        let drag_position = drag_event.event.position;
        let bounds = drag_event.bounds;
        let bounds_width = bounds.right() - bounds.left();

        let usable_width = bounds_width - number_width - divider_width;
        if usable_width <= px(0.) {
            return;
        }
        self.cached_width = bounds_width;

        let min_ratio = 0.1;
        let max_ratio = 0.9;

        let new_ratio =
            (drag_position.x - bounds.left() - number_width - divider_width / 2.) / usable_width;
        self.visible_left_ratio = new_ratio.clamp(min_ratio, max_ratio);
        cx.notify();
    }

    pub(crate) fn cancel_restore_press(&mut self) {
        *self.pressed_restore.borrow_mut() = None;
    }

    fn commit_ratio(&mut self) {
        self.left_ratio = self.visible_left_ratio;
    }

    fn on_double_click(&mut self) {
        self.left_ratio = 0.5;
        self.visible_left_ratio = 0.5;
    }
}

#[derive(IntoElement)]
pub struct SplitEditorView {
    splittable_editor: Entity<SplittableEditor>,
    style: EditorStyle,
    split_state: Entity<SplitEditorState>,
}

impl SplitEditorView {
    pub fn new(
        splittable_editor: Entity<SplittableEditor>,
        style: EditorStyle,
        split_state: Entity<SplitEditorState>,
    ) -> Self {
        Self {
            splittable_editor,
            style,
            split_state,
        }
    }
}

fn shows_split_line_numbers(editor: &Editor, cx: &App) -> bool {
    editor.show_gutter
        && editor
            .show_line_numbers
            .unwrap_or_else(|| EditorSettings::get_global(cx).gutter.line_numbers)
}

pub(crate) fn split_gutter_widths(
    left: &Editor,
    style: &EditorStyle,
    gutter_restore: bool,
    window: &Window,
    cx: &App,
) -> (Pixels, Pixels) {
    let number_width = if shows_split_line_numbers(left, cx) {
        let line_count = left.buffer().read(cx).read(cx).widest_line_number();
        let digits = (line_count.ilog10() + 1).max(3) as usize;
        let font_id = window.text_system().resolve_font(&style.text.font());
        let font_size = style.text.font_size.to_pixels(window.rem_size());
        let digit_advance = diff_gutter_digit_advance(font_id, font_size, window);
        column_pixels(style, digits, window).max(digit_advance * digits as f32)
            + if gutter_restore {
                DIFF_RESTORE_NUMBER_PADDING.to_pixels(window.rem_size())
            } else {
                px(14.)
            }
    } else if gutter_restore {
        DIFF_RESTORE_GUTTER.to_pixels(window.rem_size())
    } else {
        Pixels::ZERO
    };
    (
        number_width,
        DIFF_DIVIDER_WIDTH.to_pixels(window.rem_size()),
    )
}

fn render_resize_handle(
    state: &Entity<SplitEditorState>,
    number_width: Pixels,
    divider_width: Pixels,
    cx: &App,
) -> AnyElement {
    let state_for_click = state.clone();

    div()
        .id("split-resize-container")
        .relative()
        .h_full()
        .flex_shrink_0()
        .w(number_width + divider_width)
        .bg(cx.theme().colors().editor_gutter_background)
        .border_l_1()
        .border_color(cx.theme().colors().border_variant)
        .child(
            div()
                .id("split-resize-handle")
                .absolute()
                .right_0()
                .w(divider_width)
                .debug_selector(|| "split-diff-resize-handle".into())
                .h_full()
                .cursor_col_resize()
                .block_mouse_except_scroll()
                .on_click(move |event, _, cx| {
                    if event.click_count() >= 2 {
                        state_for_click.update(cx, |state, cx| {
                            state.on_double_click();
                            cx.notify();
                        });
                    }
                    cx.stop_propagation();
                })
                .on_drag(DraggedSplitHandle, |_, _, _, cx| cx.new(|_| gpui::Empty)),
        )
        .into_any_element()
}

impl RenderOnce for SplitEditorView {
    fn render(self, window: &mut Window, cx: &mut App) -> impl IntoElement {
        let splittable_editor = self.splittable_editor.read(cx);

        assert!(
            splittable_editor.lhs_editor().is_some(),
            "`SplitEditorView` requires `SplittableEditor` to be in split mode"
        );

        let lhs_editor = splittable_editor.lhs_editor().unwrap().clone();
        let rhs_editor = splittable_editor.rhs_editor().clone();

        let mut lhs = EditorElement::new(&lhs_editor, self.style.clone());
        let mut rhs = EditorElement::new(&rhs_editor, self.style.clone());

        let gutter_restore = splittable_editor.gutter_restore;
        lhs.gutter_restore = gutter_restore;
        rhs.gutter_restore = gutter_restore;
        lhs.set_split_side(SplitSide::Left);
        rhs.set_split_side(SplitSide::Right);

        let left_ratio = self.split_state.read(cx).left_ratio();
        let right_ratio = self.split_state.read(cx).right_ratio();

        let (number_width, divider_width) =
            split_gutter_widths(lhs_editor.read(cx), &self.style, gutter_restore, window, cx);
        let resize_handle =
            render_resize_handle(&self.split_state, number_width, divider_width, cx);

        let state_for_drag = self.split_state.downgrade();
        let state_for_drop = self.split_state.downgrade();

        let buffer_headers = SplitBufferHeadersElement::new(
            gutter_restore,
            lhs_editor.clone(),
            rhs_editor.clone(),
            self.style.clone(),
            divider_width,
            DIFF_RESTORE_SIZE.to_pixels(window.rem_size()),
            self.split_state.read(cx).pressed_restore.clone(),
        );

        let lhs_editor_for_order = lhs_editor;
        let rhs_editor_for_order = rhs_editor;

        div()
            .id("split-editor-view-container")
            .size_full()
            .relative()
            .child(
                h_flex()
                    .with_dynamic_prepaint_order(move |_window, cx| {
                        let lhs_needs = lhs_editor_for_order.read(cx).has_autoscroll_request();
                        let rhs_needs = rhs_editor_for_order.read(cx).has_autoscroll_request();
                        match (lhs_needs, rhs_needs) {
                            (false, true) => smallvec![2, 1, 0],
                            _ => smallvec![0, 1, 2],
                        }
                    })
                    .id("split-editor-view")
                    .size_full()
                    .on_drag_move::<DraggedSplitHandle>(move |event, _, cx| {
                        state_for_drag
                            .update(cx, |state, cx| {
                                state.on_drag_move(event, number_width, divider_width, cx);
                            })
                            .ok();
                    })
                    .on_drop::<DraggedSplitHandle>(move |_, _, cx| {
                        state_for_drop
                            .update(cx, |state, _| {
                                state.commit_ratio();
                            })
                            .ok();
                    })
                    .child(
                        div()
                            .id("split-editor-left")
                            .flex_shrink_1()
                            .min_w_0()
                            .h_full()
                            .flex_basis(DefiniteLength::Fraction(left_ratio))
                            .overflow_hidden()
                            .child(lhs),
                    )
                    .child(resize_handle)
                    .child(
                        div()
                            .id("split-editor-right")
                            .flex_shrink_1()
                            .min_w_0()
                            .h_full()
                            .flex_basis(DefiniteLength::Fraction(right_ratio))
                            .overflow_hidden()
                            .child(rhs),
                    ),
            )
            .child(buffer_headers)
    }
}

struct DiffDivider {
    bounds: Bounds<Pixels>,
    divider_width: Pixels,
    line_height: Pixels,
    numbers: Vec<(Pixels, gpui::ShapedLine)>,
    bands: Vec<DiffBand>,
    buttons: Vec<AnyElement>,
}

struct DiffBand {
    original: Range<Pixels>,
    current: Range<Pixels>,
    color: Hsla,
}

impl DiffDivider {
    fn paint(&mut self, window: &mut Window, cx: &mut App) {
        window.paint_quad(fill(
            self.bounds,
            cx.theme().colors().editor_gutter_background,
        ));
        let start = self.bounds.left();
        let right = self.bounds.right();
        let left = (right - self.divider_width).max(start);
        let control = (right - left) * 0.3;
        for band in &self.bands {
            let mut path = gpui::PathBuilder::fill();
            path.move_to(point(start, band.original.start));
            path.line_to(point(left, band.original.start));
            path.cubic_bezier_to(
                point(right, band.current.start),
                point(left + control, band.original.start),
                point(right - control, band.current.start),
            );
            path.line_to(point(right, band.current.end));
            path.cubic_bezier_to(
                point(left, band.original.end),
                point(right - control, band.current.end),
                point(left + control, band.original.end),
            );
            path.line_to(point(start, band.original.end));
            path.close();
            if let Some(path) = path.build().log_err() {
                window.paint_path(path, band.color);
            }
        }

        for button in &mut self.buttons {
            button.paint(window, cx);
        }
        for (y, line) in &self.numbers {
            line.paint(
                point(left - px(6.) - line.width, *y),
                self.line_height,
                gpui::TextAlign::Left,
                None,
                window,
                cx,
            )
            .log_err();
        }
    }
}

struct SplitBufferHeadersElement {
    gutter_restore: bool,
    divider_width: Pixels,
    restore_size: Pixels,
    pressed_restore: Rc<RefCell<Option<GutterRestoreTarget>>>,
    lhs_editor: Entity<Editor>,
    rhs_editor: Entity<Editor>,
    style: EditorStyle,
}

impl SplitBufferHeadersElement {
    fn new(
        gutter_restore: bool,
        lhs_editor: Entity<Editor>,
        rhs_editor: Entity<Editor>,
        style: EditorStyle,
        divider_width: Pixels,
        restore_size: Pixels,
        pressed_restore: Rc<RefCell<Option<GutterRestoreTarget>>>,
    ) -> Self {
        Self {
            gutter_restore,
            divider_width,
            restore_size,
            pressed_restore,
            lhs_editor,
            rhs_editor,
            style,
        }
    }
}

struct BufferHeaderLayout {
    element: AnyElement,
}

struct SplitBufferHeadersPrepaintState {
    content_bounds: Bounds<Pixels>,
    divider: Option<DiffDivider>,
    sticky_header: Option<AnyElement>,
    non_sticky_headers: Vec<BufferHeaderLayout>,
}

impl IntoElement for SplitBufferHeadersElement {
    type Element = Self;

    fn into_element(self) -> Self::Element {
        self
    }
}

impl Element for SplitBufferHeadersElement {
    type RequestLayoutState = ();
    type PrepaintState = SplitBufferHeadersPrepaintState;

    fn id(&self) -> Option<gpui::ElementId> {
        Some("split-buffer-headers".into())
    }

    fn source_location(&self) -> Option<&'static core::panic::Location<'static>> {
        None
    }

    fn request_layout(
        &mut self,
        _id: Option<&GlobalElementId>,
        _inspector_id: Option<&InspectorElementId>,
        window: &mut Window,
        _cx: &mut App,
    ) -> (LayoutId, Self::RequestLayoutState) {
        let mut style = gpui::Style::default();
        style.position = gpui::Position::Absolute;
        style.inset.top = DefiniteLength::Fraction(0.0).into();
        style.inset.left = DefiniteLength::Fraction(0.0).into();
        style.size.width = Length::Definite(DefiniteLength::Fraction(1.0));
        style.size.height = Length::Definite(DefiniteLength::Fraction(1.0));
        let layout_id = window.request_layout(style, [], _cx);
        (layout_id, ())
    }

    fn prepaint(
        &mut self,
        _id: Option<&GlobalElementId>,
        _inspector_id: Option<&InspectorElementId>,
        bounds: Bounds<Pixels>,
        _request_layout: &mut Self::RequestLayoutState,
        window: &mut Window,
        cx: &mut App,
    ) -> Self::PrepaintState {
        if bounds.size.width <= px(0.) || bounds.size.height <= px(0.) {
            return SplitBufferHeadersPrepaintState {
                content_bounds: bounds,
                divider: None,
                sticky_header: None,
                non_sticky_headers: Vec::new(),
            };
        }

        let rem_size = self.rem_size();
        let text_style = TextStyleRefinement {
            font_size: Some(self.style.text.font_size),
            line_height: Some(self.style.text.line_height),
            ..Default::default()
        };

        window.with_rem_size(rem_size, |window| {
            window.with_text_style(Some(text_style), |window| {
                Self::prepaint_inner(self, bounds, window, cx)
            })
        })
    }

    fn paint(
        &mut self,
        _id: Option<&GlobalElementId>,
        _inspector_id: Option<&InspectorElementId>,
        _bounds: Bounds<Pixels>,
        _request_layout: &mut Self::RequestLayoutState,
        prepaint: &mut Self::PrepaintState,
        window: &mut Window,
        cx: &mut App,
    ) {
        let rem_size = self.rem_size();
        let text_style = TextStyleRefinement {
            font_size: Some(self.style.text.font_size),
            line_height: Some(self.style.text.line_height),
            ..Default::default()
        };

        window.with_rem_size(rem_size, |window| {
            window.with_text_style(Some(text_style), |window| {
                window.with_content_mask(
                    Some(ContentMask {
                        bounds: prepaint.content_bounds,
                    }),
                    |window| {
                        if let Some(divider) = &mut prepaint.divider {
                            divider.paint(window, cx);
                        }
                        for header_layout in &mut prepaint.non_sticky_headers {
                            header_layout.element.paint(window, cx);
                        }

                        if let Some(mut sticky_header) = prepaint.sticky_header.take() {
                            sticky_header.paint(window, cx);
                        }
                    },
                );
            });
        });
    }
}

impl SplitBufferHeadersElement {
    fn rem_size(&self) -> Option<Pixels> {
        match self.style.text.font_size {
            AbsoluteLength::Pixels(pixels) => {
                let rem_size_scale = {
                    let default_font_size_scale = 14. / ui::BASE_REM_SIZE_IN_PX;
                    let default_font_size_delta = 1. - default_font_size_scale;
                    1. + default_font_size_delta
                };

                Some(pixels * rem_size_scale)
            }
            AbsoluteLength::Rems(rems) => Some(rems.to_pixels(ui::BASE_REM_SIZE_IN_PX.into())),
        }
    }

    fn prepaint_inner(
        &mut self,
        bounds: Bounds<Pixels>,
        window: &mut Window,
        cx: &mut App,
    ) -> SplitBufferHeadersPrepaintState {
        let line_height = window.line_height();

        let snapshot = self
            .rhs_editor
            .update(cx, |editor, cx| editor.snapshot(window, cx));
        let scroll_position = snapshot.scroll_position();

        // Compute right margin to avoid overlapping the scrollbar
        let content_bounds = self.content_bounds(bounds, cx);
        let available_width = (content_bounds.size.width
            - self.rhs_editor.read(cx).last_right_margin())
        .max(Pixels::ZERO);

        let visible_height_in_lines = content_bounds.size.height / line_height;
        let max_row = snapshot.max_point().row();
        let start_row = cmp::min(DisplayRow(scroll_position.y.floor() as u32), max_row);
        let end_row = cmp::min(
            (scroll_position.y + visible_height_in_lines as f64).ceil() as u32,
            max_row.next_row().0,
        );
        let end_row = DisplayRow(end_row);

        let (selected_buffer_ids, latest_selection_anchors) =
            self.compute_selection_info(&snapshot, cx);

        let sticky_header = if snapshot.buffer_snapshot().show_headers() {
            snapshot
                .sticky_header_excerpt(scroll_position.y)
                .map(|sticky_excerpt| {
                    self.build_sticky_header(
                        sticky_excerpt,
                        &snapshot,
                        scroll_position,
                        content_bounds,
                        available_width,
                        line_height,
                        &selected_buffer_ids,
                        &latest_selection_anchors,
                        start_row,
                        end_row,
                        window,
                        cx,
                    )
                })
        } else {
            None
        };

        let sticky_header_excerpt_id = snapshot
            .sticky_header_excerpt(scroll_position.y)
            .map(|e| e.excerpt);

        let non_sticky_headers = self.build_non_sticky_headers(
            &snapshot,
            scroll_position,
            content_bounds,
            available_width,
            line_height,
            start_row,
            end_row,
            &selected_buffer_ids,
            &latest_selection_anchors,
            sticky_header_excerpt_id,
            window,
            cx,
        );

        let divider = self.layout_divider(
            &snapshot,
            content_bounds,
            line_height,
            start_row,
            end_row,
            window,
            cx,
        );
        SplitBufferHeadersPrepaintState {
            content_bounds,
            divider,
            sticky_header,
            non_sticky_headers,
        }
    }

    fn layout_divider(
        &self,
        rhs: &EditorSnapshot,
        content: Bounds<Pixels>,
        line_height: Pixels,
        start: DisplayRow,
        end: DisplayRow,
        window: &mut Window,
        cx: &mut App,
    ) -> Option<DiffDivider> {
        let left = self.lhs_editor.read(cx).last_bounds()?.right();
        let right = self.rhs_editor.read(cx).last_bounds()?.left();
        if right <= left {
            return None;
        }
        let (lhs, shows_numbers) = self.lhs_editor.update(cx, |editor, cx| {
            (
                editor.snapshot(window, cx),
                shows_split_line_numbers(editor, cx),
            )
        });
        let scroll = rhs.scroll_position().y;
        let y = |row: u32| content.top() + line_height * (row as f64 - scroll) as f32;
        let divider_width = self.divider_width;
        let mut divider = DiffDivider {
            bounds: Bounds::new(
                point(left, content.top()),
                size(right - left, content.size.height),
            ),
            divider_width,
            line_height,
            numbers: Vec::new(),
            bands: Vec::new(),
            buttons: Vec::new(),
        };

        // Split editors share display rows. Spacer rows have no diff status; use the
        // real rows on each side so an insertion tapers to a point on the left.
        let first = DisplayRow(start.0.saturating_sub(1));
        let mut original = None;
        let mut current = None;
        let mut rows = lhs.row_infos(first).zip(rhs.row_infos(first));
        for row in first.0..=end.0.saturating_add(1) {
            let (before, after) = if row <= end.0 {
                rows.next().unwrap_or_default()
            } else {
                Default::default()
            };
            if row >= start.0
                && row < end.0
                && shows_numbers
                && right - left > divider_width
                && let Some(number) = before.buffer_row
            {
                let text = SharedString::from((number + 1).to_string());
                let run = gpui::TextRun {
                    len: text.len(),
                    font: self.style.text.font(),
                    color: split_line_number_color(cx),
                    ..Default::default()
                };
                let shaped = window.text_system().shape_line(
                    text,
                    gutter_line_number_font_size(
                        self.style.text.font_size.to_pixels(window.rem_size()),
                    ),
                    &[run],
                    None,
                );
                divider.numbers.push((y(row), shaped));
            }
            if before.diff_status.is_some() {
                original.get_or_insert(row..row).end = row + 1;
            }
            if after.diff_status.is_some() {
                current.get_or_insert(row..row).end = row + 1;
            }
            if before.diff_status.is_some() || after.diff_status.is_some() {
                continue;
            }

            let span = |rows: Range<u32>| y(rows.start)..y(rows.end);
            let tip = |row| y(row) - px(1.)..y(row);
            let (original, current, kind) = match (original.take(), current.take()) {
                (Some(a), Some(b)) => (span(a), span(b), DiffHunkStatusKind::Modified),
                (Some(a), None) => (span(a.clone()), tip(a.start), DiffHunkStatusKind::Deleted),
                (None, Some(b)) => (tip(b.start), span(b), DiffHunkStatusKind::Added),
                (None, None) => continue,
            };
            divider.bands.push(DiffBand {
                original,
                current,
                color: split_change_color(kind, cx),
            });
        }
        if self.gutter_restore
            && !self.rhs_editor.read(cx).read_only(cx)
            && crate::ProjectSettings::get_global(cx)
                .git
                .show_stage_restore_buttons
        {
            let suffix = if cx.theme().appearance().is_light() {
                ""
            } else {
                "_dark"
            };
            // The lane follows UI zoom independently of the editor's font.
            // Keep each target within its line when only the UI is enlarged.
            let button_height = self.restore_size.min(line_height);
            let button_size = size(self.restore_size, button_height);
            let icon_size = (self.restore_size * DIFF_RESTORE_ICON_RATIO).min(button_height);
            let panes = [(&self.rhs_editor, rhs), (&self.lhs_editor, &lhs)];
            let focused = panes
                .iter()
                .find(|(pane, _)| pane.focus_handle(cx).is_focused(window));
            let active_row = focused.map(|(pane, snapshot)| {
                pane.read(cx)
                    .selections
                    .newest_display(&snapshot.display_snapshot)
                    .head()
                    .row()
            });
            let mut placed = HashSet::default();
            for (source, snapshot) in panes {
                let folded = source.read(cx).folded_buffers(cx).clone();
                for hunk in snapshot.display_diff_hunks_for_rows(start..end, &folded) {
                    let crate::git::DisplayDiffHunk::Unfolded {
                        display_row_range,
                        multi_buffer_range,
                        diff_base_byte_range,
                        is_created_file: false,
                        status,
                        ..
                    } = hunk
                    else {
                        continue;
                    };
                    let row = display_row_range.start;
                    if row < start || row >= end || placed.contains(&row.0) {
                        continue;
                    }
                    let Some(rendered) = GutterRestoreTarget::new(
                        source,
                        &self.rhs_editor,
                        multi_buffer_range,
                        diff_base_byte_range,
                        status,
                        cx,
                    ) else {
                        continue;
                    };
                    placed.insert(row.0);
                    let source = source.clone();
                    let target = self.rhs_editor.clone();
                    let press = self.pressed_restore.clone();
                    let release = press.clone();
                    let pressed_target = rendered.clone();
                    let focus = focused.map_or(&source, |(pane, _)| *pane).focus_handle(cx);
                    let button = ButtonLike::new(("restore-original", row.0 as u64))
                        .debug_selector(|| "split-diff-restore-hunk".into())
                        .aria_label("Revert Change")
                        .style(ButtonStyle::Subtle)
                        .size(ButtonSize::None)
                        .width(button_size.width)
                        .height(button_size.height.into())
                        .child(
                            gpui::img(format!("icons/jzedi_diff/arrowRight@14x14{suffix}.svg"))
                                .debug_selector(|| "split-diff-restore-glyph".into())
                                .size(icon_size),
                        )
                        .tooltip(Tooltip::for_action_title_in(
                            "Revert Change",
                            &::git::Restore,
                            &focus,
                        ))
                        .on_click(move |event, window, cx| {
                            cx.stop_propagation();
                            if let ClickEvent::Mouse(event) = event {
                                let pressed = release.borrow_mut().take();
                                if event.up.button != MouseButton::Left
                                    || pressed.as_ref() != Some(&rendered)
                                {
                                    return;
                                }
                            }
                            let current = GutterRestoreTarget::new(
                                &source,
                                &target,
                                rendered.range.clone(),
                                rendered.base_range.clone(),
                                rendered.status,
                                cx,
                            );
                            if current.as_ref() != Some(&rendered) {
                                return;
                            }
                            source.update(cx, |editor, cx| {
                                let snapshot = editor.buffer().read(cx).snapshot(cx);
                                let hunks: Vec<_> = editor
                                    .diff_hunks_in_ranges(
                                        std::slice::from_ref(&rendered.range),
                                        &snapshot,
                                    )
                                    .filter(|hunk| {
                                        hunk.multi_buffer_range == rendered.range
                                            && hunk.status == rendered.status
                                            && hunk.diff_base_byte_range.start.0
                                                == rendered.base_range.start
                                            && hunk.diff_base_byte_range.end.0
                                                == rendered.base_range.end
                                    })
                                    .collect();
                                if hunks.len() == 1 {
                                    editor.apply_restore(hunks, window, cx);
                                }
                            });
                        });
                    let mut button = div()
                        .w(button_size.width)
                        .h(button_size.height)
                        .capture_any_mouse_down(move |event, _, _| {
                            if event.button == MouseButton::Left {
                                *press.borrow_mut() = Some(pressed_target.clone());
                            }
                        })
                        .when(
                            active_row.is_some_and(|row| display_row_range.contains(&row)),
                            |div| {
                                div.debug_selector(|| "split-diff-active-restore-hunk".into())
                                    .rounded(scaled(RADIUS_SMALL))
                                    .bg(cx.theme().colors().ghost_element_selected)
                            },
                        )
                        .child(button)
                        .into_any_element();
                    let origin =
                        point(left + px(1.), y(row.0) + (line_height - button_height) / 2.);
                    button.prepaint_as_root(origin, button_size.into(), window, cx);
                    divider.buttons.push(button);
                }
            }
        }
        Some(divider)
    }

    fn content_bounds(&self, bounds: Bounds<Pixels>, cx: &App) -> Bounds<Pixels> {
        // Left hand side and right hand side horizontal scrollbars are
        // independent, so we clip the bottom if either is visible.
        let horizontal_scrollbar_height =
            (self.lhs_editor.read(cx).last_horizontal_scrollbar_visible()
                || self.rhs_editor.read(cx).last_horizontal_scrollbar_visible())
            .then_some(self.style.scrollbar_width)
            .unwrap_or(Pixels::ZERO);

        Bounds::new(
            bounds.origin,
            size(
                bounds.size.width,
                (bounds.size.height - horizontal_scrollbar_height).max(Pixels::ZERO),
            ),
        )
    }

    fn compute_selection_info(
        &self,
        snapshot: &EditorSnapshot,
        cx: &App,
    ) -> (HashSet<BufferId>, HashMap<BufferId, Anchor>) {
        let editor = self.rhs_editor.read(cx);
        let all_selections = editor
            .selections
            .all::<crate::Point>(&snapshot.display_snapshot);
        let all_anchor_selections = editor.selections.all_anchors(&snapshot.display_snapshot);

        let mut selected_buffer_ids = HashSet::default();
        for selection in &all_selections {
            for buffer_id in snapshot
                .buffer_snapshot()
                .buffer_ids_for_range(selection.range())
            {
                selected_buffer_ids.insert(buffer_id);
            }
        }

        let mut anchors_by_buffer: HashMap<BufferId, (usize, Anchor)> = HashMap::default();
        for selection in all_anchor_selections.iter() {
            let head = selection.head();
            if let Some((text_anchor, _)) = snapshot.buffer_snapshot().anchor_to_buffer_anchor(head)
            {
                anchors_by_buffer
                    .entry(text_anchor.buffer_id)
                    .and_modify(|(latest_id, latest_anchor)| {
                        if selection.id > *latest_id {
                            *latest_id = selection.id;
                            *latest_anchor = head;
                        }
                    })
                    .or_insert((selection.id, head));
            }
        }
        let latest_selection_anchors = anchors_by_buffer
            .into_iter()
            .map(|(buffer_id, (_, anchor))| (buffer_id, anchor))
            .collect();

        (selected_buffer_ids, latest_selection_anchors)
    }

    fn build_sticky_header(
        &self,
        StickyHeaderExcerpt { excerpt }: StickyHeaderExcerpt<'_>,
        snapshot: &EditorSnapshot,
        scroll_position: gpui::Point<ScrollOffset>,
        bounds: Bounds<Pixels>,
        available_width: Pixels,
        line_height: Pixels,
        selected_buffer_ids: &HashSet<BufferId>,
        latest_selection_anchors: &HashMap<BufferId, Anchor>,
        start_row: DisplayRow,
        end_row: DisplayRow,
        window: &mut Window,
        cx: &mut App,
    ) -> AnyElement {
        let jump_data = header_jump_data(
            snapshot,
            DisplayRow(scroll_position.y as u32),
            FILE_HEADER_HEIGHT + MULTI_BUFFER_EXCERPT_HEADER_HEIGHT,
            excerpt,
            latest_selection_anchors,
        );

        let editor_bg_color = cx.theme().colors().editor_background;
        let selected = selected_buffer_ids.contains(&excerpt.buffer_id());

        let mut header = v_flex()
            .id("sticky-buffer-header")
            .w(available_width)
            .relative()
            .child(
                div()
                    .w(available_width)
                    .h(FILE_HEADER_HEIGHT as f32 * line_height)
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(editor_bg_color.opacity(0.), 0.),
                        linear_color_stop(editor_bg_color, 0.6),
                    ))
                    .absolute()
                    .top_0(),
            )
            .child(
                render_buffer_header(
                    &self.rhs_editor,
                    excerpt,
                    false,
                    selected,
                    true,
                    jump_data,
                    window,
                    cx,
                )
                .into_any_element(),
            )
            .into_any_element();

        let mut origin = bounds.origin;

        for (block_row, block) in snapshot.blocks_in_range(start_row..end_row) {
            if !block.is_buffer_header() {
                continue;
            }

            if block_row.0 <= scroll_position.y as u32 {
                continue;
            }

            let max_row = block_row.0.saturating_sub(FILE_HEADER_HEIGHT);
            let offset = scroll_position.y - max_row as f64;

            if offset > 0.0 {
                origin.y -= Pixels::from(offset * f64::from(line_height));
            }
            break;
        }

        let available_size = size(
            AvailableSpace::Definite(available_width),
            AvailableSpace::MinContent,
        );

        Self::prepaint_header(&mut header, origin, available_size, bounds, window, cx);

        header
    }

    fn build_non_sticky_headers(
        &self,
        snapshot: &EditorSnapshot,
        scroll_position: gpui::Point<ScrollOffset>,
        bounds: Bounds<Pixels>,
        available_width: Pixels,
        line_height: Pixels,
        start_row: DisplayRow,
        end_row: DisplayRow,
        selected_buffer_ids: &HashSet<BufferId>,
        latest_selection_anchors: &HashMap<BufferId, Anchor>,
        sticky_header: Option<&ExcerptBoundaryInfo>,
        window: &mut Window,
        cx: &mut App,
    ) -> Vec<BufferHeaderLayout> {
        let mut headers = Vec::new();

        for (block_row, block) in snapshot.blocks_in_range(start_row..end_row) {
            let (excerpt, is_folded) = match block {
                Block::BufferHeader { excerpt, .. } => {
                    if sticky_header == Some(excerpt) {
                        continue;
                    }
                    (excerpt, false)
                }
                Block::FoldedBuffer { first_excerpt, .. } => (first_excerpt, true),
                // ExcerptBoundary is just a separator line, not a buffer header
                Block::ExcerptBoundary { .. } | Block::Custom(_) | Block::Spacer { .. } => continue,
            };

            let selected = selected_buffer_ids.contains(&excerpt.buffer_id());
            let jump_data = header_jump_data(
                snapshot,
                block_row,
                block.height(),
                excerpt,
                latest_selection_anchors,
            );

            let mut header = render_buffer_header(
                &self.rhs_editor,
                excerpt,
                is_folded,
                selected,
                false,
                jump_data,
                window,
                cx,
            )
            .into_any_element();

            let y_offset = (block_row.0 as f64 - scroll_position.y) * f64::from(line_height);
            let origin = point(bounds.origin.x, bounds.origin.y + Pixels::from(y_offset));

            let available_size = size(
                AvailableSpace::Definite(available_width),
                AvailableSpace::MinContent,
            );

            Self::prepaint_header(&mut header, origin, available_size, bounds, window, cx);

            headers.push(BufferHeaderLayout { element: header });
        }

        headers
    }

    fn prepaint_header(
        header: &mut AnyElement,
        origin: gpui::Point<Pixels>,
        available_size: gpui::Size<AvailableSpace>,
        bounds: Bounds<Pixels>,
        window: &mut Window,
        cx: &mut App,
    ) {
        window.with_content_mask(Some(ContentMask { bounds }), |window| {
            header.prepaint_as_root(origin, available_size, window, cx);
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::split::tests::{buffer_with_diff, init_test};
    use gpui::TestAppContext;
    use language::language_settings::SoftWrap;
    use multi_buffer::PathKey;
    use rope::Point;
    use settings::{DiffViewStyle, SettingsStore};

    #[gpui::test]
    async fn split_source_numbers_fit_their_lane_and_respect_visibility(cx: &mut TestAppContext) {
        let (editor, cx) = init_test(cx, SoftWrap::None, DiffViewStyle::Split).await;
        let base: String = (0..1030).map(|row| format!("row {row}\n")).collect();
        let current = base.replacen("row 4\n", "changed\n", 1);
        let (buffer, diff) = buffer_with_diff(&base, &current, cx);
        cx.update(|window, cx| {
            editor.update(cx, |editor, cx| {
                editor.enable_gutter_restore();
                editor.update_excerpts_for_path(
                    PathKey::sorted(0),
                    buffer.clone(),
                    vec![Point::new(0, 0)..buffer.read(cx).max_point()],
                    0,
                    diff,
                    cx,
                );
                editor.update_editors(cx, |editor, _| editor.show_gutter = true);
            });
            window.refresh();
        });
        cx.run_until_parked();
        let (lhs, rhs) = editor.read_with(cx, |editor, _| {
            (
                editor.lhs_editor().unwrap().clone(),
                editor.rhs_editor().clone(),
            )
        });
        let state = cx.new(|cx| SplitEditorState::new(cx));
        let viewport = size(px(1100.), px(500.));
        cx.simulate_resize(viewport);
        for (ui_font, buffer_font) in [(13., 13.), (19.5, 13.), (19.5, 19.5)] {
            cx.update(|window, cx| {
                cx.update_global::<SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.ui_font_size = Some(ui_font.into());
                        settings.theme.buffer_font_size = Some(buffer_font.into());
                    });
                });
                window.set_rem_size(px(ui_font));
            });
            cx.run_until_parked();
            let style = rhs.update(cx, |rhs, cx| {
                let mut style = rhs.create_style(cx);
                style.text.font_family = "Arial".into();
                style
            });

            for visible in [true, false] {
                lhs.update(cx, |lhs, cx| {
                    lhs.show_line_numbers = Some(visible);
                    cx.notify();
                });
                let (number_width, divider_width, restore_size, four_digit_width) =
                    cx.update(|window, cx| {
                        let rem_size = window.rem_size();
                        let (number_width, divider_width) =
                            split_gutter_widths(lhs.read(cx), &style, true, window, cx);
                        let run = gpui::TextRun {
                            len: 4,
                            font: style.text.font(),
                            ..Default::default()
                        };
                        let number = window.text_system().shape_line(
                            "1000".into(),
                            gutter_line_number_font_size(style.text.font_size.to_pixels(rem_size)),
                            &[run],
                            None,
                        );
                        (
                            number_width,
                            divider_width,
                            DIFF_RESTORE_SIZE.to_pixels(rem_size),
                            number.width,
                        )
                    });
                cx.draw(Default::default(), viewport, |_, _| {
                    div().size_full().child(SplitEditorView::new(
                        editor.clone(),
                        style.clone(),
                        state.clone(),
                    ))
                });
                let (_, headers) = cx.draw(Default::default(), viewport, |_, _| {
                    SplitBufferHeadersElement::new(
                        true,
                        lhs.clone(),
                        rhs.clone(),
                        style.clone(),
                        divider_width,
                        restore_size,
                        Rc::default(),
                    )
                });
                let divider = headers.divider.expect("split divider");
                assert!((divider.bounds.size.width - divider_width - number_width).abs() <= px(1.));
                if visible {
                    assert!(number_width - restore_size - px(7.) + px(0.1) >= four_digit_width);
                    assert!(!divider.numbers.is_empty());
                } else {
                    assert!(
                        divider.numbers.is_empty(),
                        "the restore lane has no source numbers"
                    );
                }
            }
        }
    }
}
