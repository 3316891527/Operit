const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { test } = require('node:test');

const root = path.resolve(__dirname, '../../..');
const generated = fs.readFileSync(path.join(root, 'plugins/examples/operit_editor.js'), 'utf8');
const sdkRoot = path.join(root, 'app/src/main/java/com/ai/assistance/operit/core/tools/javascript');

// 按宿主顺序运行完整定义，不拆出依赖外层工厂的单个对象属性。
function productionScript(file, fn) {
    const source = fs.readFileSync(path.join(sdkRoot, file), 'utf8');
    const start = source.indexOf(`fun ${fn}()`);
    const marker = 'return """';
    const open = source.indexOf(marker, start);
    const end = source.indexOf('""".trimIndent()', open + marker.length);
    assert.ok(start >= 0 && open > start && end > open, `未找到生产定义 ${file}:${fn}`);
    return new vm.Script(source.slice(open + marker.length, end), { filename: file });
}

const apiScript = productionScript('JsToolPkgApiRuntime.kt', 'buildToolPkgApiRuntimeScript');
const sdkScript = productionScript('JsTools.kt', 'getJsToolsDefinition');
function initialize(context) {
    context.__operitExpose = (name, value) => { context[name] = value; };
    vm.createContext(context);
    apiScript.runInContext(context);
    sdkScript.runInContext(context);
}

function load(host, supported = true) {
    const calls = [];
    const logs = [];
    const sdkContext = {
        toolCall(name, params) {
            calls.push({ name, params });
            return host(JSON.parse(params.args));
        },
    };
    initialize(sdkContext);
    const softwareSettings = sdkContext.Tools.SoftwareSettings;
    assert.equal(typeof softwareSettings.exec, 'function');
    if (!supported) delete softwareSettings.exec;
    const context = { exports: {}, Tools: { SoftwareSettings: softwareSettings }, NativeInterface: { logError(message) { logs.push(message); } } };
    vm.runInNewContext(generated, context, { filename: 'operit_editor.js' });
    return { call: context.exports.operit_editor, sdk: softwareSettings.exec, calls, logs };
}

for (const encoded of [false, true]) {
    test(`脚本到真实 SDK 桥接逐项保留参数，JSON 编码=${encoded}`, async () => {
        const args = ['package', 'exec', 'sample:run', '{"text":" a b ","empty":"","line":"a\\nb"}', '', '--json', '中文\n第二行', '$(not-a-shell)'];
        const expected = { actual: true, value: ['业务结果'] };
        const runtime = load(received => { assert.deepEqual(received, args); return Promise.resolve(expected); });
        assert.equal(await runtime.call({ args: encoded ? JSON.stringify(args) : args }), expected);
        assert.equal(runtime.calls.length, 1);
        assert.equal(runtime.calls[0].name, 'execute_cli_command');
        assert.deepEqual(JSON.parse(runtime.calls[0].params.args), args);
    });
}

test('空数组直接请求宿主帮助', async () => {
    const runtime = load(args => { assert.deepEqual(args, []); return Promise.resolve('live help'); });
    assert.equal(await runtime.call({ args: [] }), 'live help');
});

test('缺失参数、query、无效元素和错误 JSON 均在调用宿主前拒绝', async () => {
    const runtime = load(() => assert.fail('不应调用宿主'));
    for (const value of [undefined, null, [], {}, { query: 'help' }, { args: [], query: '' }, { args: 'package list' }, { args: {} }, { args: [1] }, { args: [null] }, { args: new Array(1) }]) {
        await assert.rejects(runtime.call(value));
    }
    assert.equal(runtime.calls.length, 0);
    assert.equal(runtime.logs.length, 1);
});

test('SDK 直接调用也拒绝非字符串数组', () => {
    const runtime = load(() => assert.fail('不应调用宿主'));
    for (const value of [null, '[]', {}, [1], [null], new Array(1)]) assert.throws(() => runtime.sdk(value));
    assert.equal(runtime.calls.length, 0);
});

test('宿主失败对象原样传播且仅执行一次', async () => {
    const failure = new Error('permission denied with native diagnostics');
    const runtime = load(() => Promise.reject(failure));
    await assert.rejects(runtime.call({ args: ['package', 'enable', 'sample'] }), error => error === failure);
    assert.equal(runtime.calls.length, 1);
});

test('旧软件缺失接口时明确要求同步更新', async () => {
    const runtime = load(() => assert.fail('不应调用宿主'), false);
    await assert.rejects(runtime.call({ args: [] }), /1\.12\.2\+27/);
    assert.equal(runtime.calls.length, 0);
});

test('六层嵌套调用与十二个并发调用使用各自的参数', async () => {
    const nested = load(async args => {
        const depth = Number(args[0]);
        return depth === 0 ? args[1] : nested.call({ args: [String(depth - 1), args[1]] });
    });
    const values = await Promise.all(Array.from({ length: 12 }, (_, index) => nested.call({ args: ['6', `caller-${index}`] })));
    assert.deepEqual(values, Array.from({ length: 12 }, (_, index) => `caller-${index}`));
    assert.equal(nested.calls.length, 12 * 7);
});

test('工作室并发调用沿各自的宿主返回，失败诊断不串到另一会话', async () => {
    const context = { toolCall: () => assert.fail('禁止借用全局调用') };
    initialize(context);
    const calls = [];
    const forChat = owner => context.__operitCreateSettingsExec((name, params) =>
        new Promise((resolve, reject) => calls.push({ owner, name, args: JSON.parse(params.args), resolve, reject })));
    const first = forChat('A');
    const second = forChat('B');
    const args = ['theme_studio', 'source_write', JSON.stringify({ text: '第一行\r\n第二行 🌙' })];
    const pendingA = first(args);
    const pendingB = second(['theme_studio', 'inspect']);
    assert.deepEqual(calls.map(call => [call.owner, call.name]), [['A', 'execute_cli_command'], ['B', 'execute_cli_command']]);
    assert.deepEqual(calls[0].args, args);
    calls[1].resolve('B');
    assert.equal(await pendingB, 'B');
    const failure = { code: 'SOURCE_INVALID', diagnostics: [{ line: 2, column: 3 }] };
    calls[0].reject(failure);
    await assert.rejects(pendingA, error => error === failure);
});

test('内置资源与生成脚本一致，仅公开一个 args 工具', () => {
    assert.equal(fs.readFileSync(path.join(root, 'app/src/main/assets/packages/operit_editor.js'), 'utf8'), generated);
    const metadata = JSON.parse(generated.match(/\/\* METADATA\s*([\s\S]*?)\*\//)[1]);
    assert.deepEqual(metadata.tools.map(tool => tool.name), ['operit_editor']);
    assert.deepEqual(metadata.tools[0].parameters.map(parameter => parameter.name), ['args']);
    assert.match(metadata.description.zh, /1\.12\.2\+27/);
    assert.ok(generated.split('\n').length < 100);
});