'use strict';

const assert = require('node:assert/strict');
const { test } = require('node:test');
const vm = require('node:vm');
const { replaySampleNodes, replayControls, replayWindow, effectsHost, replayEffects, kong, namedRoutes, navigation, openPage, replay, replayNamed, routes, kotlinScript } = require('./helpers/toolpkg_contract.cjs');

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

// 使用产品桥接脚本，只有调用记录和下一帧交付由测试宿主提供。
function effectRuntime(source, globals = {}) {
  const frames = [], events = [];
  const context = vm.createContext({ module: { exports: {} }, record: event => events.push(event), ...globals });
  effectsHost().page(context, `module.exports.default = function(ctx) { ${source} };`, id => frames.push(id));
  return {
    context, frames, events,
    render: (session = 'one') => context.__operit_render_compose_dsl({
      executionContextKey: 'page', __operit_compose_session_id: session,
    }),
    refresh: () => context.__operit_rerender_compose_dsl({}),
    click: (frame, payload) => context.__operit_dispatch_compose_dsl_action({
      actionId: frame.tree.props.onClick.__actionId, payload,
    }),
    close: () => context.__operit_dispose_compose_dsl(),
  };
}

const tick = () => new Promise(setImmediate);

test('一代和无契约页面不能通过参数注入二代效果能力', () => {
  for (const apiVersion of ['', '1.0.0', '1.0.1', '1.1.0']) {
    const context = vm.createContext({ module: { exports: {} }, __operitCurrentCallId: 'page',
      __operitGetCallState: () => ({ toolPkgApi: { apiVersion } }) });
    kong().page(context, `module.exports.default = ctx => ctx.UI.Text({ text: typeof ctx.useEffect });`);
    const opts = { composeEffects: true, apiVersion: '2.0.1', moduleSpec: { composeEffects: true } };
    assert.equal(context.__operit_render_compose_dsl(opts).tree.props.text, 'undefined');
  }
});

test('同依赖不重复启动，变更、分支消失及替换实例时精确清理', async () => {
  assert.deepEqual(await replayEffects(effectsHost()), {
    events: ['mount', 'start:0', 'stop:0', 'start:1', 'stop:1', 'start:0', 'close', 'stop:0', 'mount', 'start:0'],
    values: ['0', '0', '1', '2', '0'],
  });
});

test('依赖数组使用快照和 Object.is，保留 NaN、正负零及对象身份差异', () => {
  const deps = [NaN, 0, {}];
  const page = effectRuntime(`
    ctx.useEffect('__proto__', () => { record('start'); return () => record('end'); }, deps);
    return ctx.UI.Text({ text: 'ok' });`, { deps });
  page.render(); page.render(); page.refresh();
  assert.deepEqual(page.events, ['start']);
  deps[1] = -0; page.refresh();
  deps[2] = {}; page.refresh();
  deps.pop(); page.refresh();
  page.close(); page.close();
  assert.deepEqual(page.events, Array(4).fill(['start', 'end']).flat());
});

test('记忆单元与页面同名效果相互独立，跳过工厂不释放，离开分支才清理', () => {
  const flags = { visible: true };
  const page = effectRuntime(`
    ctx.useEffect('task', () => () => record('page-closed'), []);
    if (flags.visible) ctx.useMemo('cache', () => {
      ctx.useEffect('task', () => { record('nested'); return () => record('removed'); }, []);
      return 1;
    }, []);
    return ctx.UI.Text({ text: 'ok' });`, { flags });
  page.render(); page.refresh();
  assert.deepEqual(page.events, ['nested']);
  flags.visible = false; page.refresh();
  assert.deepEqual(page.events, ['nested', 'removed']);
  page.close();
  assert.deepEqual(page.events, ['nested', 'removed', 'page-closed']);
});

