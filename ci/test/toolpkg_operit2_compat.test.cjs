'use strict';

const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const { test } = require('node:test');
const { runtime, script } = require('./helpers/toolpkg_operit2_runtime.cjs');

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
test('文件搜索保留位置参数，并按 v2 的字段命名规则筛选选项', async () => {
  const env = runtime();
  const pendingFind = env.execute('find', '2.0.0', `exports.main = () => tools.Files.find('/sdcard/Download', '*.txt', {
    path: '/home/other', pattern: '*', environment: 'linux', maxDepth: 2, use_path_pattern: true, caseInsensitive: false,
  });`);
  const pendingGrep = env.execute('grep', '2.0.0', `exports.main = () => Tools.Files.grep('/data/user/0/app/files', '内容', {
    path: '/etc', pattern: '改写', environment: 'linux', file_pattern: '*.txt',
    context_lines: 0, max_results: 3, case_insensitive: true,
  });`);
  assert.deepEqual(env.calls.map(({ callId, name, params }) => [callId, name, params]), [
    ['find', 'find_files', { path: '/sdcard/Download', pattern: '*.txt', max_depth: 2,
      use_path_pattern: true, case_insensitive: false }],
    ['grep', 'grep_code', { path: '/data/user/0/app/files', pattern: '内容', file_pattern: '*.txt',
      context_lines: 0, max_results: 3, case_insensitive: true }],
  ]);
  const grep = { matches: [{ filePath: '/data/user/0/app/files/a.txt', lineMatches: [{ lineNumber: 1, lineContent: '内容' }] }] };
  env.complete(env.calls[1], grep);
  assert.deepEqual(await pendingGrep, grep);
  const find = { path: '/sdcard/Download', pattern: '*.txt', files: ['/sdcard/Download/a.txt'] };
  env.complete(env.calls[0], find);
  assert.deepEqual(await pendingFind, find);
  await assert.rejects(env.execute('invalid-find', '2.0.0', `exports.main = () =>
    Tools.Files.find('/virtual/mount', '*.txt', { path: '/sdcard/Download' });`), /Unsupported Operit2 file-system path/);
  assert.equal(env.calls.length, 2);
});

test('文件修改、打开与分享复用现有路由和回执', async () => {
  const env = runtime();
  const path = '/sdcard/Download/a.txt';
  const applied = { operation: { path, successful: true }, aiDiffInstructions: '差异说明', diffContent: '+新内容' };
  const handled = { path, successful: true };
  const cases = [
    [`apply('${path}', 'delete', '旧内容')`, 'apply_file', { path, type: 'delete', old: '旧内容' }, applied],
    [`create('${path}', '')`, 'create_file', { path, new: '' }, applied],
    [`edit('${path}', '旧内容', '新内容')`, 'edit_file', { path, old: '旧内容', new: '新内容' }, applied],
    [`open('${path}')`, 'open_file', { path }, handled],
    [`share('${path}', '分享标题')`, 'share_file', { path, title: '分享标题' }, handled],
  ];
  for (const [expression, name, params, result] of cases) {
    const pending = env.execute(name, '2.0.0', `exports.main = () => Tools.Files.${expression};`);
    const call = env.calls.at(-1);
    assert.equal(call.name, name);
    assert.deepEqual(call.params, params);
    env.complete(call, result);
    assert.deepEqual(await pending, result);
  }
});

test('HTTP 转发 JSON 或字符串正文，并以原调用 ID 接收回执', async () => {
  const env = runtime();
  const original = '签名原文\n带空格  ';
  const first = env.execute('http-first', '2.0.0', `exports.main = () => Tools.Net.http({
    url: 'https://example.test/data', method: 'POST', body: { key: '中文', enabled: false },
    headers: { 'X-Request-Id': 'first' }, read_timeout: 12, connect_timeout: 5,
    follow_redirects: false, ignore_ssl: false, responseType: 'json', validateStatus: true,
  });`);
  const second = env.execute('http-second', '2.0.0', `exports.main = () =>
    tools.Net.httpPost('https://example.test/raw', ${JSON.stringify(original)}, false);`);
  assert.deepEqual(env.calls.map(({ callId, name, params }) => [callId, name, params]), [
    ['http-first', 'http_request', { url: 'https://example.test/data', method: 'POST', body: '{"key":"中文","enabled":false}',
      headers: '{"X-Request-Id":"first"}', read_timeout: 12, connect_timeout: 5, follow_redirects: false, ignore_ssl: 'false' }],
    ['http-second', 'http_request', { url: 'https://example.test/raw', method: 'POST', body: original, ignore_ssl: 'false' }],
  ]);
  const notFound = { statusCode: 404, content: '{"error":"missing"}', contentBase64: 'eyJlcnJvciI6Im1pc3NpbmcifQ==' };
  env.complete(env.calls[1], { statusCode: 201, content: '创建成功' });
  env.complete(env.calls[0], notFound);
  assert.deepEqual(await second, { statusCode: 201, content: '创建成功' });
  assert.deepEqual(await first, notFound);
});

