package com.ai.assistance.operit.core.tools.commands.studio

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
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject

/** 私有工程身份只取宿主当前调用。命令中的 target 参数用于定位，不作为凭证。 */
internal class AndroidStudioProjects(
    private val context: Context,
    private val env: StudioEnvironment,
    private val turn: StudioMediaTurn?,
    authorize: (String) -> Boolean,
) : StudioProjectHost {
    private val inputs = StudioInputs(context, authorize)
    private val targets = PlatformSettingsTargets(context)
    private val preferences = UserPreferencesManager.getInstance(context)
    private var applied: String? = null
    private lateinit var snapshot: ThemePreferenceValues
    private fun environment(target: StudioBinding, params: JsonObject) =
        StudioRenderEnvironment.select(target, snapshot, params) {
            val resources = context.resources
            val metrics = resources.displayMetrics
            ThemeScriptViewport.fromPixels(metrics.widthPixels, metrics.heightPixels, metrics.density, resources.configuration.fontScale)
        }
    private lateinit var draft: File

    fun projects(): StudioProjects {
        val chat = env.chatId?.takeIf(String::isNotBlank) ?: reject("PERMISSION_DENIED", "Conversation required")
        val scope = fingerprint(chat, env.cardId.orEmpty())
        val assets = AndroidStudioAssets(context, inputs, turn)
        val debug = StudioNativePreview.runtime?.let { StudioDebug(StudioAnalysis(it, assets), ::environment) }
        return StudioProjects(StudioVault(context.filesDir, scope), this, scope, assets, debug, AndroidStudioPreview(context.cacheDir, turn))
    }

    private fun version(file: File): String {
        if (!file.isFile) return "absent"
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { (256 + (it.toInt() and 255)).toString(16).substring(1) }
    }

    override suspend fun resolve(type: String, id: String?): StudioBinding {
        val tool = AITool("theme_studio", listOfNotNull(
            env.chatId?.let { ToolParameter("__operit_package_chat_id", it) },
            env.cardId?.let { ToolParameter("__operit_package_caller_card_id", it) },
        ))
        val target = try {
            targets.resolve(tool, buildMap { put("target_type", type); if (id != null) put("target_id", id) })
        } catch (e: IllegalArgumentException) { reject("TARGET_NOT_FOUND", "No matching character or group") }
        val values = when (val prompt = target.prompt) {
            is ActivePrompt.CharacterCard -> preferences.resolveThemePreferenceSnapshot(characterCardId = prompt.id).values
            is ActivePrompt.CharacterGroup -> preferences.resolveThemePreferenceSnapshot(characterGroupId = prompt.id).values
            null -> reject("TARGET_NOT_FOUND", "Global user profile is not a script target")
        }
        snapshot = values
        val layout = preferences.chatLayoutSettings.first()
        val revision = fingerprint(ThemeCommandRevision.of(target.type, target.id, values), layout.toString())
        draft = ThemeStudioDraftStore.fileFor(context.filesDir, "${target.type}:${target.id}")
        applied = values.string(ThemePreferenceValues.SCRIPT_URI_KEY)?.takeIf(String::isNotBlank)
        return StudioBinding(target.type, target.id, revision, version(draft), applied != null)
    }

    override fun open(target: StudioBinding, params: JsonObject): ThemeStudioDraft = when (params.text("from")) {
        "studio" -> {
            if (!draft.isFile) reject("NO_STUDIO_PROJECT", "No stored studio draft")
            val copy = ThemeStudioDraftStore.read(draft)
            if (version(draft) != target.studioRevision) reject("STUDIO_CONFLICT", "Draft changed while opening")
            copy
        }
        "applied" -> {
            val reference = applied ?: reject("SOURCE_UNAVAILABLE", "Target has no active script")
            ThemeStudioDraft(ThemeScriptBundleStore.read(ThemeScriptBundleStore.fileForReference(context.filesDir, reference)))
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
}