test('空闲状态写入合并为一次刷新，页面重开后旧异步任务不得发送帧或污染状态', async () => {
  const callbacks = [];
  const page = effectRuntime(`
    const [value, setValue] = ctx.useState('value', 0);
    ctx.useEffect('load', () => { callbacks.push(setValue); return () => record('stop'); }, []);
    return ctx.UI.Text({ text: String(value) });`, { callbacks });
  const old = page.render();
  callbacks[0](1); callbacks[0](2); await tick();
  assert.deepEqual(page.frames, [old.__composeActions.contextId]);
  assert.equal(page.refresh().tree.props.text, '2');
  callbacks[0](3);
  const fresh = page.render('two');
  callbacks[0](4); await tick();
  assert.equal(page.frames.length, 1);
  assert.equal(old.state.value, 3);
  assert.equal(fresh.state.value, 0);
  callbacks[1](5); await tick();
  assert.equal(page.frames[1], fresh.__composeActions.contextId);
  assert.equal(page.refresh().tree.props.text, '5');
  page.close(); callbacks[1](6); await tick();
  assert.equal(page.frames.length, 2);
  assert.deepEqual(page.events, ['stop', 'stop']);
});

test('旧动作在新实例中不可用，旧 Promise 完成时不能向新页面提交树', async () => {
  let finish;
  const gate = new Promise(resolve => { finish = resolve; });
  const page = effectRuntime(`
    const [text, setText] = ctx.useState('text', 'new');
    return ctx.UI.Button({ text, onClick: async () => { await gate; setText('late'); return 7; } });`, { gate });
  const old = page.render();
  const pending = page.click(old);
  const fresh = page.render('new');
  assert.throws(() => page.click(old), /action not found/);
  finish();
  await assert.rejects(pending, /page disposed/);
  assert.equal(page.refresh().tree.props.text, 'new');
  assert.equal(fresh.state.text, 'new');
  assert.deepEqual(page.frames, []);
});

test('挂载失败释放已启动的工作，单个清理异常不阻止其他清理', () => {
  const invalid = effectRuntime(`
    ctx.useEffect('ok', () => () => record('released'), []);
    ctx.useEffect('bad', () => undefined, []);`);
  assert.throws(invalid.render, /must return a cleanup function/);
  assert.deepEqual(invalid.events, ['released']);
  const page = effectRuntime(`
    ctx.useEffect('one', () => () => { throw new Error('cleanup-error'); }, []);
    ctx.useEffect('two', () => () => record('released'), []);
    return ctx.UI.Text({ text: 'ok' });`);
  page.render();
  assert.throws(page.close, /cleanup-error/);
  page.close();
  assert.deepEqual(page.events, ['released']);
});

test('动作内不能登记效果；动作失败后空闲刷新仍可用', async () => {
  const state = {};
  const page = effectRuntime(`
    const [value, setValue] = ctx.useState('value', 'start');
    state.update = setValue;
    return ctx.UI.Button({ text: value, onClick: async () => {
      ctx.useEffect('invalid', () => () => {}, []);
    }});`, { state });
  const frame = page.render();
  await assert.rejects(page.click(frame), /active composition/);
  state.update('ok'); await tick();
  assert.deepEqual(page.frames, [frame.__composeActions.contextId]);
  assert.equal(page.refresh().tree.props.text, 'ok');
});

test('动作期间不重复提交空闲刷新，终态失败不得留下状态监听', async () => {
  const state = { fail: false };
  const page = effectRuntime(`
    const [value, setValue] = ctx.useState('value', 0);
    state.update = setValue;
    if (state.fail) throw new Error('bad render');
    return ctx.UI.Button({ text: String(value), onClick: delta => { setValue(value + delta); return value + delta; } });`, { state });
  const frame = await page.click(page.render(), 1);
  assert.equal(frame.actionResult, 1);
  assert.deepEqual(page.frames, []);
  state.fail = true;
  await assert.rejects(page.click(frame, 2), /bad render/);
  state.fail = false;
  state.update(5); await tick();
  assert.deepEqual(page.frames, [frame.__composeActions.contextId]);
  assert.equal(page.refresh().tree.props.text, '5');
});

test('记忆工厂生成的按钮暂时不显示时保留事件，整个记忆分支移除才释放', async () => {
  const flags = { enabled: true, visible: true };
  const page = effectRuntime(`
    const button = flags.enabled && ctx.useMemo('cached', () => ctx.UI.Button({
      text: 'button', onClick: () => 23,
    }), []);
    return flags.visible && button ? button : ctx.UI.Text({ text: 'hidden' });`, { flags });
  const initial = page.render();
  flags.visible = false;
  const hidden = page.refresh();
  const bundle = page.context.__operit_compose_bundle;
  bundle.retainActions(hidden.__composeActions, []);
  flags.visible = true;
  assert.equal((await page.click(page.refresh())).actionResult, 23);
  flags.enabled = false;
  bundle.retainActions(page.refresh().__composeActions, []);
  assert.throws(() => page.click(initial), /action not found/);
  page.close();
});