test('普通 HTTP 的各响应选项均返回状态、正文和 Base64', async () => {
  const env = runtime();
  const body = { statusCode: 403, content: '二进制预览', contentBase64: 'AP8=', size: 2 };
  for (const responseType of ['text', 'json', 'arraybuffer', 'blob']) {
    const pending = env.execute(responseType, '2.0.0', `exports.main = () =>
      Tools.Net.http({ url: 'https://example.test/binary', responseType: '${responseType}', validateStatus: false });`);
    const call = env.calls.at(-1);
    assert.equal(call.name, 'http_request');
    assert.deepEqual(call.params, { url: 'https://example.test/binary' });
    env.complete(call, body);
    assert.deepEqual(await pending, body);
  }
  const pending = env.execute('get', '2.0.0', `exports.main = () => Tools.Net.httpGet('https://example.test/missing');`);
  assert.deepEqual(env.calls.at(-1).params, { url: 'https://example.test/missing', method: 'GET' });
  env.complete(env.calls.at(-1), 'Connection refused', true);
  await assert.rejects(pending, /Connection refused/);
});

test('网页读取支持直接地址及按访问记录的 1 基编号选取链接', async () => {
  const env = runtime();
  const direct = env.execute('visit-url', '2.0.0', `exports.main = () => Tools.Net.visit('https://example.test/');`);
  assert.deepEqual(env.calls[0].params, { url: 'https://example.test/' });
  env.complete(env.calls[0], { visitKey: 'visit-1' });
  const { visitKey } = await direct;
  const linked = env.execute('visit-link', '2.0.0', `exports.main = (params) => Tools.Net.visit({
    visit_key: params.visitKey, link_number: 1, include_image_links: true,
    user_agent_preset: 'android', headers: { Accept: 'text/html' },
  });`, { params: { visitKey } });
  assert.equal(env.calls[1].name, 'visit_web');
  assert.deepEqual(env.calls[1].params, { visit_key: 'visit-1', link_number: 1, include_image_links: true,
    user_agent_preset: 'android', headers: '{"Accept":"text/html"}' });
  env.complete(env.calls[1], { content: '链接页' });
  assert.deepEqual(await linked, { content: '链接页' });
});

test('旧版网络调用继续接受宿主选项和原有请求体编码', async () => {
  const env = runtime();
  const pending = env.execute('legacy-http', '1.0.1', `exports.main = () => Tools.Net.http({
    url: 'https://example.test/text', method: 'POST', body: '原正文', body_type: 'text', use_cookies: false,
  });`);
  const call = env.calls[0];
  assert.equal(call.name, 'http_request');
  assert.deepEqual(call.params, { url: 'https://example.test/text', method: 'POST', body: '原正文', body_type: 'text', use_cookies: false });
  env.complete(call, { statusCode: 200 });
  assert.deepEqual(await pending, { statusCode: 200 });
});

test('剪贴板入口只在 v2 提供，异步恢复后带着发起调用的 ID', async () => {
  const writes = [];
  const env = runtime({
    setToolPkgClipboardTextForCall(callId, text) {
      writes.push({ callId, text });
      return 'Clipboard text set';
    },
  });
  const text = '路径 /sdcard/Download/a\n  ';
  const pending = env.execute('clipboard-v2', '2.0.0', `exports.main = async () => {
    await Tools.Files.exists('/sdcard/Download');
    return tools.System.setClipboardText(${JSON.stringify(text)});
  };`);
  for (const version of ['1.0.0', '1.0.1', '1.1.0']) {
    const value = await env.execute(`clipboard-${version}`, version,
      'exports.main = () => typeof Tools.System.setClipboardText;');
    assert.equal(value, 'undefined');
  }
  assert.deepEqual(writes, []);
  env.complete(env.calls[0], { exists: true });
  assert.equal(await pending, 'Clipboard text set');
  assert.deepEqual(writes, [{ callId: 'clipboard-v2', text }]);
});

test('剪贴板在写入前校验文本，宿主失败通过 Promise 返回', async () => {
  const writes = [];
  const env = runtime({
    setToolPkgClipboardTextForCall(callId, text) {
      writes.push({ callId, text });
      throw new Error('Clipboard service is unavailable');
    },
  });
  for (const value of ['', null, 1]) {
    const result = env.execute('invalid-clipboard', '2.0.0',
      `exports.main = () => Tools.System.setClipboardText(${JSON.stringify(value)});`);
    await assert.rejects(result, /Must provide text parameter/);
  }
  assert.deepEqual(writes, []);
  await assert.rejects(env.execute('clipboard-host-error', '2.0.0',
    'exports.main = () => Tools.System.setClipboardText("可复制文本");'), /Clipboard service is unavailable/);
  assert.deepEqual(writes, [{ callId: 'clipboard-host-error', text: '可复制文本' }]);
});

