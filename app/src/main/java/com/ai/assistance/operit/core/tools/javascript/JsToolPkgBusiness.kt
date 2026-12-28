package com.ai.assistance.operit.core.tools.javascript

/** 每个调用捕获独立的工具派发器，不修改一代全局 Tools 和 ToolPkg。 */
internal fun buildToolPkgBusinessScript(): String {
    return """
        function __operitBindBusinessTools(runtime, basePackage) {
            const {version, owner} = runtime.business;
            async function invoke(name, params) {
                try { return await runtime.business.invoke(name, params); }
                catch (error) {
                    if (error?.data?.code) error.code = error.data.code;
                    throw error;
                }
            }
            if (version !== '2.0.0' && version !== '2.0.1') throw new Error('Unknown ToolPkg business contract');
            const v201 = version === '2.0.1';
            const call = runtime.toolCall;
            const kong = globalThis.__operitCreateToolSet(call);
            const pkg = Object.create(basePackage);
            globalThis.__operitInstallV2Registrations(pkg,runtime.business.callId,unsupported);
            function wasmRequest(request) {
                if (typeof NativeInterface.toolPkgWasmForCall !== 'function') unsupported('wasm.'+request.op);
                const reply = JSON.parse(NativeInterface.toolPkgWasmForCall(runtime.business.callId, JSON.stringify(request)));
                if (reply.success !== true) throw new Error(reply.message);
                return reply;
            }
            function wasmCall(moduleId, handle, name, args) {
                if (!Array.isArray(args) || typeof name !== 'string') throw new TypeError('Invalid WASM call');
                const list = args.map(runtime.business.wasm.normalizeWasmArg);
                const reply = wasmRequest({op:'call',moduleId,handle,name,args:list});
                if (reply.results.length > 1) throw new Error('Multiple WASM results are not scalar');
                return reply.results.length ? runtime.business.wasm.decodeWasmResults(reply.results) : null;
            }
            pkg.wasm = {
                async call(moduleId, name, args=[]) { return wasmCall(moduleId, undefined, name, args); },
                async read(moduleId) { return new Uint8Array(await invoke('wasm.read',{moduleId})); },
                async open(moduleId, imports) {
                    if (imports !== undefined && (!imports || typeof imports !== 'object' || Reflect.ownKeys(imports).length)) {
                        unsupported('wasm.open.imports');
                    }
                    const {handle} = wasmRequest({op:'open', moduleId});
                    let closed = false;
                    function active() { if (closed) throw new Error('WASM instance closed'); }
                    function transfer(op, offset, length, memory, input) {
                        active();
                        if (!Number.isSafeInteger(offset) || !Number.isSafeInteger(length) || offset < 0 || length < 0 ||
                            length > 8388608 || offset > 4294967295) throw new RangeError('WASM memory out of bounds');
                        if (typeof memory !== 'string' || !memory) throw new TypeError('Missing memory name');
                        // 先验证完整范围，不能在后续批次越界时部分写入。
                        wasmRequest({op:'validate', moduleId, handle, offset, length, memory});
                        const out = op === 'read' ? new Uint8Array(length) : undefined;
                        for (let pos=0; pos<length; pos+=16384) {
                            const size = Math.min(16384, length-pos);
                            const bytes = input ? Array.from(input.subarray(pos, pos+size)) : undefined;
                            const part = wasmRequest({op,moduleId,handle,offset:offset+pos,length:size,memory,bytes});
                            if (out) out.set(part.bytes, pos);
                        }
                        return out;
                    }
                    return {
                        call(name,args=[]) { active(); return wasmCall(moduleId,handle,name,args); },
                        memory() { active(); unsupported('wasm.memory.liveView'); },
                        readMemory(offset,length,memory='memory') { return transfer('read',offset,length,memory); },
                        writeMemory(offset,bytes,memory='memory') {
                            if (!(bytes instanceof Uint8Array)) throw new TypeError('Expected Uint8Array');
                            transfer('write',offset,bytes.byteLength,memory,bytes);
                        },
                        close() { if (!closed) { wasmRequest({op:'close',moduleId,handle}); closed=true; } }
                    };
                },
                unload(moduleId) { wasmRequest({op:'unload',moduleId}); }
            };
            pkg.toolPermissions = {
                list: () => invoke('approval.list',{}),
                async respond(chatId, requestId, result) {
                    if (!['allow','deny','allow_session'].includes(result)) throw new TypeError('Invalid approval decision');
                    await invoke('approval.respond',{chatId:text(chatId,'chatId'),requestId:text(requestId,'requestId'),result});
                }
            };
            pkg.ipc = runtime.business.ipc;
            pkg.readResourceFromPackage = async (packageName,key,outputFileName,internal) => {
                text(packageName,'packageName'); text(key,'key');
                return invoke('resource',{packageName,key,outputFileName,internal});
            };
            pkg.readResource = (key,outputFileName,internal) => pkg.readResourceFromPackage(owner,key,outputFileName,internal);
            pkg.callDependency = async (packageName,methodName,payload) => {
                text(packageName,'packageName'); text(methodName,'methodName');
                return invoke('dependency',{packageName,methodName,payload});
            };
            const tools = {};
            function unsupported(name) {
                const error = new Error('Unsupported on this Android host: ' + name);
                error.code = 'UNSUPPORTED_CAPABILITY';
                error.capability = name;
                throw error;
            }
            function unavailable(name) { return async function() { unsupported(name); }; }
            function object(value, name) {
                if (!value || typeof value !== 'object' || Array.isArray(value)) throw new TypeError(name + ' requires an object');
                return value;
            }
            function text(value, name) {
                if (typeof value !== 'string' || !value.trim()) throw new TypeError('Invalid ' + name);
                return value;
            }
            function select(source, names) {
                const out = {};
                for (const key of names.split(' ')) {
                    if (typeof source[key] !== 'function') throw new Error('Missing Kong binding: ' + key);
                    out[key] = source[key];
                }
                return out;
            }
            // 目录是逻辑名称，不向插件透出应用私有路径。原生端还会独立校验容器归属。
            const root = '/operitapp/data/runtime/plugin_data/';
            pkg.getLocalDataDir = () => root + 'device/' + owner;
            pkg.getSpaceDataDir = () => root + 'space/' + owner;
            pkg.getConfigDir = id => {
                if (id != null && id !== owner) unsupported('cross-package config');
                return root + 'config/' + owner;
            };
            // 只转换约定的路径字段，不替换正文、请求 URL 或脚本字面量。
            async function resolvePaths(params, keys) {
                const paths = {};
                for (const key of keys) if (key in params) paths[key] = text(params[key], key);
                const mapped = await invoke('resolvePaths', paths);
                const result = Object.assign({}, params);
                for (const key of Object.keys(paths)) result[key] = text(mapped[key], key);
                return result;
            }
            const files = globalThis.__operitCreateFileTools(async (name, params) => {
                for (const key of ['environment','source_environment','dest_environment']) {
                    if (params[key] !== undefined) unsupported('Files.' + key);
                }
                const mapped = await resolvePaths(params, ['source','destination','path']);
                const data = await call(name, mapped);
                if (!data || typeof data !== 'object') return data;
                function logical(value) {
                    if (typeof value !== 'string') return value;
                    for (const key of ['destination','path','source']) {
                        if (mapped[key] && (value === mapped[key] || value.startsWith(mapped[key] + '/'))) {
                            return params[key] + value.slice(mapped[key].length);
                        }
                    }
                    return value;
                }
                const out = Object.assign({}, data);
                for (const key of ['path','source','destination','filePath']) if (key in out) out[key] = logical(out[key]);
                if (Array.isArray(out.files)) out.files = out.files.map(logical);
                return out;
            });
            tools.Files = select(files, 'apply copy create deleteFile edit exists find grep info list mkdir move open read readBinary readPart share unzip write writeBinary');
            // 两代重载共用压缩实现；二代第三参是布尔值，不能当作一代的环境名。
            tools.Files.zip = async (source, destination, includeRoot) => {
                if (includeRoot !== undefined && typeof includeRoot !== 'boolean') throw new TypeError('Expected include_root_directory');
                return files.zip(source, destination, undefined, includeRoot);
            };
            tools.Files.download = (url, destination, headers) => files.download(url, destination, undefined, headers);
            tools.Storage = __operitCreateBusinessStorage(invoke, unsupported);
            tools.Chat = select(kong.Chat, 'agentStatus deleteChat findChat getMessages getMessagesRange listAll listChats startService switchTo updateTitle');
            tools.Chat.stopService = () => call('stop_chat_service', {});
            function modelRequest(options) {
                object(options, 'Chat.call');
                if (!Array.isArray(options.turns)) throw new TypeError('Expected PromptTurn[]');
                const params = {function_type: text(options.functionType, 'functionType'), turns: JSON.stringify(options.turns)};
                for (const [key, field] of [['recordTokenUsage','record_token_usage'], ['enableThinking','enable_thinking']]) {
                    if (options[key] === undefined) continue;
                    if (typeof options[key] !== 'boolean') throw new TypeError('Expected boolean: ' + key);
                    params[field] = String(options[key]);
                }
                return params;
            }
            tools.Chat.call = async options => call('call_chat_model', modelRequest(options));
            tools.Chat.createNew = async (options = {}) => {
                object(options, 'Chat.createNew');
                for (const key of ['sourceChatId','parentChatId','input']) if (options[key] != null) unsupported('Chat.createNew.' + key);
                return kong.Chat.createNew(undefined, options.setAsCurrentChat);
            };
            function submission(request) {
                object(request, 'Chat.sendMessage');
                if (request.kind !== 'submit' || request.turn?.kind !== 'execute') unsupported('Chat.sendMessage.' + request.kind + '.' + request.turn?.kind);
                const input = object(request.input, 'input');
                if (!Array.isArray(input.attachments) || input.attachments.length || input.replyToMessageTimestamp != null) unsupported('Chat.sendMessage.attachmentsOrReply');
                if (request.turn.workParentChatId != null || request.turn.participantId != null) unsupported('Chat.sendMessage.participant');
                if (!['main','floating'].includes(request.runtime) || typeof request.notifyReply !== 'boolean') throw new TypeError('Invalid chat runtime or notification flag');
                return [text(input.text, 'input.text'), text(request.chatId, 'chatId'), undefined, undefined,
                    {runtime:request.runtime, persist_turn:true, notify_reply:request.notifyReply, hide_user_message:request.turn.hideUserMessage}];
            }
            tools.Chat.sendMessage = async request => kong.Chat.sendMessage(...submission(request));
            // 模型流、扩展观察和聊天流共用迭代协议，各自持有独立的原生句柄。
            function pull(family, request) {
                let opening, disposal, closed=false, pulling=false;
                async function dispose() {
                    closed=true;
                    if (!opening) return;
                    if (!disposal) disposal=opening.then(({handle})=>invoke(family+'.close',{handle}));
                    await disposal;
                }
                return {
                    [Symbol.asyncIterator]() { return this; },
                    async next() {
                        if (closed) return {done:true};
                        if (pulling) throw new Error('Concurrent stream read');
                        pulling=true;
                        try {
                            if (!opening) opening=invoke(family+'.open',request);
                            const {handle}=await opening;
                            if (closed) return {done:true};
                            const item=await invoke(family+'.next',{handle});
                            if (closed) return {done:true};
                            if (item.done) await dispose();
                            return item;
                        } catch (error) {
                            if (closed) return {done:true};
                            await dispose(); throw error;
                        } finally { pulling=false; }
                    },
                    async return() { await dispose(); return {done:true}; },
                    async throw(error) { await dispose(); throw error; }
                };
            };
            if (v201) tools.Chat.callStreaming = options => pull('model',modelRequest(options));
            tools.Chat.sendMessageStreaming = request => {
                submission(request);
                return pull('chat.stream',request);
            };
            tools.Chat.cancel = chatId => invoke('chat.cancel', {chatId});
            tools.Chat.updateGroup = (chatIds, groupName) => invoke('chat.group', {chatIds, groupName});
            tools.Chat.updatePinned = (chatId, pinned) => invoke('chat.pinned', {chatId, pinned});
            tools.Chat.updateLocked = (chatId, locked) => invoke('chat.locked', {chatId, locked});
            tools.Chat.readExtension = target => invoke('chat.read', {target});
            tools.Chat.writeExtension = (target,value) => invoke('chat.write', {target,value});
            tools.Chat.deleteExtension = target => invoke('chat.delete', {target});
            tools.Chat.watchExtensions = request => pull('chat.observe',object(request,'ExtensionQuery'));
            tools.Chat.getMessageRevision = (chatId,params) => invoke('chat.revision',{chatId,params});
            tools.Chat.reorder = chatIds => invoke('chat.reorder',{chatIds});
            tools.Chat.promoteToRoot = chatId => invoke('chat.promote',{chatId});
            tools.Chat.deliverPrepared = request => invoke('chat.deliver',request);
            tools.Chat.scheduleMessage = request => invoke('chat.schedule',request);
            tools.Chat.listScheduledMessages = () => invoke('chat.scheduled',{});
            tools.Chat.cancelScheduledMessage = id => invoke('chat.unschedule',{id});
            tools.Models = {async listSummaries() {
                const {configs, functionMappings} = await call('list_model_configs', {});
                // 仅投影可公开的字段。不转发自定义请求头、密钥预览或 URL 的查询参数。
                const models = [];
                for (const config of configs) {
                    for (const modelId of config.modelList) {
                        const functions = functionMappings.filter(m => m.configId === config.id && m.selectedModel === modelId).map(m => m.functionType);
                        const endpoint = config.apiEndpoint.split(/[?#]/)[0].replace(/^(https?:\/\/)[^/]*@/i, (_,scheme) => scheme);
                        models.push({providerId:config.id, providerName:config.name, providerTypeId:config.apiProviderTypeId,
                            modelId, endpoint, functions, pricing:null, capabilities:{directImage:config.enableDirectImageProcessing,
                                directAudio:config.enableDirectAudioProcessing, directVideo:config.enableDirectVideoProcessing, toolCall:config.enableToolCall}});
                    }
                }
                return {models};
            }};
            tools.Catalog = {readToolSources: () => invoke('catalog', {})};
            tools.Net = select(kong.Net, 'http httpGet httpPost visit browserClick browserClose browserCloseAll browserConsoleMessages browserDrag browserEvaluate browserFillForm browserHover browserNavigate browserNavigateBack browserNetworkRequests browserPressKey browserResize browserRunCode browserSelectOption browserSnapshot browserTabs browserTakeScreenshot browserType browserWaitFor');
            tools.Net.cookies = select(kong.Net.cookies, 'clear get set');
            tools.Net.browserDialog = async options => {
                if (options.action === 'get') unsupported('Net.browserDialog.get');
                if (!['accept','dismiss'].includes(options.action)) throw new TypeError('Invalid dialog action');
                return kong.Net.browserHandleDialog({accept:options.action === 'accept',promptText:options.promptText});
            };
            tools.Net.webSocket = request => invoke('webSocket', request);
            tools.Net.browserFileUpload = async options => {
                const params = Object.assign({}, options);
                if (params.paths != null) params.paths = await Promise.all(params.paths.map(async path => (await resolvePaths({path}, ['path'])).path));
                return kong.Net.browserFileUpload(params);
            };
            tools.Net.uploadFile = async options => {
                const files = await Promise.all(options.files.map(file => resolvePaths(file, ['file_path'])));
                return kong.Net.uploadFile({...options,files});
            };
            // 参考端保留的声明没有执行器；在真正调用时报告，不中断其他模块的登记。
            for (const key of ['startBrowser','stopBrowser','browserUserscriptInstall','browserUserscriptList','browserUserscriptStart','browserUserscriptStop','browserUserscriptUninstall']) {
                tools.Net[key] = unavailable('Net.' + key);
            }
            tools.System = select(kong.System, 'getAppUsageTime getDeviceInfo getLocation getNotifications getSetting listApps sendNotification setSetting sleep startApp stopApp toast uninstallApp usePackage');
            tools.System.bluetooth = select(kong.System.bluetooth, 'accept close connect getState listBondedDevices listen read requestEnable requestPermission scan send sendAndRead');
            tools.System.bluetooth.ble = select(kong.System.bluetooth.ble, 'connect discoverServices readCharacteristic readNotifications subscribe writeAndReadCharacteristic writeCharacteristic');
            tools.System.music = select(kong.System.music, 'pause play resume seek setVolume status stop');
            tools.System.installApp = async path => kong.System.installApp((await resolvePaths({path}, ['path'])).path);
            tools.System.music.play = async options => kong.System.music.play(options.sourceType === 'path'
                ? await resolvePaths(options, ['source']) : options);
            tools.System.setClipboardText = value => invoke('clipboard', {text:value});
            const terminalRequest = (op,args={}) => invoke('terminal',{...args,op});
            function terminalOptions(args) {
                const request = {...object(args,'terminal')};
                if (request.terminalType != null && request.terminalType !== 'bash') unsupported('System.terminal.terminalType');
                if (request.cwd != null) unsupported('System.terminal.cwd');
                if (request.profileId != null && request.terminalType != null) throw new TypeError('Specify one terminal selector');
                if (request.timeoutMs !== undefined) request.timeoutMs = Number(request.timeoutMs);
                for (const field of ['timeoutMs','waitMs']) {
                    if (request[field] !== undefined && (!Number.isSafeInteger(request[field]) || request[field]<0)) throw new RangeError(field);
                }
                return request;
            }
            function terminalStream(op,args) {
                const request=terminalOptions(args);
                let opened, closing, stopped=false, reading=false;
                async function stop() {
                    stopped=true;
                    if (!opened) return;
                    if (!closing) closing=opened.then(({handle})=>terminalRequest('dispose',{handle}));
                    await closing;
                }
                return {
                    [Symbol.asyncIterator]() { return this; },
                    async next() {
                        if (stopped) return {done:true};
                        if (reading) throw new Error('Concurrent terminal stream read');
                        reading=true;
                        try {
                            if (!opened) opened=terminalRequest(op,request);
                            const {handle}=await opened;
                            if (stopped) return {done:true};
                            const item=await terminalRequest('next',{handle});
                            if (stopped) return {done:true};
                            if (item.done || item.value.type==='completed') await stop();
                            return item;
                        } catch (error) {
                            if (stopped) return {done:true};
                            await stop(); throw error;
                        } finally { reading=false; }
                    },
                    async return() { await stop(); return {done:true}; },
                    async throw(error) { await stop(); throw error; }
                };
            }
            tools.System.terminal = {
                info:()=>terminalRequest('info'),
                async create(sessionName,terminalType,profileId) { return terminalRequest('create',terminalOptions({sessionName,terminalType,profileId})); },
                async open(request) { return terminalRequest('open',terminalOptions(request)); },
                async run(request) { return terminalRequest('run',terminalOptions(request)); },
                async exec(sessionId,command,timeoutMs) { return terminalRequest('exec',terminalOptions({sessionId,command,timeoutMs})); },
                async wait(sessionId,waitMs) { return terminalRequest('wait',terminalOptions({sessionId,waitMs})); },
                async hiddenExec(command,{executorKey,timeoutMs}={}) { return terminalRequest('hiddenExec',terminalOptions({command,executorKey,timeoutMs})); },
                runStream:request=>terminalStream('runStream',request),
                execStream:request=>terminalStream('execStream',request),
                async execStreaming(sessionId,command,{timeoutMs,onIntermediateResult}={}) {
                    if (onIntermediateResult!==undefined && typeof onIntermediateResult!=='function') throw new TypeError('Invalid callback');
                    for await (const event of terminalStream('execStream',{sessionId,command,timeoutMs})) {
                        if (event.type==='completed') return event.result;
                        if (onIntermediateResult) onIntermediateResult(event);
                    }
                    throw new Error('Missing terminal receipt');
                },
                input:(sessionId,{input,control}={})=>terminalRequest('input',{sessionId,input,control}),
                screen:sessionId=>terminalRequest('screen',{sessionId}),
                close:sessionId=>terminalRequest('close',{sessionId}),
                closeIfIdle:(sessionId,sessionName)=>terminalRequest('closeIfIdle',{sessionId,sessionName})
            };
            tools.UI = select(kong.UI, 'clickElement longPress pressKey setText swipe tap');
            tools.UI.getPageInfo = async id => {
                if (id != null) unsupported('UI.getPageInfo.window');
                return kong.UI.getPageInfo();
            };
            tools.UI.listWindows = () => invoke('window.list', {});
            tools.UI.focusWindow = (window_id,close_windows=false) => invoke('window.focus',{window_id,close_windows});
            if (v201) {
                tools.UI.scroll = async (direction,x,y) => {
                    if ((x === undefined) !== (y === undefined)) throw new TypeError('Expected both coordinates');
                    const {width,height} = await invoke('display', {});
                    const startX = x === undefined ? width/2 : x;
                    const startY = y === undefined ? height/2 : y;
                    if (!Number.isFinite(startX) || !Number.isFinite(startY) || startX < 0 || startX >= width || startY < 0 || startY >= height) {
                        throw new RangeError('Invalid scroll point');
                    }
                    if (!['down','up','left','right'].includes(direction)) throw new TypeError('Invalid scroll direction');
                    const dx = direction==='left' ? 0.4 : direction==='right' ? -0.4 : 0;
                    const dy = direction==='up' ? 0.4 : direction==='down' ? -0.4 : 0;
                    const endX = Math.min(width-1, Math.max(0,startX+width*dx));
                    const endY = Math.min(height-1, Math.max(0,startY+height*dy));
                    if (Math.abs(startX-endX)+Math.abs(startY-endY)<16) throw new RangeError('Insufficient scroll space');
                    return kong.UI.swipe(...[startX,startY,endX,endY].map(Math.round),260);
                };
                tools.UI.captureFrame = async (includeImage, id) => {
                    if (id != null) unsupported('UI.captureFrame.window');
                    if (typeof includeImage !== 'boolean') throw new TypeError('include_image must be boolean');
                    return invoke('frame', {includeImage});
                };
            } else tools.UI.runSubAgent = kong.UI.runSubAgent;
            tools.SoftwareSettings = {
                async exec(args) {
                    const value = await kong.SoftwareSettings.exec(args);
                    return typeof value === 'string' ? value : JSON.stringify(value);
                },
                readEnvironmentVariable: (name,key) => invoke('env.read', {name,key}),
                writeEnvironmentVariable: (name,key,value = '') => invoke('env.write', {name,key,value})
            };
            tools.Media = {
                register: options => invoke('media', options),
                async registerFromPath(options) {
                    const file = await tools.Files.readBinary(options.path);
                    return invoke('media', {type: options.type, base64:file.contentBase64});
                }
            };
            tools.Tts = {
                listConfigs: () => invoke('tts.list', {}),
                getCurrentConfigId: () => invoke('tts.current', {}),
                setCurrentConfigId: id => invoke('tts.select', {id}),
                speak: request => invoke('tts.speak', request),
                cancel: id => invoke('tts.cancel', {id}),
                synthesize: request => invoke('tts.synthesize', request)
            };
            tools.Stt = {transcribe: request => invoke('stt.transcribe', request)};
            const globals = __operitV2Globals(runtime,pkg,tools);
            return {tools, pkg, globals};
        }
    """.trimIndent()
}