test('终态触发的同步效果写入不能丢失，不靠下一次点击刷新', async () => {
  const page = effectRuntime(`
    const [key, choose] = ctx.useState('key', 0);
    const [value, setValue] = ctx.useState('value', 0);
    ctx.useEffect('sync', () => { if (key) setValue(key); return () => {}; }, [key]);
    return ctx.UI.Button({ text: key + ':' + value, onClick: () => choose(1) });`);
  const result = await page.click(page.render());
  await tick();
  const shown = page.frames.length ? page.refresh() : result;
  assert.equal(shown.tree.props.text, '1:1');
  assert.ok(page.frames.length <= 1);
});

test('首屏调用记录已释放时，定时回执仍由原页面接收；关闭后彻底失效', async () => {
  const state = {};
  const page = effectRuntime(`
    const [text, setText] = ctx.useState('text', 'waiting');
    ctx.useEffect('load', () => { state.write = setText; return () => record('closed'); }, []);
    return ctx.UI.Text({ text });`, { state });
  const frame = page.render();
  page.context.__operitCleanupCallSession('fixture-page');
  state.write('loaded'); await tick();
  assert.deepEqual(page.frames, [frame.__composeActions.contextId]);
  assert.equal(page.refresh().tree.props.text, 'loaded');
  page.close(); state.write('expired'); await tick();
  assert.equal(page.frames.length, 1);
  assert.deepEqual(page.events, ['closed']);
});

test('异步页面逆序完成时，较早开始的页面树不会得到更新的版本号', async () => {
  const waiting = [];
  const page = effectRuntime(`
    return new Promise(resolve => {
      const label = String(waiting.length);
      waiting.push(() => resolve(ctx.UI.Text({ text: label })));
    });`, { waiting });
  const older = page.render();
  const newer = page.refresh();
  waiting[1](); const second = await newer;
  waiting[0](); const first = await older;
  assert.equal(first.tree.props.text, '0');
  assert.equal(second.tree.props.text, '1');
  assert.ok(first.__composeActions.generation < second.__composeActions.generation);
  page.close();
});


test('节点的默认内容、嵌套数组、具名插槽及三类输入保持其身份', async () => {
  const result = await replayControls(effectsHost(), true);
  assert.deepEqual(result.slots, ['Name', 'Search']);
  assert.deepEqual(result.events.map(event => event[1]), ['string', 'string', 'boolean', 'number', 'number', 'string']);
  assert.equal(result.result, '汉字🙂:true:0.75');
});

test('大列表跨区间仅构造新进入的行并释放离开的行', async () => {
  const list = await replayWindow(effectsHost());
  assert.deepEqual(list.built, [0, 1, 2, 3, 9997, 9998, 9999]);
  assert.deepEqual(list.removed, [0, 1, 2, 3]);
  assert.deepEqual(list.windows[2], ['9997', '9998', '9999']);
});

test('列表从短变长再收缩、空列表与非法区间均有明确边界', () => {
  const data = { size: 1 };
  const page = effectRuntime(`
    const items = ctx.lazyItems({ key: 'rows', itemCount: data.size, itemExtent: 40, initialItemCount: 3 },
      i => ctx.UI.Text({ text: String(i) }));
    return ctx.UI.LazyColumn({ ...items });`, { data });
  assert.equal(page.render().tree.children.length, 1);
  data.size = 30;
  const list = page.refresh().tree;
  assert.equal(list.children.length, 3);
  const range = list.props.viewport.onRangeChanged.__actionId;
  const bundle = page.context.__operit_compose_bundle;
  assert.throws(() => bundle.invokeAction(range, { firstIndex: 2, lastIndex: 1 }), /Invalid Compose lazy/);
  bundle.invokeAction(range, { firstIndex: 25, lastIndex: 40 });
  assert.equal(page.refresh().tree.children.length, 5);
  data.size = 2;
  assert.equal(page.refresh().tree.props.viewport.firstIndex, 0);
  data.size = 0;
  assert.equal(page.refresh().tree.children.length, 0);
  page.close();
});

