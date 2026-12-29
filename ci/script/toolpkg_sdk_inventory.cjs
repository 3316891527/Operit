'use strict';

// 只读取声明和样本源码，既不执行插件，也不把同名接口判定为兼容。
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { mkdtempSync, readFileSync, readdirSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const path = require('node:path');
const ts = require('typescript');

const { revision } = require('./toolpkg_reference.cjs');
const read = file => readFileSync(file, 'utf8');
const sorted = entries => Object.fromEntries([...entries].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0));
const options = { noEmit: true, strict: true, types: [], lib: ['lib.es2022.d.ts'], skipLibCheck: true };

function inspect(directory) {
  const files = new Set(readdirSync(directory).filter(f => f.endsWith('.d.ts')).sort()
    .map(f => path.resolve(directory, f)));
  const entry = path.resolve(directory, 'index.d.ts');
  assert.ok(files.has(entry), '缺少声明入口 index.d.ts');
  const program = ts.createProgram([...files], options);
  const checker = program.getTypeChecker();
  const index = program.getSourceFile(entry);
  const diagnostics = program.getSyntacticDiagnostics();
  if (diagnostics.length) throw new Error(ts.flattenDiagnosticMessageText(diagnostics[0].messageText, '\n'));
  const local = node => files.has(node.getSourceFile().fileName);
  const calls = new Map();
  const definitions = new Map();
  const printer = ts.createPrinter({ removeComments: true, newLine: ts.NewLineKind.LineFeed });

  // 保留同名参数类型背后的定义差异，不用函数签名文本推断字段和运行行为相同。
  function collectTypes(nodes, prefix, file) {
    for (const node of nodes) {
      if (ts.isModuleDeclaration(node) && node.body && ts.isModuleBlock(node.body)) {
        collectTypes(node.body.statements, prefix + node.name.text + '.', file);
      } else if (ts.isTypeAliasDeclaration(node) || ts.isInterfaceDeclaration(node) ||
                 ts.isClassDeclaration(node) || ts.isEnumDeclaration(node)) {
        if (!node.name) continue;
        const key = prefix + node.name.text;
        const rows = definitions.get(key) ?? [];
        rows.push(printer.printNode(ts.EmitHint.Unspecified, node, file));
        definitions.set(key, rows);
      }
    }
  }
  for (const file of files) {
    const source = program.getSourceFile(file);
    collectTypes(source.statements, path.basename(file) + ':', source);
  }

  // 从值空间枚举可调用入口。只遍历声明目录内的具名属性，不展开内建原型、动态键和无限递归类型。
  function visit(key, type, parents, binding) {
    const value = checker.getNonNullableType(type);
    if (parents.has(value) || value.flags & (ts.TypeFlags.Any | ts.TypeFlags.Unknown | ts.TypeFlags.Never)) return;
    const signatures = [...value.getCallSignatures(), ...value.getConstructSignatures()];
    if (signatures.length) {
      calls.set(key, signatures.map(signature => {
        // 交叉类型和隐式构造器可能只有编译器合成的签名，此时定位到公开成员声明。
        const declared = signature.getDeclaration();
        const node = declared ?? binding.declarations.find(local);
        const file = node.getSourceFile();
        return {
          synthetic: !declared,
          signature: checker.signatureToString(signature, undefined, ts.TypeFormatFlags.NoTruncation,
            value.getConstructSignatures().includes(signature) ? ts.SignatureKind.Construct : ts.SignatureKind.Call),
          source: `${path.basename(file.fileName)}:${file.getLineAndCharacterOfPosition(node.getStart()).line + 1}`,
        };
      }));
    }
    if (!(value.flags & (ts.TypeFlags.Object | ts.TypeFlags.Intersection | ts.TypeFlags.Union))) return;
    const next = new Set(parents).add(value);
    for (const member of value.getProperties()) {
      if (member.name === 'prototype' || !member.declarations?.some(local) || member.name.startsWith('__@')) continue;
      visit(`${key}.${member.name}`, checker.getTypeOfSymbolAtLocation(member, index), next, member);
    }
  }
  for (const symbol of checker.getSymbolsInScope(index, ts.SymbolFlags.Value | ts.SymbolFlags.Alias)) {
    const declared = symbol.declarations?.some(node => local(node) && (ts.isVariableDeclaration(node) ||
      ts.isFunctionDeclaration(node) || ts.isImportEqualsDeclaration(node) || ts.isClassDeclaration(node) ||
      ts.isModuleDeclaration(node)));
    // 小写 tools 仅为 Tools 的别名；global 指向整个全局对象。
    if (!declared || ['tools', 'global', 'exports'].includes(symbol.name)) continue;
    visit(symbol.name, checker.getTypeOfSymbolAtLocation(symbol, index), new Set(), symbol);
  }
  const compose = program.getSourceFile(path.resolve(directory, 'compose-dsl.d.ts'));
  assert.ok(compose?.symbol, '缺少 Compose 声明模块');
  for (const name of ['ComposeDslContext', 'ComposeWebViewController']) {
    const symbol = checker.getExportsOfModule(compose.symbol).find(item => item.name === name);
    assert.ok(symbol, `找不到 ${name}`);
    visit(name === 'ComposeDslContext' ? 'ctx' : name, checker.getDeclaredTypeOfSymbol(symbol), new Set(), symbol);
  }
  for (const key of ['ToolPkg.registerUiRoute', 'Tools.Files.read', 'ctx.UI.Text', 'ComposeWebViewController.getState']) {
    assert.ok(calls.has(key), `无法解析关键声明 ${key}，请核对 SDK 结构`);
  }
  return { files: files.size, calls: sorted(calls), definitions: sorted(definitions) };
}

