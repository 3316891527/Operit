package com.ai.assistance.operit.core.tools.packTool.loader

import com.ai.assistance.operit.core.tools.LocalizedText
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeDependencies
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeMethod
import com.ai.assistance.operit.core.tools.packTool.dependency.ToolPkgNativeProvider
import com.ai.assistance.operit.core.tools.packTool.dependency.dispatchToolPkgDependency
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgExtensionHandler
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSourceType
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSubpackageRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgV2Extensions
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgToolSelections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgActivationTest {
    private fun needs(name: String, min: String? = null) = ToolPkgManifestRequirement(name, "", min)
    private fun pkg(
        name: String,
        requires: List<String> = emptyList(),
        suspends: List<String> = emptyList(),
        optional: List<String> = emptyList(),
    ) = ToolPkgContainerRuntime(
        packageName = name, displayName = LocalizedText.of(name), description = LocalizedText.of(name),
        version = "1.0.0", apiVersion = "2.0.1", mainEntry = "main.js", sourcePath = "$name.toolpkg",
        sourceType = ToolPkgSourceType.EXTERNAL, requires = requires.map { needs(it) },
        optionalRequires = optional.map { needs(it) }, suspends = suspends,
        author = emptyList(), subpackages = emptyList(),
        resources = emptyList(), wasmModules = emptyList(),
        workflowTemplates = emptyList(), workspaceTemplates = emptyList(),
        uiModules = emptyList(), uiRoutes = emptyList(),
        navigationEntries = emptyList(), desktopWidgets = emptyList(),
        appLifecycleHooks = emptyList(), messageProcessingPlugins = emptyList(),
        xmlRenderPlugins = emptyList(), inputMenuTogglePlugins = emptyList(),
        chatInputHooks = emptyList(), chatViewHooks = emptyList(),
        chatMessageHooks = emptyList(), chatMessageMenuItems = emptyList(),
        chatRuntimeHooks = emptyList(), toolLifecycleHooks = emptyList(),
        promptInputHooks = emptyList(), promptHistoryHooks = emptyList(),
        promptEstimateHistoryHooks = emptyList(), systemPromptComposeHooks = emptyList(),
        toolPromptComposeHooks = emptyList(), promptFinalizeHooks = emptyList(),
        promptEstimateFinalizeHooks = emptyList(), summaryGenerateHooks = emptyList(),
        aiProviders = emptyList(),
    )

    private fun resolve(
        packages: List<ToolPkgContainerRuntime>,
        enabled: List<String> = packages.map { it.packageName },
        native: ToolPkgNativeDependencies = ToolPkgNativeDependencies(),
        updating: Set<String> = emptySet(),
    ) = ToolPkgLoadOrderResolver.resolve(packages, emptyMap(), enabled, emptyList(), native, updating)

    @Test fun disabledTargetsBlockActivationWithoutBecomingSuspended() {
        val packages = listOf(pkg("mode", suspends = listOf("base")), pkg("base"),
            pkg("child", requires = listOf("base")), pkg("leaf", requires = listOf("child")),
            pkg("optional", optional = listOf("base")), pkg("other", suspends = listOf("optional")))
        val state = resolve(packages, listOf("mode"))
        assertTrue(state.suspensions.isEmpty())
        assertEquals(setOf("base", "child", "leaf"), state.enableBlocks.keys)
        assertEquals(setOf("mode"), state.enableBlocks.getValue("base").suspendedBy)
        assertEquals(setOf("child"), state.enableBlocks.getValue("leaf").blockedBy)
        assertTrue(resolve(packages, emptyList()).enableBlocks.isEmpty())
        assertEquals(setOf("base"), resolve(packages, listOf("mode", "base")).suspensions.keys)
    }

    @Test fun codingSuspendsStrongChainButLeavesOptionalAndPreferencesAlone() {
        val child = ToolPkgSubpackageRuntime("child", "characters", "sub", "sub.js",
            LocalizedText.of("child"), LocalizedText.of("child"), true, 0)
        val packages = listOf(pkg("characters").copy(subpackages = listOf(child)),
            pkg("coding", suspends = listOf("characters")), pkg("waifu", listOf("characters")),
            pkg("voice", listOf("waifu")), pkg("terminal"), pkg("bot", optional = listOf("characters")),
            pkg("legacy", listOf("sub")).copy(apiVersion = "1.0.0"))
        val requested = packages.map { it.packageName } + listOf("child", "plain")
        val result = resolve(packages, requested)
        assertTrue(result.failures.isEmpty())
        assertEquals(setOf("bot", "coding", "terminal"), result.active.keys)
        assertEquals(result.active.keys + "plain", result.effectiveNames)
        assertEquals(setOf("coding"), result.suspensions.getValue("characters").suspendedBy)
        assertEquals(setOf("waifu"), result.suspensions.getValue("voice").blockedBy)
        assertEquals(setOf("characters"), result.suspensions.getValue("legacy").blockedBy)
        assertEquals(requested.toSet() - "coding", resolve(packages, requested - "coding").effectiveNames)
        assertEquals(requested.toSet(), resolve(packages.map { it.copy(suspends = emptyList()) }, requested).effectiveNames)
    }

    @Test fun mutualAndOverlappingDeclarationsAreSimultaneousAndCaseSensitive() {
        val nodes = listOf(pkg("a", suspends = listOf("b", "c", "D")),
            pkg("b", suspends = listOf("a", "c", "unknown")), pkg("c"), pkg("d"),
            pkg("both", listOf("a", "c")), pkg("tail", listOf("both")))
        val result = resolve(nodes)
        assertEquals(setOf("d"), result.active.keys)
        assertEquals(result.suspensions, resolve(nodes.reversed()).suspensions)
        assertEquals(setOf("a", "b"), result.suspensions.getValue("c").suspendedBy)
        assertEquals(setOf("a", "c"), result.suspensions.getValue("both").blockedBy)
        assertEquals(setOf("a", "b", "c"), resolve(nodes, listOf("c", "b", "a")).qualifiedContainers
            .map { it.packageName }.toSet())
        assertEquals(setOf("a"), resolve(nodes, listOf("c", "a")).suspensions.getValue("c").suspendedBy)
    }

    @Test fun brokenDisabledIncompatibleAndCyclicSourcesHaveNoEffect() {
        val nodes = listOf(pkg("ok"), pkg("off"), pkg("bad", listOf("missing")), pkg("dependent", listOf("bad")),
            pkg("left", listOf("right")), pkg("right", listOf("left")), pkg("after", listOf("right")),
            pkg("lib"), pkg("version").copy(requires = listOf(needs("lib", "2.0.0"))))
            .map { if (it.packageName in setOf("ok", "lib")) it else it.copy(suspends = listOf("ok")) }
        val result = resolve(nodes, nodes.map { it.packageName } - "off")
        assertTrue(result.suspensions.isEmpty())
        assertEquals(setOf("ok", "lib"), result.effectiveNames)
        assertEquals(setOf("bad", "dependent", "left", "right", "after", "version"), result.failures.keys)
    }

    @Test fun deepChainAndUpdateGateAreIterative() {
        val chain = (1..4096).map { pkg("n$it", listOf("n${it - 1}")) }.reversed() + pkg("n0")
        val nodes = chain + pkg("suite", suspends = listOf("n0"))
        val result = resolve(nodes, updating = setOf("suite"))
        assertEquals(4097, result.suspensions.size)
        assertTrue(result.effectiveNames.isEmpty())
        assertTrue(resolve(chain, updating = setOf("n0")).active.isEmpty())
        assertEquals(4097, resolve(chain).active.size)
        assertEquals(4096, resolve(chain.dropLast(1)).failures.size)
    }

    @Test fun onlyPreviouslyRegisteredChildrenResumeAndDeselectionIsPermanent() {
        val state = ToolPkgToolSelections()
        val current = mutableSetOf("active", "deselected", "script")
        val all = setOf("active", "deselected", "unused")
        val restored = mutableListOf<String>()
        fun change(requested: Set<String>, runnable: Set<String>, updating: Set<String> = emptySet()) =
            state.reconcile(current.toSet(), all, requested, runnable, updating,
                { current.remove(it) }, { restored.add(it); current.add(it) })
        change(all, emptySet())
        assertEquals(setOf("script"), current)
        change(all - "deselected", emptySet(), setOf("active"))
        change(all, all)
        change(all, all)
        assertEquals(listOf("active"), restored)
        assertEquals(setOf("active", "script"), current)
    }

    private val invoked = mutableListOf<String>()
    private fun provider(id: String = "test.directory", version: String = "0.2.1") = ToolPkgNativeProvider(
        id, version, mapOf("lookup" to ToolPkgNativeMethod("read_directory") { caller, data ->
            invoked += caller.packageName
            data
        })
    )
    private val registry = ToolPkgNativeDependencies(listOf(provider()))

    @Test fun nativeIsNotAContainerAndOnlyAnImplementedContractCanQualify() {
        val client = pkg("client", listOf("test.directory"))
        val nodes = listOf(client, pkg("another", listOf("client")), pkg("optional", optional = listOf("test.directory")))
        assertEquals(setOf("optional"), resolve(nodes).active.keys)
        assertEquals(setOf("client", "another", "optional"), resolve(nodes, native = registry).effectiveNames)
        val blocked = resolve(nodes + pkg("suite", suspends = listOf("test.directory")), native = registry)
        assertEquals(setOf("optional", "suite"), blocked.active.keys)
        assertEquals(setOf("test.directory"), blocked.suspensions.getValue("client").blockedBy)
        val bad = listOf(client.copy(apiVersion = "1.0.0"),
            client.copy(requires = listOf(needs("test.directory", "0.2.2"))),
            client.copy(requires = listOf(needs("test.directory").copy(maxVersion = "0.2.0"))),
            client.copy(requires = listOf(needs("TEST.DIRECTORY"))), pkg("TEST.DIRECTORY"))
        for (node in bad) assertTrue(node.packageName in resolve(listOf(node), native = registry).failures)
        assertThrows(IllegalArgumentException::class.java) { ToolPkgNativeDependencies(listOf(provider(), provider("TEST.DIRECTORY"))) }
        assertThrows(IllegalArgumentException::class.java) { provider(version = "0.2") }
        assertThrows(IllegalArgumentException::class.java) { provider("host") }
        assertTrue(resolve(listOf(pkg("world", listOf("com.operit.character_cards")))).active.isEmpty())
    }

    private val caller = ToolPkgRuntimeOwner("client")
    private val target = ToolPkgRuntimeOwner("test.directory")
    private val optional = pkg("client", optional = listOf(target.packageName))
    private val payload = mapOf("callerPackage" to "host", "host" to true)
    private fun call(
        source: ToolPkgContainerRuntime = optional,
        method: String = "lookup",
        graph: ToolPkgLoadOrderResult = resolve(listOf(source), native = registry),
        permit: suspend (String) -> Unit = {},
    ) = runBlocking {
        dispatchToolPkgDependency(caller, target, method, payload, registry, { graph }, permit) { error("脚本不应执行") }
    }

    @Test fun nativeCallUsesBoundIdentityFixedPermissionAndRealPayload() {
        val permissions = mutableListOf<String>()
        assertEquals(payload, call { permissions += it })
        assertEquals(listOf("toolpkg_dependency", "read_directory"), permissions)
        assertEquals(listOf("client"), invoked)
        assertEquals(payload, call(pkg("client", listOf(target.packageName))))
    }

    @Test fun undeclaredIncompatibleSuspendedUnknownAndDeniedCallsNeverInvokeNative() {
        assertThrows(SecurityException::class.java) { call(pkg("client")) }
        assertThrows(IllegalArgumentException::class.java) { call(optional.copy(apiVersion = "1.0.0")) }
        assertThrows(IllegalArgumentException::class.java) {
            call(optional.copy(optionalRequires = listOf(needs(target.packageName, "0.2.2"))))
        }
        assertThrows(UnsupportedOperationException::class.java) { call(method = "private") }
        val blocked = resolve(listOf(optional, pkg("suite", suspends = listOf(target.packageName))), native = registry)
        assertTrue("client" in blocked.active)
        assertThrows(SecurityException::class.java) { call(graph = blocked) }
        assertThrows(SecurityException::class.java) { call { if (it == "read_directory") throw SecurityException() } }
        assertThrows(SecurityException::class.java) { call { if (it == "read_directory") target.revoke() } }
        assertTrue(invoked.isEmpty())
    }

    @Test fun cancellationRevocationAndLateResultsCannotCrossApproval() {
        assertThrows(CancellationException::class.java) {
            call { kotlinx.coroutines.currentCoroutineContext().cancel() }
        }
        assertThrows(SecurityException::class.java) { call { caller.revoke() } }
        assertTrue(invoked.isEmpty())
        val fresh = ToolPkgRuntimeOwner("client")
        val native = ToolPkgNativeDependencies(listOf(ToolPkgNativeProvider(target.packageName, "0.2.1",
            mapOf("late" to ToolPkgNativeMethod("read_directory") { _, _ -> fresh.revoke(); "late" }))))
        val graph = resolve(listOf(optional), native = native)
        assertThrows(SecurityException::class.java) {
            runBlocking { dispatchToolPkgDependency(fresh, target, "late", payload, native, { graph }, {}) { error("未登记") } }
        }
    }

    @Test fun hostIdentityCannotBeClaimedByAnInstalledPackage() {
        val graph = resolve(listOf(optional.copy(packageName = "host")), native = registry)
        assertThrows(SecurityException::class.java) {
            runBlocking {
                dispatchToolPkgDependency(ToolPkgRuntimeOwner("host"), target, "lookup", payload, registry,
                    { graph }, { error("不得申请权限") }) { error("不得执行脚本") }
            }
        }
        assertTrue(invoked.isEmpty())
    }

    @Test fun scriptHandlerUsesDeclaredMethodAndCannotResumeAcrossReplacement() {
        val handler = ToolPkgExtensionHandler("read", null)
        val server = pkg("script").copy(extensions = ToolPkgV2Extensions(publicApis = mapOf("lookup" to handler)))
        val client = pkg("client", listOf("script"))
        val owner = ToolPkgRuntimeOwner("script")
        var graph = resolve(listOf(client, server))
        val calls = mutableListOf<String>()
        fun script(permit: (String) -> Unit) = runBlocking {
            dispatchToolPkgDependency(caller, owner, "lookup", payload, registry, { graph }, { permit(it) }) {
                calls.add(it.function)
                "result"
            }
        }
        assertEquals("result", script { assertEquals("toolpkg_dependency", it) })
        assertThrows(SecurityException::class.java) { script { graph = resolve(listOf(client, server.copy())) } }
        assertEquals(listOf("read"), calls)
        assertTrue(invoked.isEmpty())
    }
}
