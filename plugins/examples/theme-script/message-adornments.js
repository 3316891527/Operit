"use strict";

/** @type {import("./oktheme").ThemeScript} */
module.exports = {
  apiVersion: 1,
  render(context) {
    return context.appearance;
  },
  message: {
    adornments(context, msg) {
      // 保留基础主题的配色，附加文字不改原来的气泡、头像或消息信息。
      const small = { fontSize: 11, color: context.colors.onSurface, opacity: 0.72 };
      return [
        {
          id: "receipt", type: "text", target: "userMessage",
          position: "innerSide", alignment: "bottom", gap: 6, offset: { y: -2 },
          text: msg.replyState({ sent: "已发送", read: "已读" }), style: small
        },
        {
          id: "answer-time", type: "text", target: "aiMessage",
          position: "innerSide", alignment: "bottom", gap: 6, offset: { y: -2 },
          text: msg.completedAt("HH:mm", "Asia/Shanghai"), style: small
        },
        {
          id: "send-time", type: "text", target: "userMessage",
          position: "outerSide", alignment: "bottom", gap: 4,
          text: msg.sentAt(), style: small
        },
        {
          id: "draft", type: "text", target: "userAvatar", position: "bottom", gap: 3,
          text: msg.userState({ draft: "有草稿", queued: "排队中", sending: "发送中" }), style: small
        },
        {
          id: "activity", type: "text", target: "aiAvatar", position: "bottom", gap: 3,
          text: msg.aiState({
            idle: msg.messageTime(), processing: "处理中", connecting: "连接中",
            thinking: "思考中", writing: "输入中", executingTool: "调用工具",
            processingToolResult: "整理结果", summarizing: "总结中", executingPlan: "执行计划"
          }), style: small
        },
        {
          id: "usage", type: "text", target: "aiMessage", position: "bottom", alignment: "start", gap: 3,
          text: msg.text`${msg.roleName} · ${msg.totalTokens} tokens · ${msg.tps} TPS`, style: small
        }
      ];
    }
  }
};
