'use strict';

const assert = require('node:assert/strict');
const { test } = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '../..');
const sourceRoot = path.join(root, 'app/src/main/java/com/ai/assistance/operit/core/tools/javascript');

function kotlinString(file, functionName) {
  const source = fs.readFileSync(path.join(sourceRoot, file), 'utf8');
  const start = source.indexOf(`fun ${functionName}(`);
  assert.ok(start >= 0);
  const open = source.indexOf('return """', start) + 'return """'.length;
  const end = source.indexOf('""".trimIndent()', open);
  assert.ok(end > open);
  return source.slice(open, end);
}

function runtime() {
  const calls = [];
  const sandbox = { Date, Math, JSON, Promise };
  sandbox.__operitExpose = (key, value) => { sandbox[key] = value; };
  sandbox.NativeInterface = {
    callToolAsync(...args) { calls.push({ owner: null, streaming: false, args }); },
    callToolAsyncStreaming(...args) { calls.push({ owner: null, streaming: true, args }); },
    callToolAsyncForCall(owner, ...args) { calls.push({ owner, streaming: false, args }); },
    callToolAsyncStreamingForCall(owner, ...args) { calls.push({ owner, streaming: true, args }); },
  };
  const context = vm.createContext(sandbox);
  vm.runInContext(kotlinString('JsInitRuntimeScriptBuilder.kt', 'buildRuntimeToolCallScript'), context);
  const tools = kotlinString('JsTools.kt', 'getJsToolsDefinition');
  vm.runInContext(tools.slice(0, tools.indexOf('var Tools = {')), context);
  function forCall(owner) {
    return sandbox.toolCall.bind({
      __operitCallId: owner,
      __operitAsyncToolMethod: 'callToolAsyncForCall',
      __operitStreamingToolMethod: 'callToolAsyncStreamingForCall',
    });
  }
  function complete(call, data) {
    sandbox[call.args[0]]({ success: true, data }, false);
  }
  return { sandbox, calls, forCall, complete };
}

test('two conversations retain their own file operation owner across interleaved promises', async () => {
  const state = runtime();
  const filesA = state.sandbox.__operitCreateFileTools(state.forCall('chat-A'));
  const filesB = state.sandbox.__operitCreateFileTools(state.forCall('chat-B'));
  const operationA = (async () => {
    await filesA.create('/outside/a.as', 'first', 'linux');
    await filesA.edit('/outside/a.as', 'first', 'second', 'linux');
  })();
  const operationB = filesB.write('/workspace/b.as', 'other', false, 'android');
  assert.deepEqual(state.calls.map(call => call.owner), ['chat-A', 'chat-B']);
  state.complete(state.calls[1], { path: '/workspace/b.as' });
  await operationB;
  state.sandbox.__operitCurrentCallId = 'unrelated-chat';
  state.complete(state.calls[0], { path: '/outside/a.as' });
  await Promise.resolve();
  await Promise.resolve();
  assert.equal(state.calls[2].owner, 'chat-A');
  assert.equal(state.calls[2].args[2], 'edit_file');
  assert.equal(JSON.parse(state.calls[2].args[3]).path, '/outside/a.as');
  state.complete(state.calls[2], { path: '/outside/a.as' });
  await operationA;
});

test('streaming calls retain the originating call and preserve intermediate results', async () => {
  const state = runtime();
  const received = [];
  const pending = state.forCall('chat-stream')('apply_file', { path: '/a.as' }, { onIntermediateResult: data => received.push(data) });
  const call = state.calls[0];
  assert.equal(call.owner, 'chat-stream');
  assert.equal(call.streaming, true);
  state.sandbox[call.args[1]]({ success: true, data: 'partial' }, false);
  state.complete(call, 'finished');
  assert.equal(await pending, 'finished');
  assert.deepEqual(received, ['partial']);
});

