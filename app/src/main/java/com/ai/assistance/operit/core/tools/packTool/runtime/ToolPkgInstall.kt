package com.ai.assistance.operit.core.tools.packTool.runtime

import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeDependencies
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.packTool.loader.ToolPkgLoadOrderResolver
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgLoadResult
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSourceType
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSubpackageRuntime
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 只允许在包管理器的来源写锁内调用。解析、依赖计算和磁盘提交完成之前不改动活动索引。 */
internal class ToolPkgInstall(
    private val available: MutableMap<String, ToolPackage>,
    private val containers: MutableMap<String, ToolPkgContainerRuntime>,
    private val subpackages: MutableMap<String, ToolPkgSubpackageRuntime>,
    private val enabledNames: Set<String>,
    private val native: ToolPkgNativeDependencies = ToolPkgNativeDependencies(),
) {
    fun validate(candidate: ToolPkgLoadResult, expectedName: String?, previous: ToolPkgContainerRuntime?) {
        val runtime = candidate.containerRuntime
        val name = runtime.packageName
        require(runtime.sourceType == ToolPkgSourceType.EXTERNAL && name == candidate.containerPackage.name)
        require(expectedName == null || name == expectedName) { "Expected ToolPkg '$expectedName', got '$name'" }
        if (previous != null) {
            require(previous.packageName == name && containers[name] === previous) { "ToolPkg changed during update: $name" }
        }
        require(runtime.subpackages.all { it.containerPackageName == name } &&
            runtime.subpackages.map { it.packageName } == candidate.subpackagePackages.map { it.name }) {
            "Inconsistent ToolPkg subpackages: $name"
        }

        // 只在临时索引移除原包拥有的名称，依赖方也必须能在新版本中找到目标。
        val packages = LinkedHashMap(available)
        if (previous != null) {
            packages.remove(name)
            previous.subpackages.forEach { packages.remove(it.packageName) }
        }
        val names = packages.keys.mapTo(hashSetOf()) { it.lowercase() }
        for (item in listOf(candidate.containerPackage) + candidate.subpackagePackages) {
            require(item.name.isNotBlank() && names.add(item.name.lowercase())) {
                "Duplicate or empty package name: ${item.name}"
            }
            packages[item.name] = item
        }
        val planned = containers + (name to runtime)
        val validation = ToolPkgLoadOrderResolver.resolve(
            planned.values, packages, packages.keys, planned.keys.toList(), native
        )
        require(validation.failures.isEmpty()) { validation.failures.values.joinToString("\n") }
        if (previous == null || enabledNames.isEmpty()) return

        // 更新锁会临时屏蔽执行；按保存的启用选择检查，不擅自开启新增依赖。
        val active = ToolPkgLoadOrderResolver.resolve(containers.values, available, enabledNames, containers.keys.toList(), native)
        val updated = ToolPkgLoadOrderResolver.resolve(planned.values, packages, enabledNames, planned.keys.toList(), native)
        // 挂起是可逆的运行决策，不是丢失依赖；不能因此拒绝加入或移除 suspends 的更新。
        val remaining = updated.qualifiedContainers.mapTo(hashSetOf()) { it.packageName }
        active.qualifiedContainers.forEach { current ->
            require(current.packageName in remaining) {
                updated.failures[current.packageName] ?: "ToolPkg update would disable ${current.packageName}"
            }
        }
    }

    fun install(
        source: File,
        destination: File,
        expectedName: String?,
        previous: ToolPkgContainerRuntime?,
        load: (File) -> ToolPkgLoadResult
    ): ToolPkgLoadResult {
        require(destination.extension.equals("toolpkg", ignoreCase = true)) { "Invalid ToolPkg destination" }
        val replacing = previous?.sourceType == ToolPkgSourceType.EXTERNAL
        val inPlace = source.canonicalFile == destination.canonicalFile
        if (replacing) {
            require(destination.isFile && destination.canonicalFile == File(checkNotNull(previous).sourcePath).canonicalFile) {
                "ToolPkg update source changed: $destination"
            }
        } else {
            require(inPlace || !destination.exists()) { "Package file already exists: $destination" }
        }
        // 临时文件与目标同目录，不使用可扫描的包后缀。原地导入只读，不重复写入来源。
        val staged = if (inPlace) source else File.createTempFile(".toolpkg-", ".pending", destination.parentFile)
        try {
            if (!inPlace) {
                source.inputStream().use { input ->
                    staged.outputStream().use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
            }
            val parsed = load(staged)
            val result = parsed.copy(containerRuntime = parsed.containerRuntime.copy(sourcePath = destination.absolutePath))
            validate(result, expectedName, previous)
            if (!inPlace) {
                if (replacing) {
                    Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    // 首次安装不授予覆盖权，即使校验期间有其他来源写入也不能覆盖。
                    Files.move(staged.toPath(), destination.toPath())
                }
            }
            val runtime = result.containerRuntime
            val retained = runtime.subpackages.mapTo(hashSetOf()) { it.packageName }
            previous?.subpackages?.forEach { old ->
                if (old.packageName !in retained) {
                    subpackages.remove(old.packageName)
                    available.remove(old.packageName)
                }
            }
            result.subpackagePackages.forEach { available[it.name] = it }
            runtime.subpackages.forEach { subpackages[it.packageName] = it }
            available[runtime.packageName] = result.containerPackage
            containers[runtime.packageName] = runtime
            return result
        } finally {
            if (!inPlace) staged.delete()
        }
    }
}
