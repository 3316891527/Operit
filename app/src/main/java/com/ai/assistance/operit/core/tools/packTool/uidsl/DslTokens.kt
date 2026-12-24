package com.ai.assistance.operit.core.tools.packTool.uidsl

import java.util.Locale

internal fun normalizeToken(raw: String): String =
    raw.lowercase(Locale.ROOT)
        .replace("-", "")
        .replace("_", "")
        .trim()