function mediaRuntime() {
  const mediaCalls = [];
  const env = runtime({
    registerToolPkgMediaForCall(callId, callback, source, type, input, mimeType) {
      mediaCalls.push({ callId, callback, source, type, input, mimeType });
    },
  });
  const deliver = (call, result, isError = false) => env.sandbox[call.callback](result, isError);
  return { ...env, mediaCalls, deliver };
}

test('仅 ToolPkg API 2.0.0 暴露媒体注册', async () => {
  const env = mediaRuntime();
  for (const version of ['1.0.0', '1.0.1', '1.1.0']) {
    assert.equal(await env.execute(version, version, 'exports.main = () => typeof Tools.Media;'), 'undefined');
  }
  assert.deepEqual(await env.execute('v2-media', '2.0.0', `
    exports.main = () => [typeof Tools.Media.register, typeof tools.Media.registerFromPath];
  `), ['function', 'function']);
  assert.equal(env.mediaCalls.length, 0);
});

test('媒体回执按发起调用交付，异步恢复后仍使用该调用的入口', async () => {
  const env = mediaRuntime();
  const a = env.execute('v2-media-a', '2.0.0', `
    exports.main = async () => {
      const image = await tools.Media.registerFromPath({ type: 'image', path: '/sdcard/Download/capture.png' });
      const audio = await Tools.Media.register({ type: 'audio', base64: 'YQ==', mimeType: 'audio/mpeg' });
      return { image, audio };
    };
  `);
  const b = env.execute('v2-media-b', '2.0.0', `
    exports.main = () => Tools.Media.register({ type: 'video', base64: 'data:video/mp4;base64,dg==' });
  `);
  const [imageCall, videoCall] = env.mediaCalls;
  assert.deepEqual([imageCall, videoCall].map(({ callId, source, type, input, mimeType }) =>
    [callId, source, type, input, mimeType]), [
    ['v2-media-a', 'path', 'image', '/sdcard/Download/capture.png', ''],
    ['v2-media-b', 'base64', 'video', 'data:video/mp4;base64,dg==', ''],
  ]);
  const video = { id: 'video-id', mimeType: 'video/mp4', link: '<link type="video" id="video-id"></link>' };
  env.deliver(videoCall, video);
  assert.deepEqual(await b, video);
  const image = { id: 'image-id', mimeType: 'image/png', link: '<link type="image" id="image-id"></link>', width: 2, height: 3 };
  env.deliver(imageCall, image);
  await new Promise(setImmediate);
  const { callback, ...audioCall } = env.mediaCalls[2];
  assert.deepEqual(audioCall, {
    callId: 'v2-media-a', source: 'base64', type: 'audio', input: 'YQ==', mimeType: 'audio/mpeg',
  });
  const audio = { id: 'audio-id', mimeType: 'audio/mpeg', link: '<link type="audio" id="audio-id"></link>' };
  env.deliver({ callback }, audio);
  assert.deepEqual(await a, { image, audio });
  for (const call of env.mediaCalls) assert.equal(env.sandbox[call.callback], undefined);
});

test('媒体入口拒绝无效参数和异地路径并保留宿主错误', async () => {
  const env = mediaRuntime();
  const invalid = [
    ["Tools.Media.register({ type: 'file', base64: 'YQ==' })", /Media type must be image/],
    ["Tools.Media.register({ type: 'image', base64: 1 })", /Must provide media Base64/],
    ["Tools.Media.register({ type: 'image', base64: 'YQ==', mimeType: 1 })", /MIME type must be a string/],
    ["Tools.Media.registerFromPath({ type: 'image', path: 'node://phone/sdcard/image.png' })", /Unsupported Operit2 file-system path/],
  ];
  for (const [i, [expression, error]] of invalid.entries()) {
    await assert.rejects(env.execute('bad-media-' + i, '2.0.0', 'exports.main = () => ' + expression), error);
  }
  assert.equal(env.mediaCalls.length, 0);
  const pending = env.execute('media-denied', '2.0.0', `
    exports.main = () => Tools.Media.registerFromPath({ type: 'image', path: '/data/user/0/example/private.png' });
  `);
  env.deliver(env.mediaCalls[0], 'Permission denied', true);
  await assert.rejects(pending, /Permission denied/);
  assert.equal(env.sandbox[env.mediaCalls[0].callback], undefined);
});