test('一代保留 content 插槽，二代只在没有显式子项时将 content 作为默认内容', () => {
  const source = `module.exports.default = ctx => ctx.UI.Box({ content: ctx.UI.Text({ text: 'x' }) });`;
  const legacy = vm.createContext({ module: { exports: {} } });
  kong().page(legacy, source);
  const raw = legacy.__operit_render_compose_dsl({}).tree;
  assert.equal(raw.children.length, 0);
  assert.equal(raw.slots.content[0].props.text, 'x');
  const page = effectRuntime(`return ctx.UI.Box({ content: ctx.UI.Text({text: 'x'}) }, [[ctx.UI.Text({text: 'y'})]]);`);
  const tree = page.render().tree;
  assert.equal(tree.children[0].props.text, 'y');
  assert.equal(tree.slots.content[0].props.text, 'x');
});

test('输入队列暂不重画时，下一次窗口滚动不能复用编辑前的重叠行', async () => {
  const page = effectRuntime(`
    const [value, edit] = ctx.useState('input', 'old');
    const rows = ctx.lazyItems({ key: 'draft', itemCount: 10, initialItemCount: 2, itemExtent: 40 },
      i => ctx.UI.Text({ text: value + ':' + i }));
    return ctx.UI.Column({}, [ctx.UI.TextField({ value, onValueChange: edit }), ctx.UI.LazyColumn(rows)]);`);
  const [field, list] = page.render().tree.children;
  const dispatch = page.context.__operit_dispatch_compose_dsl_action;
  await dispatch({ actionId: field.props.onValueChange.__actionId,
    payload: { __composeTextFieldPayload: true, __no_render: true, value: '汉字🙂' } });
  const next = await dispatch({ actionId: list.props.viewport.onRangeChanged.__actionId,
    payload: { firstIndex: 1, lastIndex: 3 } });
  assert.deepEqual(Array.from(next.tree.children[1].children, row => row.props.text), ['汉字🙂:1', '汉字🙂:2']);
  page.close();
});

test('样本额外节点区分选项值、菜单原始索引及输入字符串', async () => {
  const sample = await replaySampleNodes(effectsHost());
  assert.deepEqual(sample.names, ['Column', 'OutlinedTextField', 'SegmentedControl', 'HoverRegion',
    'HoverOnly', 'PopupMenu', 'ActivityDots', 'GradientRule']);
  assert.deepEqual(sample.events, ['draft', 'b', 1]);
});

test('输入框插槽的具名导出读取首帧聊天状态，跨聊天销毁旧订阅', () => {
  const events = [];
  const context = vm.createContext({ module: { exports: {} }, record: value => events.push(value) });
  effectsHost().page(context, `module.exports.panel = function(ctx) {
    const [chatId] = ctx.useState('chatId', '');
    ctx.useEffect('watch', () => { record('+' + chatId); return () => record('-' + chatId); }, [chatId]);
    return ctx.UI.Text({text:chatId});
  };`, () => {});
  for (const chatId of ['a','b']) {
    const page = context.__operit_render_compose_dsl({ executionContextKey:'panel:'+chatId,
      __operit_compose_session_id:chatId, state:{chatId}, moduleSpec:{id:'slot',screen:'main.js',screenExport:'panel'} });
    assert.equal(page.tree.props.text, chatId);
    assert.equal(context.__operit_rerender_compose_dsl({}).tree.props.text, chatId);
  }
  context.__operit_dispose_compose_dsl();
  assert.deepEqual(events,['+a','-a','+b','-b']);
});

