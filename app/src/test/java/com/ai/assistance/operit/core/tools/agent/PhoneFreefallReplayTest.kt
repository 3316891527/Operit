package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.stream
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** 与 ci/test/phone_freefall_reference.cjs 共享页面、模型回复及期待轨迹；不连接真实手机或模型。 */
@RunWith(Parameterized::class)
class PhoneFreefallReplayTest(private val id: String, private val spec: JSONObject) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val input = requireNotNull(PhoneFreefallReplayTest::class.java.getResourceAsStream("/phone/freefall.json"))
            val cases = JSONArray(input.bufferedReader().use { it.readText() })
            return List(cases.length()) { i ->
                val spec = cases.getJSONObject(i)
                arrayOf<Any>(spec.getString("id"), spec)
            }
        }
    }

    private var systemLog = true
    @Before fun disableAndroidLog() {
        systemLog = AppLogger.enableSystemLog
        AppLogger.enableSystemLog = false
    }
    @After fun restoreAndroidLog() { AppLogger.enableSystemLog = systemLog }

    private val fast = spec.getString("mode") == "fast"
    private val actions = mutableListOf<String>()
    private var requests = 0
    private var confirmations = 0
    private val images = mutableSetOf<String>()

    private inner class Device : PhoneMainDevice, PhoneUiDriver {
        override val source = PhoneMainSource.ACCESSIBILITY
        override val driver get() = this
        override val launch = PhoneAppLaunchState()
        override suspend fun checkBackend() = Unit
        override suspend fun open(target: PhoneLaunchTarget) = throw AssertionError("不应重启应用")
        override suspend fun frame(forModel: Boolean, register: (String) -> Unit): PhoneSurface {
            assertTrue("纯文本模式不能截图", fast)
            val link = if (forModel) {
                val name = "frame$requests"
                assertTrue(images.add(name))
                register(name)
                "<link type=\"image\" id=\"$name\"></link>"
            } else ""
            return PhoneSurface(540, 1200, PhoneFrame(1080, 2400, intArrayOf(0, 230, 0, 230)), link)
        }
        override fun release(id: String) { assertTrue(images.remove(id)) }
        override suspend fun read(): PhoneUiSnapshot {
            val pages = spec.getJSONArray("pages")
            val index = if (spec.optBoolean("external") && requests > 0) 1 else actions.size
            val page = pages.getJSONObject(minOf(index, pages.length() - 1))
            val labels = page.getJSONArray("labels")
            val nodes = MutableList(labels.length()) { i ->
                val text = labels.getString(i)
                PhoneUiNode("app", text = text, resourceId = "item-$i", description = "标签$text",
                    bounds = PhoneBounds(0, i * 60, 50, i * 60 + 50), ref = i + 1)
            }
            if (page.has("field")) nodes += PhoneUiNode("app", text = page.getString("field"),
                focused = true, editable = true, bounds = PhoneBounds(400, 80, 900, 250), ref = nodes.size + 1)
            return PhoneUiSnapshot(index.toLong(), "app", nodes, PhoneBounds(0, 0, 1080, 2400), windowId = "abc")
        }
        override suspend fun tap(node: PhoneUiNode) = requireNotNull(node.bounds).run { tap(centerX, centerY) }
        override suspend fun tap(x: Int, y: Int) = actions.add("tap:$x,$y")
        override suspend fun drag(x: Int, y: Int, xx: Int, yy: Int) = actions.add("drag:$x,$y,$xx,$yy")
        override suspend fun type(node: PhoneUiNode, text: String) = actions.add("type:$text")
        override suspend fun press(key: String) = actions.add("press:$key")
        override suspend fun confirmEnter(): Boolean {
            confirmations++
            return spec.optBoolean("confirm")
        }
    }

    @Test fun productionSessionMatchesReference() = runTest {
        val replies = spec.getJSONArray("replies")
        val task = spec.getString("task")
        val session = PhoneMainSession(Device(), PhoneAgentPerformance(), 20, fast, {}) { history ->
            val index = requests++
            assertTrue("模型回复耗尽", index < replies.length())
            assertEquals(if (fast) 1 else 0, history.count { "<link type=" in it.second })
            assertEquals(if (fast) 1 else 0, images.size)
            if (spec.has("expect") && index == replies.length() - 1) {
                assertTrue("最终观察缺少新页面内容", history.last().second.contains(spec.getString("expect")))
            }
            val reply = replies.getString(index)
            // 安卓请求返回增量，原版请求返回累计快照。两者解码后的命令必须相同。
            stream { if (fast) for (char in reply) emit(char.toString()) else emit(reply) }
        }
        var result: StepResult? = null
        for (turn in 1..12) {
            val step = session.step(task, null) { false }
            assertTrue("观察完成后图片应已释放", images.isEmpty())
            if (step.finished) { result = step; break }
        }
        assertNotNull("不应耗尽控制轮次", result)
        assertEquals(spec.getString("outcome"), if (requireNotNull(result).success) "done" else "stop")
        assertEquals(spec.getInt("requests"), requests)
        val expected = spec.getJSONArray("actions")
        assertEquals(List(expected.length()) { expected.getString(it) }, actions)
        if (id == "enter" || spec.optBoolean("confirm")) assertEquals(1, confirmations)
    }
}
