'use strict';

const assert = require('node:assert/strict');
const { createCipheriv, createDecipheriv, createHash, randomBytes } = require('node:crypto');
const { once } = require('node:events');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const { test } = require('node:test');
const { runtime } = require('./helpers/toolpkg_operit2_runtime.cjs');
const { createFixtureServer } = require('../fixtures/toolpkg-operit2-selftest/fixture-server.cjs');

const fixtureDir = path.resolve(__dirname, '../fixtures/toolpkg-operit2-selftest');
const manifest = JSON.parse(readFileSync(path.join(fixtureDir, 'manifest.json'), 'utf8'));
const [subpackage] = manifest.subpackages;
const source = readFileSync(path.join(fixtureDir, subpackage.entry), 'utf8');
const root = '/data/local/tmp/operit2-compat-selftest';

function createHost({ origin, corruptRead = false } = {}) {
  const files = new Map();
  const dirs = new Set();
  const archives = new Map();
  const operations = [];
  const media = (id) => ({ id, mimeType: 'image/png', link: `![test](media:${id})`, width: 1, height: 1 });
  const reportFile = (p, data) => ({ path: p, content: data.toString('utf8'), size: data.length });
  const existing = (p) => {
    assert.ok(p.startsWith(`${root}/`), p);
    assert.ok(files.has(p), p);
    return files.get(p);
  };
  const fileOp = (p, operation) => ({ path: p, operation, successful: true });
  const fileDiff = (p, operation) => ({ operation: fileOp(p, operation), aiDiffInstructions: '' });

  async function request(url, options) {
    assert.equal(new URL(url).origin, origin);
    const response = await fetch(url, { ...options, signal: AbortSignal.timeout(3000) });
    const bytes = Buffer.from(await response.arrayBuffer());
    return { url, statusCode: response.status, content: bytes.toString('utf8'), contentBase64: bytes.toString('base64') };
  }

  async function dispatch(name, p) {
    operations.push(name);
    if (p.path !== undefined) assert.ok(p.path.startsWith(`${root}/`), p.path);
    switch (name) {
      case 'make_directory':
        dirs.add(p.path);
        return fileOp(p.path, 'mkdir');
      case 'write_file': {
        const data = Buffer.from(p.content);
        files.set(p.path, p.append === 'true' ? Buffer.concat([existing(p.path), data]) : data);
        return fileDiff(p.path, 'write');
      }
      case 'read_file_full':
        return reportFile(p.path, corruptRead && p.path.endsWith('/fixture.txt') ? Buffer.from('corrupt') : existing(p.path));
      case 'read_file_part': {
        assert.equal(p.start_line, '2');
        assert.equal(p.end_line, '2');
        const lines = existing(p.path).toString('utf8').split('\n');
        return { path: p.path, content: `2| ${lines[1]}`, partIndex: 0, totalParts: 1, startLine: 1, endLine: 2, totalLines: lines.length };
      }
      case 'file_info':
        return { exists: true, size: existing(p.path).length };
      case 'file_exists':
        return { exists: files.has(p.path) || dirs.has(p.path) };
      case 'delete_file':
        files.delete(p.path);
        if (p.recursive === 'true') {
          for (const entry of [...files.keys(), ...dirs]) {
            if (entry.startsWith(`${p.path}/`)) {
              files.delete(entry);
              dirs.delete(entry);
            }
          }
          dirs.delete(p.path);
        }
        return fileOp(p.path, 'delete');
      case 'create_file':
        files.set(p.path, Buffer.from(p.new));
        return fileDiff(p.path, 'create');
      case 'edit_file':
      case 'apply_file':
        assert.equal(existing(p.path).toString(), p.old);
        files.set(p.path, Buffer.from(p.new));
        return fileDiff(p.path, 'replace');
      case 'copy_file':
      case 'move_file':
        files.set(p.destination, existing(p.source));
        if (name === 'move_file') files.delete(p.source);
        return fileOp(p.destination, name);
      case 'list_files':
        return { entries: [...files.keys()].filter(name => name.startsWith(`${p.path}/`)) };
      case 'find_files':
        assert.deepEqual(p, { path: p.path, pattern: 'FIXTURE.TXT', case_insensitive: true, max_depth: 1 });
        return { files: [...files.keys()].filter(name => name.toLowerCase().endsWith('/fixture.txt')) };
      case 'grep_code':
        assert.deepEqual(p, { path: p.path, pattern: 'COMPAT-SECOND', file_pattern: '*.txt', case_insensitive: true, max_results: 1 });
        return { matches: [{ text: existing(`${p.path}/fixture.txt`).toString().split('\n')[1] }] };
      case 'zip_files':
        assert.equal(p.include_root_directory, 'false');
        archives.set(p.destination, existing(`${p.source}/inside.txt`));
        return fileOp(p.destination, 'zip');
      case 'unzip_files':
        assert.ok(archives.has(p.source));
        files.set(`${p.destination}/inside.txt`, archives.get(p.source));
        archives.delete(p.source);
        return fileOp(p.destination, 'unzip');
      case 'write_file_binary':
        files.set(p.path, Buffer.from(p.base64Content, 'base64'));
        return fileOp(p.path, 'write');
      case 'read_file_binary':
        return { contentBase64: existing(p.path).toString('base64') };
      case 'list_chats':
        return { chats: [], currentChatId: null };
      case 'get_speech_services_config':
        assert.deepEqual(p, { current_tts_config_id_only: 'true' });
        return { configId: 'test-config' };
      case 'http_request': {
        const headers = JSON.parse(p.headers ?? '{}');
        if (p.body !== undefined && !Object.keys(headers).some(key => key.toLowerCase() === 'content-type')) {
          headers['Content-Type'] = 'application/json; charset=utf-8';
        }
        return request(p.url, { method: p.method, headers, body: p.body });
      }
      case 'download_file': {
        const result = await request(p.url, { headers: JSON.parse(p.headers) });
        assert.equal(result.statusCode, 200);
        files.set(p.destination, Buffer.from(result.contentBase64, 'base64'));
        return fileOp(p.destination, 'download');
      }
      case 'multipart_request': {
        const [file] = JSON.parse(p.files);
        const form = new FormData();
        form.append(file.field_name, new Blob([existing(file.file_path)], { type: file.content_type }), file.file_name);
        return request(p.url, { method: 'POST', body: form });
      }
      case 'visit_web': {
        if (p.visit_key !== undefined) {
          assert.deepEqual(p, { visit_key: 'fixture-visit', link_number: 1 });
          return request(`${origin}/linked.html`);
        }
        const result = await request(p.url);
        const [, href] = result.content.match(/href="([^"]+)"/);
        return { ...result, visitKey: 'fixture-visit', links: [{ url: new URL(href, origin).href }] };
      }
      case 'browser_navigate':
        assert.equal(p.url, `${origin}/fixture.html`);
        return request(p.url);
      case 'browser_snapshot':
        return { snapshot: 'heading Operit2 fixture' };
      case 'browser_handle_dialog':
        assert.deepEqual(p, { action: 'get' });
        return { dialog: null };
      default:
        throw new Error(`未预期的测试宿主调用 ${name}`);
    }
  }

  const env = runtime({
    getPluginConfigDir() { return root; },
    setToolPkgClipboardTextForCall(callId, text) {
      assert.equal(callId, 'selftest');
      assert.equal(text, 'Operit2 API self-test');
      operations.push('clipboard');
      return 'OK';
    },
    toolPkgBinaryCryptoForCall(callId, operation, input, key) {
      assert.equal(callId, 'selftest');
      if (operation === 'randomHex') return randomBytes(Number(input)).toString('hex');
      const bytes = Buffer.from(input, 'base64');
      if (operation === 'md5') return createHash('md5').update(bytes).digest('hex');
      assert.ok(['encryptAesEcb', 'decryptAesEcb'].includes(operation));
      const cipher = (operation === 'encryptAesEcb' ? createCipheriv : createDecipheriv)('aes-128-ecb', Buffer.from(key, 'hex'), null);
      return Buffer.concat([cipher.update(bytes), cipher.final()]).toString('base64');
    },
    registerToolPkgMediaForCall(callId, callback, source, kind, input) {
      assert.equal(callId, 'selftest');
      assert.equal(kind, 'image');
      const png = source === 'path' ? existing(input) : Buffer.from(input, 'base64');
      assert.equal(png.toString('hex', 0, 8), '89504e470d0a1a0a');
      assert.equal(png.readUInt32BE(16), 1);
      assert.equal(png.readUInt32BE(20), 1);
      queueMicrotask(() => env.sandbox[callback](media(`example-${source}`), false));
    },
    callToolAsyncForCall(callId, callback, _type, name, json) {
      assert.equal(callId, 'selftest');
      const call = { callback };
      dispatch(name, JSON.parse(json)).then(
        data => env.complete(call, data),
        error => env.complete(call, error.message, true),
      );
    },
  });
  env.evaluate(readFileSync(path.resolve(__dirname, '../../app/src/main/assets/js/CryptoJS.js'), 'utf8'));
  return {
    env, files, dirs, operations,
    run(params) {
      return env.execute('selftest', manifest.api_version, source, {
        functionName: 'run_checks', packageId: manifest.toolpkg_id, modulePath: subpackage.entry, params,
      });
    },
  };
}

