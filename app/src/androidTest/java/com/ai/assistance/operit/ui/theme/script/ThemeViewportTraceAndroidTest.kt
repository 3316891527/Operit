package com.ai.assistance.operit.ui.theme.script

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.theme.studio.ThemeEvaluationSession
import com.ai.assistance.operit.core.theme.studio.ThemeScriptFailure
import com.ai.assistance.operit.core.theme.studio.ThemeScriptResolver
import com.ai.assistance.operit.core.theme.studio.ThemeViewportReads
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.ThemeScriptContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptDefaults
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import com.ai.assistance.operit.data.theme.script.ThemeScriptSettings
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeViewportTraceAndroidTest {
    private val manifest = ThemeScriptManifest(1, "assets/main.js")
    private val input = ThemeScriptContext(
        mode = "light", colors = emptyMap(), settings = ThemeScriptSettings(emptyMap(), emptyMap(), emptyMap(), emptyMap()),
        viewport = ThemeScriptViewport(360f, 640f, 2f, 1f),
    )

    private suspend fun evaluate(source: String, session: ThemeEvaluationSession = ThemeEvaluationSession(), width: Float = 360f) =
        ThemeScriptResolver.resolve(ThemeScriptBundle(manifest, source, emptyMap()),
            input.copy(viewport = ThemeScriptViewport(width, 640f, 2f, 1f)), session)

    @Test fun passthroughAndStaticOverridesDoNotSubscribe() = runBlocking {
        assertTrue(evaluate(ThemeScriptDefaults.SOURCE).viewportReads.empty)
        val source = """
            module.exports={apiVersion:1,render(c){return {...c.appearance,surfaces:{
                composer:{shape:{type:'rounded',radius:8}},aiMessage:{shape:{type:'rounded',radius:14}}
            }}}};
        """.trimIndent()
        val result = evaluate(source)
        assertTrue(result.viewportReads.empty)
        assertEquals(2, result.appearance.surfaces.size)
    }

    @Test fun allBindingsShareReadsIncludingReflectionAndDynamicKeys() = runBlocking {
        val source = """
            module.exports={apiVersion:1,render({viewport:{widthDp},appearance}){return appearance;},message:{
              textDecorators(c){void c.viewport[['font','Scale'].join('')];return [];},
              adornments(c,msg){void Object.getOwnPropertyDescriptor(c.viewport,'heightDp').value;return [];}
            }};
        """.trimIndent()
        assertEquals(ThemeViewportReads.WIDTH or ThemeViewportReads.HEIGHT or ThemeViewportReads.FONT_SCALE, evaluate(source).viewportReads.bits)
    }

    @Test fun branchCanAddAndRemoveDependenciesEvenForIdenticalOutput() = runBlocking {
        val session = ThemeEvaluationSession()
        val source = "module.exports={apiVersion:1,render(c){if(c.viewport.widthDp>400)void c.viewport.heightDp;return c.appearance;}}"
        val first = evaluate(source, session)
        val second = evaluate(source, session, 420f)
        val third = evaluate(source, session)
        assertSame(first.appearance, second.appearance)
        assertSame(first.appearance, third.appearance)
        assertFalse(first.viewportReads.needsHeight)
        assertTrue(second.viewportReads.needsHeight)
        assertFalse(third.viewportReads.needsHeight)
    }

    @Test fun volatileInputsKeepFullViewportUpdatesAndNativeDateSemantics() = runBlocking {
        for (expression in listOf("Date.now()", "new Date()", "Date()", "Math.random()")) {
            val source = """
                module.exports={apiVersion:1,render(c){
                  void $expression;
                  if (!(new Date(0) instanceof Date) || new Date(0).getTime() !== 0 || Date.prototype.constructor !== Date) throw Error('date');
                  return c.appearance;
                }};
            """.trimIndent()
            assertEquals(ThemeViewportReads.All, evaluate(source).viewportReads)
        }
    }

    @Test fun frozenCopiesAndDiagnosticsSurviveInstrumentation() = runBlocking {
        val source = """
            module.exports={apiVersion:1,render(c){
              if (!Object.isFrozen(c) || !Object.isFrozen(c.viewport) || c.viewport !== c.viewport) throw Error('frozen');
              const copy={...c.viewport}; if(copy.heightDp !== 640)throw Error('copy');
              return c.appearance;
            }};
        """.trimIndent()
        assertEquals(ThemeViewportReads.All, evaluate(source).viewportReads)
        val failure = runCatching { evaluate("module.exports={apiVersion:1,render(c){\nc.viewport.heightDp=1;\nreturn c.appearance;}}") }.exceptionOrNull()
        assertTrue(failure is ThemeScriptFailure)
        assertEquals(2, (failure as ThemeScriptFailure).diagnostic.line)
    }
}
