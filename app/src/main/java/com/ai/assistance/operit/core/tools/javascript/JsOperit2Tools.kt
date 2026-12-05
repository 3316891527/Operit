package com.ai.assistance.operit.core.tools.javascript

internal fun getJsOperit2ToolsDefinition(): String {
    return """
        function __operitCreateOperit2Tools(toolCall) {
            var files = globalThis.__operitCreateFileTools(toolCall);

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

            return {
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
                    download: download
                },
                Net: {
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
