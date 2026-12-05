package com.ai.assistance.operit.core.tools.javascript

internal fun getJsOperit2ToolsDefinition(): String {
    return """
        function __operitCreateOperit2Tools(runtime) {
            var toolCall = runtime.toolCall;
            var files = globalThis.__operitCreateFileTools(toolCall);
            var net = globalThis.__operitCreateNetTools(toolCall);
            var system = globalThis.__operitCreateSystemTools(toolCall);
            var ui = globalThis.__operitCreateUiTools(toolCall);
            var chat = globalThis.__operitCreateChatTools(toolCall);
            var terminal = globalThis.__operitCreateTerminalTools(toolCall);

            function pickTools(namespace, names) {
                var result = {};
                for (var name of names) {
                    result[name] = namespace[name];
                }
                return result;
            }

            // 只将 Android 已有的文件根交给当前宿主；其他 VFS 挂载尚无对应实现。
            function androidPath(path) {
                if (typeof path !== 'string' || path.includes('\0') || path.includes('\\') ||
                    path.split('/').includes('..')) {
                    throw new TypeError('Expected an absolute Android file path');
                }
                if (path === '/sdcard' || path.startsWith('/sdcard/') ||
                    path === '/data' || path.startsWith('/data/') ||
                    path === '/storage/emulated/0' || path.startsWith('/storage/emulated/0/')) {
                    return path;
                }
                throw new Error('Unsupported Operit2 file-system path: ' + path);
            }

            function read(pathOrOptions) {
                if (typeof pathOrOptions === 'string') {
                    return files.read(androidPath(pathOrOptions));
                }
                var options = {
                    path: androidPath(pathOrOptions.path),
                    intent: pathOrOptions.intent,
                    direct_image: pathOrOptions.direct_image
                };
                return files.read(options);
            }

            function download(urlOrOptions, destination, headers) {
                if (typeof urlOrOptions === 'string') {
                    return files.download(urlOrOptions, androidPath(destination), undefined, headers);
                }
                var options = {
                    url: urlOrOptions.url,
                    visit_key: urlOrOptions.visit_key,
                    link_number: urlOrOptions.link_number,
                    image_number: urlOrOptions.image_number,
                    destination: androidPath(urlOrOptions.destination),
                    headers: urlOrOptions.headers
                };
                return files.download(options);
            }

            // 文件查询选项只携带宿主支持的字段，路径和匹配模式由位置参数决定。
            function fileSearchOptions(options, supported) {
                var params = {};
                for (var field of Object.keys(options ?? {})) {
                    var key = field.replace(/[A-Z]/g, (character) => "_" + character.toLowerCase());
                    if (supported.includes(key)) {
                        params[key] = options[field];
                    }
                }
                return params;
            }

            function http(options) {
                // 上游普通 HTTP 请求统一返回状态、文本和 Base64，两个选择字段共用该回执。
                return net.http({
                    url: options.url,
                    method: options.method,
                    headers: options.headers,
                    body: options.body,
                    connect_timeout: options.connect_timeout,
                    read_timeout: options.read_timeout,
                    follow_redirects: options.follow_redirects,
                    ignore_ssl: options.ignore_ssl
                });
            }

            function visit(urlOrParams) {
                if (typeof urlOrParams === 'string') {
                    return net.visit(urlOrParams);
                }
                return net.visit({
                    url: urlOrParams.url,
                    visit_key: urlOrParams.visit_key,
                    link_number: urlOrParams.link_number,
                    include_image_links: urlOrParams.include_image_links,
                    headers: urlOrParams.headers,
                    user_agent_preset: urlOrParams.user_agent_preset,
                    user_agent: urlOrParams.user_agent
                });
            }

            function uploadFile(options) {
                return net.uploadFile({
                    url: options.url,
                    method: options.method,
                    headers: options.headers,
                    form_data: options.form_data,
                    ignore_ssl: options.ignore_ssl,
                    files: options.files.map((file) => ({
                        field_name: file.field_name,
                        file_path: androidPath(file.file_path),
                        content_type: file.content_type,
                        file_name: file.file_name
                    }))
                });
            }

            function browserFileUpload(options) {
                return net.browserFileUpload({ paths: options?.paths?.map(androidPath) });
            }

            function browserNavigate(request) {
                if (typeof request === "string") {
                    return toolCall("browser_navigate", { url: request });
                }
                var headers = request.headers;
                return toolCall("browser_navigate", {
                    url: request.url,
                    headers: typeof headers === "object" ? JSON.stringify(headers) : headers
                });
            }

            function browserDialog(options) {
                switch (options.action) {
                    case 'get':
                        return toolCall('browser_handle_dialog', { action: 'get' });
                    case 'accept':
                        return toolCall('browser_handle_dialog', { accept: true, promptText: options.promptText });
                    case 'dismiss':
                        return toolCall('browser_handle_dialog', { accept: false });
                    default:
                        throw new TypeError('Tools.Net.browserDialog action must be get, accept, or dismiss');
                }
            }

            async function updateChatFlag(chatId, flag, value) {
                if (typeof chatId !== 'string' || !chatId.trim() || typeof value !== 'boolean') {
                    throw new TypeError('Expected a chat ID and a boolean ' + flag + ' value');
                }
                return runtime.updateChatMetadata(flag, [chatId], value);
            }

            async function updateChatGroup(chatIds, groupName) {
                if (!Array.isArray(chatIds) || !chatIds.length ||
                    chatIds.some((id) => typeof id !== 'string' || !id.trim()) ||
                    (groupName !== null && typeof groupName !== 'string')) {
                    throw new TypeError('Expected chat IDs and a group name or null');
                }
                return runtime.updateChatMetadata('group', chatIds, groupName);
            }

            function mediaKind(options) {
                var kind = options && options.type;
                if (kind !== 'image' && kind !== 'audio' && kind !== 'video') {
                    throw new TypeError('Media type must be image, audio, or video');
                }
                return kind;
            }

            return {
                Tts: {
                    getCurrentConfigId: async () => {
                        const { configId } = await toolCall('get_speech_services_config', {
                            current_tts_config_id_only: 'true'
                        });
                        const result = { configId };
                        Object.defineProperty(result, 'toString', { value: () => result.configId });
                        return result;
                    }
                },
                Media: {
                    register: async (options) => {
                        var kind = mediaKind(options);
                        if (typeof options.base64 !== 'string' || options.base64.length === 0) {
                            throw new TypeError('Must provide media Base64');
                        }
                        if (options.mimeType != null && typeof options.mimeType !== 'string') {
                            throw new TypeError('Media MIME type must be a string');
                        }
                        return runtime.registerMedia('base64', kind, options.base64, options.mimeType ?? '');
                    },
                    registerFromPath: async (options) =>
                        runtime.registerMedia('path', mediaKind(options), androidPath(options.path), ''),
                },
                System: {
                    ...pickTools(system, [
                        'getAppUsageTime', 'getDeviceInfo', 'getLocation', 'getNotifications',
                        'getSetting', 'listApps', 'sendNotification', 'setSetting', 'sleep',
                        'startApp', 'stopApp', 'toast', 'uninstallApp', 'usePackage'
                    ]),
                    installApp: (path) => system.installApp(androidPath(path)),
                    bluetooth: system.bluetooth,
                    music: pickTools(system.music, ['play', 'pause', 'resume', 'stop', 'seek', 'setVolume', 'status']),
                    terminal: pickTools(terminal, ['close', 'input']),
                    setClipboardText: async (text) => {
                        if (typeof text !== 'string' || text.length === 0) {
                            throw new TypeError('Must provide text parameter');
                        }
                        return runtime.setClipboardText(text);
                    }
                },
                Files: {
                    read: read,
                    readPart: (path, startLine, endLine) => files.readPart(androidPath(path), startLine, endLine),
                    readBinary: (path) => files.readBinary(androidPath(path)),
                    list: (path) => files.list(androidPath(path)),
                    exists: (path) => files.exists(androidPath(path)),
                    info: (path) => files.info(androidPath(path)),
                    write: (path, content, append) => files.write(androidPath(path), content, append),
                    writeBinary: (path, content) => files.writeBinary(androidPath(path), content),
                    zip: (source, destination, includeRootDirectory) =>
                        files.zip(androidPath(source), androidPath(destination), undefined, includeRootDirectory),
                    mkdir: (path, createParents) => files.mkdir(androidPath(path), createParents),
                    deleteFile: (path, recursive) => files.deleteFile(androidPath(path), recursive),
                    copy: (source, destination, recursive) =>
                        files.copy(androidPath(source), androidPath(destination), recursive),
                    move: (source, destination) => files.move(androidPath(source), androidPath(destination)),
                    unzip: (source, destination) => files.unzip(androidPath(source), androidPath(destination)),
                    download: download,
                    apply: (path, type, oldContent, newContent) =>
                        files.apply(androidPath(path), type, oldContent, newContent),
                    create: (path, newContent) => files.create(androidPath(path), newContent),
                    edit: (path, oldContent, newContent) => files.edit(androidPath(path), oldContent, newContent),
                    find: (path, pattern, options) => files.find(androidPath(path), pattern,
                        fileSearchOptions(options, ['max_depth', 'use_path_pattern', 'case_insensitive'])),
                    grep: (path, pattern, options) => files.grep(androidPath(path), pattern,
                        fileSearchOptions(options, ['file_pattern', 'case_insensitive', 'context_lines', 'max_results'])),
                    open: (path) => files.open(androidPath(path)),
                    share: (path, title) => files.share(androidPath(path), title)
                },
                UI: {
                    ...pickTools(ui, ['longPress', 'pressKey', 'setText', 'swipe', 'tap']),
                    clickElement: function(param1, param2, param3) {
                        if (param1 === 'bounds' && arguments.length === 3) {
                            return ui.clickElement({ bounds: param2, index: param3 });
                        }
                        return ui.clickElement.apply(null, arguments);
                    }
                },
                Chat: {
                    ...pickTools(chat, [
                        'startService', 'listAll', 'listChats', 'findChat', 'switchTo',
                        'updateTitle', 'deleteChat', 'getMessages', 'getMessagesRange'
                    ]),
                    updatePinned: (chatId, pinned) => updateChatFlag(chatId, 'pinned', pinned),
                    updateLocked: (chatId, locked) => updateChatFlag(chatId, 'locked', locked),
                    updateGroup: updateChatGroup,
                    reorder: async (chatIds) => {
                        if (!Array.isArray(chatIds) || !chatIds.length ||
                            chatIds.some((id) => typeof id !== 'string' || !id.trim())) {
                            throw new TypeError('chat_ids must be a nonempty array of chat IDs');
                        }
                        return runtime.updateChatMetadata('order', chatIds, null);
                    }
                },
                Net: {
                    ...pickTools(net, [
                        'browserClick', 'browserConsoleMessages', 'browserDrag', 'browserEvaluate',
                        'browserFillForm', 'browserHover', 'browserNetworkRequests', 'browserPressKey',
                        'browserResize', 'browserSelectOption', 'browserSnapshot', 'browserTabs',
                        'browserType', 'browserWaitFor'
                    ]),
                    browserFileUpload: browserFileUpload,
                    browserTakeScreenshot: (options) => toolCall('browser_take_screenshot', {
                        type: options.type,
                        filename: options.filename,
                        element: options.element,
                        ref: options.ref,
                        fullPage: options.fullPage
                    }),
                    uploadFile: uploadFile,
                    http: http,
                    httpGet: net.httpGet,
                    httpPost: net.httpPost,
                    visit: visit,
                    browserNavigate: browserNavigate,
                    browserNavigateBack: () => toolCall("browser_navigate_back", {}),
                    browserClose: () => toolCall("browser_close", {}),
                    browserCloseAll: () => toolCall("browser_close_all", {}),
                    browserDialog: browserDialog
                }
            };
        }
    """.trimIndent()
}