test('嵌入页宿主更新只替换消息投影，不清除本地状态或重放动作回执', async () => {
  const page = effectRuntime(`
    const [message] = ctx.useState('message', null);
    const [open, setOpen] = ctx.useState('open', false);
    const [input] = ctx.useState('input', null);
    return ctx.UI.Button({ text: [message.variantIndex, open, input.flag].join(':'), onClick: async () => {
      setOpen(true);
      return {type:'toolpkg.ui.present',routeId:'next',input:{value:7}};
    }});`);
  const first = page.context.__operit_render_compose_dsl({ executionContextKey: 'page',
    state: {message:{variantIndex:1}, input:{flag:false}} });
  assert.equal(first.tree.props.text, '1:false:false');
  const clicked = await page.click(first);
  assert.equal(clicked.actionResult.input.value, 7);
  const next = page.context.__operit_rerender_compose_dsl({
    __operit_host_state: { message:{variantIndex:2}, input:{flag:true} },
  });
  assert.equal(next.tree.props.text, '2:true:true');
  assert.equal(next.__composeActions.contextId, first.__composeActions.contextId);
  assert.equal(Object.hasOwn(next, 'actionResult'), false);
  assert.equal(page.refresh().tree.props.text, '2:true:true');
  page.close();
});

test('二代主题来自当前 UI 宿主，通知可取消且销毁后不能跨页交付', async () => {
  const state = {};
  const page = effectRuntime(`
    state.theme = ctx.Theme;
    const theme = ctx.Theme.getCurrent();
    ctx.useEffect('theme', () => {
      state.unsubscribe = ctx.Theme.subscribe(async snapshot => record(snapshot.brightness));
      return state.unsubscribe;
    }, []);
    return ctx.UI.Text({text:theme.brightness + ':' + theme.colors.onSurface});`, { state });
  const light = {brightness:'light', colors:{onSurface:'#102030ff'}};
  const dark = {brightness:'dark', colors:{onSurface:'#efefef80'}};
  const first = page.context.__operit_render_compose_dsl({executionContextKey:'page', __operit_ui_theme:light});
  assert.equal(first.tree.props.text, 'light:#102030ff');
  assert.ok(Object.isFrozen(state.theme.getCurrent().colors));
  const next = page.context.__operit_rerender_compose_dsl({__operit_ui_theme:dark});
  assert.equal(next.tree.props.text, 'dark:#efefef80');
  await tick();
  assert.deepEqual(page.events, ['dark']);
  state.unsubscribe();
  page.context.__operit_rerender_compose_dsl({__operit_ui_theme:light});
  await tick();
  assert.deepEqual(page.events, ['dark']);
  state.theme.subscribe(() => page.events.push('late'));
  page.context.__operit_rerender_compose_dsl({__operit_ui_theme:dark});
  page.close();
  await tick();
  assert.deepEqual(page.events, ['dark']);
  assert.throws(() => state.theme.getCurrent(), /disposed/);
});

test('不能用页面 state 冒充宿主主题，旧契约保持原状', () => {
  const page = effectRuntime(`return ctx.UI.Text({text:ctx.Theme.getCurrent().brightness});`);
  assert.throws(() => page.context.__operit_render_compose_dsl({state:{__operit_ui_theme:{brightness:'light'}}}), /UI host/);
  const context = vm.createContext({module:{exports:{}}});
  kong().page(context, `module.exports.default = ctx => ctx.UI.Text({text:typeof ctx.Theme});`);
  assert.equal(context.__operit_render_compose_dsl({__operit_ui_theme:{brightness:'dark'}}).tree.props.text, 'undefined');
});

test('页面保存尊重系统取消与销毁，媒体舞台保留内容与活动参与者',async()=>{
  const state={}, requests=[];
  const page=effectRuntime(`state.save=ctx.saveFile;
    return ctx.UI.MediaStage({activeParticipantId:'one',camera:false},[ctx.UI.Text({text:'body'})]);`,{state});
  page.context.__operit_call_runtime_ref={business:{invoke:async(name,req)=>{requests.push([name,req]);return {cancelled:true,path:null};}}};
  const frame=page.render();
  assert.equal(frame.tree.type,'MediaStage');assert.equal(frame.tree.props.activeParticipantId,'one');
  assert.equal(frame.tree.children[0].props.text,'body');
  const options={suggestedName:'a.txt',content:'',mimeType:'text/plain',extensions:['txt']};
  assert.equal((await state.save(options)).cancelled,true);
  assert.deepEqual(requests,[['page.save',options]]);
  page.close();await assert.rejects(state.save(options),/disposed/);
  assert.equal(requests.length,1);
});