test('结束或取消调用时移除尚未完成的媒体回调', async () => {
  const env = mediaRuntime();
  const done = env.execute('media-done', '2.0.0', `
    exports.main = () => {
      Tools.Media.register({ type: 'image', base64: 'YQ==' });
      return 'done';
    };
  `);
  assert.equal(await done, 'done');
  assert.equal(env.sandbox[env.mediaCalls[0].callback], undefined);
  void env.execute('media-cancelled', '2.0.0', `
    exports.main = () => Tools.Media.register({ type: 'image', base64: 'YQ==' });
  `);
  const callback = env.mediaCalls[1].callback;
  assert.equal(typeof env.sandbox[callback], 'function');
  assert.equal(env.sandbox.__operitCancelCallSession('media-cancelled'), true);
  assert.equal(env.sandbox[callback], undefined);
});

test('普通工具复用宿主参数，v2 回调恢复后仍绑定发起调用', async () => {
  const env = runtime();
  const newer = env.execute('ordinary-v2', '2.0.0', `
    exports.main = async () => {
      const device = await Tools.System.getDeviceInfo();
      const page = await tools.Net.browserTakeScreenshot({ ref: 'e1', type: 'jpeg' });
      const action = await Tools.UI.clickElement('bounds', '[0,0][2,2]', 1);
      return { device, page, action };
    };
  `);
  const older = env.execute('ordinary-v1', '1.0.1', `
    exports.main = () => Tools.UI.clickElement('bounds', '[0,0][2,2]', 1);
  `);
  assert.deepEqual(env.calls.map(({ name, params }) => [name, params]), [
    ['device_info', {}],
    ['click_element', { resourceId: 'bounds', className: '[0,0][2,2]', index: 1 }],
  ]);
  env.complete(env.calls[1], { actionType: 'old' });
  assert.deepEqual(await older, { actionType: 'old' });
  env.complete(env.calls[0], { model: 'fixture' });
  await new Promise(setImmediate);
  assert.equal(env.calls[2].callId, 'ordinary-v2');
  assert.equal(env.calls[2].name, 'browser_take_screenshot');
  assert.deepEqual(env.calls[2].params, { type: 'jpeg', ref: 'e1' });
  env.complete(env.calls[2], 'captured');
  await new Promise(setImmediate);
  assert.equal(env.calls[3].callId, 'ordinary-v2');
  assert.deepEqual(env.calls[3].params, { bounds: '[0,0][2,2]', index: 1 });
  env.complete(env.calls[3], { actionType: 'click' });
  assert.deepEqual(await newer, { device: { model: 'fixture' }, page: 'captured', action: { actionType: 'click' } });
});

test('v2 上传只接受 Android 文件路径，保留 multipart 和浏览器的宿主格式', async () => {
  const env = runtime();
  const pending = env.execute('ordinary-upload', '2.0.0', `
    exports.main = () => Promise.all([
      Tools.Net.uploadFile({ url: 'https://example.test/upload', method: 'PUT', headers: { Accept: 'text/plain' },
        form_data: { label: '媒体' }, files: [{ field_name: 'file', file_path: '/sdcard/Download/a.jpg',
          content_type: 'image/jpeg', file_name: 'photo.jpg' }] }),
      tools.Net.browserFileUpload({ paths: ['/storage/emulated/0/Download/a.jpg'] }),
      tools.Net.browserFileUpload(),
    ]);
  `);
  const [multipart, browser, cancel] = env.calls;
  assert.equal(multipart.name, 'multipart_request');
  assert.equal(multipart.params.method, 'PUT');
  assert.deepEqual(JSON.parse(multipart.params.headers), { Accept: 'text/plain' });
  assert.deepEqual(JSON.parse(multipart.params.form_data), { label: '媒体' });
  assert.deepEqual(JSON.parse(multipart.params.files), [{ field_name: 'file', file_path: '/sdcard/Download/a.jpg',
    content_type: 'image/jpeg', file_name: 'photo.jpg' }]);
  assert.equal(browser.name, 'browser_file_upload');
  assert.deepEqual(browser.params, { paths: ['/storage/emulated/0/Download/a.jpg'] });
  assert.deepEqual(cancel.params, {});
  env.complete(multipart, { statusCode: 201 });
  env.complete(browser, 'uploaded');
  env.complete(cancel, 'cancelled');
  assert.deepEqual(await pending, [{ statusCode: 201 }, 'uploaded', 'cancelled']);
  await assert.rejects(env.execute('bad-multipart-path', '2.0.0', `
    exports.main = () => Tools.Net.uploadFile({ url: 'https://example.test', files: [{ field_name: 'a', file_path: 'node://remote/a' }] });
  `), /Unsupported Operit2 file-system path/);
  assert.equal(env.calls.length, 3);
});

