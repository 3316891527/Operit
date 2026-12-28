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

// 路由 ID 故意与导出名不同，防止依赖“同名”推断的实现误通过。
const routes = [
  { id: 'home', screen: 'dist/main.js', screenExport: 'overview' },
  { id: 'more', screen: 'dist/main.js', screenExport: 'details' },
];
const pageModule = `
  module.exports.default = () => { throw new Error('错误地使用了默认页'); };
  module.exports.overview = function overview(ctx) {
    return ctx.UI.Button({ text: 'summary', onClick: () => 7 });
  };
  module.exports.details = function details(ctx) {
    return ctx.UI.Button({ text: 'detail', onClick: async () => 11 });
  };
  module.exports.registerToolPkg = function () {
    for (const [id, name] of [['home', 'overview'], ['more', 'details']]) {
      ToolPkg.registerUiRoute({ id, route: 'toolpkg:lab.pages:ui:' + id,
        runtime: 'compose_dsl', screen: module.exports[name], title: { en: id } });
    }
    return true;
  };
`;

function namedRoutes(host) {
  return register(host, pageModule, 'lab.pages').routes.map(({ id, screen, screenExport }) =>
    ({ id, screen, screenExport }));
}

async function replayNamed(host) {
  const [home, more] = namedRoutes(host);
  const trace = [];
  for (const spec of [home, more, home]) {
    const page = await openPage(host, pageModule, spec);
    trace.push([page.text(), await page.click(null)]);
  }
  return trace;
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

async function openPage(host, source = counter, moduleSpec = {}) {
  const context = vm.createContext({ module: { exports: {} } });
  host.page(context, source);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'contract:page', moduleSpec });
  return {
    text: () => frame.tree.props.text,
    childText: index => frame.tree.children[index].props.text,
    async click(payload, select = tree => tree) {
      // 每次从最新提交的页面取事件引用。两端的事件编号不属于插件可见契约。
      const actionId = select(frame.tree).props.onClick.__actionId;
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

// 模拟宿主从已识别契约选择的内部页面能力，不改变产品的版本许可或插件传入参数。
function effectsHost() {
  const host = kong();
  return {
    page(context, source, onFrame = () => {}) {
      vm.runInContext(kotlinScript('JsInitRuntimeScriptBuilder', 'buildRuntimeExposeScript'), context);
      vm.runInContext(kotlinScript('JsInitRuntimeScriptBuilder', 'buildRuntimeCallRegistryScript'), context);
      context.__operitCurrentCallId = 'fixture-page';
      context.__operitRegisterCallSession('fixture-page', {}, { composeEffects: true });
      context.NativeInterface = { requestComposeDslFrame: onFrame };
      host.page(context, source);
    },
  };
}

const effectPage = `
module.exports.default = function Page(ctx) {
  const [step, setStep] = ctx.useState('step', 0);
  ctx.useEffect('mounted', () => { record('mount'); return () => record('close'); }, []);
  if (step !== 2) {
    ctx.useEffect('data', () => { record('start:' + step); return () => record('stop:' + step); }, [step]);
  }
  return ctx.UI.Button({ text: String(step), onClick: value => { setStep(value); } });
};
`;

async function replayEffects(host) {
  const events = [];
  const context = vm.createContext({ module: { exports: {} }, record: event => events.push(event) });
  host.page(context, effectPage);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'first' });
  const values = [frame.tree.props.text];
  for (const payload of [0, 1, 2, 0]) {
    const actionId = frame.tree.props.onClick.__actionId;
    frame = await context.__operit_dispatch_compose_dsl_action({ actionId, payload });
    values.push(frame.tree.props.text);
  }
  await context.__operit_render_compose_dsl({ executionContextKey: 'second' });
  return { events, values };
}

