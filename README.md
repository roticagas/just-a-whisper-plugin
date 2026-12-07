<p align="center">
  <img src="src/main/resources/META-INF/pluginIcon.svg" alt="Just A Whisper logo" width="80" height="80" />
</p>

<h1 align="center">Just A Whisper</h1>

<p align="center">
  <strong>Speak or type short notes while reading code — without touching your source files or your team's Git history.</strong>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-59A869.svg" alt="MIT License" /></a>
  <img src="https://img.shields.io/badge/JetBrains%20IDE-2025.2%20--%202026.3-blue.svg" alt="JetBrains IDE 2025.2 - 2026.3" />
</p>

---

**Just A Whisper** is a lightweight note-taking and code-reading companion for JetBrains IDEs. Leave quick voice or typed notes anchored directly to lines or code blocks as you explore a codebase. Your notes stay strictly local, follow lines across edits and Git commits, and live in a clean timeline alongside automatic breadcrumbs from **Find Usages** and **Find in Files**.

## Screenshots

### Inline Inlay & Gutter Marker
Notes appear right next to the anchored line without modifying your source file:

![Inline inlay and gutter marker](docs/images/inlay.jpg)

### Popup Composer (Voice & Keyboard)
Press `Ctrl+Alt+Shift+W` (`Cmd+Option+Shift+W` on macOS) to whisper or type a note at the cursor or selection:

![Popup composer](docs/images/composer.jpg)

### Timeline & Automatic Breadcrumbs
Review your notes alongside automatic reading breadcrumbs (`Arrived from ...`) in the **Just A Whisper** tool window:

![Just A Whisper timeline](docs/images/timeline.png)

## Features

- **Voice & Keyboard Capture** — Whisper a note aloud (powered by local `whisper.cpp`) or type it quickly in a non-intrusive popup composer.
- **Git-Aware Line & Block Anchoring** — Anchor notes to a single line (`point`), a selected range (`block`), or keep them standalone (`floating`). Anchors track your code across local edits and Git commits.
- **Zero Impact on Source & Git** — Notes are stored locally in `.whisper/whispers.jsonl` and excluded via `.git/info/exclude`, never modifying your source files, `.gitignore`, or commit history.
- **Automatic Reading Breadcrumbs** — Automatically records navigation milestones from **Find Usages** and **Find in Files** in the **Just A Whisper** tool window so you never lose your train of thought.
- **Markdown & Attachments** — Format notes with inline code, fenced code blocks, lists, and links, or attach images stored locally under `.whisper/attachments/`.
- **AI-Agent Friendly** — Uses an open, append-only JSON Lines format ([`docs/whisper-format.md`](docs/whisper-format.md)). Run **Tools → Copy Whisper Instructions for AI** to let coding assistants (e.g., Claude Code, Codex, Gemini) append anchored review notes straight into your IDE timeline.

## Quick Start

| Action | Shortcut / Menu |
| --- | --- |
| **Whisper…** (anchor note to cursor or selection) | `Ctrl+Alt+Shift+W` (Windows/Linux) / `Cmd+Option+Shift+W` (macOS) or Editor Right-Click → **Whisper…** |
| **Open Timeline** | Right sidebar → **Just A Whisper** tool window |
| **New Floating Whisper** | Inside the **Just A Whisper** tool window |
| **Copy Whisper Instructions for AI** | **Tools → Copy Whisper Instructions for AI** |

## Supported IDEs

Compatible with JetBrains IDEs based on IntelliJ Platform **2025.2 – 2026.3** (IntelliJ IDEA, PyCharm, WebStorm, GoLand, Rider, CLion, PhpStorm, Android Studio, etc.) with the bundled **Git** (`Git4Idea`) plugin enabled.

## Installation

### From JetBrains Marketplace
1. Open **Settings / Preferences → Plugins → Marketplace**.
2. Search for **Just A Whisper** and click **Install**.

### From Disk
1. Download the plugin archive (`just-a-whisper-<version>.zip`).
2. Open **Settings / Preferences → Plugins → ⚙️ → Install Plugin from Disk…** and select the `.zip` file.

## Storage Format

All notes live in `.whisper/whispers.jsonl` relative to your project root (one JSON object per line). See [`docs/whisper-format.md`](docs/whisper-format.md) for the full v1 schema specification and AI writing rules.

## Building from Source

Requires **JDK 21**.

```bash
# Run unit tests
./gradlew test

# Launch a sandboxed IDE with the plugin installed
./gradlew runIde

# Build the distributable plugin archive (build/distributions/just-a-whisper-*.zip)
./gradlew buildPlugin
```

## License

This project is licensed under the [MIT License](LICENSE).
