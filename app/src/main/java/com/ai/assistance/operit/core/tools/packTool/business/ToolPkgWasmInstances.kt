package com.ai.assistance.operit.core.tools.packTool.business

import com.ai.assistance.operit.util.ToolPkgWasmNative
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** 仅在所属引擎内使用。脚本只获得不透明标识，原生地址不经过 JS 或持久化。 */
internal class ToolPkgWasmInstances {
    internal class Source(val revision: Any, val exports: List<String>, val read: () -> ByteArray)
    private class Instance(val module: String, val revision: Any, val address: Long)
    private val defaults = mutableMapOf<String, Instance>()
    private val handles = mutableMapOf<String, Instance>()
    private val modules = mutableMapOf<String, Pair<Any, ByteArray>>()
    private var closed = false

    @Synchronized
    fun close() {
        closed = true
        (defaults.values + handles.values).forEach { ToolPkgWasmNative.close(it.address) }
        handles.clear()
        defaults.clear()
        modules.clear()
    }

    @Synchronized
    fun request(raw: String, resolve: (String) -> Source): String {
        check(!closed) { "WASM context closed" }
        require(raw.length <= 512 * 1024)
        val request = JSONObject(raw)
        val id = request.getString("moduleId")
        val op = request.getString("op")
        val key = request.opt("handle") as? String
        val result = JSONObject().put("success", true)
        if (op == "close") {
            val entry = checkNotNull(handles[key]?.takeIf { it.module == id }) { "WASM instance closed" }
            handles.remove(key)
            ToolPkgWasmNative.close(entry.address)
            return result.toString()
        }
        if (op == "unload") {
            modules.remove(id)
            defaults.remove(id)?.let { ToolPkgWasmNative.close(it.address) }
            return result.toString()
        }
        val source = resolve(id)
        if (modules[id]?.first !== source.revision) {
            modules.remove(id)
            defaults.remove(id)?.let { ToolPkgWasmNative.close(it.address) }
        }
        fun instantiate(): Instance {
            check(handles.size + defaults.size < 16) { "Too many WASM instances" }
            val bytes = modules.getOrPut(id) {
                check(modules.size < 16)
                source.revision to source.read().also { require(it.size in 1..2_000_000) }
            }.second
            val address = ToolPkgWasmNative.load(bytes)
            check(address != 0L)
            return Instance(id, source.revision, address)
        }
        if (op == "open") {
            val handle = UUID.randomUUID().toString()
            handles[handle] = instantiate()
            return result.put("handle", handle).toString()
        }
        fun explicit(): Instance = checkNotNull(handles[key]?.takeIf {
            it.module == id && it.revision === source.revision
        }) { "WASM instance closed or replaced" }
        when (op) {
            "call" -> {
                val name = request.getString("name")
                require(name.isNotBlank() && name in source.exports) { "WASM export not declared" }
                val args = ToolPkgWasmArgs.parseWasmArgs(request.getJSONArray("args").toString())
                val instance = if (!request.has("handle")) defaults.getOrPut(id, ::instantiate) else explicit()
                return ToolPkgWasmNative.call(instance.address, name, args.types, args.bits)
            }
            "read", "write", "validate" -> {
                val instance = explicit()
                val offset = request.get("offset")
                val length = request.get("length")
                val memory = request.getString("memory")
                require((offset is Int || offset is Long) && length is Int && memory.isNotEmpty())
                val start = (offset as Number).toLong()
                require(start in 0L..0xffffffffL && length in 0..8_388_608) { "WASM memory out of bounds" }
                if (op == "validate") {
                    ToolPkgWasmNative.transfer(instance.address, memory, start + length, ByteArray(0), false)
                } else {
                    require(length <= 16384)
                    val bytes = ByteArray(length)
                    if (op == "write") {
                        val input = request.getJSONArray("bytes")
                        require(input.length() == length)
                        for (i in bytes.indices) {
                            val byte = input.get(i)
                            require(byte is Int && byte in 0..255)
                            bytes[i] = byte.toByte()
                        }
                    }
                    ToolPkgWasmNative.transfer(instance.address, memory, start, bytes, op == "write")
                    if (op == "read") result.put("bytes", JSONArray(bytes.map { it.toInt() and 255 }))
                }
            }
            else -> error("Unknown WASM operation")
        }
        return result.toString()
    }
}