// 使用双端实际生成的事件标识。输入事件的原生包裹只存在于 Kong 的宿主边界。
async function replayControls(host, nativeText = false) {
  const events = [];
  const context = vm.createContext({ module: { exports: {} }, capture: (key, value) => events.push([key, typeof value, value]) });
  host.page(context, `
    module.exports.default = function Screen(ctx) {
      const { UI } = ctx;
      const [text, setText] = ctx.useState('text', '');
      const [checked, toggle] = ctx.useState('checked', false);
      const [amount, setAmount] = ctx.useState('amount', 0);
      return UI.ScrollArea({ content: UI.Column({ spacing: 8 }, [
        [UI.TextField({ value: text, onValueChange: v => { capture('input', v); setText(v); },
          onSubmitted: v => capture('submit', v), label: UI.Text({ text: 'Name' }),
          trailingIcon: [null, [UI.Icon({ name: 'Search' })]] }), null],
        UI.Switch({ checked, onCheckedChange: v => { capture('toggle', v); toggle(v); } }),
        UI.Slider({ min: 0, max: 1, value: amount, divisions: 4,
          onValueChange: v => { capture('slide', v); setAmount(v); },
          onValueChangeFinished: v => capture('finish', v) }),
        UI.FlowRow({ spacing: 6, content: [UI.Button({ onClick: () => capture('click', text) },
          UI.Text({ text: text + ':' + checked + ':' + amount }))] }),
      ]) });
    };`);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'controls' });
  const nodes = () => frame.tree.children[0].children;
  const field = nodes()[0];
  const tree = [frame.tree.type, frame.tree.children[0].type, ...Array.from(nodes(), n => n.type)];
  const slots = [field.slots.label[0].props.text, field.slots.trailingIcon[0].props.name];
  const text = '汉字🙂';
  async function dispatch(node, name, payload) {
    const actionId = node.props[name].__actionId;
    assert.equal(typeof actionId, 'string');
    frame = await context.__operit_dispatch_compose_dsl_action({ actionId, payload });
  }
  if (nativeText) {
    // Android 输入队列只提交值，按下 IME 确认时仍使用上次实际显示的动作。
    const response = await context.__operit_dispatch_compose_dsl_action({
      actionId: field.props.onValueChange.__actionId,
      payload: { __composeTextFieldPayload: true, __no_render: true, value: text },
    });
    assert.equal(response.tree, undefined);
  } else {
    await dispatch(field, 'onValueChange', text);
  }
  await dispatch(nodes()[0], 'onSubmitted', text);
  await dispatch(nodes()[1], 'onCheckedChange', true);
  await dispatch(nodes()[2], 'onValueChange', 0.75);
  await dispatch(nodes()[2], 'onValueChangeFinished', 0.75);
  await dispatch(nodes()[3].children[0], 'onClick', null);
  return { tree, slots, events, result: nodes()[3].children[0].children[0].props.text };
}

async function replayWindow(host) {
  const built = [], removed = [];
  const context = vm.createContext({ module: { exports: {} }, built, removed });
  host.page(context, `
    module.exports.default = function List(ctx) {
      const items = ctx.lazyItems({ key: 'items', itemCount: 10000, itemExtent: 32, initialItemCount: 3 }, i => {
        built.push(i);
        ctx.useEffect('row', () => () => { removed.push(i); }, []);
        return ctx.UI.Text({ text: String(i), key: 'row:' + i });
      });
      return ctx.UI.LazyColumn({ ...items });
    };`);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'list' });
  const visible = () => Array.from(frame.tree.children, n => n.props.text);
  const windows = [visible()];
  for (const [firstIndex, lastIndex] of [[1, 4], [9998, 10000]]) {
    const actionId = frame.tree.props.viewport.onRangeChanged.__actionId;
    frame = await context.__operit_dispatch_compose_dsl_action({ actionId, payload: { firstIndex, lastIndex } });
    windows.push(visible());
  }
  return { windows, built, removed };
}


// 这些工厂出现在样本与参考渲染器中，不是公开声明计数的一部分。
async function replaySampleNodes(host) {
  const events = [];
  const context = vm.createContext({ module: { exports: {} }, events });
  host.page(context, `
    module.exports.default = function Panel(ctx) {
      const { UI } = ctx;
      return UI.Column({}, [
        UI.OutlinedTextField({ value: '', onValueChange: text => events.push(text) }),
        UI.SegmentedControl({ value: 'a', options: ['a', { value: 'b', label: 'B' }],
          onValueChange: value => events.push(value) }),
        UI.HoverRegion({}, UI.HoverOnly({}, UI.PopupMenu({
          items: [{ label: 'first' }, { label: 'second', dividerBefore: true }],
          onSelected: index => events.push(index) }, UI.ActivityDots({ selected: true })))),
        UI.GradientRule({ startColor: 'outline', endColor: 'surface' }),
      ]);
    };`);
  let frame = await context.__operit_render_compose_dsl({ executionContextKey: 'samples' });
  const names = [];
  function visit(node) {
    names.push(node.type);
    node.children.forEach(visit);
  }
  visit(frame.tree);
  for (const [indices, key, payload] of [[[0], 'onValueChange', 'draft'], [[1], 'onValueChange', 'b'],
    [[2, 0, 0], 'onSelected', 1]]) {
    const node = indices.reduce((parent, index) => parent.children[index], frame.tree);
    const actionId = node.props[key].__actionId;
    frame = await context.__operit_dispatch_compose_dsl_action({ actionId, payload });
  }
  return { names, events };
}

module.exports = { replaySampleNodes, replayControls, replayWindow, effectsHost, replayEffects, kong, namedRoutes, routes, navigation, openPage, replay, replayNamed, kotlinScript, register };
