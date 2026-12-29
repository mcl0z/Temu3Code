<div align="center">

<img src="docs/screenshots/hero-banner.png" alt="Temu3Code Banner" width="100%" />

<br /><br />

**English** · [简体中文](README.zh-CN.md)

[![Latest Release](https://img.shields.io/github/v/release/mcl0z/Temu3Code?include_prereleases&label=Release&color=2e7d32)](https://github.com/mcl0z/Temu3Code/releases)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3ddc84?logo=android&logoColor=white)
![Windows x64 and ARM64](https://img.shields.io/badge/Windows-x64%20%7C%20ARM64-0078d4?logo=windows&logoColor=white)
![Kotlin · Compose](https://img.shields.io/badge/Compose-Multiplatform-7f52ff?logo=kotlin&logoColor=white)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)

**[Download Latest (Android APK / Windows .zip & .msi)](https://github.com/mcl0z/Temu3Code/releases)** · [Screenshots](#screenshots) · [Highlights](#highlights) · [Quick Start](#quick-start) · [Build from Source](#build-from-source) · [Project Layout](#project-layout)

</div>

---

**Temu3Code** is an independent, dual-platform (**Android & Windows Desktop**) native client for [T3 Code](https://github.com/pingdotgg/t3code), built with Kotlin and Compose Multiplatform. Connect over an SSH tunnel, direct LAN pairing, or T3 Connect to monitor multi-provider AI agents, approve sensitive actions, orchestrate subagents, and manage per-turn deliverables from mobile or desktop.

- **Side-by-Side Coexistence**: Ships with its own Android application ID (`com.mcl0z.temu3code`), Windows MSI `upgradeUuid`, and isolated desktop config directories so it runs cleanly alongside upstream Trefoil.
- **Shared Compose UI**: Android and Desktop share the core Compose UI, protocol stack, and session runtime, landing new features on both platforms together.

---

## Screenshots

### Desktop Workspace (Windows / Wide Window)

<div align="center">
  <img src="docs/screenshots/desktop-workspace.png" alt="Temu3Code Desktop Workspace" width="100%" />
  <br />
  <sub>Navigation rail and multi-provider thread list alongside the main conversation pane with turn deliverables tray, collapsed subagent summary, docked todo bar, and top-bar artifact library entry</sub>
</div>

<br />

### Android Mobile

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-threads.png" width="260" alt="Multi-provider thread list" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-artifacts.png" width="260" alt="Turn deliverables tray" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-orchestration.png" width="260" alt="Subagent group and todo bar" /></td>
  </tr>
  <tr>
    <td align="center"><sub><b>Unified Thread List & Custom Icons</b><br/>Grouped by Needs you, Working, and Recent</sub></td>
    <td align="center"><sub><b>Deliverables Tray & Library</b><br/>One-tap APK install, type badges, and live transfer progress</sub></td>
    <td align="center"><sub><b>Subagent Folding & Docked Todo Bar</b><br/>Overlapping avatar summary and 3-state expandable checklist</sub></td>
  </tr>
</table>
</div>

---

## Highlights

### Turn Deliverables Tray & Thread Artifact Library
- **Unified Turn Tray**: Packages, images, and documents produced in a turn are collected into one structured card with type counts, total size, and one-tap **Save all**.
- **Four-State Hero Cards**: Priority APK, attachment, and tool outputs render at the top with full lifecycle states — idle, downloading (live percentage, speed, ETA, cancel), ready (direct **Install / Open** action), and retry on failure.
- **Middle-Ellipsis Filenames & Type Badges**: Long filenames truncate in the middle (`temu3code-…1.0.0-release.apk`) to preserve version numbers and extensions, paired with color-coded badges for APK, MSI, ZIP, PDF, HTML, MD, JSON, and PNG.
- **Top-Bar Thread Artifact Library**: Browse every file across all turns from the conversation header, filter by Packages / Images / Documents, and spot older builds automatically tagged as superseded.

### Multi-Provider Orchestration & Workspace Slash Commands
- **Single-Row Subagent Folding**: Two or more subagents (whether from `subagent` tool events or orchestrator orphan subagents) automatically collapse into an overlapping-avatar summary row with accurate running / idle / completed / failed counts, expanding inline on tap.
- **Unlocked Cross-Provider Switching**: Removes stale offline-handoff provider locks when switching between Antigravity, OpenCode, Claude, Codex, and other harnesses.
- **Per-Workspace `/` Commands & Skills**: Dynamically fetches and caches workspace-scoped commands and skills by `(instanceId, cwd)` via `server.refreshProviders` across OpenCode, Claude, Codex, and Antigravity, available in both active threads and the New Thread sheet.

### Docked 3-State Todo Progress Bar & Custom Thread Icons
- **Docked 3-State Todo Bar**: Renders a compact progress pill above the composer, expands inline into a scrollable checklist on tap, and tucks away behind the composer with a downward swipe while persisting preference and avoiding overlap with elapsed-time and subagent pills.
- **Cross-Platform Custom Thread Icons**: Customize any thread via long-press, menu, or header avatar using 1–4 character gradient badges (10 palettes, squircle or circle) or cropped local images.

### Desktop Ergonomics & Full T3 Runtime
- **Desktop Shortcuts & Transfers**: Supports `Ctrl+V` / `Cmd+V` clipboard file and screenshot paste, drag-and-drop file uploads, native window and installer icons, and built-in marks for 13+ providers.
- **Complete T3 Protocol Support**: Covers `request_secret`, inline and child-thread approvals, user-input cards, streaming command output with Force Stop, Plan mode, checkpoint rollback, turn diffs, PR and Issue panels, remote Screens, and port forwarding.
- **Instant Bilingual UI & Fonts**: Switch between English and Simplified Chinese without restarting; bundles `Inter`, `JetBrains Mono`, `Comic Sans`, and `jf-openhuninn`.

---

## Quick Start

### 1. Download & Install

Grab the latest release from the [Releases page](https://github.com/mcl0z/Temu3Code/releases):

| Platform | Artifact | Notes |
|---|---|---|
| **Android (10+)** | `temu3code-*-release.apk` | Package `com.mcl0z.temu3code`; installs alongside upstream Trefoil |
| **Windows (x64 Portable)** | `Temu3Code-windows-x64-portable.zip` | Extract and run `Temu3Code.exe` with no installer required |
| **Windows (x64 Installer)** | `Temu3Code-windows-x64.msi` | Standard MSI installer with dedicated upgrade UUID |
| **Windows (ARM64 Portable)** | `Temu3Code-windows-arm64-portable.zip` | Native Windows on Arm build, no installation required |
| **Windows (ARM64 Installer)** | `Temu3Code-windows-arm64.msi` | Machine-wide installation for Windows on Arm, requires administrator rights |

### 2. Connect to Your T3 Code Host

Ensure T3 Code is running on your target machine, then connect using any of the supported transports:

- **SSH Tunnel (Recommended)**: Enter host details and credentials, verify the SSH host key fingerprint, and let Temu3Code discover and tunnel the remote T3 server with zero public port exposure.
- **Direct Pairing**: Paste a pairing URL generated by your T3 environment (HTTPS required on public hosts; private LAN IPv4 addresses can explicitly opt into HTTP per environment).
- **T3 Connect**: Enable **Settings -> Sharing & access** in T3 Code and pair once; Temu3Code automatically picks the best path across LAN, Tailscale, and relay tunnels.

### Security Model

- Android credentials are encrypted in Android Keystore and excluded from system backups; Desktop stores settings in isolated user directories (Windows `AppData/Roaming/Temu3Code`, macOS `Library/Application Support/Temu3Code`, Linux `~/.config/temu3code`).
- SSH host fingerprints are verified fail-closed on every connection; closing the client never stops remote agents, and uncertain writes are never blindly replayed on reconnect.

---

## Build from Source

Requires **JDK 21** (and **Android SDK Platform 37.0** configured via `ANDROID_HOME` or `android/local.properties` for Android builds).

> Note: Because the shared Compose UI source set is large, allocate `6g-7g` heap to the Kotlin compiler daemon (`-Dkotlin.daemon.jvm.options=-Xmx6g`) for clean full builds.

### Desktop (Windows / macOS / Linux)

```sh
cd android
# Compile check
./gradlew :desktop:compileKotlin -Dkotlin.daemon.jvm.options=-Xmx6g

# Run locally
./gradlew :desktop:run

# Package distributable or platform installer
./gradlew :desktop:createDistributable -Dkotlin.daemon.jvm.options=-Xmx6g
./gradlew :desktop:packageMsi          # Windows
./gradlew :desktop:packageDmg          # macOS
```

### Android & Unit Tests

```sh
cd android
# Run core and UI unit tests
./gradlew :core:model:test :core:ssh:test :core:protocol:test :core:session:test :app:testDebugUnitTest -Dkotlin.daemon.jvm.options=-Xmx6g

# Build release APK
./gradlew :app:assembleRelease -Dkotlin.daemon.jvm.options=-Xmx6g
```

### GitHub Actions Automated Releases

The repository includes [`.github/workflows/release-dual.yml`](.github/workflows/release-dual.yml):

- Pushing a `v*` tag builds Windows x64 on `windows-latest` and Windows ARM64 on `windows-11-arm`. Each job attaches its ZIP and MSI to the matching GitHub Release.
- Manual `workflow_dispatch` runs are also available for on-demand Android or Windows builds.

---

## Project Layout

| Path | Description |
|---|---|
| `android/core/model` | Shared domain models for messages, deliverables, and subagents |
| `android/core/protocol` | T3 Effect RPC protocol codecs and transport |
| `android/core/ssh` | SSH authentication, host discovery, command execution, and port forwarding |
| `android/core/session` | Session auth, event streaming, workspace snapshots, and dispatch |
| `android/app` | Shared Compose UI, Android entrypoint, encrypted vault, and widgets |
| `android/desktop` | Compose Desktop entrypoint, clipboard/drop attachments, icons, and local storage |
| `protocol` | Platform-independent protocol specifications and fixtures |

---

## License & Acknowledgments

- Licensed under **Apache License 2.0** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).
- Originally derived from [tajchert/trefoil](https://github.com/tajchert/trefoil) (Apache-2.0) and [Flocket](https://github.com/tajchert/flocket) (Apache-2.0).
- T3 Code protocol contracts and provider marks under [MIT License](licenses/T3-Code-MIT.txt).
- Bundled fonts: `Inter`, `JetBrains Mono`, and `jf-openhuninn` (SIL Open Font License 1.1).

<sub>Temu3Code is an independent client for T3 Code.</sub>
