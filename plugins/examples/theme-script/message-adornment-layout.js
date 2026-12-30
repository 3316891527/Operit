"use strict";

/** @type {import("./oktheme").ThemeScript} */
module.exports = {
  apiVersion: 1,
  render(context) { return context.appearance; },
  message: {
    adornments(context, msg) {
      // 星轨：同一份路径在头像和气泡下复用，无需加载图片。
      const dark = context.mode === "dark";
      /** @type {import("./oktheme").Color} */
      const accent = dark ? "#A5E8E1" : "#12675E";
      const ink = context.colors.onSurface;
      const caption = { color: ink, fontSize: 10, opacity: 0.82 };
      const star = "M12 1 Q13 11 23 12 Q13 13 12 23 Q11 13 1 12 Q11 11 12 1 Z";
      /** @type {import("./oktheme").Gradient} */
      const fade = { type: "linear", stops: [
        { offset: 0, color: accent }, { offset: 1, color: "#00000000" }
      ] };
      return [
        {
          id: "signal", type: "row", target: "aiAvatar", position: "bottom", gap: 4,
          spacing: 3, alignItems: "center",
          padding: { start: 5, end: 5, top: 2, bottom: 2 },
          style: { fillColor: dark ? "#2447CAB7" : "#17209987", radius: 12,
            strokeColor: dark ? "#525FE5D6" : "#40209987", strokeWidth: 0.7 },
          children: [
            { id: "star", type: "shape", shape: "path", pathData: star, width: 10, height: 10, style: { color: accent } },
            { id: "status", type: "text", style: caption, text: msg.aiState({
              idle: msg.messageTime(), processing: "处理中", connecting: "连接中", thinking: "思考中",
              writing: "输入中", executingTool: "调用工具", processingToolResult: "整理中",
              summarizing: "总结中", executingPlan: "执行中"
            }) }
          ]
        },
        {
          id: "orbit", type: "column", target: "aiMessage", position: "bottom", alignment: "start",
          gap: 5, spacing: 3, alignItems: "start",
          children: [
            {
              id: "line", type: "row", spacing: 4, alignItems: "center",
              children: [
                { id: "star", type: "shape", shape: "path", pathData: star, width: 13, height: 13, style: { color: accent } },
                { id: "role", type: "text", text: msg.roleName, style: { fontSize: 11, weight: 600, color: accent } },
                { id: "pause", type: "spacer", size: 1 },
                { id: "time", type: "text", text: msg.messageTime(), style: caption },
                { id: "rate", type: "text", text: msg.text`· ${msg.tps} TPS`, style: caption }
              ]
            },
            // 自动跟随上一行的内容宽度，不会撑满气泡。
            { id: "trail", type: "shape", shape: "rect", width: "matchParent", height: 1.5,
              style: { gradient: fade, radius: 1 } }
          ]
        },
        {
          id: "receipt", type: "row", target: "userMessage", position: "innerSide", alignment: "bottom",
          gap: 5, spacing: 4,
          children: [
            { id: "bar", type: "shape", shape: "rect", width: 1, height: "matchParent", style: { color: accent } },
            { id: "state", type: "text", text: msg.replyState({ sent: "已发", read: "已读" }), style: caption }
          ]
        },
        {
          id: "phases", type: "row", target: "userAvatar", position: "bottom", gap: 4, spacing: 3,
          children: [
            { id: "ring", type: "shape", shape: "circle", size: 6, style: { strokeColor: accent, strokeWidth: 1 } },
            { id: "dot", type: "shape", shape: "circle", size: 6, style: { color: accent } },
            { id: "tail", type: "shape", shape: "ellipse", width: 12, height: 4, style: { gradient: fade } }
          ]
        }
      ];
    }
  }
};
