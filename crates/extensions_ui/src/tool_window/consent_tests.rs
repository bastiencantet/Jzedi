use super::{PluginOrigin, trusted};
use gpui::TestAppContext;
use project::{
    Project,
    trusted_worktrees::{self, PathTrust, TrustedWorktrees},
};
use serde_json::json;
use util::path;
use workspace::MultiWorkspace;

#[gpui::test]
async fn plugin_origin_rejects_revocation_and_workspace_switch(cx: &mut TestAppContext) {
    cx.update(|cx| {
        let settings = settings::SettingsStore::test(cx);
        cx.set_global(settings);
        cx.set_global(db::AppDatabase::test_new());
        theme_settings::init(theme::LoadThemes::JustBase, cx);
        trusted_worktrees::init(Default::default(), cx);
    });
    let fs = fs::FakeFs::new(cx.executor());
    fs.insert_tree(path!("/first"), json!({"file.ts": ""}))
        .await;
    fs.insert_tree(path!("/second"), json!({"file.ts": ""}))
        .await;
    let first = Project::test(fs.clone(), [path!("/first").as_ref()], cx).await;
    let second = Project::test(fs, [path!("/second").as_ref()], cx).await;

    let (store, root) = cx.update(|cx| {
        let project = first.read(cx);
        let worktree = project.visible_worktrees(cx).next().unwrap();
        let root = worktree.read(cx).id();
        let store = project.worktree_store();
        TrustedWorktrees::try_get_global(cx)
            .unwrap()
            .update(cx, |trust, cx| {
                trust.trust(
                    &store,
                    [PathTrust::Worktree(root)].into_iter().collect(),
                    cx,
                );
            });
        assert!(trusted(first.read(cx), cx));
        (store, root)
    });

    let window = cx.add_window(|window, cx| MultiWorkspace::test_new(first, window, cx));
    cx.run_until_parked();
    let (original, origin) = window
        .read_with(cx, |multi, cx| {
            let original = multi.workspace().clone();
            let origin = std::rc::Rc::new(PluginOrigin::capture(original.read(cx), cx));
            (original, origin)
        })
        .unwrap();

    let check = |cx: &mut TestAppContext| {
        let owner = original.downgrade();
        let origin = origin.clone();
        window
            .update(cx, |_, window, cx| {
                window.spawn(cx, async move |cx| origin.check(&owner, cx))
            })
            .unwrap()
    };
    check(cx).await.unwrap();

    let other = window
        .update(cx, |multi, window, cx| {
            multi.test_add_workspace(second, window, cx)
        })
        .unwrap();
    assert_ne!(other, original);
    let error = check(cx).await.unwrap_err();
    assert_eq!(error.to_string(), "The visible workspace changed");

    window
        .update(cx, |multi, window, cx| {
            multi.activate(original.clone(), None, window, cx);
        })
        .unwrap();
    check(cx).await.unwrap();
    cx.update(|cx| {
        TrustedWorktrees::try_get_global(cx)
            .unwrap()
            .update(cx, |trust, cx| {
                trust.restrict(
                    store.downgrade(),
                    [PathTrust::Worktree(root)].into_iter().collect(),
                    cx,
                );
            });
    });
    let error = check(cx).await.unwrap_err();
    assert_eq!(error.to_string(), "Java requires a trusted local project");
}
