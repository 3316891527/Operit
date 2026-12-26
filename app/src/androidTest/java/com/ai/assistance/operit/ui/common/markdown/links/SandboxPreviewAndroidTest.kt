package com.ai.assistance.operit.ui.common.markdown.links

import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.links.LinkPreviewDialog
import com.ai.assistance.operit.util.files.PathMapper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SandboxPreviewAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = createComposeRule()
    @get:Rule val temp = TemporaryFolder(context.cacheDir)

    @Test
    fun chatOpensLocalTextWithoutAnExternalVisitStep() {
        // 隔离测试输出，不要求安装 Ubuntu，也不触碰真实聊天附件。
        val output = File(PathMapper.mapLinuxPath(temp.root, "/mnt/data"))
        check(output.mkdirs())
        val file = output.resolve("报告 +1.txt").apply { writeText("只读附件正文") }
        val visible = mutableStateOf(true)
        compose.setContent {
            val base = LocalContext.current
            val isolated = remember(base) {
                object : ContextWrapper(base) {
                    override fun getFilesDir(): File = temp.root
                }
            }
            CompositionLocalProvider(LocalContext provides isolated) {
                MaterialTheme {
                    if (visible.value) LinkPreviewDialog("sandbox:/mnt/data/报告%20+1.txt", { visible.value = false })
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("只读附件正文").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("只读附件正文").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.visit)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.close)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("只读附件正文").assertDoesNotExist()
        assertEquals("只读附件正文", file.readText())
    }

    @Test
    fun invalidAttachmentStopsLocallyButNormalWebLinksStillAsk() {
        val address = mutableStateOf("sandbox://other/mnt/data/a.html")
        compose.setContent { MaterialTheme { LinkPreviewDialog(address.value, {}) } }
        compose.onNodeWithText(context.getString(R.string.sandbox_invalid_address)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.visit)).assertDoesNotExist()
        compose.runOnIdle { address.value = "https://example.org/" }
        compose.onNodeWithText(context.getString(R.string.visit)).assertIsDisplayed()
    }
}
