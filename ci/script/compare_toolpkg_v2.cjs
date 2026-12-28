'use strict';

// 本地对照只读取审核过的 SDK 提交。即使二代工作区有修改，也不执行工作区的脚本。
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { mkdtempSync, readFileSync, rmSync } = require('node:fs');
const { stripTypeScriptTypes } = require('node:module');
const { tmpdir } = require('node:os');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { isDeepStrictEqual } = require('node:util');
const vm = require('node:vm');
const { replaySampleNodes, replayControls, replayWindow, effectsHost, replayEffects, kong, namedRoutes, routes, navigation, replay, replayNamed, register, openPage } = require('../test/helpers/toolpkg_contract.cjs');

const { revision } = require('./toolpkg_reference.cjs');
const quickSample = 'plugins/packages/buildin/automatic_ui_base';
const sidebarSample = 'plugins/packages/external/sidebar_bing_action';
const windowSample = 'plugins/packages/external/floating_window_demo';

function extract(repository, target) {
  const archive = path.join(target, 'sdk.tar');
  execFileSync('git', ['--no-replace-objects', '-C', repository, 'archive', '--format=tar',
    '--output=' + archive, revision, '--', 'core/crates/plugin/sdk/src/toolpkg',
    'core/crates/plugin/sdk/src/compat/compose_webview.js',
    'plugins/tools/compose_scripts.mjs', 'plugins/tools/compile_compose_module.mjs',
    'tools/tests/support/compose_stream_fixture.mjs', 'tools/tests/support/compose_buffer_fixture.mjs',
    quickSample + '/manifest.json', quickSample + '/src/quick.ts',
    ...[sidebarSample, windowSample].flatMap(dir => [dir + '/manifest.json', dir + '/src/main.ts'])], { env: { ...process.env, GIT_NO_LAZY_FETCH: '1' } });
  execFileSync('tar', ['-xf', archive, '-C', target]);
}

// 分别启动两个上下文，确认同名读取在两个 SDK 版本下是否需要等待宿主。
async function readStateContract(root, sdk, api, version) {
  const commands = [];
  const context = vm.createContext({
    __operitCurrentCallId: 'state',
    __operitGetCallState: () => ({ params: { __operit_toolpkg_api_version: version } }),
    __operitExpose(key, value) { context[key] = value; },
    __operitInvokeHostAsync(send, _args, decode) { return send('state').then(decode); },
    async __operitNativeComposeWebViewControllerCommandSuspend(_owner, request) {
      commands.push(request.command);
      return { success: true, data: { title: 'fixture' } };
    },
  });
  vm.runInContext(api, context);
  vm.runInContext(sdk.composeContextScript(), context);
  const compat = readFileSync(path.join(root, 'core/crates/plugin/sdk/src/compat/compose_webview.js'), 'utf8');
  vm.runInContext(compat + '\n__operitInstallComposeWebViewCompatibility(globalThis);', context);
  const controller = context.OperitComposeDslRuntime.createContext({}).ctx.createWebViewController('view');
  const result = controller.getState();
  return { async: typeof result?.then === 'function', value: await result, commands };
}

async function reference(root) {
  const load = name => import(pathToFileURL(path.join(root, name)).href);
  const sdk = await load('plugins/tools/compose_scripts.mjs');
  const { compileComposeModule } = await load('plugins/tools/compile_compose_module.mjs');
  const { composeStreamFixture } = await load('tools/tests/support/compose_stream_fixture.mjs');
  return {
    api: sdk.readSdkScript('ToolPkgApiRuntimeScript.rs', 'buildToolPkgApiRuntimeScript'),
    readState(version) { return readStateContract(root, sdk, this.api, version); },
    registration: sdk.readSdkScript('ToolPkgRegistrationBridge.rs', 'buildToolPkgRegistrationBridgeScript')
      .replace('__OPERIT_TOOLPKG_REGISTRATION_ONLY__', 'true'),
    install(context, _records, owner) {
      context.__operitGetCallState = () => ({ params: {
        __operit_toolpkg_api_version: '2.0.0', __operit_ui_package_name: owner, __operit_registration_mode: true,
      } });
    },
    tag(context) { context.OperitToolPkgExports.tag('dist/main.js', context.module.exports); },
    capture: context => context.__operitToolPkgRegistrationCapture,
    actionName: entry => entry.action.function,
    page(context, source, _onFrame, onResponse = () => {}) {
      vm.runInContext(sdk.composeContextScript(), context);
      const artifact = compileComposeModule(source, 'lab.pages:dist/counter.ui.js');
      vm.runInContext(sdk.wrapComposeScript(artifact), context);
      context.__operitCurrentCallId = 'fixture-page';
      context.__operit_call_runtime_ref = { callId: context.__operitCurrentCallId };
      const stream = composeStreamFixture(context, { onResponse });
      stream.adapt();
      return stream;
    },
  };
}

