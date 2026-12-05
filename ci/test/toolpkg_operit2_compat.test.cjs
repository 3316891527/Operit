'use strict';

const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const sourceRoot = path.resolve(__dirname,
  '../../app/src/main/java/com/ai/assistance/operit/core/tools/javascript');
const entry = '__operitTestExecute';

function script(file, name) {
  const source = readFileSync(path.join(sourceRoot, file), 'utf8');
  const start = source.indexOf(`fun ${name}(`);
  assert.ok(start >= 0, name);
  const open = source.indexOf('return """', start);
  const close = source.indexOf('""".trimIndent()', open + 10);
  assert.ok(open >= 0 && close > open, name);
  return source.slice(open + 'return """'.length, close);
}

function runtime() {
  const calls = [];
  const finish = new Map();
  const modules = new Map();
  const sandbox = vm.createContext({
    Tools: { System: {} },
    NativeInterface: {
      callToolAsyncForCall(callId, callback, _type, name, params) {
        calls.push({ callId, callback, name, params: JSON.parse(params) });
      },
      readToolPkgTextResource(_owner, relativePath) {
        return modules.get(relativePath) ?? '';
      },
      setCallResult(callId, data) {
        finish.get(callId).resolve(JSON.parse(data));
      },
      setCallError(callId, error) {
        finish.get(callId).reject(new Error(error));
      },
    },
  });
  const evaluate = (source) => vm.runInContext(source, sandbox);
  const init = 'JsInitRuntimeScriptBuilder.kt';
  evaluate(script(init, 'buildRuntimeExposeScript'));
  evaluate(script(init, 'buildRuntimeCallRegistryScript'));
  evaluate(script(init, 'buildRuntimeToolCallScript'));
  evaluate(script('JsToolPkgApiRuntime.kt', 'buildToolPkgApiRuntimeScript'));
  const tools = script('JsTools.kt', 'getJsToolsDefinition');
  evaluate(tools.slice(0, tools.indexOf('var Tools = {')));
  evaluate(script('JsOperit2Tools.kt', 'getJsOperit2ToolsDefinition'));
  const bridge = 'JsExecutionScriptBuilder.kt';
  evaluate(script(bridge, 'buildExecutionRuntimeBridgeScript')
    .replaceAll('$TOOLPKG_EXECUTION_ENTRY_FUNCTION', entry)
    .replace('$preludeSource', () => JSON.stringify(script(bridge, 'buildExecutionPreludeSource'))));

  function execute(callId, apiVersion, source) {
    return new Promise((resolve, reject) => {
      finish.set(callId, { resolve, reject });
      sandbox[entry](callId, {
        __operit_ui_package_name: 'example.operit2',
        __operit_script_screen: 'dist/main.js',
      }, source, 'main', null, null, { apiVersion });
    });
  }

  function complete(call, data, isError = false) {
    const response = isError
      ? { success: false, message: data }
      : { success: true, data };
    sandbox[call.callback](response, isError);
  }

  return { calls, modules, execute, complete, evaluate, sandbox };
}

test('交错执行 v1 和 v2，原有文件参数和每次调用的归属保持正确', async () => {
  const env = runtime();
  const v2 = env.execute('new', '2.0.0', `
    exports.main = async () => {
      const receipt = await tools.Files.write('/sdcard/example.txt', '内容', false);
      await Tools.Files.zip('/sdcard/data', '/sdcard/result.zip', true);
      return { sameTools: tools === Tools, written: receipt.operation.successful };
    };`);
  const v1 = env.execute('old', '1.0.1', `
    const tools = '插件本地变量';
    exports.main = async () => {
      const receipt = await Tools.Files.zip('/home/user', '/home/archive.zip', 'linux', false);
      return { tools, written: receipt.successful };
    };`);
  assert.deepEqual(env.calls.map(({ callId, name, params }) => [callId, name, params]), [
    ['new', 'write_file', { path: '/sdcard/example.txt', content: '内容', append: 'false' }],
    ['old', 'zip_files', {
      source: '/home/user', destination: '/home/archive.zip', environment: 'linux', include_root_directory: 'false',
    }],
  ]);
  env.complete(env.calls[1], { successful: true });
  assert.deepEqual(await v1, { tools: '插件本地变量', written: true });
  env.complete(env.calls[0], { operation: { successful: true }, aiDiffInstructions: '' });
  await Promise.resolve();
  assert.equal(env.calls[2].callId, 'new');
  assert.deepEqual(env.calls[2].params, {
    source: '/sdcard/data', destination: '/sdcard/result.zip', include_root_directory: 'true',
  });
  env.complete(env.calls[2], { successful: true });
  assert.deepEqual(await v2, { sameTools: true, written: true });
});

