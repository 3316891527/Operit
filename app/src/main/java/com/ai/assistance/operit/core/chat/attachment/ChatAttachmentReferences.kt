package com.ai.assistance.operit.core.chat.attachment

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.hooks.withContent
import com.ai.assistance.operit.core.chat.media.mediaAttachmentMarkup
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import java.io.File
import java.io.IOException
import java.util.UUID

/** 只有实际组装的普通文件可以登记。正文、模型输出、插件插入的 XML 都不能创建路径授权。 */
internal class ChatAttachmentCatalog(private val limit: Int = 512) {
    internal data class Entry(
        val chat: String,
        val file: File,
        val size: Long,
        val modified: Long,
        val name: String,
        val reference: String,
        val qualified: String,
    ) {
        fun available(): Boolean = try {
            file.isFile && file.length() == size && file.lastModified() == modified &&
                file.canonicalFile == File(requireNotNull(file.parentFile).canonicalFile, file.name)
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private val entries = linkedMapOf<Pair<String, String>, Entry>()

    fun register(chatId: String?, root: File, info: AttachmentInfo) {
        if (chatId.isNullOrBlank() || info.content.isNotEmpty()) return
        val file = File(info.filePath)
        if (!file.isAbsolute || file.parentFile != root || !temporaryName.matches(file.name)) return
        val name = info.fileName
        if (name.isBlank() || name == "." || name == ".." || name.any { it.isISOControl() || it in "/\\<>" }) return
        val key = chatId to mediaAttachmentMarkup(info)
        val modified = file.lastModified()
        synchronized(entries) {
            if (key in entries) return
            // 同批显示名已由草稿去重。跨消息重名时不覆盖旧引用，也不靠最近一次发送决定归属。
            val duplicate = entries.values.any { it.chat == chatId && it.name == name }
            val qualified = "attachment://${UUID.randomUUID().toString().take(12)}/$name"
            val alias = if (duplicate || name.trim() != name) qualified else name
            entries[key] = Entry(chatId, file, info.fileSize, modified, name, alias, qualified)
            if (entries.size > limit) entries.remove(entries.keys.first())
        }
    }

    internal fun lookup(chatId: String, markup: String): Entry? =
        synchronized(entries) { entries[chatId to markup] }

    companion object {
        val shared = ChatAttachmentCatalog()
        private val temporaryName = Regex("""(?:attachment|pasted_text)_-?\d+\.[^/\\]+""")
    }
}

/** 每轮依据实际交付能力从原始历史生成映射。引用标识来自会话登记，不从全局按文件名查找。 */
internal class ChatAttachmentReferences(
    private val chatId: String,
    private val hasWorkspace: Boolean,
    private val catalog: ChatAttachmentCatalog = ChatAttachmentCatalog.shared,
    val delivery: AttachmentDelivery = AttachmentDelivery.READ,
) {
    private val byReference = linkedMapOf<String, ChatAttachmentCatalog.Entry>()
    private val byPath = linkedMapOf<String, String>()
    val isEmpty: Boolean get() = byReference.isEmpty()

    private fun projectUser(text: String): String {
        if (!text.contains("<attachment ")) return text
        var introduced = false
        fun render(tag: MatchResult): String {
            // 光标插入的自闭合引用和消息末尾的成对标签须匹配同一份真实登记。
            val key = if (tag.value.endsWith("/>")) {
                tag.value.dropLast(2).trimEnd() + "></attachment>"
            } else tag.value
            val entry = catalog.lookup(chatId, key) ?: return tag.value
            val ref = byPath.getOrPut(entry.file.path) {
                // 工作区内普通相对路径可能与附件同名，显式划分命名空间。
                val value = if (hasWorkspace || entry.reference in byReference) entry.qualified else entry.reference
                byReference[value] = entry
                value
            }
            val hint = if (introduced) "" else {
                introduced = true
                "Attachments: use each exact reference as the Android file tool path or source. ${delivery.guidance}\n"
            }
            return "\n${hint}Attachment: $ref\n"
        }
        val expanded = ChatMarkupRegex.attachmentDataSelfClosingTag.replace(text, ::render)
        return ChatMarkupRegex.attachmentDataTag.replace(expanded, ::render)
    }

    fun project(turns: List<PromptTurn>): List<PromptTurn> = turns.map { turn ->
        when (turn.kind) {
            PromptTurnKind.USER -> turn.withContent(projectUser(turn.content))
            PromptTurnKind.TOOL_RESULT -> turn.withContent(projectResult(turn.content))
            else -> turn
        }
    }

    // 只处理已登记的确切临时路径，不改助手调用、命令正文或本地持久化结果。
    private fun projectResult(text: String): String {
        if (byPath.isEmpty() || !text.contains("/cleanOnExit/")) return text
        return ChatMarkupRegex.toolResultTagWithAttrs.replace(text) { tag ->
            val name = ChatMarkupRegex.nameAttr.find(tag.groupValues[2])?.groupValues?.get(1)
            if (attachmentInputField(name) == null &&
                (delivery != AttachmentDelivery.FILE_PACKAGE || packagedFileInput(name) == null)
            ) return@replace tag.value
            // 文件内容可能恰好包含同一路径。仅读取结果的首行携带来源，正文不能被替换。
            val header = tag.value.substringBefore('\n')
            var visible = header
            for ((path, reference) in byPath) {
                if (path in visible) visible = visible.replace(path, reference)
            }
            if (visible == header) tag.value else visible + tag.value.substring(header.length)
        }
    }

    fun find(reference: String): ChatAttachmentCatalog.Entry? = byReference[reference]
}

/** 工具参数和结果头共用同一份白名单，只允许文件输入字段。 */
internal fun attachmentInputField(tool: String?): String? = when (tool) {
    "read_file", "read_file_part", "read_file_full", "file_info", "file_exists", "grep_code", "grep_context" -> "path"
    "copy_file", "unzip_files", "zip_files" -> "source"
    else -> null
}

/** 仅识别随应用提供的增强文件工具，不能通过同名后缀匹配任意扩展。 */
internal fun packagedFileInput(name: String?): String? = when (name) {
    "$FILE_TOOLS_PACKAGE:file_info", "$FILE_TOOLS_PACKAGE:file_exists",
    "$FILE_TOOLS_PACKAGE:copy_file", "$FILE_TOOLS_PACKAGE:zip_files", "$FILE_TOOLS_PACKAGE:unzip_files" ->
        name.substringAfter(':')
    else -> null
}
