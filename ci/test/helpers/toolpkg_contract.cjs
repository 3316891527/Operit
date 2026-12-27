'use strict';

// 只重放受信任的仓库夹具。虚拟上下文用于隔离页面状态，不是第三方代码沙箱。
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const jsRoot = path.resolve(__dirname,
  '../../../app/src/main/java/com/ai/assistance/operit/core/tools/javascript');

function kotlinScript(file, builder) {
  const source = readFileSync(path.join(jsRoot, file + '.kt'), 'utf8');
  const header = `fun ${builder}(`;
  const begin = source.indexOf(header);
  const open = source.indexOf('return """', begin);
  const end = source.indexOf('""".trimIndent()', open + 10);
  assert.ok(begin >= 0 && open > begin && end > open, `找不到脚本：${builder}`);
  return source.slice(open + 10, end);
}

// 只提取当前一代实际桥接脚本；不修改宿主版本表，不把二代版本塞给一代运行时。
function kong() {
  const wrapper = kotlinScript('JsComposeDslRuntimeScript', 'buildComposeDslRuntimeWrappedScript');
  assert.equal(wrapper.split('$script').length, 2);
  return {
    api: kotlinScript('JsToolPkgApiRuntime', 'buildToolPkgApiRuntimeScript'),
    registration: kotlinScript('JsToolPkgRegistration', 'buildToolPkgRegistrationBridgeScript'),
    install(context, records) {
      context.__operitGetCallState = () => ({ toolPkgApi: { apiVersion: '1.1.0' } });
      context.NativeInterface = {
        registerToolPkgUiRoute(raw) { records.uiRoutes.push(raw); },
        registerToolPkgNavigationEntry(raw) { records.navigationEntries.push(raw); },
      };
    },
    tag(context) {
      // 模拟模块加载器已经完成的导出标记；这里测的是注册时是否保留标记。
      for (const [name, fn] of Object.entries(context.module.exports)) {
        fn.__operit_toolpkg_module_path = 'dist/main.js';
        fn.__operit_toolpkg_export_name = name;
      }
    },
    capture: (_context, records) => records,
    actionName: entry => entry.action,
    page(context, source) {
      vm.runInContext(kotlinScript('JsComposeDslBridge', 'buildComposeDslContextBridgeDefinition'), context);
      vm.runInContext(wrapper.replace('$script', () => source), context);
    },
  };
}

function register(host, source, owner, globals = {}) {
  const records = { uiRoutes: [], navigationEntries: [] };
  const context = vm.createContext({ module: { exports: {} }, ...globals });
  context.__operitCurrentCallId = 'register';
  context.__operitGetActiveModuleExports = () => context.module.exports;
  context.__operitExpose = (key, value) => { context[key] = value; };
  host.install(context, records, owner);
  for (const script of [host.api, host.registration, source]) vm.runInContext(script, context);
  host.tag(context);
  assert.equal(context.module.exports.registerToolPkg(), true);
  const captured = host.capture(context, records);
  return {
    routes: Array.from(captured.uiRoutes, raw => JSON.parse(raw)),
    navigation: Array.from(captured.navigationEntries, raw => JSON.parse(raw)),
    exports: context.module.exports,
  };
}

const pages = ['overview', 'details'];
const routes = pages.map(id => ({ id, screen: 'dist/main.js', screenExport: id }));

function namedRoutes(host) {
  const sample = `
    module.exports.overview = function overview() {};
    module.exports.details = function details() {};
    module.exports.registerToolPkg = function () {
      for (const id of ['overview', 'details']) {
        ToolPkg.registerUiRoute({ id, route: 'toolpkg:lab.pages:ui:' + id,
          runtime: 'compose_dsl', screen: module.exports[id], title: { en: id } });
      }
      return true;
    };
  `;
  return register(host, sample, 'lab.pages').routes.map(({ id, screen, screenExport }) =>
    ({ id, screen, screenExport }));
}

// 使用注册回执提供的实际函数名，而非直接调用预先选定的回调。
async function navigation(host, source, owner) {
  const calls = [];
  const result = register(host, source, owner, {
    Icons: { Language: 'Language' },
    async toolCall(name, args) { calls.push([name, JSON.parse(JSON.stringify(args))]); },
  });
  assert.equal(result.navigation.length, 1);
  const [entry] = result.navigation;
  const fn = host.actionName(entry);
  assert.equal(typeof fn, 'string');
  assert.ok(Object.hasOwn(result.exports, fn));
  assert.equal(calls.length, 0, '注册阶段不应执行侧栏动作');
  const invoke = result.exports[fn];
  const response = await invoke({ eventPayload: { entryId: entry.id } });
  return { id: entry.id, surface: entry.surface, fn, calls, response: JSON.parse(JSON.stringify(response)) };
}

const counter = `
  module.exports.default = function Counter(ctx) {
    const [value, setValue] = ctx.useState('value', 0);
    return ctx.UI.Button({ text: String(value), onClick: async delta => {
      const next = await Promise.resolve(value + delta);
      setValue(next);
      return next;
    }});
  };
`;

async function openPage(host, source = counter) {
  const context = vm.createContext({ module: { exports: {} } });
  host.page(context, source);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'contract:counter' });
  return {
    text: () => frame.tree.props.text,
    async click(payload) {
      // 每次从最新提交的页面取事件引用。两端的事件编号不属于插件可见契约。
      const actionId = frame.tree.props.onClick.__actionId;
      assert.ok(typeof actionId === 'string' && actionId.length > 0);
      frame = await context.__operit_dispatch_compose_dsl_action({ actionId, payload });
      return frame.actionResult;
    },
  };
}

async function replay(host) {
  const screen = await openPage(host);
  const trace = [screen.text()];
  for (const payload of [2, 3]) trace.push(await screen.click(payload), screen.text());
  return trace;
}

module.exports = { kong, namedRoutes, routes, navigation, openPage, replay };