test('v2 依赖模块实例按执行绑定工具，复用源文件时仍使用新的调用 ID', async () => {
  const env = runtime();
  env.modules.set('dist/file.js', `exports.download = (destination) =>
    tools.Files.download('https://example.test/file', destination, { Accept: 'text/plain' });`);
  const source = `exports.main = () => require('./file').download('/sdcard/Download/file');`;
  for (const callId of ['first', 'second']) {
    const pending = env.execute(callId, '2.0.0', source);
    const call = env.calls.at(-1);
    assert.equal(call?.callId, callId);
    assert.equal(call.name, 'download_file');
    assert.deepEqual(call.params, {
      url: 'https://example.test/file', destination: '/sdcard/Download/file', headers: '{"Accept":"text/plain"}',
    });
    env.complete(call, { successful: true });
    assert.deepEqual(await pending, { successful: true });
  }
});

test('v2 的工具别名允许包内同名变量，并保留宿主工具错误', async () => {
  const env = runtime();
  const shadowed = env.execute('shadowed', '2.0.0', `
    const tools = '包内变量';
    exports.main = () => tools;
  `);
  assert.equal(await shadowed, '包内变量');
  const pending = env.execute('host-error', '2.0.0', `
    exports.main = () => Tools.Files.read('/data/user/0/example/private');
  `);
  env.complete(env.calls[0], 'Permission denied', true);
  await assert.rejects(pending, /Permission denied/);
});

test('只向文件宿主转发可映射的路径和 v2 文件选项', async () => {
  const env = runtime();
  for (const candidate of ['/virtual/linux/a', '/sdcard-other/a', '/sdcard/../data/a', 'relative/a']) {
    await assert.rejects(env.execute(candidate, '2.0.0',
      `exports.main = () => Tools.Files.exists(${JSON.stringify(candidate)});`),
    /Unsupported Operit2 file-system path|Expected an absolute Android file path/);
  }
  assert.equal(env.calls.length, 0);
  const pending = env.execute('read', '2.0.0', `exports.main = () => Tools.Files.read({
    path: '/storage/emulated/0/Download/a', direct_image: true, environment: 'linux',
  });`);
  assert.deepEqual(env.calls[0].params, { path: '/storage/emulated/0/Download/a', direct_image: true });
  env.complete(env.calls[0], { content: '内容' });
  assert.deepEqual(await pending, { content: '内容' });
});

test('浏览器对话框将查询、确认和取消传给原有工具', async () => {
  const env = runtime();
  for (const [action, params] of [
    ['get', { action: 'get' }],
    ['accept', { accept: true, promptText: '确认内容' }],
    ['dismiss', { accept: false }],
  ]) {
    const pending = env.execute(action, '2.0.0', `exports.main = () => Tools.Net.browserDialog({
      action: ${JSON.stringify(action)}, promptText: '确认内容',
    });`);
    const call = env.calls.at(-1);
    assert.equal(call.name, 'browser_handle_dialog');
    assert.deepEqual(call.params, params);
    env.complete(call, '对话框结果');
    assert.equal(await pending, '对话框结果');
  }
  await assert.rejects(env.execute('invalid', '2.0.0',
    `exports.main = () => Tools.Net.browserDialog({ action: 'invalid' });`), /get, accept, or dismiss/);
  assert.equal(env.calls.length, 3);
});

test('逐方法版本分派只选择同一个 API 大版本内的实现', () => {
  const env = runtime();
  env.evaluate(`
    var methods = __operitToolPkgApi.namespace('Example', {
      legacy: __operitToolPkgApi.method().since('1.0.0', () => 'legacy'),
      shared: __operitToolPkgApi.method().since('1.0.1', () => 'v1').since('2.0.0', () => 'v2'),
    });`);
  for (const [apiVersion, expected] of [['1.1.0', 'v1'], ['2.0.0', 'v2']]) {
    env.sandbox.__operitRegisterCallSession(apiVersion, {}, { apiVersion });
    env.sandbox.__operitCurrentCallId = apiVersion;
    assert.equal(env.sandbox.methods.shared(), expected);
  }
  assert.throws(() => env.sandbox.methods.legacy(), /no implementation for ToolPkg API 2\.0\.0/);
});