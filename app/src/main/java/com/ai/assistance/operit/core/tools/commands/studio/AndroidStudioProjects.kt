package com.ai.assistance.operit.core.tools.commands.studio

import com.ai.assistance.operit.data.theme.studio.LocalThemeUpgrade
import android.content.Context
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.core.tools.commands.PlatformSettingsTargets
import com.ai.assistance.operit.core.tools.commands.theme.editor.ThemeCommandRevision
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.data.character.ActivePrompt
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.StudioInputs
import com.ai.assistance.operit.data.theme.studio.AndroidStudioAssets
import com.ai.assistance.operit.data.theme.studio.AndroidStudioPreview
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraftStore
import com.ai.assistance.operit.data.theme.studio.StudioVault
import java.io.File
import android.net.Uri
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.preferences.DisplayPreferencesManager
import com.ai.assistance.operit.data.theme.studio.StudioDraftAccess
import com.ai.assistance.operit.data.theme.studio.StudioPackages
import com.ai.assistance.operit.data.theme.studio.sameContent
import kotlinx.serialization.json.put
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject

/** 私有工程身份只取宿主当前调用。命令中的 target 参数用于定位，不作为凭证。 */
internal class AndroidStudioProjects(
    private val context: Context,
    private val env: StudioEnvironment,
    private val turn: StudioMediaTurn?,
    authorizeLinux: (String) -> Boolean,
    authorize: (String) -> Boolean,
) : StudioProjectHost, StudioDeliveryPort {
    private val inputs = StudioInputs(context, env, authorizeLinux, authorize)
    private val targets = PlatformSettingsTargets(context)
    private val preferences = UserPreferencesManager.getInstance(context)
    private val prompts = ActivePromptManager.getInstance(context)
    private val editors = StudioEditors.live
    private val packages = StudioPackages(context, inputs)
    private lateinit var prompt: ActivePrompt
    private lateinit var layout: ChatLayoutSettings
    private var userAvatar: String? = null
    private var applied: String? = null
    private lateinit var snapshot: ThemePreferenceValues
    private fun environment(target: StudioBinding, params: JsonObject) =
        StudioRenderEnvironment.select(target, snapshot, params) {
            val host = StudioNativePreview.viewport()
            if (host != null) host else {
                val resources = context.resources
                val metrics = resources.displayMetrics
                ThemeScriptViewport.fromPixels(metrics.widthPixels, metrics.heightPixels, metrics.density, resources.configuration.fontScale)
            }
        }
    private lateinit var draft: File

    fun projects(): StudioProjects {
        val chat = env.chatId?.takeIf(String::isNotBlank) ?: reject("PERMISSION_DENIED", "Conversation required")
        val scope = fingerprint(chat, env.cardId.orEmpty())
        val assets = AndroidStudioAssets(context, inputs, turn)
        val debug = StudioNativePreview.runtime?.let { StudioDebug(StudioAnalysis(it, assets), ::environment) }
        return StudioProjects(StudioVault(context.filesDir, scope), this, scope, assets, debug, AndroidStudioPreview(context.cacheDir, turn), this)
    }

    private suspend fun avatar() = DisplayPreferencesManager.getInstance(context).globalUserAvatarUri.first()

    private fun revision(type: String, id: String, values: ThemePreferenceValues, layout: ChatLayoutSettings, avatar: String?) =
        fingerprint(ThemeCommandRevision.of(type, id, values), layout.toString(), avatar.orEmpty())

    private suspend fun ensureTarget(target: StudioBinding) {
        val (values, currentLayout) = preferences.studioThemeState(prompt)
        val actual = revision(target.type, target.id, values, currentLayout, avatar())
        if (actual != target.targetRevision) reject("TARGET_CONFLICT", "Target changed") { put("target_revision", actual) }
    }

    override suspend fun resolve(type: String, id: String?): StudioBinding {
        val tool = AITool("theme_studio", listOfNotNull(
            env.chatId?.let { ToolParameter("__operit_package_chat_id", it) },
            env.cardId?.let { ToolParameter("__operit_package_caller_card_id", it) },
        ))
        val target = try {
            targets.resolve(tool, buildMap { put("target_type", type); if (id != null) put("target_id", id) })
        } catch (e: IllegalArgumentException) { reject("TARGET_NOT_FOUND", "No matching character or group") }
        prompt = target.prompt ?: reject("TARGET_NOT_FOUND", "Global user profile is not a script target")
        val (values, currentLayout) = preferences.studioThemeState(prompt)
        snapshot = values
        layout = currentLayout
        userAvatar = avatar()
        val revision = revision(target.type, target.id, values, layout, userAvatar)
        val key = "${target.type}:${target.id}"
        draft = ThemeStudioDraftStore.fileFor(context.filesDir, key)
        applied = values.string(ThemePreferenceValues.SCRIPT_URI_KEY)?.takeIf(String::isNotBlank)
        return StudioBinding(target.type, target.id, revision, StudioDraftAccess.version(draft), applied != null, editors.status(key))
    }

    override fun open(target: StudioBinding, params: JsonObject): ThemeStudioDraft = when (params.text("from")) {
        "studio" -> {
            if (!draft.isFile) reject("NO_STUDIO_PROJECT", "No stored studio draft")
            val copy = ThemeStudioDraftStore.read(draft)
            if (StudioDraftAccess.version(draft) != target.studioRevision) reject("STUDIO_CONFLICT", "Draft changed while opening")
            copy
        }
        "applied" -> {
            val reference = applied ?: reject("SOURCE_UNAVAILABLE", "Target has no active script")
            ThemeStudioDraft(ThemeScriptBundleStore.read(LocalThemeUpgrade.appliedFile(context.filesDir, reference)))
        }
        "preset" -> {
            val preset = params.text("preset_id")?.takeIf { it in env.presets } ?: reject("SOURCE_UNAVAILABLE", "Unknown preset")
            ThemeStudioDraft(ThemeScriptBundleStore.readPreset(context.assets, preset))
        }
        "blank" -> {
            val metadata = ThemeStudioMetadata(name = params.text("name").orEmpty(),
                id = "theme_" + UUID.randomUUID().toString().replace("-", ""),
                folders = listOf("assets/images", "assets/icons", "assets/fonts"))
            ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(ThemeScriptContract.API_VERSION, "assets/main.js", studio = metadata),
                ThemeScriptDefaults.SOURCE, emptyMap()))
        }
        else -> reject("INVALID_ARGUMENT", "Expected explicit project origin")
    }

    override fun source(input: JsonObject): String = try {
        inputs.read(input, ThemeResourceLimit.ResultBytes).decodeToString(throwOnInvalidSequence = true)
    } catch (e: java.nio.charset.CharacterCodingException) {
        reject("SOURCE_INVALID", "Expected UTF-8 source")
    }

    override fun authorize(action: String, details: JsonObject) {
        val purpose = if (action == "project_export" && details.text("profile") == "target") "project_export_target" else action
        if (action !in env.actions || env.authorizeStep?.invoke("commit_$purpose", details) != true) {
            reject("PERMISSION_DENIED", "External change not authorized")
        }
    }

    override fun importProject(input: JsonObject) = packages.importProject(input)

    override suspend fun export(target: StudioBinding, args: JsonObject, bundle: ThemeScriptBundle, dry: Boolean): JsonObject {
        ensureTarget(target)
        return packages.export(args, bundle, snapshot, layout, userAvatar, dry) { ensureTarget(target) }
    }

    override suspend fun saveStudio(target: StudioBinding, draft: ThemeStudioDraft, expected: String) =
        StudioDraftAccess.save(this.draft, expected, draft, target.key)

    override fun previous(): ThemeScriptBundle? = applied?.let {
        ThemeScriptBundleStore.read(LocalThemeUpgrade.appliedFile(context.filesDir, it))
    }

    override suspend fun active(target: StudioBinding) = prompts.getActivePrompt() == prompt

    private fun stageFile(bundle: ThemeScriptBundle): File {
        val file = ThemeScriptBundleStore.create(context.filesDir, bundle)
        try {
            if (!bundle.sameContent(ThemeScriptBundleStore.read(file))) reject("VERIFY_FAILED", "Cannot verify staged script")
            return file
        } catch (e: Exception) { file.delete(); throw e }
    }

    override suspend fun stage(target: StudioBinding, bundle: ThemeScriptBundle, session: String): String {
        val file = stageFile(bundle)
        return try {
            prompts.runThemeTransition {
                ensureTarget(target)
                editors.stage(target.key, session, Uri.fromFile(file).toString())
            }
        } catch (e: Exception) { file.delete(); throw e }
    }

    override suspend fun prepare(target: StudioBinding, next: ThemeScriptBundle?): StudioScriptWrite {
        val staged = next?.let(::stageFile)
        val reference = staged?.let { Uri.fromFile(it).toString() }
        val values = snapshot.withString(ThemePreferenceValues.SCRIPT_URI_KEY, reference)
        val expectedAfter = revision(target.type, target.id, values, layout, userAvatar)
        return StudioScriptWrite(expectedAfter, commit = {
            prompts.runThemeTransition {
                ensureTarget(target)
                preferences.setStudioScript(prompt, reference) { current, currentLayout ->
                    val actual = revision(target.type, target.id, current, currentLayout, userAvatar)
                    if (actual != target.targetRevision) reject("TARGET_CONFLICT", "Target changed during commit") { put("target_revision", actual) }
                    editors.ensureClean(target.key)
                }
                // DataStore 已完成写入，后续异常不能删除正在使用的文件或宣称未提交。
                try {
                    val (stored, storedLayout) = preferences.studioThemeState(prompt)
                    if (revision(target.type, target.id, stored, storedLayout, avatar()) != expectedAfter ||
                        stored.string(ThemePreferenceValues.SCRIPT_URI_KEY) != reference ||
                        staged != null && !checkNotNull(next).sameContent(ThemeScriptBundleStore.read(staged))) {
                        reject("COMMIT_UNKNOWN", "Role readback changed after commit")
                    }
                    editors.refresh(target.key, reference)
                } catch (e: Exception) { reject("COMMIT_UNKNOWN", "Role readback failed") }
            }
        }, discard = { staged?.delete() })
    }
}
