package com.ai.assistance.operit.ui.theme.script

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.theme.studio.ThemeScriptResolver
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.AdornedAvatar
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.AdornmentStatus
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.LocalAdornmentStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeAdornmentLayoutAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun state(node: String): ThemeScriptState.Ready = runBlocking {
        val source = """
            module.exports = { apiVersion: 1, render: c => c.appearance, message: {
                adornments(c, msg) { return [{id:'badge', target:'aiAvatar', position:'bottom', gap:4, $node}]; }
            }};
        """.trimIndent()
        val bundle = ThemeScriptBundle(ThemeScriptManifest(1, "assets/main.js"), source, emptyMap())
        val input = ThemeScriptContext(
            mode = "dark", viewport = ThemeScriptViewport.fromPixels(1080, 1920, 3f, 1f),
            colors = emptyMap(), settings = ThemeScriptSettings(emptyMap(), emptyMap(), emptyMap(), emptyMap()),
        )
        val evaluation = ThemeScriptResolver.resolve(bundle, input)
        ThemeScriptState.Ready(evaluation.appearance, emptyMap(), evaluation.textDecorators, evaluation.adornments)
    }

    private val activity = mutableStateOf(AdornmentStatus(ai = "writing"))
    private val direction = mutableStateOf(LayoutDirection.Ltr)

    private fun show(state: ThemeScriptState.Ready) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides direction.value,
                    LocalThemeScriptState provides state, LocalAdornmentStatus provides activity.value,
                ) {
                    Box(Modifier.background(Color.White).testTag("frame")) {
                        AdornedAvatar(ChatMessage("ai", timestamp = 42L, roleName = "A")) {
                            Box(Modifier.size(24.dp).testTag("avatar"))
                        }
                    }
                }
            }
        }
    }

    @Test fun nestedBindingsAndDecorationsCollapseTogether() {
        show(state("""type:'column', padding:{top:4,bottom:4}, style:{fillColor:'#334455'}, spacing:2, children:[
            {id:'info',type:'row',children:[
                {id:'separator',type:'shape',shape:'rect',width:1,height:'matchParent',style:{color:'#00FF00'}},
                {id:'text',type:'text',text:msg.aiState({writing:msg.text`${'$'}{msg.roleName}…`})}
            ]},
            {id:'bar',type:'shape',shape:'rect',width:'matchParent',height:1,style:{color:'#0000FF'}},
            {id:'space',type:'spacer',size:3}
        ]"""))
        val avatar = compose.onNodeWithTag("avatar").fetchSemanticsNode().boundsInRoot
        assertTrue(compose.onNodeWithText("A…").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot.top > avatar.bottom)
        compose.runOnIdle { activity.value = AdornmentStatus() }
        compose.onNodeWithText("A…").assertDoesNotExist()
        assertEquals(avatar.size, compose.onNodeWithTag("frame").fetchSemanticsNode().boundsInRoot.size)
    }

    @Test fun rowUsesLogicalOrderAndDoesNotStealClicks() {
        show(state("""type:'row',spacing:3,alignItems:'center',children:[
            {id:'one',type:'text',text:'A'}, {id:'space',type:'spacer',size:3}, {id:'two',type:'text',text:'B'}
        ]"""))
        for (rtl in listOf(false, true)) {
            compose.runOnIdle { direction.value = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr }
            val a = compose.onNodeWithText("A").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
            val b = compose.onNodeWithText("B").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
            assertTrue(if (rtl) b.right < a.left else a.right < b.left)
        }
    }

    @Test fun pathIsReusedAndLineMatchesContentRatherThanViewport() {
        val ready = state("""type:'column',spacing:2,children:[
            {id:'icons',type:'row',spacing:2,children:[
                {id:'a',type:'shape',shape:'path',width:20,height:12,pathData:'M0 0H24V24H0Z',style:{color:'#EE0000'}},
                {id:'b',type:'shape',shape:'path',width:20,height:12,pathData:'M0 0H24V24H0Z',style:{color:'#EE0000'}}
            ]},
            {id:'line',type:'shape',shape:'rect',width:'matchParent',height:3,style:{color:'#0000FF'}}
        ]""")
        assertEquals(1, ready.adornmentPaths.size)
        show(ready)
        val pixels = compose.onNodeWithTag("frame").captureToImage().toPixelMap()
        val y = pixels.height - 1
        assertTrue(pixels.width > 0 && pixels.height > 0)
        assertTrue(pixels[1, y].blue > 0.9f && pixels[1, y].red < 0.1f)
        assertTrue(pixels[pixels.width - 2, y].red < 0.1f)
        val row = pixels.height - (pixels.width * 11 / 42)
        val red = pixels[pixels.width / 4, row]
        assertTrue(red.red > 0.8f && red.green < 0.1f)
        assertTrue(pixels[1, row].green > 0.9f)
    }
}
