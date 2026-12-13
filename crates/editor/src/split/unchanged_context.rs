//! Synchronized context folds for a read-only, aligned two-pane file diff.

use super::*;
use crate::{
    BlockId, BlockPlacement, BlockProperties, BlockStyle, CustomBlockId, DisplaySnapshot, RowExt,
    SoftWrap,
};
use collections::HashSet;
use multi_buffer::ToPoint as MultiBufferToPoint;
use ui::{ButtonLike, LineHeightStyle, TextSize};

const CONTEXT_LINES: u32 = 4;

pub(super) struct SplitContextBlocks {
    lhs: CustomBlockId,
    rhs: CustomBlockId,
}

impl SplittableEditor {
    pub fn supports_split_context_folds(&self, cx: &App) -> bool {
        self.align_changes
            && self.rhs_multibuffer.read(cx).is_singleton()
            && self.lhs.as_ref().is_some_and(|lhs| {
                let lhs = lhs.editor.read(cx);
                let rhs = self.rhs_editor.read(cx);
                matches!(lhs.soft_wrap_mode(cx), SoftWrap::None)
                    && matches!(rhs.soft_wrap_mode(cx), SoftWrap::None)
                    && rhs.read_only(cx)
            })
    }

    /// Toggle paired view blocks without modifying the change ranges or either buffer.
    /// Returns true if there are now context blocks in both panes.
    pub fn toggle_split_context_folds(&mut self, cx: &mut Context<Self>) -> bool {
        if self.reveal_split_context_folds(cx) || !self.supports_split_context_folds(cx) {
            return false;
        }
        let Some(lhs) = self.lhs_editor().cloned() else {
            return false;
        };
        let rhs = self.rhs_editor.clone();
        let lhs_display = lhs.update(cx, |editor, cx| editor.display_snapshot(cx));
        let rhs_display = rhs.update(cx, |editor, cx| editor.display_snapshot(cx));
        let rhs_multi = rhs_display.buffer_snapshot();
        let Some(target) = rhs_multi.as_singleton() else {
            return false;
        };
        let Some(diff) = rhs_multi.diff_for_buffer_id(target.remote_id()) else {
            return false;
        };
        if !diff.base_text_exists() || diff.buffer_version() != target.version() {
            return false;
        }
        let base = diff.base_text();
        let Some(lhs_buffer) = lhs_display
            .buffer_snapshot()
            .buffer_for_id(base.remote_id())
        else {
            return false;
        };
        if lhs_buffer.version() != base.version() {
            return false;
        }

        let mut previous_end: Option<(u32, u32)> = None;
        let mut lhs_blocks = Vec::new();
        let mut rhs_blocks = Vec::new();
        for hunk in diff.hunks_intersecting_range(
            target.anchor_before(Point::zero())..target.anchor_after(target.max_point()),
            target,
        ) {
            let lhs_hunk: Range<Point> = hunk.diff_base_byte_range.to_point(base);
            let rhs_hunk = hunk.range;
            let lhs_end = lhs_hunk.end.row + u32::from(lhs_hunk.end.column > 0);
            let rhs_end = rhs_hunk.end.row + u32::from(rhs_hunk.end.column > 0);
            let Some((prev_lhs, prev_rhs)) = previous_end.replace((lhs_end, rhs_end)) else {
                continue;
            };
            let lhs_lines = prev_lhs.saturating_add(CONTEXT_LINES)
                ..lhs_hunk.start.row.saturating_sub(CONTEXT_LINES);
            let rhs_lines = prev_rhs.saturating_add(CONTEXT_LINES)
                ..rhs_hunk.start.row.saturating_sub(CONTEXT_LINES);
            let hidden = lhs_lines.end.saturating_sub(lhs_lines.start);
            if hidden < 2 || rhs_lines.end.saturating_sub(rhs_lines.start) != hidden {
                continue;
            }
            // Even if a future comparison ignores whitespace, only collapse
            // text that is actually identical on the two sides.
            if !base
                .text_for_range(Point::new(lhs_lines.start, 0)..Point::new(lhs_lines.end, 0))
                .flat_map(str::bytes)
                .eq(target
                    .text_for_range(Point::new(rhs_lines.start, 0)..Point::new(rhs_lines.end, 0))
                    .flat_map(str::bytes))
            {
                continue;
            }
            let Some((lhs_range, lhs_rows)) = context_range(&lhs_display, base, lhs_lines) else {
                continue;
            };
            let Some((rhs_range, rhs_rows)) = context_range(&rhs_display, target, rhs_lines) else {
                continue;
            };
            // Only replace an already aligned run of ordinary rows. Existing
            // folds, blocks or asymmetrical wrapping must not move either hunk.
            if lhs_rows != rhs_rows || lhs_rows.end.0.checked_sub(lhs_rows.start.0) != Some(hidden)
            {
                continue;
            }

            let label: SharedString = format!("Show {hidden} unchanged lines").into();
            let editor = cx.weak_entity();
            lhs_blocks.push(context_block(
                lhs_range,
                label.clone(),
                SplitSide::Left,
                editor.clone(),
            ));
            rhs_blocks.push(context_block(rhs_range, label, SplitSide::Right, editor));
        }
        if lhs_blocks.is_empty() {
            return false;
        }

        // Replace blocks do not generate mirror spacers. Install both halves
        // inside this update, before the next layout can paint either pane.
        let lhs_ids = lhs.update(cx, |editor, cx| editor.insert_blocks(lhs_blocks, None, cx));
        let rhs_ids = rhs.update(cx, |editor, cx| editor.insert_blocks(rhs_blocks, None, cx));
        if lhs_ids.len() != rhs_ids.len() {
            lhs.update(cx, |editor, cx| {
                editor.remove_blocks(lhs_ids.into_iter().collect(), None, cx);
            });
            rhs.update(cx, |editor, cx| {
                editor.remove_blocks(rhs_ids.into_iter().collect(), None, cx);
            });
            return false;
        }
        self.split_context_blocks = lhs_ids
            .into_iter()
            .zip(rhs_ids)
            .map(|(lhs, rhs)| SplitContextBlocks { lhs, rhs })
            .collect();

        let paired_rows_match = self.split_context_blocks.iter().all(|pair| {
            let lhs_row = lhs.update(cx, |editor, cx| editor.row_for_block(pair.lhs, cx));
            let rhs_row = rhs.update(cx, |editor, cx| editor.row_for_block(pair.rhs, cx));
            lhs_row.is_some() && lhs_row == rhs_row
        });
        if !paired_rows_match {
            self.reveal_split_context_folds(cx);
        }
        !self.split_context_blocks.is_empty()
    }

