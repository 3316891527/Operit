package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.*
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

internal class StudioDebug(
    val analysis: StudioAnalysis,
    val environment: (StudioBinding, JsonObject) -> StudioRenderEnvironment,
)

/** 颜色由应用装配的原生配色实现生成；校验不需要启动工作室或等待前台绘制。 */
internal interface StudioScriptRuntime {
    fun compile(source: String, file: String)
    fun prepare(bundle: ThemeScriptBundle): (ThemeScriptAppearance) -> Unit
    suspend fun render(bundle: ThemeScriptBundle, environment: StudioRenderEnvironment, mode: String): ThemeScriptAppearance
}

internal data class StudioRenderEnvironment(
    val targetRevision: String,
    val values: ThemePreferenceValues,
    val viewport: ThemeScriptViewport,
    val inputStyle: String,
) {
    val id = fingerprint(targetRevision, viewport.toString(), inputStyle)

    fun settings(mode: String): ThemePreferenceValues = values.copy(
        strings = values.strings + mapOf("input_style" to inputStyle, "theme_mode" to mode),
        booleans = values.booleans + ("use_system_theme" to false),
    )

    companion object {
        fun select(target: StudioBinding, values: ThemePreferenceValues, params: JsonObject,
            device: () -> ThemeScriptViewport): StudioRenderEnvironment {
            val style = params.text("input_style") ?: values.string("input_style")
            if (style != "classic" && style != "agent") reject("UNSUPPORTED_CAPABILITY", "No matching input style")
            val viewport = params["viewport"]?.jsonObject?.let { spec ->
                fun dimension(name: String): Float = spec.getValue(name).jsonPrimitive.float.takeIf { it.isFinite() && it > 0f }
                    ?: reject("INVALID_ARGUMENT", "Invalid viewport dimension")
                ThemeScriptViewport(dimension("width_dp"), dimension("height_dp"), dimension("density"), dimension("font_scale"))
            } ?: device()
            if (viewport.widthDp <= 0f || viewport.heightDp <= 0f) reject("UNSUPPORTED_CAPABILITY", "Display dimensions unavailable")
            return StudioRenderEnvironment(target.targetRevision, values, viewport, style)
        }
    }
}

internal data class StudioCheck(val body: JsonObject, val results: Map<String, ThemeScriptAppearance>) {
    fun requireValid() {
        if (!body.flag("valid")) {
            val first = body.getValue("diagnostics").jsonArray.first().jsonObject
            throw StudioFailure(requireNotNull(first.text("code")), "Project validation failed", body)
        }
    }
}