test('v2 聊天元数据接受布尔值和空分组，按发起调用返回宿主结果', async () => {
  const writes = [];
  const env = runtime({
    updateToolPkgChatMetadataForCall(callId, callback, field, ids, value) {
      writes.push({ callId, callback, field, ids: JSON.parse(ids), value: JSON.parse(value) });
    },
  });
  const pending = env.execute('metadata-v2', '2.0.0', `
    exports.main = () => Promise.all([
      Tools.Chat.updatePinned('one', false), tools.Chat.updateLocked('two', true),
      tools.Chat.updateGroup(['one', 'two'], null),
    ]);
  `);
  assert.deepEqual(writes.map(({ callId, field, ids, value }) => [callId, field, ids, value]), [
    ['metadata-v2', 'pinned', ['one'], false],
    ['metadata-v2', 'locked', ['two'], true],
    ['metadata-v2', 'group', ['one', 'two'], null],
  ]);
  for (const { callback } of writes) env.sandbox[callback]('', false);
  assert.deepEqual(await pending, ['', '', '']);
  const denied = env.execute('metadata-error', '2.0.0', `
    exports.main = () => Tools.Chat.updateLocked('unknown', true);
  `);
  env.sandbox[writes[3].callback]('Chat does not exist: unknown', true);
  await assert.rejects(denied, /Chat does not exist/);
  await assert.rejects(env.execute('metadata-invalid', '2.0.0', `
    exports.main = () => Tools.Chat.updateGroup(['one']);
  `), /group name or null/);
  assert.equal(writes.length, 4);
  for (const version of ['1.0.0', '1.0.1', '1.1.0']) {
    assert.equal(await env.execute('metadata-' + version, version, `
      exports.main = () => typeof Tools.Chat.updatePinned;
    `), 'undefined');
  }
});

test('CryptoJS.binary 仅绑定 v2 的当前执行，上游已有的 CryptoJS 方法仍可用', async () => {
  const nativeCalls = [];
  const env = runtime({
    toolPkgBinaryCryptoForCall(callId, operation, input, keyHex) {
      nativeCalls.push({ callId, operation, input, keyHex });
      return operation;
    },
  });
  env.evaluate(readFileSync(path.resolve(__dirname, '../../app/src/main/assets/js/CryptoJS.js'), 'utf8'));
  const value = await env.execute('binary-v2', '2.0.0', `
    exports.main = () => [typeof CryptoJS.MD5, CryptoJS.binary.randomHex(16),
      CryptoJS.binary.md5('YQ=='), CryptoJS.binary.encryptAesEcb('Yg==', 'fixture'),
      CryptoJS.binary.decryptAesEcb('Yw==', 'fixture')];
  `);
  assert.deepEqual(value, ['function', 'randomHex', 'md5', 'encryptAesEcb', 'decryptAesEcb']);
  assert.deepEqual(nativeCalls.map(({ callId, operation, input, keyHex }) => [callId, operation, input, keyHex]), [
    ['binary-v2', 'randomHex', '16', ''],
    ['binary-v2', 'md5', 'YQ==', ''],
    ['binary-v2', 'encryptAesEcb', 'Yg==', 'fixture'],
    ['binary-v2', 'decryptAesEcb', 'Yw==', 'fixture'],
  ]);
  for (const version of ['1.0.0', '1.0.1', '1.1.0']) {
    assert.deepEqual(await env.execute('crypto-' + version, version, `
      exports.main = () => [typeof CryptoJS.MD5, typeof CryptoJS.binary];
    `), ['function', 'undefined']);
  }
  await assert.rejects(env.execute('binary-bad-length', '2.0.0', 'exports.main = () => CryptoJS.binary.randomHex(65);'),
    /between 1 and 64/);
  assert.equal(nativeCalls.length, 4);
});

test('v2 聊天排序通过当前调用的宿主回执完成，旧版接口不变', async () => {
  const writes = [];
  const env = runtime({
    updateToolPkgChatMetadataForCall(callId, callback, field, ids, value) {
      writes.push({ callId, callback, field, ids: JSON.parse(ids), value: JSON.parse(value) });
    },
  });
  const first = env.execute('order-first', '2.0.0', `
    exports.main = () => Tools.Chat.reorder(['second', 'first']);
  `);
  const second = env.execute('order-second', '2.0.0', `
    exports.main = () => tools.Chat.reorder(['third']);
  `);
  assert.deepEqual(writes.map(({ callId, field, ids, value }) => [callId, field, ids, value]), [
    ['order-first', 'order', ['second', 'first'], null],
    ['order-second', 'order', ['third'], null],
  ]);
  // 按相反顺序送回回执，确认并行调用不会借用另一调用的结果。
  env.sandbox[writes[1].callback]('', false);
  assert.equal(await second, '');
  env.sandbox[writes[0].callback]('', false);
  assert.equal(await first, '');
  for (const version of ['1.0.0', '1.0.1', '1.1.0']) {
    assert.deepEqual(await env.execute('order-legacy-' + version, version, `
      exports.main = () => [typeof Tools.Chat.reorder, typeof tools];
    `), ['undefined', 'undefined']);
    const pending = env.execute('create-legacy-' + version, version, `
      exports.main = () => Tools.Chat.createNew('分组', false, 'card-id');
    `);
    const call = env.calls.at(-1);
    assert.equal(call.name, 'create_new_chat');
    assert.deepEqual(call.params, { group: '分组', set_as_current_chat: 'false', character_card_id: 'card-id' });
    env.complete(call, { chatId: 'created', createdAt: 123 });
    assert.deepEqual(await pending, { chatId: 'created', createdAt: 123 });
  }
});