    pub fn reveal_split_context_folds(&mut self, cx: &mut Context<Self>) -> bool {
        let pairs = std::mem::take(&mut self.split_context_blocks);
        if pairs.is_empty() {
            return false;
        }
        self.remove_split_context_blocks(
            pairs.iter().map(|pair| pair.lhs).collect(),
            pairs.iter().map(|pair| pair.rhs).collect(),
            cx,
        );
        true
    }

    fn reveal_split_context_pair(
        &mut self,
        side: SplitSide,
        id: CustomBlockId,
        cx: &mut Context<Self>,
    ) {
        let Some(index) = self
            .split_context_blocks
            .iter()
            .position(|pair| match side {
                SplitSide::Left => pair.lhs == id,
                SplitSide::Right => pair.rhs == id,
            })
        else {
            return;
        };
        let pair = self.split_context_blocks.remove(index);
        self.remove_split_context_blocks(
            [pair.lhs].into_iter().collect(),
            [pair.rhs].into_iter().collect(),
            cx,
        );
    }

    fn remove_split_context_blocks(
        &self,
        lhs_ids: HashSet<CustomBlockId>,
        rhs_ids: HashSet<CustomBlockId>,
        cx: &mut Context<Self>,
    ) {
        if let Some(lhs) = self.lhs_editor() {
            lhs.update(cx, |editor, cx| editor.remove_blocks(lhs_ids, None, cx));
        }
        self.rhs_editor.update(cx, |editor, cx| {
            editor.remove_blocks(rhs_ids, None, cx);
        });
    }
}

fn context_range(
    display: &DisplaySnapshot,
    buffer: &language::BufferSnapshot,
    lines: Range<u32>,
) -> Option<(RangeInclusive<Anchor>, Range<crate::DisplayRow>)> {
    let last = lines.end.checked_sub(1)?;
    if last > buffer.max_point().row {
        return None;
    }
    let snapshot = display.buffer_snapshot();
    let start = buffer.anchor_before(Point::new(lines.start, 0));
    let end = buffer.anchor_after(Point::new(last, buffer.line_len(last)));
    let range = snapshot.buffer_anchor_range_to_anchor_range(start..end)?;
    if display.folds_in_range(range.clone()).next().is_some() {
        return None;
    }

    let first = display
        .point_to_display_point(
            MultiBufferToPoint::to_point(&range.start, snapshot),
            Bias::Left,
        )
        .row();
    let last = display
        .point_to_display_point(
            MultiBufferToPoint::to_point(&range.end, snapshot),
            Bias::Left,
        )
        .row();
    let rows = first..last.next_row();
    if display.blocks_in_range(rows.clone()).next().is_some() {
        return None;
    }
    Some((range.start..=range.end, rows))
}

fn context_block(
    range: RangeInclusive<Anchor>,
    label: SharedString,
    side: SplitSide,
    editor: WeakEntity<SplittableEditor>,
) -> BlockProperties<Anchor> {
    BlockProperties {
        placement: BlockPlacement::Replace(range),
        height: Some(1),
        style: BlockStyle::Flex,
        priority: 0,
        render: Arc::new(move |cx| {
            let BlockId::Custom(id) = cx.block_id else {
                return gpui::Empty.into_any_element();
            };
            let editor = editor.clone();
            let rem = cx.window.rem_size();
            let label_size = TextSize::Default
                .rems(cx.app)
                .to_pixels(rem)
                .min(cx.editor_style.text.font_size.to_pixels(rem));
            // Replacement blocks are remeasured during prepaint. A UI-scaled
            // button can occupy two rows when editor text is smaller.
            ButtonLike::new(cx.block_id)
                .debug_selector(move || {
                    match side {
                        SplitSide::Left => "split-context-fold-left",
                        SplitSide::Right => "split-context-fold-right",
                    }
                    .into()
                })
                .style(ButtonStyle::Subtle)
                .size(ButtonSize::None)
                .height(cx.line_height.into())
                .aria_label(label.clone())
                .child(
                    Label::new(label.clone())
                        .size(LabelSize::Custom(gpui::rems(label_size / rem)))
                        .line_height_style(LineHeightStyle::UiLabel),
                )
                .tab_index(0isize)
                .on_click(move |_, window, cx| {
                    editor
                        .update(cx, |editor, cx| {
                            editor.reveal_split_context_pair(side, id, cx);
                            let pane = match side {
                                SplitSide::Left => editor.lhs_editor(),
                                SplitSide::Right => Some(editor.rhs_editor()),
                            };
                            if let Some(pane) = pane {
                                pane.focus_handle(cx).focus(window, cx);
                            }
                        })
                        .ok();
                })
                .into_any_element()
        }),
    }
}
