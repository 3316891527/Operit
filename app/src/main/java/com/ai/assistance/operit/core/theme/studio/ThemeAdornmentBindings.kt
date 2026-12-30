package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.AdornmentSource
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments

/** 标签模板保留动态片段；绑定对象只在此轮 JS 中有意义，不传入任何真实消息或时间。 */
internal object ThemeAdornmentBindings {
    private val fields = AdornmentSource.entries.filterNot { it.time || it.states.isNotEmpty() }
        .joinToString { "\"${it.wire}\"" }
    private val times = AdornmentSource.entries.filter { it.time }.joinToString { "\"${it.wire}\"" }

    val program = """
        globalThis.__okthemeAdornments = function () {
          const message = theme.message;
          const declare = message?.adornments;
          if (declare === undefined) return [];
          if (typeof message !== "object" || isArray(message) || typeof declare !== "function") {
            throw new Error("Expected message.adornments(context, msg)");
          }
          const tokens = new WeakMap();
          function token(parts) {
            const value = freezeObject({
              [Symbol.toPrimitive]() { throw new TypeError("Use msg.text tagged templates for message bindings"); }
            });
            tokens.set(value, parts);
            return value;
          }
          // 只接受标签函数产生的绑定，不允许对象数组冒充表达式，也不回传任何状态值。
          function partsOf(value, key) {
            if (typeof value === "string") return [value];
            if (tokens.has(value)) return tokens.get(value);
            throw new TypeError("Expected text or a msg binding at " + key);
          }
          function state(source, branches) {
            if (!branches || typeof branches !== "object" || isArray(branches)) {
              throw new TypeError(source + " expects a state map");
            }
            const values = Object.create(null);
            for (const key of keys(branches)) values[key] = partsOf(branches[key], source + "." + key);
            return token([{source, values}]);
          }
          const msg = {
            text(strings, ...values) {
              if (!isArray(strings?.raw) || strings.length !== values.length + 1) {
                throw new TypeError("msg.text is a template tag");
              }
              const parts = [];
              for (let i = 0; i < strings.length; i++) {
                if (typeof strings[i] !== "string") throw new TypeError("Invalid escape in msg.text");
                if (strings[i]) parts.push(strings[i]);
                if (i === values.length) break;
                const v = values[i];
                if (tokens.has(v)) parts.push(...tokens.get(v));
                else if (typeof v === "string" || typeof v === "number" || typeof v === "boolean") parts.push(String(v));
                else throw new TypeError("Expected a message binding or a scalar in msg.text");
                if (parts.length > ${ThemeMessageAdornments.MAX_PARTS}) throw new RangeError("Too many msg.text parts");
              }
              return token(parts.length ? parts : [""]);
            },
            userState(values) { return state("userState", values); },
            aiState(values) { return state("aiState", values); },
            replyState(values) { return state("replyState", values); }
          };
          for (const source of [$fields]) msg[source] = token([{source}]);
          for (const source of [$times]) {
            msg[source] = (format = "HH:mm", timeZone = "system") => token([{source, format, timeZone}]);
          }
          const nodes = apply(declare, message, [input, freeze(msg)]);
          if (!isArray(nodes) || nodes.length > ${ThemeMessageAdornments.MAX_NODES}) {
            throw new Error("Expected a synchronous array of at most ${ThemeMessageAdornments.MAX_NODES} adornments");
          }
          // 递归完成绑定转换，按输出位置计数；重复引用模板合法，循环引用由深度检查阻断。
          let remaining = ${ThemeMessageAdornments.MAX_TREE_NODES};
          function encode(items, depth, parent) {
            const result = [];
            for (let i = 0; i < items.length; ++i) {
              const node = items[i];
              if (!node || typeof node !== "object" || isArray(node)) {
                throw new TypeError("Expected a node at " + parent + i);
              }
              const item = { ...node };
              const path = parent + (typeof item.id === "string" ? item.id : i);
              if (--remaining < 0) throw new RangeError("Too many adornment nodes at " + path);
              if (item.type === "text") {
                item.text = partsOf(item.text, path + ".text");
              } else if (item.type === "row" || item.type === "column") {
                if (depth >= ${ThemeMessageAdornments.MAX_GROUP_DEPTH}) throw new RangeError("Too many containers at " + path);
                if (!isArray(item.children) || item.children.length > ${ThemeMessageAdornments.MAX_CHILDREN}) {
                  throw new TypeError("Expected an array of at most ${ThemeMessageAdornments.MAX_CHILDREN} children at " + path);
                }
                item.children = encode(item.children, depth + 1, path + ".children.");
              }
              result.push(item);
            }
            return result;
          }
          return encode(nodes, 0, "");
        };
    """.trimIndent()
}
