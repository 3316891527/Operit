package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.components.LocalSetScreenSoftInputMode
import com.ai.assistance.operit.ui.main.components.LocalSetUseScreenImePadding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeechWorkbenchImeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyActiveRouteRequestsResizeAndHostInsets() {
        val active = mutableStateOf(false)
        var mode: Int? = null
        var padding = false
        compose.setContent {
            CompositionLocalProvider(
                LocalIsCurrentScreen provides active.value,
                LocalSetScreenSoftInputMode provides { mode = it },
                LocalSetUseScreenImePadding provides { padding = it },
            ) { SpeechWorkbenchImePolicy() }
        }
        compose.runOnIdle {
            assertNull(mode)
            assertTrue(!padding)
            active.value = true
        }
        compose.runOnIdle {
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, mode)
            assertTrue(padding)
        }
    }

    @Test fun previewMovesOnlyWhenKeyboardFinishesOpeningAndFullCardFits() {
        val bottom = mutableIntStateOf(0)
        lateinit var list: LazyListState
        compose.setContent {
            val state = rememberLazyListState()
            list = state
            val card = remember { BringIntoViewRequester() }
            val height = remember { mutableIntStateOf(0) }
            LazyColumn(Modifier.height(180.dp), state = state) {
                item { Spacer(Modifier.height(120.dp)) }
                item {
                    Box(Modifier.fillMaxWidth().height(100.dp).bringIntoViewRequester(card)
                        .onSizeChanged { height.intValue = it.height })
                }
            }
            SpeechPreviewImeEffect(state, card, height.intValue,
                ime = WindowInsets(bottom = bottom.intValue), target = WindowInsets(bottom = 300))
        }
        compose.runOnIdle { bottom.intValue = 120 }
        compose.runOnIdle {
            assertEquals(0, list.firstVisibleItemScrollOffset)
            bottom.intValue = 300
        }
        compose.waitForIdle()
        compose.runOnIdle {
            val info = list.layoutInfo
            val item = info.visibleItemsInfo.single { it.index == 1 }
            assertTrue(item.offset >= info.viewportStartOffset)
            assertTrue(item.offset + item.size <= info.viewportEndOffset + 1)
        }
    }
}
