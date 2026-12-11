# Operit Kong

[Download APK](https://github.com/3316891527/Operit-Kong-patch/releases/latest/download/app-kong.apk) · [Releases](https://github.com/3316891527/Operit-Kong-patch/releases) · [简体中文](README.zh-CN.md)

Operit Kong is an open-source AI workspace for Android. Delegate parts of a task to subagents, fill in forms in chat, and review the files a conversation changes. Kong has its own Android releases and update channel.

## What you can do in Kong

### Work with subagents

Set up subagents with their own instructions and model options. The lead agent can assign tasks, choose how much conversation context each subagent receives, and collect reports. Open the task tree to review progress, tool activity, and child conversations. You can add instructions, stop a task, or resume earlier work.

While a reply is running, queue the next message with its attachments. Use **Steer turn** to add instructions to a running turn when it can accept them.

### Fill in forms inside a chat

Native A2UI cards can show forms, choices, tables, charts, and progress. When a task is waiting on a form, submit your answers directly from the chat. A running task can update a card as its data changes.

### Work on files and projects from your phone

The workspace brings together file browsing, editing, terminals, and browser sessions. Bind a chat to a project to review file changes and diffs. Preview Markdown with anchors and collapsible sections, Mermaid diagrams for supported syntax, CSV and TSV tables, SQLite schema, fonts, and `.oktheme` bundles. A long-running terminal command can be queried or cancelled by its task ID.

### Design themes for your characters

Theme Studio offers live previews for chat, navigation, and common controls. Adjust colors, typography, backgrounds, and component styles in the designer or work in JSON and JavaScript. Save themes per character and share a complete project as a `.oktheme` bundle. [Theme authoring guide](docs/doc-src/feature-protocol/theme_authoring_guide.md)

### Manage models, usage, and memories

Assign models to tasks such as chat and summarization, and use the usage dashboard to review token counts, costs, and time to first token for individual requests. Organize memories and their relationships in separate spaces. The native JSON chat export can preserve conversations together with their subagent task trees.

## Install and update

1. Install `app-kong.apk` on a 64-bit ARM device (`arm64-v8a`) running Android 8.0 or later.
2. Open **Model and parameter settings** and add a model. You can connect to a cloud provider or compatible endpoint, or set up local inference with MNN or GGUF models.
3. Grant permissions as needed for the tools you use. The app offers standard, administrator, and root permission modes.

If you already use an official Kong release, install the full APK to upgrade in place. When moving from upstream Operit, export a backup in Operit, then import and verify it in Kong. The **Beta Program** under **Settings → About** controls whether in-app update checks include `+N` patch releases. [Installation and migration notes](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## Build and contribute

- Build the Android app from this repository. [Build guide](docs/doc-src/dev-core/BUILDING.md)
- Report issues here and send development PRs to `dev`. [Issues](https://github.com/3316891527/Operit/issues) · [Contribution guide](docs/doc-src/dev-core/CONTRIBUTING.md)
- Develop extensions for Kong. [ToolPkg format](docs/TOOLPKG_FORMAT_GUIDE.md) · [Script development](docs/SCRIPT_DEV_GUIDE.md)
- See the changes included in the Kong 2.0.0 release. [2.0.0 release notes](ci/distribution/updates/releases/2.0.0.md)

## Credits and license

Kong builds on Operit for Android. Thanks to the upstream developers and everyone who has contributed to Operit and Kong. [Upstream Operit project](https://github.com/AAswordman/Operit)

The main code is licensed under GNU LGPL v3. Tools, examples, and third-party components may carry their own licenses. [LICENSE](LICENSE)
