package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport

/** 一次完整求值读到的视口字段。表达式、解构和动态属性名都由运行时记录，不检查脚本文本。 */
@JvmInline
internal value class ThemeViewportReads(val bits: Int) {
    init { require(bits in 0..ALL_BITS) }

    val empty get() = bits == 0
    val needsWidth get() = bits and (WIDTH or WIDTH_CLASS) != 0
    val needsHeight get() = bits and HEIGHT != 0

    fun unchanged(a: ThemeScriptViewport, b: ThemeScriptViewport): Boolean =
        (bits and WIDTH == 0 || a.widthDp == b.widthDp) &&
            (bits and HEIGHT == 0 || a.heightDp == b.heightDp) &&
            (bits and DENSITY == 0 || a.density == b.density) &&
            (bits and FONT_SCALE == 0 || a.fontScale == b.fontScale) &&
            (bits and WIDTH_CLASS == 0 || a.widthSizeClass == b.widthSizeClass)

    companion object {
        const val WIDTH = 1
        const val HEIGHT = 2
        const val DENSITY = 4
        const val FONT_SCALE = 8
        const val WIDTH_CLASS = 16
        const val ALL_BITS = WIDTH or HEIGHT or DENSITY or FONT_SCALE or WIDTH_CLASS
        val All = ThemeViewportReads(ALL_BITS)
    }
}

/**
 * 只为持续展示的主题会话注入。先冻结原始输入，避免宿主遍历属性时污染记录；
 * 仅包裹五个标量所在的对象，保留冻结属性的描述符和引用同一性。所有入口共用一个掩码。
 */
internal object ThemeViewportTrace {
    val wrap = """
        (function (raw) {
          let bits = 0;
          const describe = Object.getOwnPropertyDescriptor;
          const get = Reflect.get;
          function record(key) {
            switch (key) {
              case 'widthDp': bits |= ${ThemeViewportReads.WIDTH}; break;
              case 'heightDp': bits |= ${ThemeViewportReads.HEIGHT}; break;
              case 'density': bits |= ${ThemeViewportReads.DENSITY}; break;
              case 'fontScale': bits |= ${ThemeViewportReads.FONT_SCALE}; break;
              case 'widthSizeClass': bits |= ${ThemeViewportReads.WIDTH_CLASS}; break;
            }
          }
          const viewport = new Proxy(raw.viewport, {
            get(target, key, receiver) {
              record(key);
              return get(target, key, receiver);
            },
            getOwnPropertyDescriptor(target, key) {
              record(key);
              return describe(target, key);
            }
          });
          // 主动读取系统时钟或随机数的主题仍按完整视口刷新，不能把一次随机分支当成固定结果。
          const volatileCall = {
            apply(fn, receiver, args) {
              bits = ${ThemeViewportReads.ALL_BITS};
              return apply(fn, receiver, args);
            }
          };
          Math.random = new Proxy(Math.random, volatileCall);
          Date.now = new Proxy(Date.now, volatileCall);
          const construct = Reflect.construct;
          globalThis.Date = new Proxy(Date, {
            apply: volatileCall.apply,
            construct(fn, args, newTarget) {
              if (args.length === 0) bits = ${ThemeViewportReads.ALL_BITS};
              return construct(fn, args, newTarget);
            }
          });
          Date.prototype.constructor = Date;
          Object.defineProperty(globalThis, '__okthemeViewportReads', { value: () => bits });
          return freezeObject({ ...raw, viewport });
        })
    """.trimIndent()
}
