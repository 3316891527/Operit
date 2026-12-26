package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.core.workspace.files.WORKSPACE_SQLITE_MIME

import android.database.sqlite.SQLiteDatabase
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.workspace.FileBrowser
import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceSqliteBrowserInteractionAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun archiveClickUncoversPreviewAndSortsLastColumn() {
        val fixture = Files.createTempDirectory(context.cacheDir.toPath(), "sqlite-click-test-").toFile()
        var opened by mutableStateOf<OpenFileInfo?>(null)
        try {
            val browse = File(fixture, "browse").apply { check(mkdir()) }
            val archive = File(browse, "backup.zip")
            makeArchive(archive, File(fixture, "app_database"))
            compose.setContent {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        FileBrowser(
                            initialPath = browse.path,
                            environment = "android",
                            workspaceRoot = WorkspaceLocation(browse.path, "android"),
                            showHeader = false,
                            onCancel = {},
                            onFileOpen = { opened = it },
                        )
                        opened?.let { info ->
                            WorkspaceSqlitePreview(info, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                        }
                    }
                }
            }
            awaitText(archive.name)
            compose.onNodeWithText(archive.name).performClick()
            awaitText("app_database")
            compose.onNodeWithText("app_database").performClick()
            awaitText("wide_rows")
            compose.onNodeWithText("app_database").assertDoesNotExist()
            compose.runOnIdle { assertEquals(WORKSPACE_SQLITE_MIME, opened?.mimeType) }

            compose.onNodeWithText("wide_rows").performClick()
            awaitText("id")
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("id")))
                .performScrollToIndex(20)
            expectColumnOrder("90100", "90300", "90200")
            compose.onNodeWithText("c20").performClick()
            expectColumnOrder("90100", "90200", "90300")
            compose.onNodeWithContentDescription(context.getString(R.string.workspace_sqlite_ascending)).assertIsDisplayed()
            compose.onNodeWithText("c20").performClick()
            expectColumnOrder("90300", "90200", "90100")
            compose.onNodeWithContentDescription(context.getString(R.string.workspace_sqlite_descending)).assertIsDisplayed()
        } finally {
            val staged = opened
            if (staged != null) {
                compose.runOnIdle { opened = null }
                File(staged.path).parentFile?.deleteRecursively()
            }
            fixture.deleteRecursively()
        }
    }

    private fun makeArchive(archive: File, main: File) {
        SQLiteDatabase.openOrCreateDatabase(main, null).use { writer ->
            assertTrue(writer.enableWriteAheadLogging())
            writer.rawQuery("PRAGMA wal_autocheckpoint=0", null).use { it.moveToFirst() }
            val columns = (1..20).joinToString { "c$it INTEGER" }
            writer.execSQL("CREATE TABLE wide_rows(id INTEGER PRIMARY KEY, $columns)")
            writer.execSQL("INSERT INTO wide_rows(id, c20) VALUES (1, 90100), (2, 90300), (3, 90200)")
            ZipOutputStream(archive.outputStream()).use { zip ->
                for (file in listOf(main, File("${main.path}-wal"))) {
                    zip.putNextEntry(ZipEntry(file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().size == 1
        }
    }

    private fun expectColumnOrder(vararg values: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            val positions = values.map {
                compose.onAllNodesWithText(it).fetchSemanticsNodes().singleOrNull()?.boundsInRoot?.top
            }
            positions.zipWithNext().all { (first, second) -> first != null && second != null && first < second }
        }
    }
}
