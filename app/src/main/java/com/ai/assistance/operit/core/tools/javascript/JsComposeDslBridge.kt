package com.ai.assistance.operit.core.tools.javascript

internal fun buildComposeDslContextBridgeDefinition(): String {
    return """
        var OperitComposeDslRuntime = (function() {
            function cloneObject(input) {
                if (!input || typeof input !== 'object' || Array.isArray(input)) {
                    return {};
                }
                var out = {};
                for (var key in input) {
                    if (Object.prototype.hasOwnProperty.call(input, key)) {
                        out[key] = input[key];
                    }
                }
                return out;
            }

            function normalizeChildren(children) {
                if (!children) {
                    return [];
                }
                if (Array.isArray(children)) {
                    return children;
                }
                return [children];
            }

            function isComposeNodeLike(value) {
                return !!(
                    value &&
                    typeof value === 'object' &&
                    value.__composeNode === true &&
                    typeof value.type === 'string'
                );
            }

            function flattenComposeSlotValue(value, out) {
                if (value == null) {
                    return;
                }
                if (Array.isArray(value)) {
                    for (var i = 0; i < value.length; i += 1) {
                        flattenComposeSlotValue(value[i], out);
                    }
                    return;
                }
                if (isComposeNodeLike(value)) {
                    out.push(value);
                }
            }

            function normalizeSlotChildren(value) {
                var out = [];
                flattenComposeSlotValue(value, out);
                return out;
            }

            function invokeNative(methodName, args) {
                try {
                    if (
                        typeof NativeInterface === 'undefined' ||
                        !NativeInterface ||
                        typeof NativeInterface[methodName] !== 'function'
                    ) {
                        return undefined;
                    }
                    return NativeInterface[methodName].apply(NativeInterface, args || []);
                } catch (e) {
                    console.error('Native bridge call failed for ' + methodName + ':', e);
                    return undefined;
                }
            }

            function __operit_define_unit_getter(unitName) {
                try {
                    if (!unitName || typeof unitName !== 'string') {
                        return;
                    }
                    if (Object.prototype.hasOwnProperty.call(Number.prototype, unitName)) {
                        return;
                    }
                    Object.defineProperty(Number.prototype, unitName, {
                        configurable: true,
                        enumerable: false,
                        get: function() {
                            return { __unit: unitName, value: this.valueOf() };
                        }
                    });
                } catch (e) {
                }
            }

            function __operit_define_array_unit_getter(unitName) {
                try {
                    if (!unitName || typeof unitName !== 'string') {
                        return;
                    }
                    if (Object.prototype.hasOwnProperty.call(Array.prototype, unitName)) {
                        return;
                    }
                    Object.defineProperty(Array.prototype, unitName, {
                        configurable: true,
                        enumerable: false,
                        get: function() {
                            if (!Array.isArray(this)) {
                                return [];
                            }
                            return this.map(function(item) {
                                return { __unit: unitName, value: item };
                            });
                        }
                    });
                } catch (e) {
                }
            }

            __operit_define_unit_getter('px');
            __operit_define_unit_getter('dp');
            __operit_define_unit_getter('fraction');
            __operit_define_array_unit_getter('px');
            __operit_define_array_unit_getter('dp');
            __operit_define_array_unit_getter('fraction');

            function formatTemplateInternal(template, values) {
                var result = String(template || '');
                var source = values && typeof values === 'object' ? values : {};
                for (var key in source) {
                    if (Object.prototype.hasOwnProperty.call(source, key)) {
                        var value = source[key];
                        var placeholder = '{' + key + '}';
                        result = result.split(placeholder).join(value == null ? '' : String(value));
                    }
                }
                return result;
            }

            function parseJsonValue(rawValue) {
                if (rawValue === undefined || rawValue === null) {
                    return undefined;
                }
                if (typeof rawValue !== 'string') {
                    return rawValue;
                }
                var trimmed = rawValue.trim();
                if (!trimmed) {
                    return undefined;
                }
                try {
                    return JSON.parse(trimmed);
                } catch (e) {
                    return rawValue;
                }
            }

            function unwrapNativeResult(rawValue, label) {
                var parsed = parseJsonValue(rawValue);
                if (
                    parsed &&
                    typeof parsed === 'object' &&
                    parsed.success === false
                ) {
                    throw createUserFacingError(parsed.message, parsed);
                }
                if (
                    parsed &&
                    typeof parsed === 'object' &&
                    Object.prototype.hasOwnProperty.call(parsed, 'data')
                ) {
                    return parsed.data;
                }
                return parsed;
            }

            function createUserFacingError(message, detailData) {
                return {
                    name: 'Error',
                    message: String(message || '').trim(),
                    data: detailData,
                    toString: function() {
                        return this.message;
                    }
                };
            }

            // 只从宿主调用记录选择页面契约，模块参数和页面状态不能授予能力。
            function supportsPageEffects() {
                var root = globalThis;
                var id = root.__operitCurrentCallId;
                var call = id && typeof root.__operitGetCallState === 'function' && root.__operitGetCallState(id);
                return !!(call && call.toolPkgApi && call.toolPkgApi.composeEffects === true);
            }

            // 用页面与嵌套的记忆单元管理生命周期，清理函数和依赖引用不进入跨端状态快照。
            function createPageEffects() {
                function owner() {
                    return { effects: new Map(), children: new Map(), actions: [] };
                }
                var page = owner();
                var current = null;
                function release(scope, retained) {
                    var failure, failed = false;
                    function clean(items, used, dispose) {
                        items.forEach(function(item, key) {
                            if (used && used.has(key)) return;
                            items.delete(key);
                            try {
                                dispose(item);
                            } catch (error) {
                                if (!failed) { failure = error; failed = true; }
                                else console.error('compose_dsl cleanup failed:', error);
                            }
                        });
                    }
                    clean(scope.children, retained && retained.children, function(child) { release(child); });
                    clean(scope.effects, retained && retained.effects, function(effect) { effect.cleanup(); });
                    if (failed) throw failure;
                }
                function compose(scope, run) {
                    var parent = current;
                    var pass = { scope: scope, effects: new Set(), children: new Set(), actions: [] };
                    current = pass;
                    var result;
                    try {
                        result = run();
                    } finally {
                        current = parent;
                    }
                    // 仅在本次组合成功后清理不再出现的分支，异常不能被误判为分支移除。
                    scope.actions = pass.actions;
                    release(scope, pass);
                    return result;
                }
                function sameDeps(previous, next) {
                    return previous.length === next.length && next.every(function(value, index) {
                        return Object.is(previous[index], value);
                    });
                }
                function useEffect(key, setup, dependencies) {
                    if (!current) throw new Error('useEffect requires an active composition');
                    if (!Array.isArray(dependencies) || typeof setup !== 'function') {
                        throw new TypeError('useEffect requires a setup function and a dependency array');
                    }
                    var id = String(key);
                    var effects = current.scope.effects;
                    var previous = effects.get(id);
                    current.effects.add(id);
                    if (previous) {
                        if (sameDeps(previous.dependencies, dependencies)) return;
                        effects.delete(id);
                        previous.cleanup();
                    }
                    var cleanup = setup();
                    if (typeof cleanup !== 'function') throw new TypeError('useEffect must return a cleanup function');
                    effects.set(id, { dependencies: dependencies.slice(), cleanup: cleanup });
                }
                function memo(key, factory, dependencies) {
                    if (!current) throw new Error('useMemo requires an active composition');
                    var id = String(key);
                    var children = current.scope.children;
                    var child = children.get(id);
                    if (!child) {
                        child = owner();
                        children.set(id, child);
                    }
                    current.children.add(id);
                    var deps = Array.isArray(dependencies) ? dependencies : [];
                    if (!child.dependencies || !sameDeps(child.dependencies, deps)) {
                        var encoded = JSON.stringify(deps);
                        if (!child.dependencies || child.encoded !== encoded) {
                            child.value = compose(child, factory);
                            child.encoded = encoded;
                        }
                        child.dependencies = deps.slice();
                    }
                    return child.value;
                }
                return {
                    // 缓存节点暂时不可见时仍可复用；只保留还属于存活记忆单元的回调。
                    rememberAction: function(id) {
                        if (current && current.scope !== page) current.actions.push(id);
                    },
                    retainActions: function(retained) {
                        function visit(scope) {
                            scope.actions.forEach(function(id) { retained[id] = true; });
                            scope.children.forEach(visit);
                        }
                        visit(page);
                    },
                    render: function(run) { return compose(page, run); },
                    dispose: function() { release(page); },
                    effect: useEffect,
                    memo: memo
                };
            }

            function createContext(runtimeOptions) {
                var effects = supportsPageEffects() ? createPageEffects() : null;
                var disposed = false;
                var commands = 0;
                var viewportActions = effects ? new WeakSet() : null;
                var viewportPass = false;
                // 输入队列可以只同步状态而不重画；下次滚动前仍须刷新重叠的行。
                var contentInvalidated = false;
                var pendingFrame = false;
                function requestIdleFrame() {
                    if (!pendingFrame || commands !== 0 || disposed) return;
                    pendingFrame = false;
                    NativeInterface.requestComposeDslFrame(runtime.actionContextId);
                }
                function requireActive() {
                    if (disposed) throw new Error('compose_dsl page disposed');
                }

                var options = runtimeOptions && typeof runtimeOptions === 'object' ? runtimeOptions : {};
                var runtime = {
                    stateStore: cloneObject(options.state),
                    memoStore: cloneObject(options.memo),
                    moduleSpec:
                        options.moduleSpec && typeof options.moduleSpec === 'object'
                            ? options.moduleSpec
                            : {},
                    packageName: String(options.packageName || options.__operit_ui_package_name || ''),
                    toolPkgId: String(options.toolPkgId || options.__operit_ui_toolpkg_id || ''),
                    uiModuleId: String(options.uiModuleId || options.__operit_ui_module_id || ''),
                    routeInstanceId: String(options.routeInstanceId || options.__operit_route_instance_id || ''),
                    executionContextKey: String(
                        options.executionContextKey || options.__operit_compose_execution_context_key || ''
                    ),
                    callRuntime:
                        options.__operit_call_runtime && typeof options.__operit_call_runtime === 'object'
                            ? options.__operit_call_runtime
                            : null,
                    actionStore: {},
                    actionCounter: 0,
                    actionContextId: 'compose_' + Date.now() + '_' + Math.random().toString(36).slice(2),
                    renderActionIds: {},
                    renderSequence: 0,
                    contentRevision: 0,
                    acknowledgedRenderSequence: 0,
                    stateChangeListeners: [],
                    stateChangeScheduled: false,
                    stateDirty: false,
                    pendingStateChangePromise: null
                };

                // 首帧持有页面租约，后续刷新不能用短生命周期的重绘会话替换它。
                var pageToolCall = runtime.callRuntime && runtime.callRuntime.business
                    ? runtime.callRuntime.toolCall : function() { return toolCall.apply(null, arguments); };
                function registerAction(handler, renderOwned) {
                    runtime.actionCounter += 1;
                    var actionId = '__action_' + (effects ? runtime.actionContextId + '_' : '') + runtime.actionCounter;
                    runtime.actionStore[actionId] = handler;
                    if (renderOwned === true) {
                        runtime.renderActionIds[actionId] = runtime.actionCounter;
                        if (effects) effects.rememberAction(actionId);
                    }
                    return actionId;
                }

                function notifyStateChanged() {
                    runtime.stateDirty = true;
                    contentInvalidated = true;
                    if (runtime.stateChangeScheduled) {
                        return;
                    }
                    runtime.stateChangeScheduled = true;
                    runtime.pendingStateChangePromise = Promise.resolve().then(function() {
                        try {
                            runtime.stateChangeScheduled = false;
                            if (disposed || !runtime.stateDirty) {
                                return;
                            }
                            runtime.stateDirty = false;
                            flushStateChangeListeners();
                            // 无进行中的动作时，由页面宿主调度下一帧，不能借用已结束的调用回执。
                            if (effects) {
                                pendingFrame = true;
                                requestIdleFrame();
                            }
                        } finally {
                            runtime.pendingStateChangePromise = null;
                        }
                    });
                }

                function flushStateChangeListeners() {
                    if (!runtime.stateChangeListeners || runtime.stateChangeListeners.length <= 0) {
                        return;
                    }
                    var listeners = runtime.stateChangeListeners.slice();
                    for (var i = 0; i < listeners.length; i += 1) {
                        try {
                            listeners[i]();
                        } catch (e) {
                            try {
                                console.warn('compose_dsl state listener failed:', e);
                            } catch (__ignore) {
                            }
                        }
                    }
                }

                function subscribeStateChange(listener) {
                    if (typeof listener !== 'function') {
                        return function() {};
                    }
                    runtime.stateChangeListeners.push(listener);
                    var active = true;
                    return function() {
                        if (!active) {
                            return;
                        }
                        active = false;
                        var index = runtime.stateChangeListeners.indexOf(listener);
                        if (index >= 0) {
                            runtime.stateChangeListeners.splice(index, 1);
                        }
                    };
                }

                function flushPendingStateChanges() {
                    if (runtime.pendingStateChangePromise && typeof runtime.pendingStateChangePromise.then === 'function') {
                        return runtime.pendingStateChangePromise;
                    }
                    return Promise.resolve();
                }

                function normalizePropValue(value, renderOwned) {
                    if (typeof value === 'function') {
                        return { __actionId: registerAction(value, renderOwned) };
                    }
                    if (Array.isArray(value)) {
                        return value.map(function(item) {
                            return normalizePropValue(item, renderOwned);
                        });
                    }
                    if (value && typeof value === 'object') {
                        var normalized = {};
                        for (var key in value) {
                            if (Object.prototype.hasOwnProperty.call(value, key)) {
                                normalized[key] = normalizePropValue(value[key], renderOwned);
                            }
                        }
                        return normalized;
                    }
                    return value;
                }

                function createNode(type, props, children) {
                    var rawProps = props && typeof props === 'object' ? props : {};
                    var normalizedProps = {};
                    var normalizedSlots = {};
                    for (var key in rawProps) {
                        if (Object.prototype.hasOwnProperty.call(rawProps, key)) {
                            var rawValue = rawProps[key];
                            // 二代未显式给出第二参数时，content 属于默认子树而非命名插槽。
                            if (effects && key === 'content' && children === undefined) {
                                children = rawValue;
                                continue;
                            }
                            var slotChildren = normalizeSlotChildren(rawValue);
                            if (slotChildren.length > 0) {
                                normalizedSlots[key] = slotChildren;
                                continue;
                            }
                            normalizedProps[key] = normalizePropValue(rawValue, true);
                        }
                    }
                    var normalizedChildren = effects ? normalizeSlotChildren(children) : normalizeChildren(children);
                    return {
                        __composeNode: true,
                        type: String(type || ''),
                        props: normalizedProps,
                        children: normalizedChildren,
                        slots: normalizedSlots
                    };
                }

                function resolvePackageName(value) {
                    var name = String(value || runtime.packageName || '').trim();
                    return name;
                }

                // 仅创建宿主请求的区间。每一行持有独立的效果与动作，离开窗口时由组合清理。
                function lazyItems(spec, build) {
                    var count = spec.itemCount, extent = spec.itemExtent, size = spec.initialItemCount;
                    if (typeof spec.key !== 'string' || !spec.key || typeof build !== 'function' ||
                        !Number.isInteger(count) || count < 0 || !Number.isInteger(size) || size < 1 ||
                        !Number.isFinite(extent) || extent <= 0) {
                        throw new TypeError('Invalid Compose lazy item options');
                    }
                    var slot = 'compose:lazy:' + spec.key;
                    var ref = useRef(slot, { start: 0, end: size });
                    var start = Math.min(ref.current.start, Math.max(0, count - size));
                    var end = Math.min(count, Math.max(start, ref.current.end,
                        ref.current.count === count ? start : start + size));
                    ref.current = { start: start, end: end, count: count };
                    var rows = [];
                    for (let i = start; i < end; i++) {
                        rows.push(effects.memo('compose:lazy-item:' + spec.key + ':' + i,
                            function() { return build(i); }, [runtime.contentRevision, count, extent, spec.variableExtent === true]));
                    }
                    function onRangeChanged(range) {
                        if (!range || !Number.isInteger(range.firstIndex) || !Number.isInteger(range.lastIndex) ||
                            range.firstIndex < 0 || range.firstIndex > range.lastIndex) {
                            throw new TypeError('Invalid Compose lazy item range');
                        }
                        var total = ref.current.count;
                        ref.current = { start: Math.min(total, range.firstIndex), end: Math.min(total, range.lastIndex), count: total };
                    }
                    viewportActions.add(onRangeChanged);
                    return {
                        content: rows,
                        viewport: { firstIndex: start, itemCount: count, itemExtent: extent,
                            variableExtent: spec.variableExtent === true, contentRevision: runtime.contentRevision,
                            onRangeChanged: onRangeChanged }
                    };
                }
                function useState(key, initialValue) {
                    var stateKey = String(key || '').trim();
                    if (!stateKey) {
                        throw new Error('useState key is required');
                    }
                    if (!Object.prototype.hasOwnProperty.call(runtime.stateStore, stateKey)) {
                        runtime.stateStore[stateKey] = initialValue;
                    }
                    return [
                        runtime.stateStore[stateKey],
                        function(nextValue) {
                            if (disposed) return;
                            runtime.stateStore[stateKey] = nextValue;
                            notifyStateChanged();
                        }
                    ];
                }

                function useMutable(key, initialValue) {
                    var stateKey = String(key || '').trim();
                    if (!stateKey) {
                        throw new Error('useMutable key is required');
                    }
                    if (!Object.prototype.hasOwnProperty.call(runtime.memoStore, stateKey)) {
                        runtime.memoStore[stateKey] = initialValue;
                    }
                    return [
                        runtime.memoStore[stateKey],
                        function(nextValue) {
                            if (disposed) return;
                            runtime.memoStore[stateKey] = nextValue;
                        }
                    ];
                }

                function useRef(key, initialValue) {
                    var stateKey = String(key || '').trim();
                    if (!stateKey) {
                        throw new Error('useRef key is required');
                    }
                    if (!Object.prototype.hasOwnProperty.call(runtime.memoStore, stateKey)) {
                        runtime.memoStore[stateKey] = { current: initialValue };
                    }
                    return runtime.memoStore[stateKey];
                }

                function useMemo(key, factory, deps) {
                    var memoKey = String(key || '').trim();
                    if (!memoKey) {
                        throw new Error('useMemo key is required');
                    }
                    if (!Object.prototype.hasOwnProperty.call(runtime.memoStore, memoKey)) {
                        runtime.memoStore[memoKey] =
                            typeof factory === 'function' ? factory() : factory;
                    }
                    return runtime.memoStore[memoKey];
                }

                function normalizeToolName(targetPackage, toolName) {
                    var basePackage = String(targetPackage || '').trim();
                    var normalizedTool = String(toolName || '').trim();
                    if (!normalizedTool) {
                        return '';
                    }
                    if (normalizedTool.indexOf(':') >= 0 || !basePackage) {
                        return normalizedTool;
                    }
                    return basePackage + ':' + normalizedTool;
                }

                function createNodeFactory(type) {
                    var nodeType = String(type || '');
                    return function(props, children) {
                        return createNode(nodeType, props, children);
                    };
                }

                function createWebViewController(key) {
                    var controllerKey = String(key || '').trim();
                    if (!controllerKey) {
                        throw new Error('webview controller key is required');
                    }
                    var descriptor = {
                        __composeWebViewController: true,
                        key: controllerKey,
                        routeInstanceId: runtime.routeInstanceId || '',
                        executionContextKey: runtime.executionContextKey || ''
                    };
                    function invokeControllerCommand(command, payload) {
                        return unwrapNativeResult(
                            invokeNative('composeWebViewControllerCommand', [
                                JSON.stringify({
                                    command: String(command || ''),
                                    key: controllerKey,
                                    routeInstanceId: runtime.routeInstanceId || '',
                                    executionContextKey: runtime.executionContextKey || '',
                                    payload: normalizePropValue(
                                        payload && typeof payload === 'object'
                                            ? payload
                                            : {}
                                    )
                                })
                            ]),
                            'compose webview controller command failed'
                        );
                    }
                    function nextWebViewControllerCallbackId() {
                        return '__operit_compose_webview_' + Date.now() + '_' + Math.random().toString(36).slice(2, 10);
                    }
                    function invokeControllerCommandSuspend(command, payload) {
                        if (typeof Promise !== 'function') {
                            throw new Error('Promise is required for suspend webview controller command');
                        }
                        return new Promise(function(resolve, reject) {
                            if (
                                typeof NativeInterface === 'undefined' ||
                                !NativeInterface ||
                                typeof NativeInterface.composeWebViewControllerCommandSuspend !== 'function'
                            ) {
                                reject(createUserFacingError('NativeInterface.composeWebViewControllerCommandSuspend is unavailable'));
                                return;
                            }
                            var root = typeof globalThis !== 'undefined'
                                ? globalThis
                                : (typeof window !== 'undefined' ? window : this);
                            var callbackTarget = typeof window !== 'undefined' ? window : root;
                            var callbackId = nextWebViewControllerCallbackId();
                            callbackTarget[callbackId] = function(result, isError) {
                                delete callbackTarget[callbackId];
                                try {
                                    if (isError) {
                                        reject(createUserFacingError(result.message, result));
                                        return;
                                    }
                                    resolve(
                                        unwrapNativeResult(
                                            result,
                                            'compose webview controller command failed'
                                        )
                                    );
                                } catch (callbackError) {
                                    reject(callbackError);
                                }
                            };
                            try {
                                NativeInterface.composeWebViewControllerCommandSuspend(
                                    JSON.stringify({
                                        command: String(command || ''),
                                        key: controllerKey,
                                        routeInstanceId: runtime.routeInstanceId || '',
                                        executionContextKey: runtime.executionContextKey || '',
                                        payload: normalizePropValue(
                                            payload && typeof payload === 'object'
                                                ? payload
                                            : {}
                                        )
                                    }),
                                    callbackId
                                );
                            } catch (invokeError) {
                                delete callbackTarget[callbackId];
                                reject(invokeError);
                            }
                        });
                    }
                    function defineMethod(target, name, handler) {
                        Object.defineProperty(target, name, {
                            configurable: false,
                            enumerable: false,
                            writable: false,
                            value: handler
                        });
                    }

                    var controller = cloneObject(descriptor);
                    defineMethod(controller, 'toJSON', function() {
                        return cloneObject(descriptor);
                    });
                    defineMethod(controller, 'loadUrl', function(url, headers) {
                        var finalUrl = String(url || '').trim();
                        if (!finalUrl) {
                            throw new Error('webview controller loadUrl requires a non-empty url');
                        }
                        invokeControllerCommand('loadUrl', {
                            url: finalUrl,
                            headers: headers && typeof headers === 'object' ? headers : {}
                        });
                    });
                    defineMethod(controller, 'loadHtml', function(html, options) {
                        invokeControllerCommand('loadHtml', {
                            html: html == null ? '' : String(html),
                            options: options && typeof options === 'object' ? options : {}
                        });
                    });
                    defineMethod(controller, 'reload', function() {
                        invokeControllerCommand('reload', {});
                    });
                    defineMethod(controller, 'stopLoading', function() {
                        invokeControllerCommand('stopLoading', {});
                    });
                    defineMethod(controller, 'goBack', function() {
                        invokeControllerCommand('goBack', {});
                    });
                    defineMethod(controller, 'goForward', function() {
                        invokeControllerCommand('goForward', {});
                    });
                    defineMethod(controller, 'clearHistory', function() {
                        invokeControllerCommand('clearHistory', {});
                    });
                    defineMethod(controller, 'evaluateJavascript', function(script) {
                        return Promise.resolve(
                            invokeControllerCommandSuspend('evaluateJavascript', {
                                script: script == null ? '' : String(script)
                            })
                        );
                    });
                    defineMethod(controller, 'getState', function() {
                        return invokeControllerCommand('getState', {});
                    });
                    defineMethod(controller, 'addJavascriptInterface', function(name, object) {
                        var interfaceName = String(name || '').trim();
                        if (!interfaceName) {
                            throw new Error('webview controller addJavascriptInterface requires a non-empty name');
                        }
                        if (!object || typeof object !== 'object' || Array.isArray(object)) {
                            throw new Error('webview controller addJavascriptInterface requires an object');
                        }
                        invokeControllerCommand('addJavascriptInterface', {
                            name: interfaceName,
                            object: object
                        });
                    });
                    defineMethod(controller, 'removeJavascriptInterface', function(name) {
                        var interfaceName = String(name || '').trim();
                        if (!interfaceName) {
                            throw new Error('webview controller removeJavascriptInterface requires a non-empty name');
                        }
                        invokeControllerCommand('removeJavascriptInterface', {
                            name: interfaceName
                        });
                    });
                    return controller;
                }

                function createModifierProxy(ops) {
                    var chain = Array.isArray(ops) ? ops.slice() : [];
                    var target = {
                        __modifierOps: chain
                    };
                    return new Proxy(target, {
                        get: function(_target, key) {
                            if (key === '__modifierOps') {
                                return chain;
                            }
                            if (key === 'toJSON') {
                                return function() {
                                    return { __modifierOps: chain.slice() };
                                };
                            }
                            if (key === 'then') {
                                return undefined;
                            }
                            if (typeof key !== 'string') {
                                return undefined;
                            }
                            return function() {
                                var args = [];
                                for (var i = 0; i < arguments.length; i += 1) {
                                    args.push(normalizePropValue(arguments[i], true));
                                }
                                var next = chain.slice();
                                next.push({
                                    name: key,
                                    args: args
                                });
                                return createModifierProxy(next);
                            };
                        }
                    });
                }

                function createColorToken(name, alpha) {
                    return {
                        __colorToken: String(name || ''),
                        alpha: typeof alpha === 'number' ? alpha : undefined,
                        copy: function(options) {
                            var nextAlpha = options && typeof options.alpha === 'number' ? options.alpha : alpha;
                            return createColorToken(name, nextAlpha);
                        }
                    };
                }

                var themeListeners = new Set();
                var currentTheme = null;
                function setHostTheme(snapshot) {
                    if (!effects || !snapshot || disposed) return;
                    var colors = Object.freeze(Object.assign({}, snapshot.colors));
                    currentTheme = Object.freeze({ brightness: snapshot.brightness, colors: colors });
                    contentInvalidated = true;
                    var published = currentTheme;
                    themeListeners.forEach(function(listener) {
                        Promise.resolve().then(function() {
                            if (!disposed && themeListeners.has(listener)) return listener(published);
                        }).catch(function(error) { console.error('compose_dsl theme listener failed:', error); });
                    });
                }
                setHostTheme(options.__operit_ui_theme);
                var MaterialTheme = {
                    colorScheme: new Proxy({}, {
                        get: function(_target, key) {
                            if (typeof key !== 'string') {
                                return undefined;
                            }
                            return createColorToken(key);
                        }
                    })
                };

                var uiProxy = new Proxy({}, {
                    get: function(_target, key) {
                        if (typeof key !== 'string') {
                            return undefined;
                        }
                        return createNodeFactory(key);
                    }
                });

                var ctx = {
                    MaterialTheme: MaterialTheme,
                    useState: useState,
                    useMutable: useMutable,
                    useRef: useRef,
                    useMemo: useMemo,
                    callTool: function(toolName, params) {
                        return pageToolCall(toolName, params || {});
                    },
                    toolCall: function() {
                        return pageToolCall.apply(null, arguments);
                    },
                    getEnv: function(key) {
                        if (runtime.callRuntime && typeof runtime.callRuntime.getEnv === 'function') {
                            return runtime.callRuntime.getEnv(key);
                        }
                        return undefined;
                    },
                    setEnv: function(key, value) {
                        invokeNative('setEnv', [
                            String(key || ''),
                            value === undefined || value === null ? '' : String(value)
                        ]);
                        return Promise.resolve();
                    },
                    setEnvs: function(values) {
                        var payload = values && typeof values === 'object' ? values : {};
                        invokeNative('setEnvs', [JSON.stringify(payload)]);
                        return Promise.resolve();
                    },
                    navigate: function(route, args) {
                        var routeId = String(route || '').trim();
                        if (!routeId) {
                            return Promise.reject(createUserFacingError('route is required'));
                        }
                        invokeNative('navigateToRoute', [
                            routeId,
                            JSON.stringify(args && typeof args === 'object' ? args : {})
                        ]);
                        return Promise.resolve();
                    },
                    listRoutes: function() {
                        var json = invokeNative('listRoutes', []);
                        if (typeof json !== 'string' || !json.trim()) {
                            return [];
                        }
                        try {
                            var parsed = JSON.parse(json);
                            return Array.isArray(parsed) ? parsed : [];
                        } catch (e) {
                            return [];
                        }
                    },
                    getHostRoutes: function() {
                        var json = invokeNative('listHostRoutes', []);
                        if (typeof json !== 'string' || !json.trim()) {
                            return [];
                        }
                        try {
                            var parsed = JSON.parse(json);
                            return Array.isArray(parsed) ? parsed : [];
                        } catch (e) {
                            return [];
                        }
                    },
                    showToast: function(message) {
                        return pageToolCall('toast', { message: String(message || '') });
                    },
                    reportError: function(error) {
                        console.error('compose_dsl reportError:', error);
                        return Promise.resolve();
                    },
                    createWebViewController: function(key) {
                        return createWebViewController(key);
                    },
                    openFilePicker: function(options) {
                        if (typeof Promise !== 'function') {
                            throw new Error('Promise is required for openFilePicker');
                        }
                        return new Promise(function(resolve, reject) {
                            if (
                                typeof NativeInterface === 'undefined' ||
                                !NativeInterface ||
                                typeof NativeInterface.composeOpenFilePickerSuspend !== 'function'
                            ) {
                                reject(createUserFacingError('NativeInterface.composeOpenFilePickerSuspend is unavailable'));
                                return;
                            }
                            var root = typeof globalThis !== 'undefined'
                                ? globalThis
                                : (typeof window !== 'undefined' ? window : this);
                            var callbackTarget = typeof window !== 'undefined' ? window : root;
                            var callbackId =
                                '__operit_compose_file_picker_' +
                                Date.now() +
                                '_' +
                                Math.random().toString(36).slice(2, 10);
                            callbackTarget[callbackId] = function(result, isError) {
                                delete callbackTarget[callbackId];
                                try {
                                    if (isError) {
                                        reject(createUserFacingError(result.message, result));
                                        return;
                                    }
                                    resolve(
                                        unwrapNativeResult(
                                            result,
                                            'openFilePicker failed'
                                        )
                                    );
                                } catch (callbackError) {
                                    reject(callbackError);
                                }
                            };
                            try {
                                NativeInterface.composeOpenFilePickerSuspend(
                                    JSON.stringify({
                                        routeInstanceId: runtime.routeInstanceId || '',
                                        executionContextKey: runtime.executionContextKey || '',
                                        options: normalizePropValue(
                                            options && typeof options === 'object'
                                                ? options
                                                : {}
                                        )
                                    }),
                                    callbackId
                                );
                            } catch (invokeError) {
                                delete callbackTarget[callbackId];
                                reject(invokeError);
                            }
                        });
                    },
                    measureText: function(options) {
                        var payload = options && typeof options === 'object' ? options : {};
                        var json = invokeNative('measureComposeText', [JSON.stringify(payload)]);
                        if (typeof json !== 'string' || !json.trim()) {
                            throw new Error('measureText failed to return data');
                        }
                        return JSON.parse(json);
                    },
                    getModuleSpec: function() {
                        return runtime.moduleSpec;
                    },
                    formatTemplate: function(template, values) {
                        return formatTemplateInternal(template, values);
                    },
                    getCurrentPackageName: function() {
                        return runtime.packageName || undefined;
                    },
                    getCurrentToolPkgId: function() {
                        return runtime.toolPkgId || undefined;
                    },
                    getCurrentUiModuleId: function() {
                        return runtime.uiModuleId || undefined;
                    },
                    isPackageImported: function(packageName) {
                        var target = resolvePackageName(packageName);
                        if (!target) {
                            return Promise.resolve(false);
                        }
                        var result = invokeNative('isPackageImported', [target]);
                        if (result === true || result === false || result === 'true' || result === 'false') {
                            return Promise.resolve(result === true || result === 'true');
                        }
                        return pageToolCall('is_package_imported', { package_name: target });
                    },
                    importPackage: function(packageName) {
                        var target = resolvePackageName(packageName);
                        if (!target) {
                            return Promise.resolve('');
                        }
                        var result = invokeNative('importPackage', [target]);
                        if (result !== undefined && result !== null) {
                            return Promise.resolve(result);
                        }
                        return pageToolCall('import_package', { package_name: target });
                    },
                    removePackage: function(packageName) {
                        var target = resolvePackageName(packageName);
                        if (!target) {
                            return Promise.resolve('');
                        }
                        var result = invokeNative('removePackage', [target]);
                        if (result !== undefined && result !== null) {
                            return Promise.resolve(result);
                        }
                        return pageToolCall('remove_package', { package_name: target });
                    },
                    usePackage: function(packageName) {
                        var target = resolvePackageName(packageName);
                        if (!target) {
                            return Promise.resolve('');
                        }
                        var result = invokeNative('usePackage', [target]);
                        if (result !== undefined && result !== null) {
                            return Promise.resolve(result);
                        }
                        return pageToolCall('use_package', { package_name: target });
                    },
                    listImportedPackages: function() {
                        var json = invokeNative('listImportedPackagesJson', []);
                        if (typeof json === 'string' && json.trim()) {
                            try {
                                return Promise.resolve(JSON.parse(json));
                            } catch (e) {
                                return Promise.resolve([]);
                            }
                        }
                        return pageToolCall('list_imported_packages', {});
                    },
                    resolveToolName: function(request) {
                        var req = request && typeof request === 'object' ? request : {};
                        var packageName = String(req.packageName || runtime.packageName || '');
                        var subpackageId = String(req.subpackageId || '');
                        var toolName = String(req.toolName || '');
                        var preferImported = req.preferImported === false ? 'false' : 'true';
                        if (!toolName) {
                            return Promise.resolve('');
                        }
                        var result = invokeNative('resolveToolName', [
                            packageName,
                            subpackageId,
                            toolName,
                            preferImported
                        ]);
                        if (typeof result === 'string' && result.trim()) {
                            return Promise.resolve(result);
                        }
                        return Promise.resolve(normalizeToolName(packageName, toolName));
                    },
                    h: function(type, props, children) {
                        return createNode(String(type || ''), props, children);
                    },
                    Modifier: createModifierProxy([]),
                    UI: uiProxy
                };

                if (effects) {
                    if (runtime.callRuntime && runtime.callRuntime.business) {
                        ctx.saveFile = async function(options) {
                            requireActive();
                            return runtime.callRuntime.business.invoke('page.save',options);
                        };
                    }
                    ctx.Theme = {
                        getCurrent: function() {
                            requireActive();
                            if (!currentTheme) throw new Error('Compose theme is unavailable without a UI host');
                            return currentTheme;
                        },
                        subscribe: function(listener) {
                            requireActive();
                            if (typeof listener !== 'function') throw new TypeError('Theme listener must be a function');
                            var subscription = function(value) { return listener(value); };
                            themeListeners.add(subscription);
                            return function() { themeListeners.delete(subscription); };
                        }
                    };
                    ctx.useEffect = effects.effect;
                    ctx.lazyItems = lazyItems;
                    ctx.useMemo = effects.memo;
                }
                return {
                    ctx: ctx,
                    executionContextKey: runtime.executionContextKey,
                    hasEffects: !!effects,
                    requireActive: requireActive,
                    beginCommand: function() { requireActive(); commands += 1; },
                    endCommand: function(noRender) {
                        commands -= 1;
                        // 终态渲染期间启动的效果可能再次写入状态，不能遗漏这一帧。
                        if (noRender && commands === 0) pendingFrame = false;
                        requestIdleFrame();
                    },
                    render: function(entry) {
                        requireActive();
                        if (!effects) return entry(ctx);
                        pendingFrame = false;
                        runtime.stateDirty = false;
                        if (!viewportPass || contentInvalidated) runtime.contentRevision += 1;
                        contentInvalidated = false;
                        viewportPass = false;
                        return effects.render(function() { return entry(ctx); });
                    },
                    dispose: function() {
                        if (disposed) return;
                        disposed = true;
                        runtime.stateDirty = false;
                        runtime.stateChangeListeners.length = 0;
                        themeListeners.clear();
                        currentTheme = null;
                        runtime.actionStore = {};
                        runtime.renderActionIds = {};
                        if (effects) effects.dispose();
                    },
                    state: runtime.stateStore,
                    memo: runtime.memoStore,
                    // 只有宿主专用的增量帧才更新投影，保留页面自己的 useState、memo 和回调。
                    updateRuntimeOptions: function(next) {
                        if (!effects || disposed) return;
                        if (next && next.__operit_ui_theme) setHostTheme(next.__operit_ui_theme);
                        var patch = next && next.__operit_host_state;
                        if (!patch || typeof patch !== 'object' || Array.isArray(patch)) return;
                        contentInvalidated = true;
                        Object.keys(patch).forEach(function(key) {
                            if (key !== '__proto__' && key !== 'constructor' && key !== 'prototype') {
                                runtime.stateStore[key] = patch[key];
                            }
                        });
                    },
                    setCallRuntime: function(nextCallRuntime) {
                        if (nextCallRuntime && typeof nextCallRuntime === 'object') {
                            runtime.callRuntime = nextCallRuntime;
                        }
                    },
                    getActionSnapshot: function() {
                        runtime.renderSequence += 1;
                        return {
                            contextId: runtime.actionContextId,
                            generation: runtime.renderSequence,
                            counter: runtime.actionCounter
                        };
                    },
                    retainActions: function(snapshot, actionIds) {
                        if (
                            snapshot.contextId !== runtime.actionContextId ||
                            snapshot.generation <= runtime.acknowledgedRenderSequence
                        ) {
                            return Object.keys(runtime.actionStore).length;
                        }
                        runtime.acknowledgedRenderSequence = snapshot.generation;
                        var retained = Object.create(null);
                        actionIds.forEach(function(id) { retained[id] = true; });
                        if (effects) effects.retainActions(retained);
                        // 界面确认提交后才释放旧树回调，尚未提交的新树及独立接口回调继续保留。
                        Object.keys(runtime.renderActionIds).forEach(function(id) {
                            if (runtime.renderActionIds[id] <= snapshot.counter && !retained[id]) {
                                delete runtime.actionStore[id];
                                delete runtime.renderActionIds[id];
                            }
                        });
                        return Object.keys(runtime.actionStore).length;
                    },
                    invokeAction: function(actionId, payload) {
                        requireActive();
                        var id = String(actionId || '').trim();
                        if (!id) {
                            throw new Error('compose action id is required');
                        }
                        var handler = runtime.actionStore[id];
                        if (typeof handler !== 'function') {
                            throw new Error('compose action not found: ' + id);
                        }
                        var normalizedPayload = payload;
                        if (
                            normalizedPayload &&
                            typeof normalizedPayload === 'object' &&
                            normalizedPayload.__composeTextFieldPayload === true &&
                            Object.prototype.hasOwnProperty.call(normalizedPayload, 'value')
                        ) {
                            normalizedPayload = normalizedPayload.value;
                        }
                        if (effects) viewportPass = viewportActions.has(handler);
                        return handler(normalizedPayload);
                    },
                    subscribeStateChange: subscribeStateChange,
                    flushStateChanges: flushPendingStateChanges
                };
            }

            return {
                createContext: createContext
            };
        })();
    """.trimIndent()
}
