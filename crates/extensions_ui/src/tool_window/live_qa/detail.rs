use super::*;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Plan {
    rows: [Row; 3],
    forbidden: Vec<String>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Row {
    prefix: String,
    without: Option<String>,
}

impl Row {
    fn matches(&self, label: &str) -> bool {
        label
            .strip_prefix("✓ ")
            .unwrap_or(label)
            .strip_prefix(self.prefix.as_str())
            .is_some_and(|suffix| {
                (suffix.is_empty() || suffix.starts_with(char::is_whitespace))
                    && self
                        .without
                        .as_deref()
                        .is_none_or(|value| !suffix.contains(value))
            })
    }
}

fn label(control: &Control) -> Option<&str> {
    match control {
        Control::Label(text) | Control::Item(text) | Control::Button { label: text, .. } => {
            Some(text)
        }
        _ => None,
    }
}

impl Plan {
    pub(super) fn validate(&self) -> bool {
        let eligible = |s: &str| {
            (1..=160).contains(&s.len()) && s.trim() == s && !s.chars().any(char::is_control)
        };
        (1..=8).contains(&self.forbidden.len())
            && self.forbidden.iter().all(|s| eligible(s))
            && self.rows.iter().enumerate().all(|(index, row)| {
                eligible(&row.prefix)
                    && row.without.as_deref().is_none_or(eligible)
                    && !self.rows[..index]
                        .iter()
                        .any(|other| other.prefix == row.prefix)
            })
    }

    fn positions(&self, controls: &[Control]) -> Result<Option<[usize; 3]>> {
        let mut positions = [None; 3];
        let details = controls
            .iter()
            .enumerate()
            .skip_while(
                |(_, c)| !matches!(c, Control::Service(row) if row.role == ServiceRole::Details),
            )
            .skip(1)
            .take_while(|(_, c)| !matches!(c, Control::Tab(_)));
        for (index, control) in details {
            let Some(text) = label(control) else { continue };
            ensure!(
                !self
                    .forbidden
                    .iter()
                    .any(|value| text.contains(value.as_str())),
                "The projected fixture details contain an unexpected value"
            );
            for (row, position) in self.rows.iter().zip(&mut positions) {
                if row.matches(text) {
                    ensure!(
                        position.replace(index).is_none(),
                        "The projected fixture details contain a duplicate row"
                    );
                }
            }
        }
        let [Some(a), Some(b), Some(c)] = positions else {
            return Ok(None);
        };
        ensure!(
            a != b && b != c && c != a,
            "The projected fixture details did not expose independent rows"
        );
        Ok(Some([a, b, c]))
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
struct Arm {
    witness: Witness,
    position: usize,
}

#[derive(Clone, Default)]
struct View {
    arm: Rc<Cell<Option<Arm>>>,
    child: Rc<Cell<Option<(Arm, usize)>>>,
    painted: Rc<Cell<Option<Arm>>>,
}

impl Global for View {}

#[derive(Default)]
pub(super) struct Probe {
    witness: Option<Witness>,
    row: usize,
    requested: bool,
}

impl Probe {
    pub(super) fn install(cx: &mut App) {
        cx.set_global(View::default());
    }

    pub(super) fn finish(cx: &mut App) {
        if cx.has_global::<View>() {
            cx.remove_global::<View>();
        }
    }

    pub(super) fn prepare_frame(
        &mut self,
        witness: Witness,
        tab: usize,
        scroll: &gpui::ScrollHandle,
        cx: &mut Context<PluginPanel>,
    ) -> Result<bool> {
        if self.witness.is_none_or(|previous| previous == witness) && tab == 0 {
            return Ok(true);
        }
        ensure!(
            self.row < 3,
            "The fixture details changed after their paint receipt"
        );
        if self.witness.take().is_some() {
            self.row = 0;
            self.requested = false;
            let view = cx.global::<View>();
            view.arm.set(None);
            let mut offset = scroll.offset();
            offset.y = px(0.);
            scroll.set_offset(offset);
            cx.notify();
        }
        Ok(false)
    }

    pub(super) fn advance(
        &mut self,
        plan: &Plan,
        controls: &[Control],
        witness: Witness,
        scroll: &gpui::ScrollHandle,
        window: &Window,
        cx: &mut Context<PluginPanel>,
    ) -> Result<bool> {
        let Some(positions) = plan.positions(controls)? else {
            return Ok(false);
        };
        let Some(&position) = positions.get(self.row) else {
            return Ok(true);
        };
        let arm = Arm { witness, position };
        self.witness = Some(witness);
        let view = cx.global::<View>();
        if view.arm.get() != Some(arm) {
            self.requested = false;
            view.child.set(None);
            view.painted.set(None);
            view.arm.set(Some(arm));
            cx.notify();
        } else if window.is_window_active() && view.painted.get() == Some(arm) {
            self.row += 1;
            return Ok(self.row == positions.len());
        } else if !self.requested
            && window.is_window_active()
            && let Some((observed, child)) = view.child.take()
            && observed == arm
        {
            self.requested = true;
            scroll.scroll_to_item(child);
            cx.notify();
        }
        Ok(false)
    }
}

/// Observe a rendered detail child after the current viewport has clipped its contents.
pub(in crate::tool_window) fn observe_row(
    element: AnyElement,
    (frame, tab, position, child): (Option<Frame>, usize, usize, usize),
    window: &Window,
    cx: &Context<PluginPanel>,
) -> AnyElement {
    let (Some(view), Some(frame), 0) = (cx.try_global::<View>(), frame, tab) else {
        return element;
    };
    let arm = Arm {
        witness: (window.window_handle().window_id(), cx.entity_id(), frame),
        position,
    };
    if view.arm.get() != Some(arm) {
        return element;
    }
    view.child.set(Some((arm, child)));
    let view = view.clone();
    gpui::div()
        .relative()
        .child(element)
        .child(
            gpui::canvas(
                |_, _, _| (),
                move |bounds, (), window, _| {
                    let clip = window.content_mask().bounds;
                    if view.arm.get() == Some(arm)
                        && window.is_window_active()
                        && bounds.size.width > px(0.)
                        && bounds.size.height > px(0.)
                        && bounds.left() >= clip.left()
                        && bounds.right() <= clip.right()
                        && bounds.top() >= clip.top()
                        && bounds.bottom() <= clip.bottom()
                    {
                        view.painted.set(Some(arm));
                    }
                },
            )
            .absolute()
            .top_0()
            .left_0()
            .size_full(),
        )
        .into_any_element()
}

#[cfg(test)]
mod tests {
    use super::{Control, Plan, ServiceRole};
    use potpourri::bridge::windows::ServiceRow;

    #[test]
    fn detail_rows_require_distinct_current_labels_and_reject_peer_values() {
        let plan: Plan = serde_json::from_value(serde_json::json!({
            "rows": [
                {"prefix": "endpoint:19100:80/tcp"},
                {"prefix": "shared : /readonly : ro"},
                {"prefix": "shared : /writable", "without": ": ro"}
            ],
            "forbidden": ["peer:19101", "/inspect-only"]
        }))
        .unwrap();
        assert!(plan.validate());
        let details = Control::Service(ServiceRow {
            role: ServiceRole::Details,
            label: String::new(),
            depth: 0,
            index: None,
            selected: false,
            expanded: false,
        });
        let mut controls = vec![
            details,
            Control::Label("endpoint:19100:80/tcp".into()),
            Control::Item("shared : /readonly : ro read only".into()),
            Control::Item("✓ shared : /writable read and write".into()),
        ];
        assert_eq!(plan.positions(&controls).unwrap(), Some([1, 2, 3]));
        controls[3] = Control::Item("shared : /writable : ro".into());
        assert_eq!(plan.positions(&controls).unwrap(), None);
        controls[3] = Control::Item("shared : /writable-extra".into());
        assert_eq!(plan.positions(&controls).unwrap(), None);
        controls[3] = Control::Item("shared : /writable".into());
        controls.push(Control::Label("peer:19101:80/tcp".into()));
        assert!(plan.positions(&controls).is_err());
        controls.pop();
        controls.push(controls[1].clone());
        assert!(plan.positions(&controls).is_err());
        controls.insert(4, Control::Tab("Other".into()));
        assert_eq!(plan.positions(&controls).unwrap(), Some([1, 2, 3]));
    }
}
