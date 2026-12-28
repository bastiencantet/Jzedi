> [!IMPORTANT]
> Remove this line to confirm you've reviewed this PR before submitting.

# Jzedi IDE

Jzedi uses [PotPourri](https://github.com/bastiencantet/PotPourri) for IntelliJ theme imports and experimental plugin actions. Cargo builds the source snapshot included in `vendor/potpourri`. See the [integration guide](docs/intellij-bridge.md) for runtime requirements and limitations.

Jzedi is a macOS development fork of Zed with IntelliJ-style tool window strips, native run and debug controls, and the light and dark Islands palettes from IntelliJ Community. The original Jzedi palettes remain available in the theme picker. The editor uses Zed's extension host and catalog. New installations store preferences in `~/.config/jzedi`. On macOS, existing Atelier settings and application data are reused when the corresponding Jzedi directory is absent.

[Download Jzedi 0.1.33 (build 67) for Apple Silicon](https://github.com/bastiencantet/Jzedi/releases/download/v0.1.33/Jzedi-macOS-arm64-0.1.33.zip) · [Release notes](https://github.com/bastiencantet/Jzedi/releases/tag/v0.1.33)

This development build is ad-hoc signed and has not been notarized by Apple. Jzedi is an independent fork of [Zed](https://github.com/zed-industries/zed) and is unaffiliated with JetBrains. It uses selected IntelliJ Community assets. See the license notices under `assets/`.

## Git Log and Changes

Open **Git → Show Git Log** with the branch icon at the bottom of the left tool window strip. With the JetBrains keymap, use **⌘9** for history and **⌘0** for Commit. Both can stay open while you edit. Select a commit to inspect its changed files. Advanced operations and filters require a trusted local repository.

![Jzedi 0.1.33 on macOS with Git Log, branches and changed files](https://github.com/bastiencantet/Jzedi/releases/download/v0.1.33/Jzedi-0.1.33-Git-Log.png)

![Jzedi 0.1.33 in Islands Light with a split diff](https://github.com/bastiencantet/Jzedi/releases/download/v0.1.33/Jzedi-0.1.33-Diff.png)

Use **Tools → Import IDE Profile…** to import selected editor preferences on an existing installation. New installations offer this automatically when supported profiles are detected.

Use **Git → Worktrees** to create or switch checkouts. Local worktrees appear separately in recent projects. The packaged Apple Silicon app checks GitHub at startup and hourly. Choose **Settings → General → Auto Update → Update Channel**. Stable is the default. Beta includes newer pre-releases. Returning to Stable waits for a newer stable build without downgrading. Use **Jzedi → Check for Updates** to check manually or set `"auto_update": false` to disable periodic checks. Versions before 0.1.10 require a manual download.

ChatGPT account access is opt-in for each Jzedi session. In the ChatGPT provider settings, choose **Use Saved Account** to request access to the saved account or **Sign In** to start a new login. Opening Jzedi or browsing the provider settings does not request the saved ChatGPT account.

See the [Jzedi roadmap](ROADMAP.md) for milestones and acceptance criteria.

For coordinated development, use [one shared validation batch](docs/batched-validation.md) across worktrees.

To build and launch the development binary from a single checkout, run

```sh
cargo build --locked -p zed --bin jzedi
target/debug/jzedi /path/to/project
```

On macOS, `script/install-jzedi-mac` installs the development launcher in `~/Applications/Jzedi.app`. Keep the checkout and its debug binary on disk. The launcher follows the rebuilt binary. In the workspace, use the tool window strips to open Project, Terminal, Git and Debug. Use **Choose Task** to select a workspace task. The toolbar shows the last task you launched, and the play button reruns it. Search Everywhere starts with recently visited files and accepts file, symbol, and action queries.

With the JetBrains keymap, use `Shift` twice to search across all categories.

| Search tab | macOS | Linux and Windows |
| --- | --- | --- |
| Files | `Cmd+Shift+O` | `Ctrl+Shift+N` |
| Symbols | `Cmd+Alt+O` | `Ctrl+Alt+Shift+N` |
| Actions | `Cmd+Shift+A` | `Ctrl+Shift+A` |

Choose **jest package tests** or **vitest package tests** from the task picker to run the full suite in the detected JavaScript or TypeScript package. Try the [Node smoke project](tooling/jzedi-smoke/README.md) to check navigation and task execution.

The Project header can reveal the active file, collapse directories, and toggle hidden and Git-ignored entries. The editor footer follows the active file and symbol. Use **Refactor This…** from the Refactor menu to see the operations currently available for the selection. Task consoles show their run status and offer a rerun button.

Open the extension manager to install Zed extensions. Java support uses the Zed Java extension, Eclipse JDT LS and the Java debug adapter.

To import supported UI colors from an IntelliJ theme JAR, write the generated JSON to the local themes directory. Pass one optional `--scheme` XML file per theme to import editor colors.

```sh
mkdir -p ~/.config/jzedi/themes
script/import-intellij-theme /path/to/theme.jar > ~/.config/jzedi/themes/imported.json
```

Run IntelliJ inspections from the integrated terminal with an installation containing the desired plugin. The helper invokes IntelliJ's own headless inspector and prints file and line locations. Plugins that require Swing tool windows still require their host UI.

```sh
export INTELLIJ_INSPECTOR="/Applications/IntelliJ IDEA.app/Contents/bin/inspect.sh"
script/intellij-inspect /path/to/project /path/to/profile.xml
```

## Upstream Zed


[![Zed](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/zed-industries/zed/main/assets/badge/v0.json)](https://zed.dev)
[![CI](https://github.com/zed-industries/zed/actions/workflows/run_tests.yml/badge.svg)](https://github.com/zed-industries/zed/actions/workflows/run_tests.yml)

Welcome to Zed, a high-performance, multiplayer code editor from the creators of [Atom](https://github.com/atom/atom) and [Tree-sitter](https://github.com/tree-sitter/tree-sitter).

---

### Installation

On macOS, Linux, and Windows you can [download Zed directly](https://zed.dev/download) or install Zed via your local package manager ([macOS](https://zed.dev/docs/installation#macos)/[Linux](https://zed.dev/docs/linux#installing-via-a-package-manager)/[Windows](https://zed.dev/docs/windows#package-managers)).

Other platforms are not yet available:

- Web ([tracking discussion](https://github.com/zed-industries/zed/discussions/26195))

### Developing Zed

- [Building Zed for macOS](./docs/src/development/macos.md)
- [Building Zed for Linux](./docs/src/development/linux.md)
- [Building Zed for Windows](./docs/src/development/windows.md)

### Contributing

See [CONTRIBUTING.md](./CONTRIBUTING.md) for ways you can contribute to Zed.

Also... we're hiring! Check out our [jobs](https://zed.dev/jobs) page for open roles.

### Licensing

Zed source code is licensed primarily under GPL-3.0-or-later, with Apache-2.0 components where marked.

License information for third party dependencies must be correctly provided for CI to pass.

We use [`cargo-about`](https://github.com/EmbarkStudios/cargo-about) to automatically comply with open source licenses. If CI is failing, check the following:

- Is it showing a `no license specified` error for a crate you've created? If so, add `publish = false` under `[package]` in your crate's Cargo.toml.
- Is the error `failed to satisfy license requirements` for a dependency? If so, first determine what license the project has and whether this system is sufficient to comply with this license's requirements. If you're unsure, ask a lawyer. Once you've verified that this system is acceptable add the license's SPDX identifier to the `accepted` array in `script/licenses/zed-licenses.toml`.
- Is `cargo-about` unable to find the license for a dependency? If so, add a clarification field at the end of `script/licenses/zed-licenses.toml`, as specified in the [cargo-about book](https://embarkstudios.github.io/cargo-about/cli/generate/config.html#crate-configuration).

## Sponsorship

Zed is developed by **Zed Industries, Inc.**, a for-profit company.

If you’d like to financially support the project, you can do so via GitHub Sponsors.
Sponsorships go directly to Zed Industries and are used as general company revenue.
There are no perks or entitlements associated with sponsorship.
