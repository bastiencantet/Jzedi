//! Opt-in visual QA for the real, network-isolated Marketplace install path.
use std::{
    cell::Cell,
    rc::Rc,
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    },
};

use anyhow::{Context as _, Result, ensure};
use http_client::{FakeHttpClient, HttpClient};

use super::*;

const LISTING_ID: usize = 987_654_321;

#[derive(Clone, Copy, PartialEq, Eq)]
enum PaintedInstall {
    Ready,
    Focused,
    Pending,
}

pub(super) struct InstallCaptureState {
    client: Arc<dyn HttpClient>,
    requests: Arc<AtomicUsize>,
    focus: FocusHandle,
    painted: Rc<Cell<Option<PaintedInstall>>>,
}

impl InstallCaptureState {
    fn new(cx: &App) -> Self {
        let requests = Arc::new(AtomicUsize::new(0));
        let client = FakeHttpClient::create({
            let requests = requests.clone();
            move |request| {
                let is_install = request.uri().path() == "/api/plugins/987654321/updates";
                if is_install {
                    requests.fetch_add(1, Ordering::SeqCst);
                }
                async move {
                    ensure!(is_install, "Unrecognized Marketplace QA request");
                    // Retain the release metadata request. No bytes reach the install pipeline.
                    std::future::pending().await
                }
            }
        });
        Self {
            client,
            requests,
            focus: cx.focus_handle().tab_index(0).tab_stop(true),
            painted: Rc::new(Cell::new(None)),
        }
    }

    pub(super) fn client_for(&self, operation: &Operation) -> Option<Arc<dyn HttpClient>> {
        matches!(operation, Operation::Install(item) if item.id == LISTING_ID)
            .then(|| self.client.clone())
    }

    pub(super) fn track(
        &self,
        id: usize,
        action: Div,
        button: Button,
        detail_pane: bool,
        busy: bool,
    ) -> Div {
        if id != LISTING_ID {
            return action.child(button);
        }
        let painted = self.painted.clone();
        let focus = self.focus.clone();
        action
            .child(button.when(!busy, |button| button.track_focus(&focus)))
            .on_children_prepainted(move |children, window, _| {
                let phase = children
                    .first()
                    .filter(|bounds| {
                        detail_pane && bounds.size.width > px(0.) && bounds.size.height > px(0.)
                    })
                    .map(|_| {
                        if busy {
                            PaintedInstall::Pending
                        } else if focus.is_focused(window) && window.last_input_was_keyboard() {
                            PaintedInstall::Focused
                        } else {
                            PaintedInstall::Ready
                        }
                    });
                painted.set(phase);
            })
    }
}

pub struct MarketplaceInstallPreview {
    store: Entity<Store>,
}

impl MarketplaceInstallPreview {
    pub fn mount(
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Workspace>,
    ) -> Option<Self> {
        if workspace.has_active_modal(window, cx) {
            return None;
        }
        let owner = cx.weak_entity();
        workspace.toggle_modal(window, cx, move |window, cx| {
            let mut store = Store::new(owner, Tab::Marketplace, window, cx);
            store.qa_install = Some(InstallCaptureState::new(cx));
            store.expanded = Some(LISTING_ID);
            store.results = Page {
                total: 1,
                plugins: vec![listing()],
            };
            store
        });
        Some(Self {
            store: workspace.active_modal::<Store>(cx)?,
        })
    }

    pub fn focus(&self, window: &mut Window, cx: &mut App) -> Result<bool> {
        let state = self
            .store
            .read(cx)
            .qa_install
            .as_ref()
            .context("Missing Marketplace QA state")?;
        match state.painted.get() {
            Some(PaintedInstall::Focused) => Ok(true),
            Some(PaintedInstall::Ready) => {
                let focus = state.focus.clone();
                // This goes only through this GPUI window, never through AppKit or Quartz input.
                send_key(window, cx, "f24")?;
                window.focus(&focus, cx);
                Ok(false)
            }
            _ => Ok(false),
        }
    }

    pub fn activate(&self, window: &mut Window, cx: &mut App) -> Result<()> {
        let state = self
            .store
            .read(cx)
            .qa_install
            .as_ref()
            .context("Missing Marketplace QA state")?;
        ensure!(
            state.painted.get() == Some(PaintedInstall::Focused)
                && state.focus.is_focused(window)
                && window.last_input_was_keyboard()
                && state.requests.load(Ordering::SeqCst) == 0,
            "Marketplace QA Install lost focus before activation"
        );
        // Release the entity borrow before dispatch: the real Install listener updates Store.
        send_key(window, cx, "enter")
    }

    pub fn pending(&self, cx: &App) -> Result<bool> {
        let store = self.store.read(cx);
        let state = store
            .qa_install
            .as_ref()
            .context("Missing Marketplace QA state")?;
        let requests = state.requests.load(Ordering::SeqCst);
        ensure!(
            requests <= 1,
            "Marketplace QA Install sent more than one release request"
        );
        Ok(requests == 1
            && store.busy == Some(LISTING_ID)
            && store.error.is_none()
            && state.painted.get() == Some(PaintedInstall::Pending))
    }
}

fn send_key(window: &mut Window, cx: &mut App, key: &str) -> Result<()> {
    let keystroke = Keystroke::parse(key)?;
    window.dispatch_event(
        PlatformInput::KeyDown(KeyDownEvent {
            keystroke: keystroke.clone(),
            is_held: false,
            prefer_character_input: false,
        }),
        cx,
    );
    window.dispatch_event(PlatformInput::KeyUp(KeyUpEvent { keystroke }), cx);
    Ok(())
}

fn listing() -> Listing {
    Listing {
        id: LISTING_ID,
        name: "Inventory Tools — Marketplace QA fixture".into(),
        vendor: Some(super::market::Vendor { name: "Local QA Publisher".into() }),
        preview: Some("Fixture details for reviewing local inventories. The example uses no archives or installed plugins.".into()),
        downloads: Some(120),
        rating: Some(4.5),
        pricing: Some("FREE".into()),
        tags: vec!["Development".into(), "Inventory".into()],
    }
}
