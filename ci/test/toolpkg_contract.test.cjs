'use strict';

const assert = require('node:assert/strict');
const { test } = require('node:test');
const { kong, namedRoutes, navigation, openPage, replay } = require('./helpers/toolpkg_contract.cjs');

const sidebar = `
  module.exports.openPanel = async function openPanel(event) {
    const id = event.eventPayload.entryId;
    await toolCall('record', { id });
    return { id };
  };
  module.exports.registerToolPkg = function () {
    ToolPkg.registerNavigationEntry({ id: 'panel', surface: 'main_sidebar_plugins',
      title: { en: 'Panel' }, action: module.exports.openPanel });
    return true;
  };
`;

test('侧栏使用登记得到的函数和入口身份，只在点击时调用一次工具', async () => {
  assert.deepEqual(await navigation(kong(), sidebar, 'lab.sidebar'), {
    id: 'panel', surface: 'main_sidebar_plugins', fn: 'openPanel',
    calls: [['record', { id: 'panel' }]], response: { id: 'panel' },
  });
});

test('未导出的回调不能作为可重放的入口', async () => {
  const invalid = sidebar.replace('action: module.exports.openPanel', 'action: function hidden() {}');
  await assert.rejects(navigation(kong(), invalid, 'lab.sidebar'), /must be exported/);
});

test('同模块的两个页面保留独立路由；对照脚本另行检查二代导出名', () => {
  const observed = namedRoutes(kong());
  assert.deepEqual(observed.map(item => [item.id, item.screen]), [
    ['overview', 'dist/main.js'], ['details', 'dist/main.js'],
  ]);
});

test('异步动作回执和重绘文本都必须匹配，再次点击使用新的页面状态', async () => {
  assert.deepEqual(await replay(kong()), ['0', 2, '2', 5, '5']);
});

test('相同模块的两个独立页面实例不共享状态', async () => {
  const host = kong();
  const a = await openPage(host);
  const b = await openPage(host);
  await a.click(3);
  await b.click(7);
  assert.deepEqual([a.text(), b.text()], ['3', '7']);
});

test('首页成功不能掩盖点击阶段的异步异常', async () => {
  const screen = await openPage(kong(), `
    module.exports.default = ctx => ctx.UI.Button({
      text: 'ready', onClick: async () => { throw new Error('action rejected'); },
    });
  `);
  assert.equal(screen.text(), 'ready');
  await assert.rejects(screen.click(1), /action rejected/);
});
