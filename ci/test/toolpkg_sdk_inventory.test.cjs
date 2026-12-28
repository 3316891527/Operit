'use strict';

const assert = require('node:assert/strict');
const { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const path = require('node:path');
const { test } = require('node:test');
const { inspect, compare, directCalls, samplePackages, rendererIndex } = require('../script/toolpkg_sdk_inventory.cjs');

function folder(t) {
  const root = mkdtempSync(path.join(tmpdir(), 'toolpkg-fixture-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  return root;
}

test('仓库真实声明保留文件读取重载、注册函数、组合组件和控制器', () => {
  const sdk = inspect(path.resolve(__dirname, '../../plugins/examples/types'));
  assert.ok(sdk.calls['Tools.Files.read'].length >= 2);
  assert.ok(sdk.calls['ToolPkg.registerUiRoute'][0].source.startsWith('toolpkg.d.ts:'));
  assert.ok(sdk.calls['ctx.UI.Text'].length > 0);
  assert.match(sdk.calls['ComposeWebViewController.getState'][0].signature, /ComposeWebViewState/);
  assert.ok(!Object.hasOwn(sdk.calls, 'tools.Files.read'));
  assert.ok(!Object.hasOwn(sdk.calls, 'Tools.Files.read.apply'));
});

test('签名比较排除源码行号，保留重载次序和同步异步差异', () => {
  const left = { calls: { read: [{ signature: '(): State', source: 'a:1' }],
    open: [{ signature: 'A' }, { signature: 'B' }], gone: [] }, definitions: { State: ['a: string'] } };
  const right = { calls: { read: [{ signature: '(): State', source: 'a:9' }],
    open: [{ signature: 'B' }, { signature: 'A' }], added: [] }, definitions: { State: ['a: number'] } };
  const diff = compare(left, right);
  assert.deepEqual(diff.calls, { onlyLeft: ['gone'], onlyRight: ['added'], changed: ['open'], same: ['read'] });
  assert.deepEqual(diff.definitions.changed, ['State']);
  right.calls.read[0].signature = '(): Promise<State>';
  assert.deepEqual(compare(left, right).calls.changed, ['open', 'read']);
});

test('按语法识别泛型、可选链和静态下标，不统计字面量、注释及动态键', () => {
  const source = `
    // ToolPkg.fake()
    const hint = 'Tools.System.fake()';
    ToolPkg.callDependency<Input, Output>('a', 'b', {});
    tools.Net?.http({}); Tools['Net'].http({});
    ctx.UI.Button({}); Tools[key].foo();
  `;
  assert.deepEqual(directCalls(source, 'example.ts'), ['ToolPkg.callDependency', 'Tools.Net.http', 'ctx.UI.Button']);
  assert.throws(() => directCalls('Tools.Net.(', 'broken.ts'), /broken.ts/);
});

test('一个包内跨文件去重；无主脚本的主题包仍保留在清单内', t => {
  const root = folder(t);
  const paths = [];
  function put(file, value) {
    const target = path.join(root, file);
    mkdirSync(path.dirname(target), { recursive: true });
    writeFileSync(target, value);
    paths.push(file);
  }
  put('a/manifest.json', JSON.stringify({ toolpkg_id: 'a', main: 'main.js', api_version: '2.0.0' }));
  put('a/main.js', 'Tools.Files.read("file");');
  put('a/src/main.ts', 'Tools.Files.read("file");ctx.UI.Button({});');
  put('b/manifest.json', JSON.stringify({ toolpkg_id: 'b', themes: [{ id: 'one' }] }));
  const [a, b] = samplePackages(root, paths);
  assert.deepEqual(a.calls, ['Tools.Files.read', 'ctx.UI.Button']);
  assert.deepEqual([b.main, b.themes, b.files], [null, 1, 0]);
  put('c/manifest.json', JSON.stringify({ toolpkg_id: 'a' }));
  assert.throws(() => samplePackages(root, paths), /重复/);
});

test('按声明身份识别 ctx 的 UI 解构、重命名和常量，排除同名参数及不可靠绑定', () => {
  const source = `
    const { UI, UI: View } = ctx;
    const Local = ctx.UI;
    UI.FlowRow({}); View?.ScrollArea({}); Local['Slider']({});
    function other(UI) { UI.NotAComponent(); }
    { const View = factory(); View.Hidden(); }
    { const { UI: Foreign } = object; Foreign.Unknown(); }
    let mutable = ctx.UI; mutable.Other();
    UI[key](); const { UI: Maybe = factory() } = ctx; Maybe.X();
  `;
  for (const file of ['src/ui.ts', 'nested/main.js']) {
    assert.deepEqual(directCalls(source, file), ['ctx.UI.FlowRow', 'ctx.UI.ScrollArea', 'ctx.UI.Slider']);
  }
});

test('分派索引分别定位生成表、内部适配器和宿主分支；不把脚本可以构造的节点当作已渲染', () => {
  const dir = path.resolve(__dirname, '../../app/src/main/java/com/ai/assistance/operit/ui/common/composedsl');
  const kt = name => readFileSync(path.join(dir, name + '.kt'), 'utf8');
  const flutter = `const _composeNodeTypes = <String, String>{
    'text': 'Text',
    'scrollarea': 'ScrollArea',
    'webview': 'WebView',
    'popupmenu': 'PopupMenu',
    'unknownhost': 'UnknownHost',
  };`;
  const table = rendererIndex(kt('ToolPkgComposeDslGeneratedRegistry'), kt('ComposeDslAdditionalRenderers'),
    kt('ToolPkgComposeDslScreen'), flutter);
  assert.match(table.Text, /^ToolPkgComposeDslGeneratedRegistry\.kt:\d+$/);
  assert.match(table.ScrollArea, /^ComposeDslAdditionalRenderers\.kt:\d+$/);
  assert.match(table.PopupMenu, /^ComposeDslAdditionalRenderers\.kt:\d+$/);
  assert.match(table.WebView, /^ToolPkgComposeDslScreen\.kt:\d+$/);
  assert.equal(table.UnknownHost, null);
});
