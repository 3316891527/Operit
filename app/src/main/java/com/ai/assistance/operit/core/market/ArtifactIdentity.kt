package com.ai.assistance.operit.core.market

internal const val PLACEHOLDER_MARKET_ARTIFACT_ID = "artifact"
internal const val PUBLISH_LOGO_MAX_BYTES = 512 * 1024

data class ToolPkgLogoAsset(
    val fileName: String,
    val contentType: String,
    val bytes: ByteArray
)

private val NON_ALPHANUMERIC_RX = Regex("[^a-z0-9]+")
private val MULTI_DASH_RX = Regex("-+")

internal fun normalizeMarketArtifactId(raw: String): String {
    val normalized =
        raw.trim()
            .lowercase()
            .replace(NON_ALPHANUMERIC_RX, "-")
            .replace(MULTI_DASH_RX, "-")
            .trim('-')
    return normalized.ifBlank { PLACEHOLDER_MARKET_ARTIFACT_ID }
}