test('自检包在真实脚本桥上执行默认检查，清理临时文件并跳过可选操作', { timeout: 5000 }, async () => {
  const host = createHost();
  const main = readFileSync(path.join(fixtureDir, manifest.main), 'utf8');
  assert.equal(await host.env.execute('install', manifest.api_version, `${main}\nexports.main = () => {
    exports.registerToolPkg();
    return true;
  };`, { packageId: manifest.toolpkg_id, modulePath: manifest.main }), true);
  const report = await host.run({});
  assert.deepEqual(report.checks.filter(item => item.status === 'fail'), []);
  assert.equal(report.passed, 24);
  assert.equal(report.skipped, 5);
  assert.equal(report.allPassed, true);
  assert.deepEqual([...host.files, ...host.dirs], []);
  assert.ok(!host.operations.includes('clipboard'));
});

test('自检包用本机回环服务验证 HTTP、文件传输、页面链接和可选浏览器路由', { timeout: 12000 }, async (t) => {
  const server = createFixtureServer().listen(0, '127.0.0.1');
  t.after(() => new Promise(resolve => server.close(resolve)));
  await once(server, 'listening');
  const port = server.address().port;
  const host = createHost({ origin: `http://127.0.0.1:${port}` });
  const report = await host.run({ fixture_port: port, browser: true, clipboard: true });
  assert.deepEqual(report.checks.filter(item => item.status !== 'pass'), []);
  assert.equal(report.passed, 29);
  assert.equal(report.allPassed, true);
  assert.deepEqual([...host.files, ...host.dirs], []);
  assert.ok(host.operations.includes('clipboard'));
});

test('自检包会报告文件回读偏差，仍继续后续用例和资源清理', { timeout: 5000 }, async () => {
  const host = createHost({ corruptRead: true });
  const report = await host.run({});
  assert.equal(report.allPassed, false);
  assert.equal(Object.hasOwn(report, 'success'), false);
  assert.deepEqual(report.checks.filter(item => item.status === 'fail').map(item => item.id), ['files.text']);
  assert.ok(report.checks.some(item => item.id === 'files.cleanup' && item.status === 'pass'));
  assert.deepEqual([...host.files, ...host.dirs], []);
});