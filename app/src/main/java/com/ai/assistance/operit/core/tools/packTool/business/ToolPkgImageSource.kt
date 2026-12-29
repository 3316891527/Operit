package com.ai.assistance.operit.core.tools.packTool.business

import java.net.URI

/** 二代本地图片必须经过挂载校验。普通绝对路径保留原始文件名，只有 URI 解码一次。 */
internal object ToolPkgImageSource {
    fun isLocal(source: String): Boolean =
        source.startsWith('/') || source.startsWith("runtime/") ||
            source.startsWith("file:", true) || source.startsWith("vfs:", true) ||
            source.startsWith("operit-vfs:", true)

    fun path(source: String): String {
        if (source.startsWith('/') || source.startsWith("runtime/")) return source
        val uri = URI(source.replace(" ", "%20"))
        require(!uri.isOpaque && uri.userInfo == null && uri.port == -1)
        val authority = uri.rawAuthority
        val local = authority.isNullOrEmpty() || authority.equals("localhost", true)
        return when (uri.scheme?.lowercase()) {
            "file" -> {
                require(local)
                uri.path
            }
            "vfs", "operit-vfs" -> if (local) uri.path else "/$authority${uri.path}"
            else -> throw IllegalArgumentException("Unknown image scheme")
        }
    }
}