test('v2 聊天排序拒绝无效 ID 数组，并传播宿主的重复与缺失 ID 错误', async () => {
  const writes = [];
  const env = runtime({
    updateToolPkgChatMetadataForCall(callId, callback, field, ids, value) {
      writes.push({ callId, callback, field, ids: JSON.parse(ids), value: JSON.parse(value) });
    },
  });
  const invalid = ['undefined', 'null', "'one'", '[]', "['']", "['   ']", "['one', 1]"];
  for (const [index, value] of invalid.entries()) {
    await assert.rejects(env.execute('order-invalid-' + index, '2.0.0', `
      exports.main = () => Tools.Chat.reorder(${value});
    `), /nonempty array of chat IDs/);
  }
  assert.equal(writes.length, 0);
  for (const [index, ids, error] of [
    [0, ['one', 'one'], 'Duplicate chat id in order: one'],
    [1, ['one', 'missing'], 'Chat does not exist: missing'],
    [2, ['child'], 'Subagent conversations cannot be reordered'],
  ]) {
    const pending = env.execute('order-rejected-' + index, '2.0.0', `
      exports.main = () => Tools.Chat.reorder(${JSON.stringify(ids)});
    `);
    env.sandbox[writes[index].callback](error, true);
    await assert.rejects(pending, (failure) => failure.message.includes(error));
  }
});

test('v1 browserRunCode 仍按既有工具契约传递并返回宿主文本', async () => {
  const env = runtime();
  const code = 'async (page) => await page.title()';
  const pending = env.execute('legacy-browser-code', '1.0.1', `
    exports.main = () => Tools.Net.browserRunCode({ code: ${JSON.stringify(code)} });
  `);
  assert.equal(env.calls[0].name, 'browser_run_code');
  assert.deepEqual(env.calls[0].params, { code });
  const text = 'Result: "Example"\nPage: Example';
  env.complete(env.calls[0], text);
  assert.equal(await pending, text);
});

test('v2 查询当前 TTS 配置 ID 使用语音设置工具的只读投影', async () => {
  const env = runtime();
  const current = env.execute('tts-current', '2.0.0', `
    exports.main = async () => {
      const result = await tools.Tts.getCurrentConfigId();
      return { result, text: String(result), alias: tools.Tts === Tools.Tts };
    };
  `);
  const legacy = env.execute('tts-legacy', '1.0.1', `
    exports.main = () => Tools.SoftwareSettings.getSpeechServicesConfig();
  `);
  assert.deepEqual(env.calls.map(({ callId, name, params }) => [callId, name, params]), [
    ['tts-current', 'get_speech_services_config', { current_tts_config_id_only: 'true' }],
    ['tts-legacy', 'get_speech_services_config', {}],
  ]);
  env.complete(env.calls[1], { ttsServiceType: 'ANDROID', sttServiceType: 'ANDROID' });
  assert.deepEqual(await legacy, { ttsServiceType: 'ANDROID', sttServiceType: 'ANDROID' });
  env.complete(env.calls[0], { configId: 'speech-profile-1' });
  assert.deepEqual(await current, {
    result: { configId: 'speech-profile-1' }, text: 'speech-profile-1', alias: true,
  });

  const missing = env.execute('tts-missing', '2.0.0', 'exports.main = () => Tools.Tts.getCurrentConfigId();');
  env.complete(env.calls.at(-1), 'Failed to read current TTS configuration ID', true);
  await assert.rejects(missing, /Failed to read current TTS configuration ID/);
});


test('v2 登记阶段保留页面默认导出，v1 和普通页面加载保持原有语义', async () => {
  const env = runtime();
  const modulePath = 'dist/ui/settings.ui.js';
  const source = `exports.main = () => {
    const screen = require('./ui/settings.ui.js');
    return [typeof screen, typeof screen.default,
      screen.default?.__operit_toolpkg_module_path ?? screen.__operit_toolpkg_module_path];
  };`;
  const registration = { params: { __operit_registration_mode: true } };
  env.modules.set(modulePath, `throw new Error('登记时不能执行 UI 模块');`);
  assert.deepEqual(await env.execute('v2-registration', '2.0.0', source, registration),
    ['function', 'function', modulePath]);
  assert.deepEqual(await env.execute('v1-registration', '1.0.1', source, registration),
    ['function', 'undefined', modulePath]);
  await assert.rejects(env.execute('v2-runtime', '2.0.0', source), /登记时不能执行 UI 模块/);
});