test('ordinary UI tools use the existing generic bridge without conversation ownership', async () => {
  const state = runtime();
  const pending = state.sandbox.toolCall('file_exists', { path: '/tmp/a.as', environment: 'linux' });
  assert.equal(state.calls[0].owner, null);
  assert.equal(state.calls[0].args[2], 'file_exists');
  state.complete(state.calls[0], { exists: true });
  assert.equal((await pending).exists, true);
});

for (const streaming of [false, true]) {
  test(`synchronous refusal releases only the ${streaming ? 'streaming' : 'ordinary'} call's callbacks`, async () => {
    const { sandbox, calls, complete, forCall } = runtime();
    const healthy = sandbox.toolCall('file_exists', { path: '/a' });
    const callbackKeys = () => Object.keys(sandbox).filter(key => key.startsWith('__operit_tool_')).sort();
    const before = callbackKeys();
    const method = streaming ? 'callToolAsyncStreamingForCall' : 'callToolAsyncForCall';
    sandbox.NativeInterface[method] = () => { throw new Error('admission refused'); };
    const options = streaming ? { onIntermediateResult() {} } : {};
    await assert.rejects(forCall('chat-b')('file_exists', { path: '/b' }, options), /admission refused/);
    assert.deepEqual(callbackKeys(), before);
    complete(calls[0], true);
    assert.equal(await healthy, true);
    assert.deepEqual(callbackKeys(), []);
  });
}

test('parameters that cannot be serialized leave no tool callbacks', async () => {
  const { sandbox, calls } = runtime();
  const params = {};
  params.self = params;
  await assert.rejects(sandbox.toolCall('read_file', params, { onIntermediateResult() {} }), /circular/i);
  assert.equal(calls.length, 0);
  assert.deepEqual(Object.keys(sandbox).filter(key => key.startsWith('__operit_tool_')), []);
});

test('主屏插件经实际工具封装调用时保留所属脚本，不借用其他并发调用', async () => {
  const state = runtime();
  const context = state.sandbox;
  const tools = kotlinString('JsTools.kt', 'getJsToolsDefinition');
  // 只载入 UI 及其前置定义，聊天工具需要另外的版本化 API 运行时。
  const end = tools.indexOf("Memory: {", tools.indexOf("UI: {"));
  assert.ok(end > 0);
  vm.runInContext(tools.slice(0, end) + "};", context);
  const prelude = kotlinString('JsExecutionScriptBuilder.kt', 'buildExecutionPreludeSource');
  const script = fs.readFileSync(path.join(root, 'app/src/main/assets/packages/automatic_ui_subagent.js'), 'utf8');
  function create(owner) {
    const register = vm.runInContext(`(function(__operit_call_runtime) {
        const exports = {};
        ${prelude}
        ${script}
        return exports;
    })`, context);
    const results = [];
    const api = register({ toolCall: state.forCall(owner), getState: () => 'main_screen', complete: value => results.push(value) });
    return { api, results };
  }
  const a = create('chat-A');
  const b = create('chat-B');
  const target = 'com.android.bbkcalculator';
  const first = a.api.run_subagent_main({ intent: '打开计算器', target_app: target, max_steps: 8 });
  const second = b.api.run_subagent_main({ intent: '观察当前页面' });
  assert.deepEqual(state.calls.map(call => call.owner), ['chat-A', 'chat-B']);
  assert.deepEqual(state.calls.map(call => call.args[2]), ['run_ui_subagent', 'run_ui_subagent']);
  assert.deepEqual(JSON.parse(state.calls[0].args[3]), {
    intent: '打开计算器', agent_id: 'default', max_steps: '8', target_app: target,
  });
  state.complete(state.calls[1], { executionSuccess: false, executionError: '已取消' });
  state.complete(state.calls[0], { executionSuccess: true });
  await Promise.all([first, second]);
  assert.equal(a.results[0].success, true);
  assert.equal(b.results[0].success, false);
  assert.equal(b.results[0].message, '已取消');
});
