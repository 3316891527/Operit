package com.ai.assistance.operit.core.tools.packTool.loader

import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeDependencies
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSubpackageRuntime

internal data class ToolPkgLoadOrderResult(
    val qualifiedContainers: List<ToolPkgContainerRuntime>,
    val failures: Map<String, String>,
    val suspensions: Map<String, ToolPkgSuspension>,
    val effectiveNames: Set<String>,
    val enableBlocks: Map<String, ToolPkgSuspension>,
) {
    val orderedContainers = qualifiedContainers.filter { it.packageName in effectiveNames }
    val active = orderedContainers.associateBy { it.packageName }
}

internal object ToolPkgLoadOrderResolver {
    private sealed interface PackageReference {
        val packageName: String
        val containerPackageName: String?
        val version: String

        data class Container(
            override val packageName: String,
            override val version: String
        ) : PackageReference {
            override val containerPackageName: String = packageName
        }

        data class Package(
            override val packageName: String,
            override val version: String,
            override val containerPackageName: String? = null
        ) : PackageReference
    }

    fun resolve(
        containers: Collection<ToolPkgContainerRuntime>,
        availablePackages: Map<String, ToolPackage>,
        enabledPackageNames: Collection<String>,
        preferredOrder: List<String>,
        native: ToolPkgNativeDependencies = ToolPkgNativeDependencies(),
        updating: Set<String> = emptySet(),
    ): ToolPkgLoadOrderResult {
        val availableByKey = linkedMapOf<String, ToolPackage>()
        availablePackages.forEach { (packageName, packageValue) ->
            availableByKey.putIfAbsent(packageName.lowercase(), packageValue)
        }

        val containerByReference = linkedMapOf<String, ToolPkgContainerRuntime>()
        val subpackageByReference = linkedMapOf<String, ToolPkgSubpackageRuntime>()
        containers.forEach { container ->
            containerByReference.putIfAbsent(container.packageName.lowercase(), container)
            container.subpackages.forEach { subpackage ->
                subpackageByReference.putIfAbsent(subpackage.packageName.lowercase(), subpackage)
                subpackageByReference.putIfAbsent(subpackage.subpackageId.lowercase(), subpackage)
            }
        }

        val enabledKeys = enabledPackageNames.map(String::trim)
            .filter(String::isNotBlank)
            .map(String::lowercase)
            .toSet()
        // 原生 ID 一旦登记就不能再由外部容器或子包占用；冲突不能取决于扫描顺序。
        val conflicts = containers.filter(native::conflictsWith).associate { it.packageName to "ToolPkg '${it.packageName}' conflicts with a native dependency" }
        val selectedContainers = containers.filter { container ->
            enabledKeys.contains(container.packageName.lowercase()) ||
                container.subpackages.any { subpackage ->
                    enabledKeys.contains(subpackage.packageName.lowercase())
                }
        }
        val selectedByKey = selectedContainers.associateBy { it.packageName.lowercase() }
        val failures = LinkedHashMap(conflicts)

        fun resolveReference(requirement: ToolPkgManifestRequirement): PackageReference? {
            val normalized = requirement.id.trim()
            if (normalized.isBlank()) {
                return null
            }
            if (native.reserves(normalized)) return null
            containerByReference[normalized.lowercase()]?.let { container ->
                return PackageReference.Container(
                    packageName = container.packageName,
                    version = container.version
                )
            }
            subpackageByReference[normalized.lowercase()]?.let { subpackage ->
                val packageVersion = availableByKey[subpackage.packageName.lowercase()]?.version.orEmpty()
                return PackageReference.Package(
                    packageName = subpackage.packageName,
                    version = packageVersion,
                    containerPackageName = subpackage.containerPackageName
                )
            }
            availableByKey[normalized.lowercase()]?.let { packageValue ->
                return PackageReference.Package(
                    packageName = packageValue.name,
                    version = packageValue.version
                )
            }
            return null
        }

        val unavailable = updating.toMutableSet()
        val edges = selectedContainers.associate { it.packageName to linkedSetOf<String>() }.toMutableMap()

        val nativeEdges = linkedMapOf<String, MutableSet<String>>()
        fun addEdge(before: String, after: String) {
            edges.getValue(before).add(after)
        }

        fun requirementLabel(requirement: ToolPkgManifestRequirement): String {
            val constraint = requirement.versionConstraintText()
            return buildString {
                append("'")
                append(requirement.id)
                append("'")
                if (requirement.description.isNotBlank()) {
                    append(" (")
                    append(requirement.description)
                    append(")")
                }
                if (constraint != null) {
                    append(" [")
                    append(constraint)
                    append("]")
                }
            }
        }

        selectedContainers.forEach { container ->
            container.requires.forEach dependency@{ requirement ->
                if (native.reserves(requirement.id)) {
                    try {
                        val provider = native.validate(container, requirement)
                        nativeEdges.getOrPut(provider.id) { linkedSetOf() }.add(container.packageName)
                    } catch (error: IllegalArgumentException) {
                        failures[container.packageName] = "ToolPkg '${container.packageName}': ${error.message}"
                    }
                    return@dependency
                }
                val target = resolveReference(requirement)
                if (target == null) {
                    failures[container.packageName] =
                        "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)}, but that package is not available."
                    return@dependency
                }

                if (target.packageName in updating) unavailable.add(container.packageName)
                val versionFailure = requirement.targetVersionFailure(target.version)
                if (versionFailure != null) {
                    failures[container.packageName] =
                        "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)}, but $versionFailure."
                    return@dependency
                }

                if (
                    target.packageName.equals(container.packageName, ignoreCase = true) ||
                        target.containerPackageName?.equals(container.packageName, ignoreCase = true) == true
                ) {
                    failures[container.packageName] =
                        "ToolPkg '${container.packageName}' cannot require itself."
                    return@dependency
                }

                when (target) {
                    is PackageReference.Container -> {
                        if (!selectedByKey.containsKey(target.packageName.lowercase())) {
                            failures[container.packageName] =
                                "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)} to be enabled."
                        } else {
                            addEdge(target.packageName, container.packageName)
                        }
                    }
                    is PackageReference.Package -> {
                        if (!enabledKeys.contains(target.packageName.lowercase())) {
                            failures[container.packageName] =
                                "ToolPkg '${container.packageName}' requires ${requirementLabel(requirement)} to be enabled."
                        } else {
                            target.containerPackageName
                                ?.takeIf { selectedByKey.containsKey(it.lowercase()) }
                                ?.let { addEdge(it, container.packageName) }
                        }
                    }
                }
            }
        }

        // 资格错误与临时挂起分开传播。失效链不随包扫描顺序反复遍历整张图。
        val invalid = ArrayDeque(failures.keys)
        while (invalid.isNotEmpty()) {
            val failed = invalid.removeFirst()
            for (child in edges[failed].orEmpty()) {
                if (child in failures) continue
                val container = selectedByKey.getValue(child.lowercase())
                val requirement = container.requires.first { resolveReference(it)?.containerPackageName == failed }
                failures[child] = "ToolPkg '$child' requires ${requirementLabel(requirement)}, which cannot be loaded."
                invalid.addLast(child)
            }
        }
        val preferredOrderIndex = preferredOrder.map(String::trim)
            .filter(String::isNotBlank)
            .map(String::lowercase)
            .withIndex()
            .associate { it.value to it.index }
        val comparator = compareBy<String> {
            preferredOrderIndex[it.lowercase()] ?: Int.MAX_VALUE
        }.thenBy(String::lowercase).thenBy { it }

        val validNames = selectedContainers
            .map(ToolPkgContainerRuntime::packageName)
            .filterNot(failures::containsKey)
            .toSet()
        val indegree = validNames.associateWith { 0 }.toMutableMap()
        edges.forEach { (before, afterNames) ->
            if (!validNames.contains(before)) {
                return@forEach
            }
            afterNames.filter(validNames::contains).forEach { after ->
                indegree[after] = indegree.getValue(after) + 1
            }
        }

        val pending = validNames.toMutableSet()
        val orderedNames = mutableListOf<String>()
        val ready = java.util.PriorityQueue(comparator)
        validNames.filterTo(ready) { indegree.getValue(it) == 0 }
        while (ready.isNotEmpty()) {
            val next = ready.remove()
            pending.remove(next)
            orderedNames += next
            // 替换期间阻止旧脚本及依赖方运行，不提前撤销旧包声明的挂起规则。
            for (after in edges[next].orEmpty()) {
                if (after !in pending) continue
                if (next in unavailable) unavailable.add(after)
                val remaining = indegree.getValue(after) - 1
                indegree[after] = remaining
                if (remaining == 0) ready.add(after)
            }
        }
        if (pending.isNotEmpty()) {
            val cycleDescription = pending.toList().sortedWith(comparator).joinToString(", ")
            pending.forEach { packageName ->
                failures[packageName] =
                    "ToolPkg load order contains a dependency cycle involving: $cycleDescription."
            }
        }

        val containersByName = selectedContainers.associateBy { it.packageName }
        val qualified = orderedNames.map(containersByName::getValue)
        val suspensions = resolveToolPkgSuspensions(qualified, edges + nativeEdges, native.ids)
        // 准入图允许未启用的目标和强依赖，但声明来源仍只取当前合格集合。
        // 不能把它们加入实际挂起集合，否则会影响运行身份与自动恢复。
        val enableBlocks = if (qualified.any { it.suspends.isNotEmpty() }) {
            val targets = containers.mapTo(hashSetOf()) { it.packageName }
            val requiredBy = mutableMapOf<String, MutableSet<String>>()
            for (consumer in containers) {
                for (requirement in consumer.requires) {
                    val provider = if (native.reserves(requirement.id)) requirement.id
                        else resolveReference(requirement)?.containerPackageName ?: continue
                    requiredBy.getOrPut(provider) { linkedSetOf() }.add(consumer.packageName)
                }
            }
            resolveToolPkgSuspensions(qualified, requiredBy, native.ids, targets)
        } else emptyMap()
        val effective = enabledPackageNames.filterNotTo(linkedSetOf()) { it in updating || native.reserves(it) }
        val excluded = hashSetOf<String>()
        // 保留普通脚本的启用状态。容器失去资格时，其已选中的子包也必须立即退出运行集。
        for (container in selectedContainers) {
            val name = container.packageName
            if (name in failures || name in suspensions || name in unavailable) {
                excluded.add(name.lowercase())
                container.subpackages.forEach { excluded.add(it.packageName.lowercase()) }
            } else {
                effective.add(name)
            }
        }
        effective.removeAll { it.trim().lowercase() in excluded }
        return ToolPkgLoadOrderResult(qualified, failures, suspensions, effective.toSet(), enableBlocks)
    }
}
