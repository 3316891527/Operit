package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime
import com.ai.assistance.operit.data.theme.script.forMode
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal data class ThemeScriptEvaluation(
    val appearance: ThemeScriptAppearance,
    val textDecorators: ThemeTextDecorators,
    val adornments: ThemeMessageAdornments,
    val viewportReads: ThemeViewportReads,
)

/** 独立实例计算外观和消息装饰规则，消息正文由原生渲染器持有。 */
object ThemeScriptResolver {
    private fun runtime(): QuickJsNativeRuntime = QuickJsNativeRuntime.create(object : QuickJsNativeRuntime.HostBridge {
        override fun onCall(method: String, argsJson: String?): String? = error("Theme scripts do not expose native host calls")
    }).apply { setExecutionLimits(memoryBytes = 16L * 1024 * 1024, timeoutMs = 100) }

    /** 编辑时只编译 CommonJS 函数体，顶层语句与 render 均不会运行。 */
    fun checkSyntax(source: String, file: String) {
        ThemeResourceLimit.SourceBytes.check(source.toByteArray(Charsets.UTF_8).size.toLong(), resource = file)
        if (source.isBlank()) throw ThemeScriptFailure(ThemeSourceDiagnostic(file, "Theme script is empty", start = 0, end = source.length, line = 1, column = 1))
        val program = ThemeScriptProgram.commonJs(source, file)
        runtime().use { program.requireSuccess(it.compile(program.script, file), compiling = true) }
    }

    internal suspend fun resolve(
        bundle: ThemeScriptBundle,
        context: ThemeScriptContext,
        session: ThemeEvaluationSession? = null,
    ): ThemeScriptEvaluation =
        withContext(Dispatchers.Default) {
            runtime().use { runtime ->
                val previous = session?.previous(bundle.manifest, context.mode)
                // 只复用本会话同一份不可变清单已成功完成的校验；草稿替换后重新核验。
                if (previous == null) ThemeScriptContract.validate(bundle.manifest)
                ThemeResourceLimit.SourceBytes.check(bundle.source.toByteArray(Charsets.UTF_8).size.toLong(), resource = bundle.manifest.entry)
                val input = context.copy(appearance = bundle.manifest.appearance.forMode(context.mode))
                val encoded = ThemeScriptContract.json.encodeToString(input)
                val inputExpression = if (session == null) "freeze($encoded)" else "${ThemeViewportTrace.wrap}(freeze($encoded))"
                val prefix = prologue + "const input = " + inputExpression + ";\n" + moduleStart
                val program = ThemeScriptProgram(bundle.source, bundle.manifest.entry, prefix, suffix)
                program.requireSuccess(runtime.eval(program.script, bundle.manifest.entry))
                val result = runtime.callFunction("__okthemeRender", "[]", "oktheme.render")
                program.requireSuccess(result)
                val appearanceJson = requireNotNull(result.valueJson)
                val appearance = try {
                    if (previous != null && previous.appearanceJson == appearanceJson) previous.result.appearance
                    else ThemeScriptContract.decodeResult(appearanceJson, bundle.manifest).forMode(context.mode)
                } catch (failure: ThemeContractException) {
                    // 计算结果并非源码字面量，字段路径可确定，但不能杜撰返回值的源码行列。
                    throw ThemeScriptFailure(ThemeSourceDiagnostic("${bundle.manifest.entry} → render(context)", failure.reason, failure.path))
                }
                val decorators = runtime.callFunction("__okthemeTextDecorators", "[]", "oktheme.message.textDecorators")
                program.requireSuccess(decorators)
                val decoratorsJson = requireNotNull(decorators.valueJson)
                val textDecorators = try {
                    if (previous != null && previous.decoratorsJson == decoratorsJson) previous.result.textDecorators
                    else ThemeTextDecorators.decode(decoratorsJson, bundle.manifest.assets)
                } catch (failure: ThemeContractException) {
                    throw ThemeScriptFailure(ThemeSourceDiagnostic("${bundle.manifest.entry} → message.textDecorators(context)", failure.reason, failure.path))
                }
                val nodes = runtime.callFunction("__okthemeAdornments", "[]", "oktheme.message.adornments")
                program.requireSuccess(nodes)
                val adornmentsJson = requireNotNull(nodes.valueJson)
                val adornments = try {
                    if (previous != null && previous.adornmentsJson == adornmentsJson) previous.result.adornments
                    else ThemeMessageAdornments.decode(adornmentsJson)
                } catch (failure: ThemeContractException) {
                    throw ThemeScriptFailure(ThemeSourceDiagnostic("${bundle.manifest.entry} → message.adornments(context, msg)", failure.reason, failure.path))
                }
                // 返回值序列化期间也可能触发脚本 getter，最后一次性读取三个入口的合并记录。
                val reads = if (session == null) ThemeViewportReads.All else {
                    val fields = runtime.callFunction("__okthemeViewportReads", "[]", "oktheme.viewport")
                    program.requireSuccess(fields)
                    ThemeViewportReads(requireNotNull(fields.valueJson).toInt())
                }
                val evaluated = ThemeScriptEvaluation(appearance, textDecorators, adornments, reads)
                session?.commit(ThemeEvaluationSession.Last(
                    bundle.manifest, context.mode, appearanceJson, decoratorsJson, adornmentsJson, evaluated,
                ))
                evaluated
            }
        }