// 只对固定示例做类型擦除和具名导出转换，不改函数体。
function fixture(root, sample, expectedExports) {
  const read = file => readFileSync(path.join(root, sample, file), 'utf8');
  const manifest = JSON.parse(read('manifest.json'));
  assert.equal(manifest.api_version, '2.0.0');
  const source = stripTypeScriptTypes(read('src/main.ts'));
  const names = Array.from(source.matchAll(/^export (?:async )?function (\w+)\(/gm), match => match[1]);
  assert.deepEqual(names, expectedExports);
  return { owner: manifest.toolpkg_id, code: source.replace(/^export /gm, '') + `\nmodule.exports = {${names.join(',')}};` };
}

// 校验入口实际引用的页面与导出，而非从页面 ID 猜出控制页。
function windowNavigation(host, { code, owner }) {
  const result = register(host, code, owner);
  assert.equal(result.navigation.length, 1);
  const [{ id, surface, route }] = result.navigation;
  const pages = result.routes.filter(page => page.route === route);
  assert.equal(pages.length, 1);
  const [{ screen, screenExport }] = pages;
  return { id, surface, route, screen, screenExport };
}

// 只核对脚本层，不创建 Android 窗口，也不代表工具箱入口已能安装。
async function floatingPages(host, { code, owner }) {
  const result = register(host, code, owner);
  assert.equal(result.routes.length, 2);
  const control = await openPage(host, code, result.routes.find(route => route.id === 'control'));
  const pet = await openPage(host, code, result.routes.find(route => route.id === 'pet'));
  const trace = [control.childText(0), pet.childText(1)];
  for (let i = 0; i < 2; i++) {
    await pet.click(null, tree => tree.children[1]);
    trace.push(pet.childText(1));
  }
  return trace;
}

// 只剥离固定页面的类型和模块导入，异步探测及窗口列表由受控回执提供。
function quickSource(root) {
  const read = file => readFileSync(path.join(root, quickSample, file), 'utf8');
  assert.equal(JSON.parse(read('manifest.json')).api_version, '2.0.1');
  const source = stripTypeScriptTypes(read('src/quick.ts'));
  assert.match(source, /^import \{\s*automationMode,?\s*\} from "\.\/freefall";/m);
  return source.replace(/^import .*$/gm, '').replace(/^export /gm, '') + '\nmodule.exports = {quickScreen};';
}

async function quickPage(host, source, failed) {
  const calls = [];
  const { promise, resolve, reject } = Promise.withResolvers();
  const context = vm.createContext({
    module: { exports: {} },
    automationMode() { calls.push('mode'); return promise; },
    Tools: { UI: { async listWindows() { calls.push('windows'); return []; } } },
  });
  const titles = [];
  const recordTree = tree => {
    const labels = [];
    function visit(node) {
      if (node.props.text) labels.push(node.props.text);
      for (const child of node.children) visit(child);
    }
    visit(tree);
    titles.push(labels.slice(0, labels[0] === '正在检查' ? 1 : failed ? 2 : 3));
  };
  const requests = [];
  const stream = host.page(context, source, id => requests.push(id), (phase, response) => {
    if (phase === 'intermediate' && response.tree) recordTree(response.tree);
  });
  const frame = await context.__operit_render_compose_dsl({
    executionContextKey: 'quick', moduleSpec: { screenExport: 'quickScreen' },
  });
  recordTree(frame.tree);
  if (!stream) context.__operitCleanupCallSession('fixture-page');
  if (failed) reject('fixture-error');
  else resolve({ mode: 'fast', model: 'fixture-model' });
  await new Promise(setImmediate);
  if (stream) {
    assert.deepEqual(stream.errors, []);
  } else {
    // 只在实际收到且归属于此页的帧请求时重绘，不能靠主动刷新让测试通过。
    assert.deepEqual(requests, [frame.__composeActions.contextId]);
    recordTree((await context.__operit_rerender_compose_dsl({})).tree);
  }
  return { titles, calls };
}

async function compare(repository) {
  const root = mkdtempSync(path.join(tmpdir(), 'toolpkg-reference-'));
  try {
    extract(repository, root);
    const v2 = await reference(root);
    const v1 = kong();
    const { code, owner } = fixture(root, sidebarSample, ['registerToolPkg', 'openBingFromSidebar']);
    const demo = fixture(root, windowSample, ['pet', 'control', 'registerToolPkg']);
    const demoNavigation = windowNavigation(v2, demo);
    assert.deepEqual(demoNavigation, {
      id: 'control', surface: 'toolbox', route: `toolpkg:${demo.owner}:ui:control`,
      screen: 'dist/main.js', screenExport: 'control',
    });
    const demoTrace = await floatingPages(v2, demo);
    assert.deepEqual(demoTrace, ['通用悬浮窗示例', '摸摸 0', '摸摸 1', '摸摸 2']);
    const action = await navigation(v2, code, owner);
    const counter = await replay(v2);
    const pages = namedRoutes(v2);
    const opened = await replayNamed(v2);
    // 上游结果也必须符合夹具意图，不能把双方都没有执行当成兼容。
    assert.equal(action.id, 'open_bing_with_action');
    assert.equal(action.surface, 'main_sidebar_plugins');
    assert.equal(action.fn, 'openBingFromSidebar');
    assert.deepEqual(action.calls, [['browser_navigate', { url: 'https://www.bing.com' }]]);
    assert.deepEqual(action.response, { ok: true, openedUrl: 'https://www.bing.com', sourceEntryId: action.id });
    assert.deepEqual(counter, ['0', 2, '2', 5, '5']);
    assert.deepEqual(pages, routes);
    assert.deepEqual(opened, [['summary', 7], ['detail', 11], ['summary', 7]]);
    const sdkOnly = { '2.0.0': await v2.readState('2.0.0'), '2.0.1': await v2.readState('2.0.1') };
    assert.deepEqual(sdkOnly['2.0.0'], { async: false, value: null, commands: [] });
    assert.deepEqual(sdkOnly['2.0.1'], { async: true, value: { title: 'fixture' }, commands: ['getState'] });
    const lifecycle = await replayEffects(v2);
    assert.deepEqual(lifecycle, {
      events: ['mount', 'start:0', 'stop:0', 'start:1', 'stop:1', 'start:0', 'close', 'stop:0', 'mount', 'start:0'],
      values: ['0', '0', '1', '2', '0'],
    });
    const quick = quickSource(root);
    const loaded = await quickPage(v2, quick, false);
    const failed = await quickPage(v2, quick, true);
    assert.deepEqual(loaded, { titles: [['正在检查'], ['快速流式', '自动选择', 'fixture-model']], calls: ['mode', 'windows'] });
    assert.deepEqual(failed, { titles: [['正在检查'], ['暂不可用', 'fixture-error']], calls: ['mode', 'windows'] });
    const candidate = effectsHost();
    const controls = await replayControls(v2);
    const windowed = await replayWindow(v2);
    assert.deepEqual(controls, {
      tree: ['ScrollArea', 'Column', 'TextField', 'Switch', 'Slider', 'FlowRow'], slots: ['Name', 'Search'],
      events: [['input', 'string', '汉字🙂'], ['submit', 'string', '汉字🙂'], ['toggle', 'boolean', true],
        ['slide', 'number', 0.75], ['finish', 'number', 0.75], ['click', 'string', '汉字🙂']],
      result: '汉字🙂:true:0.75',
    });
    assert.deepEqual(windowed, { windows: [['0', '1', '2'], ['1', '2', '3'], ['9997', '9998', '9999']],
      built: [0, 1, 2, 3, 9997, 9998, 9999], removed: [0, 1, 2, 3] });
    const samples = await replaySampleNodes(v2);
    assert.deepEqual(samples, {
      names: ['Column', 'OutlinedTextField', 'SegmentedControl', 'HoverRegion', 'HoverOnly', 'PopupMenu', 'ActivityDots', 'GradientRule'],
      events: ['draft', 'b', 1],
    });
    const checks = [
      ['sample-components', samples, await replaySampleNodes(candidate)],
      ['slots-and-controls', controls, await replayControls(candidate, true)],
      ['lazy-window', windowed, await replayWindow(candidate)],
      ['effect-lifecycle', lifecycle, await replayEffects(candidate)],
      ['official-quick-success', loaded, await quickPage(candidate, quick, false)],
      ['official-quick-failure', failed, await quickPage(candidate, quick, true)],
      ['sidebar-action', action, await navigation(v1, code, owner)],
      ['async-page', counter, await replay(v1)],
      ['named-pages', pages, namedRoutes(v1)],
      ['open-click-reopen', opened, await replayNamed(v1)],
      ['official-window-entry', demoNavigation, windowNavigation(v1, demo)],
      ['official-window-pages', demoTrace, await floatingPages(v1, demo)],
    ].map(([name, expected, observed]) => ({ name, match: isDeepStrictEqual(expected, observed), expected, observed }));
    console.log(JSON.stringify({ revision, sdkOnly, checks }, null, 2));
    if (checks.some(item => !item.match)) process.exitCode = 2;
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

if (process.argv.length !== 3) throw new Error('请提供本地 Operit2 仓库目录');
compare(path.resolve(process.argv[2])).catch(error => { console.error(error); process.exitCode = 1; });
