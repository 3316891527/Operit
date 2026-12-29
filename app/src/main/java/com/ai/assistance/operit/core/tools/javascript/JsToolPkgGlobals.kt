package com.ai.assistance.operit.core.tools.javascript

/** 每个二代调用只持有自己的绑定。模块共享同一组代理，不改一代全局环境。 */
internal fun buildToolPkgGlobalsScript(): String {
    return """
        function __operitV2Globals(runtime, pkg, tools) {
            const state = runtime.business;
            const invoke = state.invoke;
            const configs = new Map(), flushers = new WeakMap(), dirty = new Set();
            const record = value => value !== null && typeof value === 'object' && !Array.isArray(value);
            function createConfig(file, defaults, data) {
                if (data !== null && !record(data)) throw new TypeError('Invalid configuration file');
                const values = {...defaults, ...data};
                let pending = Promise.resolve(), timer = null;
                function flush() {
                    if (timer !== null) {
                        clearTimeout(timer);
                        timer = null;
                        const write = () => invoke('config.write', {file, value:JSON.stringify(values)});
                        pending = pending.then(write, write).then(() => undefined);
                        const current = pending;
                        pending.then(() => {
                            if (current === pending && timer === null) dirty.delete(flush);
                        }, () => runtime.console.error('PluginConfig write failed: ' + file));
                    }
                    return pending;
                }
                function changed() {
                    dirty.add(flush);
                    if (timer !== null) clearTimeout(timer);
                    timer = setTimeout(flush, 50);
                    return true;
                }
                const proxy = new Proxy(values, {
                    set(target, key, value) {
                        Object.defineProperty(target, key, {value,enumerable:true,writable:true,configurable:true});
                        return changed();
                    },
                    deleteProperty(target, key) { delete target[key]; return changed(); }
                });
                flushers.set(proxy, flush);
                return proxy;
            }
            const PluginConfig = {
                async use(first, second) {
                    const named = arguments.length > 1;
                    const name = String(named && first != null ? first : 'config').trim();
                    const defaults = named ? second : first;
                    if (!name || !record(defaults)) throw new TypeError('Invalid PluginConfig name or defaults');
                    const file = name.replace(/[\\/:*?"<>|\x00-\x1f]/g,'_').replace(/^\.+|\.+$/g,'') + '.json';
                    if (!configs.has(file)) {
                        const original = JSON.parse(JSON.stringify(defaults));
                        configs.set(file, invoke('config.read',{file}).then(result =>
                            createConfig(file, original, result.value)
                        ).catch(error => { configs.delete(file); throw error; }));
                    }
                    return configs.get(file);
                },
                flush(config) {
                    if (!flushers.has(config)) throw new TypeError('PluginConfig.flush requires a PluginConfig value');
                    return flushers.get(config)();
                }
            };
            state.pendingConfig = () => dirty.size ? Promise.all(Array.from(dirty, flush => flush())) : null;

            class Signal {
                constructor() { this.aborted=false; this.reason=undefined; this.listeners=new Set(); }
                addEventListener(type,fn) { if (type==='abort') this.listeners.add(fn); }
                removeEventListener(type,fn) { if (type==='abort') this.listeners.delete(fn); }
                throwIfAborted() { if (this.aborted) throw this.reason; }
            }
            class AbortController {
                constructor() { this.signal=new Signal(); }
                abort(reason) {
                    const signal=this.signal;
                    if (signal.aborted) return;
                    signal.aborted=true;
                    if (reason===undefined) { reason=new Error('The operation was aborted'); reason.name='AbortError'; }
                    signal.reason=reason;
                    const event={type:'abort',target:signal};
                    try { signal.listeners.forEach(fn => fn(event)); } finally { signal.listeners.clear(); }
                }
            }
            const binary = {};
            for (const op of ['randomHex','md5','encryptAesEcb','decryptAesEcb']) {
                binary[op] = (value,key) => {
                    if (op==='randomHex' ? !Number.isInteger(value) : typeof value!=='string') throw new TypeError(op);
                    return NativeInterface.toolPkgBinaryForCall(state.callId, op, String(value), key == null ? '' : String(key));
                };
            }
            const CryptoJS = Object.create(globalThis.CryptoJS || null);
            CryptoJS.binary = binary;
            const getToolCatalog = () => JSON.parse(NativeInterface.toolPkgCatalogForCall(state.callId));
            const verbose = (level,...args) => {
                if (!Number.isInteger(level) || level<1 || level>6) throw new TypeError('Invalid verbose level');
                runtime.console.log('[V'+level+']',...args);
            };
            const functions = state.contextFunctions;
            const channel = 'operit.context.run';
            function identifier(key) {
                if (!/^[A-Za-z_$][A-Za-z0-9_$]*$/.test(key)) throw new TypeError('Invalid context identifier: '+key);
            }
            const RuntimeContext = {
                register(module) {
                    if (!record(module)) throw new TypeError('Expected module exports');
                    Object.keys(module).forEach(identifier);
                    for (const key of Object.keys(module)) if (typeof module[key]==='function') functions[key]=module[key];
                },
                async withContext(kind,envs,runner,options={}) {
                    if (typeof runner!=='function' || !record(envs)) throw new TypeError('Invalid context runner');
                    Object.keys(envs).forEach(identifier);
                    return pkg.ipc.call(channel,{envs,functionSource:Function.prototype.toString.call(runner)},
                        {targetRuntime:kind,targetContextKey:options.targetContextKey});
                }
            };
            const bindings = {PluginConfig,AbortController,CryptoJS,getToolCatalog,RuntimeContext,
                withContext:RuntimeContext.withContext,getCallerParticipantId:runtime.getCallerParticipantId,verbose};
            // 仅在当前实例内编译同包转交的任务，参数用值传递，不把配置或环境内容拼进源码。
            const run = async payload => {
                if (!record(payload?.envs) || typeof payload.functionSource!=='string') throw new TypeError('Invalid context task');
                let source=payload.functionSource;
                const names=Object.keys(functions);
                if (names.length) {
                    const pattern=names.map(name=>name.split('$').join('\\$')).join('|');
                    source=source.replace(new RegExp('\\(\\s*0\\s*,\\s*[A-Za-z_$][\\w$]*\\.('+pattern+')\\s*\\)','g'),'$1')
                        .replace(new RegExp('\\b[A-Za-z_$][\\w$]*\\.('+pattern+')\\b','g'),'$1');
                }
                const vars = {...bindings,Tools:tools,ToolPkg:pkg,toolCall:runtime.toolCall,
                    console:{...runtime.console,verbose},getChatId:runtime.getChatId,...functions,...payload.envs};
                Object.keys(vars).forEach(identifier);
                const runner = new Function(...Object.keys(vars),'"use strict";return ('+source+'\n);')(...Object.values(vars));
                if (typeof runner!=='function') throw new TypeError('Invalid runner source');
                return await runner();
            };
            if (!state.receivingExistingContext) pkg.ipc.on(channel,run);
            const routes = new Set();
            pkg.route = options => {
                if (!Number.isInteger(options?.binding) || options.binding<0) throw new TypeError('Invalid binding index');
                return (method,context) => {
                    if (context.kind!=='method' || context.private || typeof context.name!=='string') throw new TypeError('Expected public method');
                    const stream=Object.prototype.toString.call(method)==='[object AsyncGeneratorFunction]';
                    let initialized=false;
                    context.addInitializer(function() {
                        const owner=(context.static ? this : this.constructor).name;
                        const name=owner+'.'+context.name;
                        if (!owner || routes.has(name)) throw new Error('Invalid or duplicate route: '+name);
                        routes.add(name); initialized=true;
                    });
                    return function(...args) {
                        const binding=args[options.binding];
                        if (!initialized || typeof binding!=='string' || !binding.trim()) throw new TypeError('Invalid local route binding');
                        if (!stream) return Promise.resolve().then(()=>method.apply(this,args));
                        const controller=new AbortController();
                        const source=method.apply(this,args.concat(controller.signal));
                        let pending=false,closed=false,closing;
                        function close() {
                            if (!closed) { closed=true; controller.abort(); closing=source.return(); }
                            return closing;
                        }
                        return {
                            [Symbol.asyncIterator]() { return this; },
                            async next() {
                                if (closed) return {done:true};
                                if (pending) throw new Error('Concurrent route read');
                                pending=true;
                                try {
                                    const result=await source.next();
                                    if (result.done) await close();
                                    return closed ? {done:true} : result;
                                } catch (error) { await close(); throw error; } finally { pending=false; }
                            },
                            async return() { await close(); return {done:true}; },
                            async throw(error) { await close(); throw error; }
                        };
                    };
                };
            };
            return bindings;
        }
    """.trimIndent()
}
