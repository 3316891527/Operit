package com.ai.assistance.operit.ui.features.conversation.workspace.browser

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class WorkspaceDirectoryNavigationTest {
    @Test fun parentTapUsesDisplayedLocationOnlyOnceAndIgnoresOldCallbacks() {
        val base = WorkspaceLocation("/data/user/0/example.app")
        val files = workspaceChild(base, "files")
        val workspace = workspaceChild(files, "workspace")
        val opened = mutableListOf<WorkspaceLocation>()
        fun tap(row: WorkspaceLocation, current: WorkspaceLocation, busy: Boolean = false) {
            navigateWorkspaceParent(row, current, busy, { fail("不应退出工作台") }) { opened.add(it) }
        }
        tap(files, workspace)
        tap(workspace, workspace)
        tap(workspace, workspace, true)
        tap(workspace, files)
        assertEquals(listOf(files), opened)
        tap(files, files)
        assertEquals(listOf(files, base), opened)
    }

    @Test fun parentPathsDoNotDependOnStorageNamesOrSources() {
        for (environment in listOf("android", "linux", "repo:documents")) {
            for (path in listOf("/storage/emulated/0", "/data/user/0/example.app", "/custom/files")) {
                val parent = WorkspaceLocation(path.substringBeforeLast('/'), environment)
                assertEquals(parent, workspaceParent(WorkspaceLocation(path, environment)))
                assertEquals(parent, workspaceParent(WorkspaceLocation("$path/", environment)))
            }
            assertNull(workspaceParent(WorkspaceLocation("/", environment)))
        }
    }
    @Test fun unreadableParentReturnsToTheCallerForAnyReadFailure() = runBlocking<Unit> {
        for (failure in listOf(SecurityException("没有读取权限"), java.io.IOException("目录无法读取"))) {
            var exits = 0
            val result = readWorkspaceBrowserDirectory<List<WorkspaceSearchEntry>>({ exits++ }) {
                throw failure
            }
            assertNull(result)
            assertEquals(1, exits)
        }
    }
    @Test fun readableEmptyParentDoesNotExitTheBrowser() = runBlocking<Unit> {
        var exits = 0
        val result = readWorkspaceBrowserDirectory({ exits++ }) { emptyList<WorkspaceSearchEntry>() }
        assertEquals(emptyList<WorkspaceSearchEntry>(), result)
        assertEquals(0, exits)
    }
    @Test fun ordinaryReadFailureKeepsItsOriginalError() = runBlocking<Unit> {
        val failure = SecurityException("没有读取权限")
        try {
            readWorkspaceBrowserDirectory<List<WorkspaceSearchEntry>> { throw failure }
            fail("普通读取失败应继续显示原始错误")
        } catch (actual: SecurityException) {
            assertSame(failure, actual)
        }
    }
    @Test fun cancelledParentReadDoesNotExitTheBrowser() = runBlocking<Unit> {
        var exits = 0
        try {
            readWorkspaceBrowserDirectory<List<WorkspaceSearchEntry>>({ exits++ }) {
                throw CancellationException("导航已取消")
            }
            fail("导航取消必须继续传播")
        } catch (_: CancellationException) { }
        assertEquals(0, exits)
    }
    @Test fun supersededParentFailureDoesNotExitTheBrowser() = runBlocking<Unit> {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var exits = 0
        val pending = async {
            readWorkspaceBrowserDirectory<List<WorkspaceSearchEntry>>({ exits++ }) {
                withContext(NonCancellable) {
                    entered.complete(Unit)
                    release.await()
                    throw SecurityException("旧请求读取失败")
                }
            }
        }
        entered.await()
        pending.cancel()
        release.complete(Unit)
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(0, exits)
    }
    private val current = WorkspaceLocation("/visible/child")
    private fun entry(location: WorkspaceLocation) = WorkspaceSearchEntry(
        workspaceChild(location, "file.txt"), "file.txt", false, 4L, 100L)

    @Test fun failedDirectoryOpenKeepsTheCurrentDirectoryAndItsEntries() = runBlocking<Unit> {
        val navigation = WorkspaceDirectoryNavigation(current) { location ->
            if (location != current) throw SecurityException("没有读取权限")
            listOf(entry(location))
        }
        assertTrue(navigation.open(current))
        val before = navigation.snapshot.value
        assertThrows(SecurityException::class.java) { runBlocking { navigation.open(checkNotNull(workspaceParent(current))) } }
        assertEquals(before, navigation.snapshot.value)
        assertTrue(navigation.snapshot.value.readable)
    }
    @Test fun failedInitialReadDoesNotEnablePickingAnUnreadableDirectory() {
        val navigation = WorkspaceDirectoryNavigation(current) { throw SecurityException("没有读取权限") }
        assertThrows(SecurityException::class.java) { runBlocking { navigation.open(current) } }
        assertFalse(navigation.snapshot.value.readable)
        assertTrue(navigation.snapshot.value.entries.isEmpty())
    }
    @Test fun aSlowerPreviousRequestCannotReplaceTheLatestDirectory() = runBlocking<Unit> {
        val release = CompletableDeferred<Unit>()
        val slow = WorkspaceLocation("/slow")
        val latest = WorkspaceLocation("/latest")
        val navigation = WorkspaceDirectoryNavigation(current) { location ->
            if (location == slow) release.await()
            listOf(entry(location))
        }
        navigation.open(current)
        val older = async(start = CoroutineStart.UNDISPATCHED) { navigation.open(slow) }
        assertTrue(navigation.open(latest))
        release.complete(Unit)
        assertFalse(older.await())
        assertEquals(latest, navigation.snapshot.value.location)
    }
    @Test fun cancellationAfterAReadFinishesCannotCommitItsDirectory() = runBlocking<Unit> {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val next = WorkspaceLocation("/next")
        val navigation = WorkspaceDirectoryNavigation(current) { location ->
            if (location == next) {
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
            listOf(entry(location))
        }
        navigation.open(current)
        val before = navigation.snapshot.value
        val pending = async { navigation.open(next) }
        entered.await()
        pending.cancel()
        release.complete(Unit)
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(before, navigation.snapshot.value)
    }
}