test('二代本机数据目录解析当前插件，并沿用 Kong 已有目录', async () => {
  const targets = [];
  const env = runtime({ getPluginConfigDir(id) { targets.push(id); return '/local/plugins/' + id; } });
  const source = `exports.main = () => ToolPkg.getLocalDataDir('another.plugin');`;
  const options = { packageId: 'example.operit2' };
  assert.equal(await env.execute('register', '2.0.0', source, {
    ...options, params: { __operit_registration_mode: true },
  }), '/local/plugins/example.operit2');
  assert.equal(await env.execute('runtime', '2.0.0', source, options), '/local/plugins/example.operit2');
  await assert.rejects(env.execute('legacy', '1.0.1', source, options), /requires ToolPkg API 2\.0\.0/);
  assert.deepEqual(targets, ['example.operit2', 'example.operit2']);
});

function composeRuntime(nativeOverrides) {
  const env = runtime(nativeOverrides);
  env.evaluate(script('JsComposeDslBridge.kt', 'buildComposeDslContextBridgeDefinition'));
  const wrap = (source) => script('JsComposeDslRuntimeScript.kt', 'buildComposeDslRuntimeWrappedScript')
    .replace('$script', () => source);
  return { env, wrap };
}

test('二代页面按键记录 effect，依赖改变、分支退出和上下文销毁时清理', async () => {
  const { env, wrap } = composeRuntime();
  const source = wrap(`
    const events = [];
    let dependency = { value: 1 };
    let enabled = true;
    exports.default = (ctx) => {
      if (enabled) ctx.useEffect('effect', () => {
        events.push('安装');
        return () => events.push('清理');
      }, [dependency]);
      return ctx.UI.Box({
        onChange: () => { dependency = { value: 1 }; },
        onClose: () => { enabled = false; },
        onOpen: () => { enabled = true; },
        events: events.slice(),
      });
    };
  `);
  const rendered = await env.execute('render', '2.0.0', source, { functionName: '__operit_render_compose_dsl' });
  assert.deepEqual(rendered.tree.props.events, ['安装']);
  const rerender = await env.execute('rerender', '2.0.0', '', { functionName: '__operit_rerender_compose_dsl' });
  assert.deepEqual(rerender.tree.props.events, ['安装']);
  function dispatch(callId, action) {
    return env.execute(callId, '2.0.0', '', {
      functionName: '__operit_dispatch_compose_dsl_action', params: { __action_id: action.__actionId },
    });
  }
  const changed = await dispatch('change', rerender.tree.props.onChange);
  assert.deepEqual(changed.tree.props.events, ['安装', '清理', '安装']);
  await dispatch('hide', changed.tree.props.onClose);
  const afterCleanup = await env.execute('after-hide', '2.0.0', '', {
    functionName: '__operit_rerender_compose_dsl',
  });
  assert.deepEqual(afterCleanup.tree.props.events, ['安装', '清理', '安装', '清理']);
  const shown = await dispatch('show', afterCleanup.tree.props.onOpen);
  assert.deepEqual(shown.tree.props.events, ['安装', '清理', '安装', '清理', '安装']);
  const events = env.evaluate(`JSON.stringify((function() {
    const bundle = globalThis.__operit_compose_bundle;
    const entry = globalThis.__operit_compose_entry;
    bundle.dispose();
    bundle.dispose();
    return entry({ UI: { Box: (props) => props.events }, useEffect: () => {} });
  })())`);
  assert.deepEqual(JSON.parse(events), ['安装', '清理', '安装', '清理', '安装', '清理']);
});