// 比较时保留重载顺序，忽略声明移动导致的行号变化。
function difference(left, right, project = value => value) {
  const groups = { onlyLeft: [], onlyRight: [], changed: [], same: [] };
  for (const key of [...new Set([...Object.keys(left), ...Object.keys(right)])].sort()) {
    if (!Object.hasOwn(left, key)) groups.onlyRight.push(key);
    else if (!Object.hasOwn(right, key)) groups.onlyLeft.push(key);
    else if (JSON.stringify(project(left[key])) !== JSON.stringify(project(right[key]))) groups.changed.push(key);
    else groups.same.push(key);
  }
  return groups;
}

function compare(left, right) {
  return {
    calls: difference(left.calls, right.calls, overloads => overloads.map(x => x.signature)),
    definitions: difference(left.definitions, right.definitions),
  };
}

// 只统计语法树上的直接调用，避免注释、字符串、类型引用和相同插件的重复调用造成虚高。
function directCalls(code, filename) {
  const file = ts.createSourceFile(filename, code, ts.ScriptTarget.Latest);
  if (file.parseDiagnostics.length) throw new Error(`${filename}: ${file.parseDiagnostics[0].messageText}`);
  const found = new Set();
  // 单文件绑定只用于识别局部 const 的声明身份，不解析导入，也不读取其它文件。
  let checker;
  function uiAlias(identifier) {
    if (!checker) {
      const host = {
        getSourceFile: name => name === filename ? file : undefined,
        getDefaultLibFileName: () => '', getCurrentDirectory: () => '', getCanonicalFileName: name => name,
        useCaseSensitiveFileNames: () => true, getNewLine: () => '\n', fileExists: name => name === filename,
        readFile: name => name === filename ? code : undefined, writeFile() {},
      };
      checker = ts.createProgram([filename], { noLib: true, noResolve: true, allowJs: true, types: [] }, host).getTypeChecker();
    }
    const declaration = checker.getSymbolAtLocation(identifier)?.valueDeclaration;
    if (!declaration) return false;
    let variable = declaration;
    if (ts.isBindingElement(declaration)) {
      if (!ts.isObjectBindingPattern(declaration.parent) || declaration.dotDotDotToken || declaration.initializer ||
          (declaration.propertyName ?? declaration.name).text !== 'UI') return false;
      variable = declaration.parent.parent;
    }
    if (!ts.isVariableDeclaration(variable) || !ts.isVariableDeclarationList(variable.parent) ||
        !(variable.parent.flags & ts.NodeFlags.Const) || !variable.initializer) return false;
    const value = variable.initializer;
    if (variable !== declaration) return ts.isIdentifier(value) && value.text === 'ctx';
    return ts.isPropertyAccessExpression(value) && value.name.text === 'UI' &&
      ts.isIdentifier(value.expression) && value.expression.text === 'ctx';
  }
  function callee(expr) {
    const names = [];
    while (ts.isPropertyAccessExpression(expr) || ts.isElementAccessExpression(expr)) {
      if (ts.isPropertyAccessExpression(expr)) names.push(expr.name.text);
      else if (ts.isStringLiteralLike(expr.argumentExpression)) names.push(expr.argumentExpression.text);
      else return;
      expr = expr.expression;
    }
    if (!ts.isIdentifier(expr) || !names.length) return;
    const root = expr.text;
    if (['Tools', 'tools', 'ToolPkg', 'ctx'].includes(root)) {
      found.add([root === 'tools' ? 'Tools' : root, ...names.reverse()].join('.'));
    } else if (uiAlias(expr)) {
      found.add(['ctx.UI', ...names.reverse()].join('.'));
    }
  }
  function scan(node) {
    if (ts.isCallExpression(node)) callee(node.expression);
    ts.forEachChild(node, scan);
  }
  scan(file);
  return [...found].sort();
}

