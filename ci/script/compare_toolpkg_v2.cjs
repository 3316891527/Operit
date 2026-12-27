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
const { kong, namedRoutes, routes, navigation, replay } = require('../test/helpers/toolpkg_contract.cjs');

const revision = 'e5b7d9ac2af7f96f57489942421dd7cad5da6223';
const sample = 'plugins/packages/external/sidebar_bing_action';

function extract(repository, target) {
  const archive = path.join(target, 'sdk.tar');
  execFileSync('git', ['--no-replace-objects', '-C', repository, 'archive', '--format=tar',
    '--output=' + archive, revision, '--', 'core/crates/plugin/sdk/src/toolpkg',
    'core/crates/plugin/sdk/src/compat/compose_webview.js',
    'plugins/tools/compose_scripts.mjs', 'plugins/tools/compile_compose_module.mjs',
    'tools/tests/support/compose_stream_fixture.mjs', 'tools/tests/support/compose_buffer_fixture.mjs',
    sample + '/manifest.json', sample + '/src/main.ts'], { env: { ...process.env, GIT_NO_LAZY_FETCH: '1' } });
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
    page(context, source) {
      vm.runInContext(sdk.composeContextScript(), context);
      const artifact = compileComposeModule(source, 'lab.pages:dist/counter.ui.js');
      vm.runInContext(sdk.wrapComposeScript(artifact), context);
      composeStreamFixture(context).adapt();
    },
  };
}

// 只针对该固定示例，将两个具名函数导出为宿主使用的模块对象，不改函数体。
function sidebar(root) {
  const read = file => readFileSync(path.join(root, sample, file), 'utf8');
  const manifest = JSON.parse(read('manifest.json'));
  assert.equal(manifest.api_version, '2.0.0');
  const source = stripTypeScriptTypes(read('src/main.ts'));
  const names = Array.from(source.matchAll(/^export (?:async )?function (\w+)\(/gm), match => match[1]);
  assert.deepEqual(names, ['registerToolPkg', 'openBingFromSidebar']);
  return { owner: manifest.toolpkg_id, code: source.replace(/^export /gm, '') + `\nmodule.exports = {${names.join(',')}};` };
}

async function compare(repository) {
  const root = mkdtempSync(path.join(tmpdir(), 'toolpkg-reference-'));
  try {
    extract(repository, root);
    const v2 = await reference(root);
    const v1 = kong();
    const { code, owner } = sidebar(root);
    const action = await navigation(v2, code, owner);
    const counter = await replay(v2);
    const pages = namedRoutes(v2);
    // 上游结果也必须符合夹具意图，不能把双方都没有执行当成兼容。
    assert.equal(action.id, 'open_bing_with_action');
    assert.equal(action.surface, 'main_sidebar_plugins');
    assert.equal(action.fn, 'openBingFromSidebar');
    assert.deepEqual(action.calls, [['browser_navigate', { url: 'https://www.bing.com' }]]);
    assert.deepEqual(action.response, { ok: true, openedUrl: 'https://www.bing.com', sourceEntryId: action.id });
    assert.deepEqual(counter, ['0', 2, '2', 5, '5']);
    assert.deepEqual(pages, routes);
    const sdkOnly = { '2.0.0': await v2.readState('2.0.0'), '2.0.1': await v2.readState('2.0.1') };
    assert.deepEqual(sdkOnly['2.0.0'], { async: false, value: null, commands: [] });
    assert.deepEqual(sdkOnly['2.0.1'], { async: true, value: { title: 'fixture' }, commands: ['getState'] });
    const checks = [
      ['sidebar-action', action, await navigation(v1, code, owner)],
      ['async-page', counter, await replay(v1)],
      ['named-pages', pages, namedRoutes(v1)],
    ].map(([name, expected, observed]) => ({ name, match: isDeepStrictEqual(expected, observed), expected, observed }));
    console.log(JSON.stringify({ revision, sdkOnly, checks }, null, 2));
    if (checks.some(item => !item.match)) process.exitCode = 2;
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

if (process.argv.length !== 3) throw new Error('请提供本地 Operit2 仓库目录');
compare(path.resolve(process.argv[2])).catch(error => { console.error(error); process.exitCode = 1; });