test('二代设置页读取当前主题并接收变更，旧页面的修饰器链语义保持一致', async () => {
  const { env, wrap } = composeRuntime();
  const source = wrap(`
    let deliveries = 0;
    exports.default = (ctx) => {
      ctx.useEffect('hostTheme', () => ctx.Modifier.subscribe(() => { deliveries++; }), []);
      const snapshot = ctx.Modifier.getCurrent();
      return ctx.UI.Box({ brightness: snapshot.brightness, isDark: snapshot.isDark,
        immutable: Object.isFrozen(snapshot.colors), deliveries, modifier: ctx.Modifier.padding(6) });
    };
  `);
  const theme = (brightness, color) => ({ __operit_compose_host_theme: { brightness, colors: { surface: color } } });
  const light = await env.execute('light', '2.0.0', source, {
    functionName: '__operit_render_compose_dsl', params: theme('light', '#ffffffff'),
  });
  assert.equal(light.tree.props.isDark, false);
  assert.equal(light.tree.props.immutable, true);
  assert.equal(light.tree.props.deliveries, 0);
  function rerender(callId, params) {
    return env.execute(callId, '2.0.0', '', { functionName: '__operit_rerender_compose_dsl', params });
  }
  const dark = await rerender('dark', theme('dark', '#000000ff'));
  assert.equal(dark.tree.props.isDark, true);
  assert.equal(dark.tree.props.brightness, 'dark');
  assert.equal(dark.tree.props.deliveries, 1);
  assert.equal((await rerender('dark-again', theme('dark', '#000000ff'))).tree.props.deliveries, 1);
  assert.equal((await rerender('light-again', theme('light', '#ffffffff'))).tree.props.deliveries, 2);
  const legacy = await env.execute('legacy', '1.0.1', wrap(`exports.default = (ctx) =>
    ctx.UI.Box({ hook: typeof ctx.useEffect, modifier: ctx.Modifier.padding(6) });`),
  { functionName: '__operit_render_compose_dsl' });
  assert.equal(legacy.tree.props.hook, 'undefined');
  assert.deepEqual(legacy.tree.props.modifier, light.tree.props.modifier);
});

test('二代页面的延迟 IPC 保留 UI 身份，并通知宿主重绘', async () => {
  const requests = [];
  let invalidations = 0;
  const { env, wrap } = composeRuntime({
    invokeToolPkgIpcAsync(callback, owner, caller, target, kind, channel, payload) {
      requests.push({ callback, route: [owner, caller, target, kind, channel], payload: JSON.parse(payload) });
    },
    requestComposeDslTreeRerender() { invalidations++; },
    sendCallIntermediateResult() {},
  });
  const owner = 'example.operit2';
  const key = 'toolpkg_compose_dsl:example.operit2:settings:replay';
  const params = { __operit_toolpkg_runtime_kind: 'ui', __operit_compose_execution_context_key: key };
  const source = wrap(`
    exports.default = (ctx) => {
      const [value, setValue] = ctx.useState('value', '开始');
      const [count, setCount] = ctx.useState('count', 0);
      globalThis.updateAfterDispose = () => setValue('离页');
      return ctx.UI.Button({ text: value, count, onClick: () => {
        ToolPkg.ipc.call('config').then((config) => ToolPkg.ipc.call('status', config)).then((status) => {
          setValue(status);
          setCount(1);
        });
      } });
    };
  `);
  function execute(callId, functionName, input = '', extra = {}) {
    return env.execute(callId, '2.0.0', input, { packageId: owner, functionName, params: { ...params, ...extra } });
  }
  const rendered = await execute('render', '__operit_render_compose_dsl', source);
  await execute('click', '__operit_dispatch_compose_dsl_action', '', { __action_id: rendered.tree.props.onClick.__actionId });
  assert.equal(env.evaluate('globalThis.__operitCurrentCallId'), '');
  assert.equal(invalidations, 0);
  const [config] = requests;
  assert.deepEqual(config.payload, null);
  assert.deepEqual(config.route, [owner, key, '', '', 'config']);
  const deliver = (request, value) => env.sandbox[request.callback](JSON.stringify({ success: true, value }), false);
  const drain = () => new Promise((resolve) => setImmediate(resolve));
  deliver(config, { value: 42 });
  await drain();
  assert.equal(requests.length, 2);
  assert.deepEqual(requests[1].route, [owner, key, '', '', 'status']);
  assert.deepEqual(requests[1].payload, { value: 42 });
  deliver(requests[1], '完成');
  await drain();
  assert.equal(invalidations, 1);
  const result = await execute('invalidate', '__operit_rerender_compose_dsl');
  assert.equal(result.tree.props.text, '完成');
  assert.equal(result.tree.props.count, 1);
  env.evaluate('globalThis.__operit_compose_bundle.dispose(); globalThis.updateAfterDispose();');
  await drain();
  assert.equal(invalidations, 1);
});

test('旧版页面的延迟状态更新沿用原有宿主绘制时序', async () => {
  let invalidations = 0;
  const { env, wrap } = composeRuntime({ requestComposeDslTreeRerender() { invalidations++; } });
  const rendered = await env.execute('legacy', '1.0.1', wrap(`
    exports.default = (ctx) => {
      const [value, setValue] = ctx.useState('value', 0);
      globalThis.update = () => setValue(1);
      return ctx.UI.Text({ text: value });
    };
  `), { functionName: '__operit_render_compose_dsl' });
  assert.equal(rendered.tree.props.text, 0);
  env.evaluate('globalThis.update()');
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(invalidations, 0);
});