function samplePackages(root, paths) {
  const packages = [];
  const seen = new Set();
  for (const manifest of paths.filter(name => name.endsWith('/manifest.json'))) {
    const { toolpkg_id: id, version, api_version: api, main, themes } = JSON.parse(read(path.join(root, manifest)));
    assert.ok(id && !seen.has(id), `样本身份缺失或重复：${manifest}`);
    seen.add(id);
    const base = path.posix.dirname(manifest) + '/';
    const files = paths.filter(file => file.startsWith(base + 'src/') || file === base + main);
    const calls = new Set();
    for (const file of files) {
      for (const key of directCalls(read(path.join(root, file)), file)) calls.add(key);
    }
    packages.push({ id, version, api, manifest, main: main ?? null, themes: themes?.length ?? 0, files: files.length, calls: [...calls].sort() });
  }
  return packages;
}

// 只登记源码中的分派入口。这里不解析 Kotlin/Dart 表达式，更不能据此断言属性和手势等价。
function rendererIndex(generated, additional, screen, flutter) {
  const tokens = new Map();
  const token = name => name.trim().toLowerCase().replace(/[-_]/g, '');
  function record(name, source, index) {
    const key = token(name);
    assert.ok(!tokens.has(key), `重复的渲染入口：${name}`);
    tokens.set(key, `${source}:${index + 1}`);
  }
  for (const [file, source] of [['ToolPkgComposeDslGeneratedRegistry.kt', generated], ['ComposeDslAdditionalRenderers.kt', additional]]) {
    source.split('\n').forEach((line, index) => {
      const entry = /^\s*normalizeToken\("(\w+)"\) to \{/.exec(line);
      if (entry) record(entry[1], file, index);
    });
  }
  const split = screen.split('\n');
  const start = split.findIndex(line => line.startsWith('internal fun renderComposeDslNode('));
  const end = split.findIndex((line, index) => index > start && line.includes('val renderer = composeDslGeneratedNodeRendererRegistry['));
  assert.ok(start >= 0 && end > start && split.slice(start, end).some(line => line.includes('composeDslAdditionalRenderers[')),
    '无法确认 Compose 主分派路径');
  for (let i = start; i < end; i++) {
    const entry = /^\s*if \(normalizedType == "(\w+)"\) \{/.exec(split[i]);
    if (entry) record(entry[1], 'ToolPkgComposeDslScreen.kt', i);
  }
  const table = flutter.split('const _composeNodeTypes =')[1]?.split('};')[0];
  assert.ok(table, '未找到参考渲染器的节点表');
  const result = new Map();
  for (const [, key, name] of table.matchAll(/^\s*'(\w+)': '(\w+)',?\s*$/gm)) {
    assert.equal(token(name), key, `请核对参考节点名 ${name}`);
    result.set(name, tokens.get(key) ?? null);
  }
  for (const name of ['Text', 'ScrollArea', 'WebView']) assert.ok(result.get(name), `缺少渲染索引 ${name}`);
  return sorted(result);
}
function inventory(repository) {
  assert.equal(ts.version, '5.9.3', '需要安装仓库锁定的 TypeScript');
  const git = (...args) => execFileSync('git', ['--no-replace-objects', '-C', repository, ...args],
    { encoding: 'utf8', env: { ...process.env, GIT_NO_LAZY_FETCH: '1' } });
  const root = mkdtempSync(path.join(tmpdir(), 'toolpkg-inventory-'));
  try {
    const paths = git('ls-tree', '-rz', '--name-only', revision, '--', 'plugins/packages').split('\0')
      .filter(file => /^plugins\/packages\/[^/]+\/[^/]+\/(?:manifest\.json|[^/]+\.js|src\/.+\.tsx?)$/.test(file) && !file.endsWith('.d.ts'));
    assert.ok(paths.length, '没有找到参考样本');
    const archive = path.join(root, 'sdk.tar');
    git('archive', '--format=tar', '--output=' + archive, revision, '--', 'plugins/types/v200', 'plugins/types/v201', ...paths);
    execFileSync('tar', ['-xf', archive, '-C', root]);
    const kongGit = (...args) => execFileSync('git', ['-C', path.resolve(__dirname, '../..'), ...args], { encoding: 'utf8' }).trim();
    const kongTypesTree = kongGit('rev-parse', 'HEAD:plugins/examples/types');
    const uiRoot = 'app/src/main/java/com/ai/assistance/operit/ui/common/composedsl';
    const kongUiTree = kongGit('rev-parse', `HEAD:${uiRoot}`);
    const ui = name => kongGit('show', `${kongUiTree}:${name}.kt`);
    const flutter = git('show', `${revision}:apps/flutter/app/lib/ui/features/packages/screens/compose_dsl/render_models.dart`);
    const renderers = rendererIndex(ui('ToolPkgComposeDslGeneratedRegistry'), ui('ComposeDslAdditionalRenderers'),
      ui('ToolPkgComposeDslScreen'), flutter);
    kongGit('archive', '--format=tar', '--output=' + archive, '--prefix=kong/', kongTypesTree);
    execFileSync('tar', ['-xf', archive, '-C', root]);
    const kong = inspect(path.join(root, 'kong'));
    const v200 = inspect(path.join(root, 'plugins/types/v200'));
    const v201 = inspect(path.join(root, 'plugins/types/v201'));
    const samples = samplePackages(root, paths);
    assert.ok(samples.length, '未找到插件清单');
    const usage = new Map();
    for (const sample of samples) {
      for (const name of sample.calls) {
        const ids = usage.get(name) ?? [];
        ids.push(sample.id);
        usage.set(name, ids);
      }
    }
    return {
      revision, kongTypesTree, kongUiTree, renderers, typescript: ts.version, kong, v200, v201, samples, usage: sorted(usage),
      comparisons: { kongTo200: compare(kong, v200), kongTo201: compare(kong, v201), v200To201: compare(v200, v201) },
    };
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

if (require.main === module) {
  if (process.argv.length !== 3) throw new Error('请提供本地 Operit2 仓库路径');
  console.log(JSON.stringify(inventory(path.resolve(process.argv[2]))));
}
module.exports = { inspect, compare, directCalls, samplePackages, rendererIndex };
