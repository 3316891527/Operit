# <img src="app/src/main/assets/logo.svg" width="40" height="40" align="absmiddle" alt=""> Operit Kong

[Download APK](https://github.com/3316891527/Operit-Kong-patch/releases/latest/download/app-kong.apk) · [Releases](https://github.com/3316891527/Operit-Kong-patch/releases) · [简体中文](README.zh-CN.md)

Operit Kong is an open-source AI chat app for Android. Connect a model of your choice to ask questions, read documents, write, or chat with characters. When a conversation calls for research or changes to a project, you can run tools, attach a workspace, or delegate parts of the task to subagents and review the results in the same chat.

[Quick start](#quick-start) · [Features](#features) · [Data and permissions](#data-and-permissions) · [Documentation and contributing](#documentation-and-contributing)

## Quick start

1. Download `app-kong.apk` and install it on a 64-bit ARM device (`arm64-v8a`) running Android 8.0 (API 26) or later.
2. Open **Settings → Model and parameter settings** and add a model configuration. For a cloud service, pick a provider, enter its endpoint and API key as needed, and select a model. You can also configure MNN or llama.cpp with local model files.
3. Start a chat, select your model, and send your first message. Standard permissions are sufficient for text chat. Grant additional access when you use the microphone, open files, or automate device actions.

### Upgrades and migration

Install the full APK with the same signature to upgrade an existing official Kong installation. Use the full APK when moving between base versions as well. To move from upstream Operit, export a backup there, then install Kong, import the backup, and check the results. Kong and upstream Operit can be installed side by side.

The **Beta Program** under **Settings → About** lets you include patch releases with a `+N` suffix in the in-app update check. Releases provide the full APK and, where available, an incremental package for a specific earlier version. [Installation, upgrade, and migration notes (Chinese)](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## Features

### Multimodal chat and voice

Bring images, audio, video, documents, and workspace files into a conversation. You can attach a photo of your notes and ask about a passage, or go through a document with the model one section at a time. Attachment handling depends on your model and configuration. Replies support Markdown, including code blocks, tables, and supported Mermaid diagrams.

Organize chats in folders or by character, archive old conversations, and branch from a message to explore a different line of thought. Long conversations can be summarized according to your model settings. While a reply is running, queue the next message with its attachments, or use **Steer turn** to add instructions when the current turn can accept them.

Dictate text, record a playable voice message, or start a voice call inside the chat. Speech recognition and text-to-speech can use local or online services. Wake-word detection is configured separately. With Android's overlay permission, you can also open a floating chat window while using another app.

### Cloud and local models

Connect to OpenAI Chat Completions, OpenAI Responses, Anthropic Claude, Google Gemini, or compatible endpoints. Group configurations, test connections, and set up a pool of API keys for a configuration.

Run models on the device with MNN or load GGUF models with llama.cpp. Kong can also connect to an existing Ollama or LM Studio service. On-device inference needs storage for the model files and enough memory to run them.

Assign suitable models to chat, summarization, and memory retrieval. Subagents have a separate model pool. The usage dashboard shows token counts, time to first token, and costs based on configured rates, with views by model, configuration, and individual request.

### Characters, group chats, and long-term memory

Character cards let you set prompts, avatars, speaking behavior, and model settings, and bind a memory space and extensions. Import and export Tavern cards in JSON or PNG format, or bring several characters into a group chat. You can keep separate character setups for an everyday assistant, language practice, and interactive stories.

Organize long-term memories into spaces, such as one for everyday chats and another for a long-running project. Browse memories in a list or graph, search and edit entries and their relationships, and import documents as reference material. Once a memory space is bound to a character, later conversations can retrieve relevant memories from it.

### Subagent collaboration

Give subagents their own instructions and model options. The lead agent can break up a task, choose how much context to pass to each subagent, and put their reports together. For example, one subagent can read the requirements while another checks project files, with the lead agent combining their findings.

Open the task tree from the chat to see parent and child tasks, progress, tool activity, reports, and separate subagent conversations. Add instructions or stop work in progress. You can also pick up a task from its saved record. Configure subagents and their models under **Model and parameter settings**.

### Native in-chat forms and A2UI

Kong includes A2UI for interactive messages. A model can create native cards in the chat to collect input through forms or present data in tables, charts, and progress indicators. A study plan can start with one form for subjects and daily study time. When you submit it, the waiting task can continue with your answers. Running tasks can also update the data shown on their cards. [A2UI components and examples (Chinese)](docs/agent/a2ui.md#常用控件显示)

### Workspaces, files, and the Ubuntu terminal

The workbench brings together project workspaces, file browsing, the editor, terminals, and browser sessions. Open an existing directory or start with a template such as Web or Python. Preview web pages, Markdown, tables, and SQLite schemas, and edit code with syntax highlighting.

Bind a chat to a project to bring its files into the conversation. **File changes** can show Git diffs for the workspace, and **Conversation outputs** shows file operations the app has recorded for the chat. Filter by path, review changes one hunk at a time, and open a file to keep editing. [Workspace change review (Chinese)](docs/doc-src/dev-core/workspace-changes.md)

Install the Ubuntu user-space environment when you need command-line tools such as Git, Python, or Node.js, or use SSH to work in a remote environment. The terminal supports multiple sessions. Long-running commands have task IDs for checking their output or cancelling them.

### Built-in tools, the browser, and Android automation

Built-in tools can search for information, read web pages, and work with files and media. You can see tool calls and results in the conversation. Browse independently in the built-in browser or authorize browser tools to read pages, click, type, and scroll.

Kong offers standard, administrator, and root permission modes. Administrator mode can use the accessibility service and Shizuku according to the permissions you grant to each. On a supported setup, PhoneAgent can use visible screen controls to carry out a task, and you can take over when needed. [AI tool permissions (Chinese)](docs/doc-src/feature-protocol/tool_permissions.md)

### Theme Studio

Preview the chat, navigation, and common controls in light and dark mode as you adjust colors, fonts, bubbles, and backgrounds. You can also edit JSON and JavaScript source to add assets and styles that respond to the current appearance mode. Save themes per character and share complete projects as `.oktheme` files. [Theme authoring guide (Chinese)](docs/doc-src/feature-protocol/theme_authoring_guide.md)

### Extensions, workflows, and external access

Browse and manage plugins, ToolPkg packages, Skills, and MCP in the extension market. A ToolPkg package can provide tools, interfaces, model providers, or runtime extensions. MCP connects to local or remote tool servers. Install and configure the extensions you need and enable them for a chat or character. [ToolPkg developer documentation](plugins/docs/toolpkg_developer_documentation/index.md) · [Script development guide](docs/SCRIPT_DEV_GUIDE.md)

Visual workflows combine triggers, data processing, and tool calls into repeatable tasks. Run them manually or on a schedule, or connect them to Tasker and Android Intent. For access from another device, you can manage Web Chat and the HTTP API from the app terminal. [Intent triggers (Chinese)](docs/doc-src/feature-protocol/workflow_intent_trigger.md) · [Web Chat and HTTP access (Chinese)](docs/doc-src/feature-protocol/web_chat_cli.md)

## Data and permissions

Chats, characters, memories, and model configurations are stored on your device. When you use a cloud model, the app sends the conversation content and attachments needed for the request to the provider you configured. Extensions, search, online speech services, and image generation connect to their respective services when configured to do so. Web Chat uses a Bearer token to sign in over your local network.

Set conversation tools to allow, ask every time, or block, with exceptions for individual tools. Android manages grants for device capabilities such as the microphone, storage, and accessibility services.

Use the app's backup and restore settings to manage your data. Export chats to formats such as Markdown and HTML for reading or sharing. Choose native JSON chat export to preserve the conversation and its subagent task tree. Use a file snapshot to move assets such as images and fonts that are in use. [Data migration notes (Chinese)](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## Documentation and contributing

Build the Android app from this repository, report issues, or submit changes. The target branch for development pull requests is `dev`. [Android build guide (Chinese)](docs/doc-src/dev-core/BUILDING.md) · [Contribution guide (Chinese)](docs/doc-src/dev-core/CONTRIBUTING.md) · [Issues](https://github.com/3316891527/Operit/issues)

The releases repository hosts Kong APKs and version history. The resources repository hosts optional files for features such as Ubuntu and offline speech. [Kong releases](https://github.com/3316891527/Operit-Kong-patch/releases) · [Kong offline resources](https://github.com/3316891527/Operit-Kong-resources/releases)

The release notes detail feature and behavior changes. The update documentation covers Kong's release channels and incremental update protocol. [2.0.0 release notes (Chinese)](ci/distribution/updates/releases/2.0.0.md) · [Release and update protocol (Chinese)](ci/distribution/updates/README.md)

## Credits and license

Operit Kong builds on the Android version of Operit and has its own releases. Thanks to everyone who contributes code, documentation, or feedback to Operit and Kong. [Upstream Operit project](https://github.com/AAswordman/Operit)

The main code is licensed under the GNU LGPL v3. See the individual license notices for tools, examples, and third-party components. [LICENSE](LICENSE)