    // 只拼接当次输入和脚本正文，不对包含全部设置与资源清单的长字符串逐行去缩进。
    private val prologue = """
        "use strict";
        Object.defineProperty(globalThis, "NativeInterface", {
          value: undefined, writable: false, configurable: false
        });
        globalThis.__okthemeRender = (function () {
          const freezeObject = Object.freeze;
          const isFrozen = Object.isFrozen;
          const keys = Object.keys;
          const isArray = Array.isArray;
          const apply = Reflect.apply;
          const readRegExpSource = Function.call.bind(Object.getOwnPropertyDescriptor(RegExp.prototype, "source").get);
          const readRegExpFlags = Function.call.bind(Object.getOwnPropertyDescriptor(RegExp.prototype, "flags").get);
          function freeze(value) {
            if (value && typeof value === "object" && !isFrozen(value)) {
              keys(value).forEach(function (key) { freeze(value[key]); });
              freezeObject(value);
            }
            return value;
          }
    """.trimIndent() + "\n"

    private val moduleStart = """
          const module = { exports: {} };
          (function (module, exports) {
            "use strict";
    """.trimIndent() + "\n"

    private val suffix = "\n" + """
          })(module, module.exports);
          const theme = module.exports;
          if (!theme || theme.apiVersion !== 1 || typeof theme.render !== "function") {
            throw new Error("Expected module.exports = { apiVersion: 1, render(context) }");
          }
          ${ThemeAdornmentBindings.program}
          globalThis.__okthemeTextDecorators = function () {
            const message = theme.message;
            const textDecorators = message?.textDecorators;
            if (textDecorators === undefined) return [];
            if (typeof message !== "object" || isArray(message)) {
              throw new Error("Expected module.exports.message to be an object");
            }
            if (typeof textDecorators !== "function") {
              throw new Error("Expected message.textDecorators(context) to be a function");
            }
            const rules = apply(textDecorators, message, [input]);
            if (!isArray(rules) || rules.length > ${ThemeTextDecorators.MAX_RULES}) {
              throw new Error("Expected a synchronous array of at most ${ThemeTextDecorators.MAX_RULES} text decorators");
            }
            const result = [];
            for (let index = 0; index < rules.length; index++) {
              const rule = rules[index];
              if (!rule || typeof rule !== "object" || isArray(rule)) {
                result[index] = rule;
                continue;
              }
              const match = rule.match;
              // 用原生 getter 验证 RegExp，跨边界只传表达式与标志。
              let source;
              try { source = readRegExpSource(match); } catch (_) {}
              if (source !== undefined) {
                result[index] = { ...rule, match: { source, flags: readRegExpFlags(match) } };
              } else if (match && typeof match === "object" && !isArray(match) &&
                   ("markdown" in match || "anyOf" in match || "allOf" in match)) {
                result[index] = { ...rule, match };
              } else {
                result[index] = { ...rule, match: null };
              }
            }
            return result;
          };
          return function () {
            const result = theme.render(input);
            if (!result || typeof result !== "object" || typeof result.then === "function") {
              throw new Error("Theme render must return a synchronous appearance object");
            }
            return result;
          };
        })();
    """.trimIndent()
}
