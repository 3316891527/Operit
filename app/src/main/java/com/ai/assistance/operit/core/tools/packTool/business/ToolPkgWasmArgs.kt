package com.ai.assistance.operit.core.tools.packTool.business

import org.json.JSONArray

/** 一代标量接口与二代独立实例共用相同的类型、范围和大整数校验。 */
internal object ToolPkgWasmArgs {
    private const val WASM_TYPE_I32 = 1
    private const val WASM_TYPE_I64 = 2
    private const val WASM_TYPE_F32 = 3
    private const val WASM_TYPE_F64 = 4
    private const val MAX_SAFE_JS_INTEGER = 9_007_199_254_740_991.0

    internal data class ParsedWasmArgs(
        val types: IntArray,
        val bits: LongArray
    )

    internal fun parseWasmArgs(argsJson: String): ParsedWasmArgs {
        val array =
            if (argsJson.isBlank()) {
                JSONArray()
            } else {
                JSONArray(argsJson)
            }
        val types = IntArray(array.length())
        val bits = LongArray(array.length())

        for (index in 0 until array.length()) {
            val arg = array.getJSONObject(index)
            val type = arg.getString("type").trim().lowercase()
            val value =
                if (arg.has("value") && !arg.isNull("value")) {
                    arg.get("value")
                } else {
                    throw IllegalArgumentException("WASM argument $index is missing value")
                }
            when (type) {
                "i32" -> {
                    types[index] = WASM_TYPE_I32
                    bits[index] = parseWasmI32(value, "WASM argument $index")
                }
                "i64" -> {
                    types[index] = WASM_TYPE_I64
                    bits[index] = parseWasmI64(value, "WASM argument $index")
                }
                "f32" -> {
                    types[index] = WASM_TYPE_F32
                    bits[index] = parseWasmF32Bits(value, "WASM argument $index")
                }
                "f64" -> {
                    types[index] = WASM_TYPE_F64
                    bits[index] = parseWasmF64Bits(value, "WASM argument $index")
                }
                else -> throw IllegalArgumentException("Unsupported WASM argument type at index $index: $type")
            }
        }

        return ParsedWasmArgs(types = types, bits = bits)
    }

    private fun parseWasmI32(value: Any, label: String): Long {
        val parsed =
            when (value) {
                is Number -> parseIntegralNumber(value.toDouble(), label)
                is String -> parseSignedIntegerText(value, label)
                else -> throw IllegalArgumentException("$label must be an i32 number")
            }
        if (parsed < Int.MIN_VALUE || parsed > Int.MAX_VALUE) {
            throw IllegalArgumentException("$label is outside i32 range")
        }
        return parsed
    }

    private fun parseWasmI64(value: Any, label: String): Long {
        return when (value) {
            is Number -> {
                val parsed = parseIntegralNumber(value.toDouble(), label)
                if (kotlin.math.abs(value.toDouble()) > MAX_SAFE_JS_INTEGER) {
                    throw IllegalArgumentException("$label i64 number must be passed as a string")
                }
                parsed
            }
            is String -> parseSignedIntegerText(value, label)
            else -> throw IllegalArgumentException("$label must be an i64 string")
        }
    }

    private fun parseWasmF32Bits(value: Any, label: String): Long {
        val parsed = parseFiniteDouble(value, label)
        val floatValue = parsed.toFloat()
        if (floatValue.isInfinite() || floatValue.isNaN()) {
            throw IllegalArgumentException("$label is outside f32 range")
        }
        return java.lang.Float.floatToRawIntBits(floatValue).toLong()
    }

    private fun parseWasmF64Bits(value: Any, label: String): Long {
        val parsed = parseFiniteDouble(value, label)
        return java.lang.Double.doubleToRawLongBits(parsed)
    }

    private fun parseIntegralNumber(value: Double, label: String): Long {
        if (value.isNaN() || value.isInfinite() || value % 1.0 != 0.0) {
            throw IllegalArgumentException("$label must be an integer")
        }
        if (value < Long.MIN_VALUE.toDouble() || value > Long.MAX_VALUE.toDouble()) {
            throw IllegalArgumentException("$label is outside i64 range")
        }
        return value.toLong()
    }

    private fun parseSignedIntegerText(value: String, label: String): Long {
        val normalized = value.trim()
        if (!Regex("-?[0-9]+").matches(normalized)) {
            throw IllegalArgumentException("$label must be a signed integer string")
        }
        return normalized.toLongOrNull()
            ?: throw IllegalArgumentException("$label is outside signed i64 range")
    }

    private fun parseFiniteDouble(value: Any, label: String): Double {
        val parsed =
            when (value) {
                is Number -> value.toDouble()
                is String -> value.trim().toDoubleOrNull()
                    ?: throw IllegalArgumentException("$label must be a finite number")
                else -> throw IllegalArgumentException("$label must be a finite number")
            }
        if (parsed.isNaN() || parsed.isInfinite()) {
            throw IllegalArgumentException("$label must be finite")
        }
        return parsed
    }
}
