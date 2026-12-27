'use strict';

const assert = require('node:assert/strict');
const { test } = require('node:test');
const vm = require('node:vm');
const { kong, namedRoutes, navigation, openPage, replay, replayNamed, routes, kotlinScript } = require('./helpers/toolpkg_contract.cjs');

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

test('同文件的页面按各自的命名入口渲染、点击并重新打开', async () => {
  assert.deepEqual(namedRoutes(kong()), routes);
  assert.deepEqual(await replayNamed(kong()), [['summary', 7], ['detail', 11], ['summary', 7]]);
});

test('显式入口缺失、不是函数、继承属性或保留名称时不改用其他页面', async () => {
  const source = `module.exports = { default: ctx => ctx.UI.Text({text:'wrong'}), count: 1 }`;
  for (const name of ['missing', 'count', 'toString', '__operit_render_compose_dsl', '', null]) {
    await assert.rejects(openPage(kong(), source, { screen: 'main.js', screenExport: name }),
      /compose_dsl (entry not found|screen export)/);
  }
});

test('未指定命名入口时，一代默认页和 Screen 仍可使用', async () => {
  for (const name of ['default', 'Screen']) {
    const page = await openPage(kong(), `module.exports.${name} = ctx => ctx.UI.Text({ text: 'legacy' })`);
    assert.equal(page.text(), 'legacy');
  }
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

// 从真实入口运行 require 与注册，避免只测人工设置好标记的函数。
test('独立 UI 模块只登记命名和默认引用，不提前读取、执行模块', async () => {
  const records = [];
  const reads = [];
  const host = kong();
  const context = vm.createContext({ NativeInterface: {
    registerToolPkgUiRoute(value) { records.push(JSON.parse(value)); },
    readToolPkgTextResource(owner, key) { reads.push(key); return ''; },
  } });
  const evaluate = script => vm.runInContext(script, context);
  for (const builder of ['buildRuntimeExposeScript', 'buildRuntimeCallRegistryScript', 'buildRuntimeToolCallScript']) {
    evaluate(kotlinScript('JsInitRuntimeScriptBuilder', builder));
  }
  evaluate(host.api);
  evaluate(kotlinScript('JsTools', 'getJsToolsDefinition'));
  evaluate(host.registration);
  const builder = 'JsExecutionScriptBuilder';
  evaluate(kotlinScript(builder, 'buildExecutionRuntimeBridgeScript')
    .replaceAll('$TOOLPKG_EXECUTION_ENTRY_FUNCTION', '__operitExecuteScriptFunction')
    .replace('$preludeSource', () => JSON.stringify(kotlinScript(builder, 'buildExecutionPreludeSource'))));
  const source = `
    const pages = require('./settings.ui.js');
    exports.registerToolPkg = function () {
      for (const [id, screen] of [['one', pages.panel], ['two', pages.default], ['legacy', pages], ['plain', 'dist/path.js']]) {
        ToolPkg.registerUiRoute({ id, screen, screenExport: 'not-the-export' });
      }
      return true;
    };
  `;
  await new Promise((resolve, reject) => {
    context.NativeInterface.setCallResult = (_id, data) => resolve(data);
    context.NativeInterface.setCallError = (_id, message) => reject(new Error(message));
    context.__operitExecuteScriptFunction('register', {
      __operit_registration_mode: true, __operit_ui_package_name: 'lab.pages', __operit_script_screen: 'dist/main.js',
    }, source, 'registerToolPkg', null, null, { apiVersion: '1.1.0' });
  });
  assert.deepEqual(reads, []);
  assert.deepEqual(records, [
    { id: 'one', screen: 'dist/settings.ui.js', screenExport: 'panel' },
    { id: 'two', screen: 'dist/settings.ui.js', screenExport: 'default' },
    { id: 'legacy', screen: 'dist/settings.ui.js' },
    { id: 'plain', screen: 'dist/path.js' },
  ]);
});
