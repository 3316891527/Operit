package com.ai.assistance.operit.core.tools.packTool.metadata

import com.ai.assistance.operit.BuildConfig

internal data class ToolPkgApiVersion(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<ToolPkgApiVersion> {
    override fun compareTo(other: ToolPkgApiVersion): Int {
        return compareValuesBy(
            this,
            other,
            ToolPkgApiVersion::major,
            ToolPkgApiVersion::minor,
            ToolPkgApiVersion::patch
        )
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val VERSION_PATTERN = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$")

        fun parse(value: String): ToolPkgApiVersion {
            val normalized = value.trim()
            val match = VERSION_PATTERN.matchEntire(normalized)
                ?: throw IllegalArgumentException(
                    "ToolPkg API version must use major.minor.patch format: '$value'"
                )
            return ToolPkgApiVersion(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].toInt(),
                patch = match.groupValues[3].toInt()
            )
        }
    }
}

private data class OperitVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val build: Int
) : Comparable<OperitVersion> {
    override fun compareTo(other: OperitVersion): Int {
        return compareValuesBy(
            this,
            other,
            OperitVersion::major,
            OperitVersion::minor,
            OperitVersion::patch,
            OperitVersion::build
        )
    }

    companion object {
        private val VERSION_PATTERN = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:\\+(\\d+))?$")

        fun parse(value: String): OperitVersion {
            val normalized = value.trim()
            val match = VERSION_PATTERN.matchEntire(normalized)
                ?: throw IllegalArgumentException("Operit version is not supported: '$value'")
            return OperitVersion(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].toInt(),
                patch = match.groupValues[3].toInt(),
                build = match.groupValues[4].takeIf(String::isNotEmpty)?.toInt() ?: 0
            )
        }
    }
}

/** 预检只识别契约；市场、安装和脚本执行均按当前构建的支持列表判断资格。 */
internal enum class ToolPkgApiContract(versionText: String, introducedIn: String?) {
    LEGACY(ToolPkgApiCompatibility.LEGACY_API_VERSION, null),
    CHAT(ToolPkgApiCompatibility.API_VERSION_1_0_1, ToolPkgApiCompatibility.API_VERSION_1_0_1_INTRODUCED_IN_OPERIT),
    FLOATING(ToolPkgApiCompatibility.API_VERSION_1_1_0, ToolPkgApiCompatibility.API_VERSION_1_1_0_INTRODUCED_IN_OPERIT),
    V200("2.0.0", null),
    V201("2.0.1", null);

    val version = ToolPkgApiVersion.parse(versionText)
    val isV2: Boolean get() = this == V200 || this == V201
    private val minimumHost = introducedIn?.let { OperitVersion.parse(it) }

    companion object {
        fun find(version: ToolPkgApiVersion): ToolPkgApiContract? = entries.singleOrNull { it.version == version }

        fun identify(version: ToolPkgApiVersion): ToolPkgApiContract =
            find(version)
                ?: throw IllegalArgumentException("Unknown ToolPkg API contract: $version")

        fun availableVersions(host: String, buildType: String): List<ToolPkgApiVersion> {
            val current = OperitVersion.parse(host)
            return entries.filter { contract ->
                when (contract) {
                    LEGACY -> true
                    // clone 继承 debug 的可调试配置，但不参与二代插件试用。
                    V200, V201 -> buildType == "debug"
                    CHAT, FLOATING -> current >= requireNotNull(contract.minimumHost)
                }
            }.map { it.version }
        }
    }
}

internal object ToolPkgApiCompatibility {
    const val LEGACY_API_VERSION = "1.0.0"
    const val API_VERSION_1_0_1 = "1.0.1"
    const val API_VERSION_1_0_1_INTRODUCED_IN_OPERIT = "1.12.1+4"
    const val API_VERSION_1_1_0 = "1.1.0"

    // 沿用上游引入版本，Kong 构建由本代码向加载器和市场提供支持集合。
    const val API_VERSION_1_1_0_INTRODUCED_IN_OPERIT = "1.12.2"

    val floatingWindowApiVersion: ToolPkgApiVersion get() = ToolPkgApiContract.FLOATING.version

    fun parseDeclaredApiVersion(apiVersion: String): ToolPkgApiVersion {
        return ToolPkgApiVersion.parse(apiVersion.trim().ifBlank { LEGACY_API_VERSION })
    }

    fun supportedApiVersions(operitVersion: String = BuildConfig.VERSION_NAME): List<ToolPkgApiVersion> =
        ToolPkgApiContract.availableVersions(operitVersion, BuildConfig.BUILD_TYPE)

    fun supportedApiVersionText(operitVersion: String = BuildConfig.VERSION_NAME): String {
        return supportedApiVersions(operitVersion).joinToString(", ")
    }

    fun requireSupported(
        apiVersion: String,
        operitVersion: String = BuildConfig.VERSION_NAME
    ): ToolPkgApiVersion {
        val declaredVersion = parseDeclaredApiVersion(apiVersion)
        val supportedVersions = supportedApiVersions(operitVersion)
        require(declaredVersion in supportedVersions) {
            "ToolPkg API version '$declaredVersion' is not supported by Operit $operitVersion. " +
                "Supported ToolPkg API versions: ${supportedVersions.joinToString(", ")}. " +
                "ToolPkg API $API_VERSION_1_0_1 requires Operit " +
                "$API_VERSION_1_0_1_INTRODUCED_IN_OPERIT or newer, and " +
                "$API_VERSION_1_1_0 requires Operit " +
                "$API_VERSION_1_1_0_INTRODUCED_IN_OPERIT or newer."
        }
        return declaredVersion
    }

}
