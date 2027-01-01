package com.ai.assistance.operit.ui.main.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RetainedPageLayoutAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hiddenPageSkipsResizingButReturnsAtCurrentSizeWithoutLosingState() {
        val height = mutableStateOf(240.dp)
        val visible = mutableStateOf(true)
        val count = AtomicInteger()
        val lastHeight = AtomicInteger()
        val identity = AtomicReference<Any>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.size(200.dp, height.value)) {
                        Box(Modifier.fillMaxSize().retainedPageLayout(visible.value)) {
                            val token = remember { Any() }
                            SideEffect { identity.set(token) }
                            Layout(content = {}, modifier = Modifier.fillMaxSize()) { _, constraints ->
                                count.incrementAndGet()
                                lastHeight.set(constraints.maxHeight)
                                layout(constraints.maxWidth, constraints.maxHeight) {}
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val initial = requireNotNull(identity.get())
        assertEquals(240, lastHeight.get())
        compose.runOnIdle { visible.value = false }
        compose.waitForIdle()
        val before = count.get()
        for (size in listOf(220, 180, 200, 160)) {
            compose.runOnIdle { height.value = size.dp }
            compose.waitForIdle()
        }
        assertEquals(before, count.get())
        compose.runOnIdle { visible.value = true }
        compose.waitForIdle()
        assertEquals(160, lastHeight.get())
        assertSame(initial, identity.get())
    }
}
