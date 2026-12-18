'use strict';
// 参数为从固定参考源码单独编译出的 freefall.js；用模拟设备运行原版，不调用外部模型。
const assert = require('node:assert/strict');
const path = require('node:path');
const { AutomationSession } = require(path.resolve(process.argv[2]));
const cases = require('../../app/src/test/resources/phone/freefall.json');

async function replay({ id, mode, task, replies, outcome, requests, actions, pages, external, confirm, expect }) {
    const trace = [];
    let count = 0;
    const page = () => pages[Math.min(external && count ? 1 : trace.length, pages.length - 1)];
    const tree = () => {
        const nodes = page().labels.map((text, i) => ({
            text, isClickable: false, contentDesc: '标签' + text, resourceId: 'item-' + i,
            properties: { isEnabled: true, isVisible: true }, bounds: `[0,${i * 60}][50,${i * 60 + 50}]`, children: [],
        }));
        if ('field' in page()) nodes.push({
            text: page().field, properties: { isEditable: true, isFocused: true, isEnabled: true, isVisible: true },
            bounds: '[400,80][900,250]', children: [],
        });
        return nodes;
    };
    const next = ({ turns }) => {
        const n = count++;
        assert.ok(n < replies.length, `${id}: 未提供第 ${n + 1} 轮回复`);
        if (expect && n === replies.length - 1) assert.ok(turns.at(-1).content.includes(expect), id);
        return replies[n];
    };
    const tap = (x, y) => trace.push(`tap:${x},${y}`);
    const frame = { sourceWidth: 1080, sourceHeight: 2400, width: 540, height: 1200, luma: [0, 230, 0, 230], imageLink: 'image' };
    global.Tools = {
        System: { sleep: async () => {} },
        Chat: {
            call: async request => ({ text: next(request) }),
            async *callStreaming(request) {
                let value = '';
                for (const char of next(request)) yield value += char;
            },
        },
        UI: {
            focusWindow: async () => {}, captureFrame: async () => frame,
            getPageInfo: async () => ({ packageName: 'app', scope: 'window', windowId: 'abc',
                summary: JSON.stringify(page()), uiElements: { children: tree() } }),
            tap, swipe: (x, y, xx, yy) => trace.push(`drag:${x},${y},${xx},${yy}`),
            setText: text => trace.push('type:' + text), pressKey: key => trace.push('press:' + key),
            clickElement(selector) {
                const [key, value] = Object.entries(selector)[0];
                const index = tree().findIndex(node => node[key] === value);
                if (index < 0) throw Error('目标不存在');
                tap(25, index * 60 + 25);
            },
        },
    };
    const session = new AutomationSession('abc', false, () => {}, async () => { if (confirm) return true; throw Error('需要确认'); }, mode, 'UI_CONTROLLER');
    let status = 'done';
    try { await session.run(task); } catch (error) {
        if (outcome !== 'stop' || error instanceof assert.AssertionError) throw error;
        status = 'stop';
    }
    assert.deepEqual([status, count, trace], [outcome, requests, actions], id);
}
(async () => {
    for (const entry of cases) await replay(entry);
    console.log(`原版轨迹通过：${cases.length}`);
})().catch(error => { console.error(error); process.exitCode = 1; });
