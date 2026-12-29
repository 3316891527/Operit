package com.ai.assistance.operit.core.tools.javascript

internal fun buildComposeDslRuntimeWrappedScript(script: String): String {
    return """
        $script

        ;(function() {
            function __operit_is_promise(__value) {
                return !!(__value && typeof __value.then === 'function');
            }

            function __operit_wrap_compose_response(__bundle, __tree, __actionResult, __snapshot) {
                __bundle.requireActive();
                var __response = {
                    state: __bundle.state,
                    memo: __bundle.memo
                };
                if (typeof __tree !== 'undefined') {
                    __response.tree = __tree;
                    __response.__composeActions = __snapshot || __bundle.getActionSnapshot();
                }
                if (typeof __actionResult !== 'undefined') {
                    __response.actionResult = __actionResult;
                }
                return __response;
            }

            function __operit_build_compose_response(__bundle, __entry, __actionResult) {
                var __tree = __bundle.render(__entry);
                if (__operit_is_promise(__tree)) {
                    // 异步页面按开始渲染的顺序编号，晚返回的旧树不能冒充最新一帧。
                    var __snapshot = __bundle.hasEffects ? __bundle.getActionSnapshot() : null;
                    return __tree.then(function(__resolvedTree) {
                        return __operit_wrap_compose_response(
                            __bundle,
                            __resolvedTree,
                            __actionResult,
                            __snapshot
                        );
                    });
                }
                return __operit_wrap_compose_response(__bundle, __tree, __actionResult);
            }

            function __operitResolveComposeEntry(options) {
                // 明确登记的入口只能来自当前模块。页面名不是路由 id，找不到时要报告原始错误。
                var spec = options.moduleSpec;
                if (spec && Object.prototype.hasOwnProperty.call(spec, 'screenExport')) {
                    var name = spec.screenExport;
                    if (typeof name !== 'string' || !name.trim() || name !== name.trim() || name.startsWith('__operit_')) {
                        throw new Error('Invalid compose_dsl screen export');
                    }
                    var namespace = typeof module !== 'undefined' && module && module.exports;
                    if (name === 'default' && typeof namespace === 'function') return namespace;
                    if (namespace && Object.prototype.hasOwnProperty.call(namespace, name) &&
                        typeof namespace[name] === 'function') {
                        return namespace[name];
                    }
                    throw new Error('compose_dsl entry not found: ' + spec.screen + ' export ' + name);
                }
                try {
                    if (typeof module !== 'undefined' && module && module.exports) {
                        if (typeof module.exports.default === 'function') {
                            return module.exports.default;
                        }
                        if (typeof module.exports.Screen === 'function') {
                            return module.exports.Screen;
                        }
                    }
                    if (typeof exports !== 'undefined' && exports) {
                        if (typeof exports.default === 'function') {
                            return exports.default;
                        }
                        if (typeof exports.Screen === 'function') {
                            return exports.Screen;
                        }
                    }
                    if (typeof window !== 'undefined') {
                        if (typeof window.default === 'function') {
                            return window.default;
                        }
                        if (typeof window.Screen === 'function') {
                            return window.Screen;
                        }
                    }
                } catch (e) {
                    console.error('resolve compose entry failed:', e);
                }
                return null;
            }

            function __operit_dispose_compose_dsl() {
                var bundle = globalThis.__operit_compose_bundle;
                if (!bundle) return;
                globalThis.__operit_compose_bundle = null;
                globalThis.__operit_compose_entry = null;
                bundle.dispose();
            }
            function __operit_render_compose_dsl(__runtimeOptions) {
                if (typeof OperitComposeDslRuntime === 'undefined') {
                    throw new Error('OperitComposeDslRuntime bridge is not initialized');
                }
                var __root = typeof globalThis !== 'undefined'
                    ? globalThis
                    : (typeof window !== 'undefined' ? window : this);
                var __activeCallRuntime =
                    typeof __root.__operit_call_runtime_ref === 'object' && __root.__operit_call_runtime_ref
                        ? __root.__operit_call_runtime_ref
                        : null;
                var __options = __runtimeOptions && typeof __runtimeOptions === 'object'
                    ? Object.assign({}, __runtimeOptions)
                    : {};
                if (__activeCallRuntime) {
                    __options.__operit_call_runtime = __activeCallRuntime;
                }
                var __bundle = OperitComposeDslRuntime.createContext(__options);
                var __entry = __operitResolveComposeEntry(__options);
                if (typeof __entry !== 'function') {
                    throw new Error(
                        'compose_dsl entry function not found, expected default export or Screen function'
                    );
                }
                if (__activeCallRuntime && typeof __bundle.setCallRuntime === 'function') {
                    __bundle.setCallRuntime(__activeCallRuntime);
                }
                var previous = __root.__operit_compose_bundle;
                if (previous && previous.hasEffects) {
                    if (__bundle.hasEffects && __root.__operit_compose_entry === __entry &&
                        previous.executionContextKey === __bundle.executionContextKey &&
                        previous.sessionId === String(__options.__operit_compose_session_id || '')) {
                        return __operit_rerender_compose_dsl(__options);
                    }
                    __operit_dispose_compose_dsl();
                }
                __bundle.sessionId = String(__options.__operit_compose_session_id || '');
                __root.__operit_compose_bundle = __bundle;
                __root.__operit_compose_entry = __entry;
                function failMount(error) {
                    if (__bundle.hasEffects && __root.__operit_compose_bundle === __bundle) {
                        try { __operit_dispose_compose_dsl(); }
                        catch (cleanupError) { console.error('compose_dsl cleanup failed:', cleanupError); }
                    }
                    throw error;
                }
                try {
                    var response = __operit_build_compose_response(__bundle, __entry);
                    return __operit_is_promise(response) ? response.catch(failMount) : response;
                } catch (error) {
                    return failMount(error);
                }
            }

            function __operit_rerender_compose_dsl(__runtimeOptions) {
                var __root = typeof globalThis !== 'undefined'
                    ? globalThis
                    : (typeof window !== 'undefined' ? window : this);
                var __bundle = __root.__operit_compose_bundle;
                var __entry = __root.__operit_compose_entry;
                if (!__bundle || typeof __entry !== 'function') {
                    throw new Error('compose_dsl runtime is not initialized, render first');
                }
                var __activeCallRuntime =
                    typeof __root.__operit_call_runtime_ref === 'object' && __root.__operit_call_runtime_ref
                        ? __root.__operit_call_runtime_ref
                        : null;
                var __options = __runtimeOptions && typeof __runtimeOptions === 'object'
                    ? Object.assign({}, __runtimeOptions)
                    : {};
                if (__activeCallRuntime) {
                    __options.__operit_call_runtime = __activeCallRuntime;
                }
                if (typeof __bundle.updateRuntimeOptions === 'function') {
                    __bundle.updateRuntimeOptions(__options);
                }
                if (__activeCallRuntime && typeof __bundle.setCallRuntime === 'function') {
                    __bundle.setCallRuntime(__activeCallRuntime);
                }
                return __operit_build_compose_response(__bundle, __entry);
            }

            function __operit_dispatch_compose_dsl_action(__actionRequest) {
                var __root = typeof globalThis !== 'undefined'
                    ? globalThis
                    : (typeof window !== 'undefined' ? window : this);
                var __bundle = __root.__operit_compose_bundle;
                var __entry = __root.__operit_compose_entry;
                if (!__bundle || typeof __entry !== 'function') {
                    throw new Error('compose_dsl runtime is not initialized, render first');
                }
                if (typeof __bundle.invokeAction !== 'function') {
                    throw new Error('compose_dsl runtime action bridge is not available');
                }
                var __activeCallRuntime =
                    typeof __root.__operit_call_runtime_ref === 'object' && __root.__operit_call_runtime_ref
                        ? __root.__operit_call_runtime_ref
                        : null;

                var __request =
                    __actionRequest && typeof __actionRequest === 'object'
                        ? __actionRequest
                        : {};
                var __runtimeOptions = Object.assign({}, __request);
                if (__activeCallRuntime) {
                    __runtimeOptions.__operit_call_runtime = __activeCallRuntime;
                }
                if (typeof __bundle.updateRuntimeOptions === 'function') {
                    __bundle.updateRuntimeOptions(__runtimeOptions);
                }
                if (__activeCallRuntime && typeof __bundle.setCallRuntime === 'function') {
                    __bundle.setCallRuntime(__activeCallRuntime);
                }
                var __actionId = String(
                    __request.__action_id || __request.actionId || ''
                ).trim();
                if (!__actionId) {
                    throw new Error('compose action id is required');
                }

                var __payload =
                    Object.prototype.hasOwnProperty.call(__request, '__action_payload')
                        ? __request.__action_payload
                        : __request.payload;
                var __noRender =
                    __payload &&
                    typeof __payload === 'object' &&
                    (__payload.__no_render === true ||
                        __payload.__noRender === true ||
                        __payload.__local === true);

                function __operit_send_intermediate_result(__value) {
                    if (typeof sendIntermediateResult !== 'function') {
                        return;
                    }
                    sendIntermediateResult(__value);
                }

                var __actionSettled = false;
                var __finalizing = false;
                var __intermediateRenderQueued = false;
                var __intermediateRenderInFlight = false;
                var __unsubscribeStateChange = null;

                function __operit_finalize_action() {
                    if (__actionSettled) return;
                    __actionSettled = true;
                    if (typeof __unsubscribeStateChange === 'function') {
                        try {
                            __unsubscribeStateChange();
                        } catch (__unsubscribeError) {
                        }
                        __unsubscribeStateChange = null;
                    }
                    __bundle.endCommand(__noRender);
                }

                function __operit_render_and_send_intermediate() {
                    if (__actionSettled || __finalizing || __root.__operit_compose_bundle !== __bundle) {
                        return null;
                    }
                    try {
                        var __intermediateResponse = __operit_build_compose_response(__bundle, __entry);
                        if (__operit_is_promise(__intermediateResponse)) {
                            return __intermediateResponse.then(function(__resolvedIntermediate) {
                                if (!__actionSettled && !__finalizing) {
                                    __operit_send_intermediate_result(__resolvedIntermediate);
                                }
                            });
                        }
                        __operit_send_intermediate_result(__intermediateResponse);
                    } catch (__intermediateError) {
                        try {
                            console.warn('compose intermediate render failed:', __intermediateError);
                        } catch (__ignore) {
                        }
                    }
                    return null;
                }

                function __operit_process_intermediate_queue() {
                    if (__actionSettled || __intermediateRenderInFlight || !__intermediateRenderQueued) {
                        return;
                    }
                    __intermediateRenderQueued = false;
                    __intermediateRenderInFlight = true;
                    var __renderResult = __operit_render_and_send_intermediate();
                    if (__operit_is_promise(__renderResult)) {
                        __renderResult.then(
                            function() {},
                            function() {}
                        ).then(function() {
                            __intermediateRenderInFlight = false;
                            if (__intermediateRenderQueued && !__actionSettled) {
                                __operit_process_intermediate_queue();
                            }
                        });
                        return;
                    }
                    __intermediateRenderInFlight = false;
                    if (__intermediateRenderQueued && !__actionSettled) {
                        __operit_process_intermediate_queue();
                    }
                }

                function __operit_schedule_intermediate_render() {
                    if (__actionSettled) {
                        return;
                    }
                    __intermediateRenderQueued = true;
                    Promise.resolve().then(function() {
                        __operit_process_intermediate_queue();
                    });
                }

                function __operit_flush_state_changes() {
                    if (!__bundle || typeof __bundle.flushStateChanges !== 'function') {
                        return Promise.resolve();
                    }
                    try {
                        var __flushResult = __bundle.flushStateChanges();
                        if (__operit_is_promise(__flushResult)) {
                            return __flushResult;
                        }
                    } catch (__flushError) {
                        try {
                            console.warn('compose state flush failed:', __flushError);
                        } catch (__ignore) {
                        }
                    }
                    return Promise.resolve();
                }

                function __operit_build_final_response(__actionResult) {
                    // 二代动作开始交付终态后不再发送可能乱序的中间树。
                    __finalizing = __bundle.hasEffects;
                    return __operit_flush_state_changes().then(function() {
                        if (__noRender) {
                            return __operit_wrap_compose_response(
                                __bundle,
                                undefined,
                                __actionResult
                            );
                        }
                        return __operit_build_compose_response(
                            __bundle,
                            __entry,
                            __actionResult
                        );
                    });
                }

                __bundle.beginCommand();
                if (typeof __bundle.subscribeStateChange === 'function') {
                    if (!__noRender) {
                        __unsubscribeStateChange = __bundle.subscribeStateChange(function() {
                            __operit_schedule_intermediate_render();
                        });
                    }
                }

                var __maybePromise;
                try {
                    __maybePromise = __bundle.invokeAction(__actionId, __payload);
                } catch (__actionError) {
                    __operit_finalize_action();
                    throw __actionError;
                }
                if (__operit_is_promise(__maybePromise) && !__noRender) {
                    // 异步动作等待期间仍交付可见进度。
                    __operit_schedule_intermediate_render();
                }
                // 终态渲染也可能抛错，成功与失败都必须解除动作监听。
                var result = __operit_is_promise(__maybePromise)
                    ? Promise.resolve(__maybePromise).then(__operit_build_final_response)
                    : __operit_build_final_response(__maybePromise);
                return result.then(function(response) {
                    __operit_finalize_action();
                    __bundle.requireActive();
                    return response;
                }, function(error) {
                    __operit_finalize_action();
                    throw error;
                });
            }

            if (typeof exports !== 'undefined' && exports) {
                exports.__operit_render_compose_dsl = __operit_render_compose_dsl;
                exports.__operit_rerender_compose_dsl = __operit_rerender_compose_dsl;
                exports.__operit_dispatch_compose_dsl_action =
                    __operit_dispatch_compose_dsl_action;
            }
            if (typeof module !== 'undefined' && module && module.exports) {
                module.exports.__operit_render_compose_dsl = __operit_render_compose_dsl;
                module.exports.__operit_rerender_compose_dsl = __operit_rerender_compose_dsl;
                module.exports.__operit_dispatch_compose_dsl_action =
                    __operit_dispatch_compose_dsl_action;
            }
            var __root = typeof globalThis !== 'undefined'
                ? globalThis
                : (typeof window !== 'undefined' ? window : this);
            __root.__operit_dispose_compose_dsl = __operit_dispose_compose_dsl;
            __root.__operit_render_compose_dsl = __operit_render_compose_dsl;
            __root.__operit_rerender_compose_dsl = __operit_rerender_compose_dsl;
            __root.__operit_dispatch_compose_dsl_action =
                __operit_dispatch_compose_dsl_action;
        })();
    """.trimIndent()
}