/** 在候选草稿上验证。语法检查读待修原文，执行层绝不借用旧的有效工程。 */
internal class StudioAnalysis(private val runtime: StudioScriptRuntime, private val port: StudioAssetPort) {
    suspend fun check(draft: ThemeStudioDraft, params: JsonObject, environment: StudioRenderEnvironment?,
        stamp: String, level: String = params.text("level") ?: "full"): StudioCheck {
        val bundle = draft.bundle
        val manifest = bundle.manifest
        val entry = manifest.entry
        val files = listOf("theme.json", "manifest.json", entry)
        val selected = params.text("file")
        if (selected != null && (level != "syntax" || selected !in files)) {
            reject("INVALID_ARGUMENT", "Select a project source for syntax checks only")
        }
        if (level != "full" && listOf("modes", "viewport", "input_style").any { it in params }) {
            reject("INVALID_ARGUMENT", "Rendering parameters require full validation")
        }
        val issues = mutableListOf<JsonObject>()
        val checked = mutableListOf<String>()
        val outputs = linkedMapOf<String, ThemeScriptAppearance>()
        fun issue(code: String, stage: String, diagnostic: ThemeSourceDiagnostic, mode: String? = null, asset: String? = null) {
            issues.add(buildJsonObject {
                put("severity", "error"); put("code", code); put("stage", stage)
                put("file", diagnostic.file); put("message", diagnostic.reason.take(512))
                if (diagnostic.path.isNotEmpty()) put("path", diagnostic.path.strings())
                diagnostic.line?.let { put("line", it) }; diagnostic.column?.let { put("column", it) }
                mode?.let { put("mode", it) }; asset?.let { put("asset_id", it) }
            })
        }
        for (file in if (selected == null) files else listOf(selected)) {
            val raw = StudioSources.text(draft, file)
            if (file == entry) {
                try { runtime.compile(raw, file) }
                catch (e: ThemeScriptFailure) { issue("JS_COMPILE", "compile", e.diagnostic) }
            } else {
                val document = ThemeJsonDocument.parse(raw)
                val error = document.failure
                if (error != null) issue("SOURCE_INVALID", "parse", document.diagnostic(file, error))
                else if (level != "syntax" && file in StudioSources.pending(draft)) {
                    try {
                        if (file == "theme.json") ThemeScriptContract.decodeResult(raw, manifest)
                        else ThemeScriptContract.decodeManifest(raw)
                    } catch (e: ThemeContractException) {
                        issue("SOURCE_INVALID", "schema", document.diagnostic(file, e))
                    }
                }
            }
            if (level != "syntax" && file in StudioSources.pending(draft) && issues.none { it.text("file") == file }) {
                issue("SOURCE_PENDING", "schema", ThemeSourceDiagnostic(file, "Synchronize the pending source first"))
            }
        }
        var verify: ((ThemeScriptAppearance) -> Unit)? = null
        if (level != "syntax" && issues.isEmpty()) {
            var asset: String? = null
            try {
                ThemeScriptBundleStore.validate(bundle)
                for (id in manifest.assets.keys) {
                    asset = id
                    bundle.asset(id).metadata(port, verify = true)
                }
                asset = null
                verify = runtime.prepare(bundle)
                verify(manifest.appearance)
            } catch (e: CancellationException) { throw e }
            catch (e: ThemeResourceLimitException) { throw StudioSources.limitFailure(e) }
            catch (e: ThemeContractException) { issue("SOURCE_INVALID", "schema", ThemeSourceDiagnostic("manifest.json", e.reason, e.path)) }
            catch (e: Exception) {
                if (e is StudioFailure && e.code != "SOURCE_INVALID") throw e
                issue("SOURCE_INVALID", "asset", ThemeSourceDiagnostic("manifest.json", "Invalid project resource"), asset = asset)
            }
        }
        if (level == "full" && issues.isEmpty()) {
            val env = checkNotNull(environment)
            for (mode in modes(params)) {
                checked.add(mode)
                try {
                    val output = runtime.render(bundle, env, mode)
                    ThemeScriptContract.validate(output, manifest)
                    checkNotNull(verify).invoke(output)
                    outputs[mode] = output
                } catch (e: ThemeScriptFailure) {
                    val result = e.diagnostic.file != entry
                    issue(if (result) "RESULT_INVALID" else "JS_RUNTIME", if (result) "result" else "runtime",
                        e.diagnostic.copy(file = entry), mode)
                } catch (e: ThemeContractException) {
                    issue("RESULT_INVALID", "result", ThemeSourceDiagnostic(entry, e.reason, e.path), mode)
                } catch (e: ThemeResourceLimitException) { throw StudioSources.limitFailure(e) }
                catch (e: StudioFailure) { throw e }
                catch (e: IllegalArgumentException) {
                    issue("RESULT_INVALID", "result", ThemeSourceDiagnostic(entry, "Invalid script result"), mode)
                }
            }
        }
        return StudioCheck(buildJsonObject {
            put("valid", issues.isEmpty()); put("level", level); put("checked_modes", checked.strings())
            put("diagnostics", JsonArray(issues)); selected?.let { put("file", it) }
            putJsonObject("budget") {
                put("asset_count", manifest.assets.size); put("asset_bytes", bundle.assets.values.sumOf { it.size.toLong() })
                put("source_bytes", StudioSources.text(draft, entry).toByteArray().size)
                put("manifest_bytes", ThemeScriptContract.json.encodeToJsonElement(manifest).toString().toByteArray().size)
                put("maximum_bytes", ThemeScriptContract.MAX_BUNDLE_BYTES)
            }
            if (level == "full" && environment != null) {
                put("environment_id", environment.id); put("target_revision", environment.targetRevision)
                if (issues.isEmpty()) put("validation_id", fingerprint(stamp, environment.id, checked.joinToString()))
            }
        }, outputs)
    }

    companion object {
        fun modes(params: JsonObject): List<String> = params.text("mode")?.let { listOf(it) }
            ?: params["modes"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("light", "dark")
    }
}
