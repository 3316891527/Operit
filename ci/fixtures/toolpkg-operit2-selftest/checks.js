/* METADATA
{
  "api_version": "2.0.0",
  "name": "operit2_compat_checks",
  "display_name": {"zh": "Operit2 兼容检查", "en": "Operit2 Compatibility Checks"},
  "description": {"zh": "通过合成数据检查已接入的 Operit2 接口。", "en": "Exercise adapted Operit2 APIs with synthetic data."},
  "tools": [
    {
      "name": "run_checks",
      "description": {"zh": "运行回归并返回每项结果。可指定回环测试服务端口、检查浏览器和写入测试剪贴板。", "en": "Run compatibility checks with optional loopback fixture, browser, and clipboard checks."},
      "parameters": [
        {"name": "fixture_port", "type": "number", "required": false, "description": {"zh": "Android 本机回环测试服务端口。", "en": "Port of the fixture server on Android loopback."}},
        {"name": "browser", "type": "boolean", "required": false, "description": {"zh": "在浏览器中打开测试页。需要回环服务。", "en": "Open the fixture page in the browser. Requires the loopback server."}},
        {"name": "clipboard", "type": "boolean", "required": false, "description": {"zh": "用固定测试文本覆盖系统剪贴板。", "en": "Replace the system clipboard with a fixed test string."}}
      ]
    }
  ]
}*/
'use strict';

const TEXT = 'compat-first\ncompat-second';
const CLIPBOARD_TEXT = 'Operit2 API self-test';
const PNG = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGMQVDL+DwACFAFmBODefwAAAABJRU5ErkJggg==';

const API = {
  Files: 'read readPart readBinary list exists info write writeBinary zip mkdir deleteFile copy move unzip download apply create edit find grep open share',
  Net: 'http httpGet httpPost visit uploadFile browserFileUpload browserNavigate browserNavigateBack browserClose browserCloseAll browserDialog browserClick browserConsoleMessages browserDrag browserEvaluate browserFillForm browserHover browserNetworkRequests browserPressKey browserResize browserSelectOption browserSnapshot browserTabs browserTakeScreenshot browserType browserWaitFor',
  System: 'getAppUsageTime getDeviceInfo getLocation getNotifications getSetting listApps sendNotification setSetting sleep startApp stopApp toast uninstallApp usePackage installApp setClipboardText',
  'System.music': 'play pause resume stop seek setVolume status',
  'System.terminal': 'close input',
  UI: 'longPress pressKey setText swipe tap clickElement',
  Chat: 'startService listAll listChats findChat switchTo updateTitle deleteChat getMessages getMessagesRange updatePinned updateLocked updateGroup reorder',
  Media: 'register registerFromPath',
  Tts: 'getCurrentConfigId',
};

function expect(condition, message) {
  if (!condition) throw new Error(message);
}

async function expectRejected(action, pattern) {
  try {
    await action();
  } catch (error) {
    expect(pattern.test(String(error)), '错误信息不符合预期');
    return;
  }
  throw new Error('调用应拒绝此参数');
}

function assertMedia(value) {
  expect(typeof value.id === 'string' && value.id.length > 0, '媒体回执缺少 ID');
  expect(/^image\//.test(value.mimeType), '媒体回执 MIME 类型不匹配');
  expect(typeof value.link === 'string' && value.link.includes(value.id), '媒体回执缺少对应链接');
  expect(value.width === 1 && value.height === 1, '图片尺寸不匹配');
}

async function runChecks(params = {}) {
  const checks = [];
  async function check(id, action) {
    try {
      await action();
      checks.push({ id, status: 'pass' });
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      checks.push({ id, status: 'fail', message: message.slice(0, 300) });
    }
  }
  function skip(id, reason) {
    checks.push({ id, status: 'skip', reason });
  }

  for (const [namespace, names] of Object.entries(API)) {
    await check(`api.${namespace}`, () => {
      const primary = namespace.split('.').reduce((value, name) => value?.[name], Tools);
      const alias = namespace.split('.').reduce((value, name) => value?.[name], tools);
      const missing = names.split(' ').filter(name => typeof primary?.[name] !== 'function' || typeof alias?.[name] !== 'function');
      expect(missing.length === 0, `缺少公开方法 ${missing.join(', ')}`);
    });
  }
  await check('crypto.binary', async () => {
    const binary = CryptoJS.binary;
    expect(/^[0-9a-f]{16}$/.test(await binary.randomHex(8)), '随机字节的十六进制格式不匹配');
    expect(await binary.md5('YWJj') === '900150983cd24fb0d6963f7d28e17f72', 'MD5 向量不匹配');
    const key = '00112233445566778899aabbccddeeff';
    const encrypted = await binary.encryptAesEcb('AAH/', key);
    expect(encrypted !== 'AAH/' && await binary.decryptAesEcb(encrypted, key) === 'AAH/', 'AES 字节往返失败');
  });
  await check('files.reject_non_android_root', () =>
    expectRejected(() => Tools.Files.read('/workspace/operit-selftest.txt'), /Unsupported Operit2 file-system path/));
  await check('media.reject_invalid_type', () =>
    expectRejected(() => Tools.Media.register({ type: 'invalid', base64: PNG }), /Media type/));
  await check('system.clipboard.reject_empty', () =>
    expectRejected(() => Tools.System.setClipboardText(''), /Must provide text/));
  if (params.clipboard === true) {
    await check('system.clipboard.write', async () => {
      expect(typeof await Tools.System.setClipboardText(CLIPBOARD_TEXT) === 'string', '剪贴板确认文本缺失');
    });
  } else {
    skip('system.clipboard.write', 'clipboard=true 时写入固定测试文本');
  }
  await check('chat.list', async () => {
    const result = await Tools.Chat.listAll();
    expect(result !== null && typeof result === 'object', '聊天列表回执形状不匹配');
  });
  await check('chat.metadata.reject_invalid', async () => {
    await expectRejected(() => Tools.Chat.reorder([]), /nonempty array/);
    await expectRejected(() => Tools.Chat.updatePinned('', true), /chat ID/);
    await expectRejected(() => Tools.Chat.updateLocked('', true), /chat ID/);
    await expectRejected(() => Tools.Chat.updateGroup([], null), /chat IDs/);
  });
  await check('tts.current_config', async () => {
    const result = await Tools.Tts.getCurrentConfigId();
    expect(typeof result.configId === 'string' && result.configId.trim().length > 0, '当前 TTS 配置 ID 缺失');
  });
  await check('media.inline', async () => assertMedia(await Tools.Media.register({ type: 'image', base64: PNG })));

  const fileChecks = ['files.text', 'files.mutation', 'files.search', 'files.archive', 'media.path'];
  let dir;
  await check('files.scratch', async () => {
    const base = ToolPkg.getConfigDir().replace(/\/+$/, '');
    const path = `${base}/selftest-${Date.now()}-${Math.random().toString(36).slice(2)}`;
    await Tools.Files.mkdir(path, true);
    dir = path;
  });
  if (dir === undefined) {
    for (const id of fileChecks) skip(id, '临时目录创建失败');
  } else {
    const text = `${dir}/fixture.txt`;
    const image = `${dir}/pixel.png`;
    try {
      await check('files.text', async () => {
        const result = await Tools.Files.write(text, 'compat-first');
        expect(result.operation?.successful === true && result.aiDiffInstructions === '', '写入回执结构不匹配');
        await Tools.Files.write(text, '\ncompat-second', true);
        expect((await tools.Files.read(text)).content === TEXT, '文本追加或回读不匹配');
        const part = await Tools.Files.readPart(text, 2, 2);
        expect(part.content.trim() === '2| compat-second' && part.totalLines === 2, '分段内容或行号不匹配');
        expect((await Tools.Files.info(text)).size === TEXT.length, '文件大小不匹配');
      });
      await check('files.mutation', async () => {
        const created = `${dir}/new.txt`;
        const copy = `${dir}/copy.txt`;
        const moved = `${dir}/moved.txt`;
        await Tools.Files.create(created, 'draft');
        await Tools.Files.edit(created, 'draft', 'edited');
        await Tools.Files.apply(created, 'replace', 'edited', 'finished');
        await Tools.Files.copy(created, copy, false);
        await Tools.Files.move(copy, moved);
        expect((await Tools.Files.read(moved)).content === 'finished', '修改、复制或移动后的内容不匹配');
        expect((await Tools.Files.exists(copy)).exists === false, '移动后原路径仍存在');
        await Tools.Files.deleteFile(moved, false);
        expect((await Tools.Files.exists(moved)).exists === false, '删除后测试文件仍存在');
      });
      await check('files.search', async () => {
        expect(JSON.stringify(await Tools.Files.list(dir)).includes('fixture.txt'), '目录列表缺少样本');
        const files = await Tools.Files.find(dir, 'FIXTURE.TXT', { caseInsensitive: true, maxDepth: 1 });
        expect(JSON.stringify(files).includes('fixture.txt'), '文件模式或忽略大小写未生效');
        const matches = await Tools.Files.grep(dir, 'COMPAT-SECOND', { filePattern: '*.txt', caseInsensitive: true, maxResults: 1 });
        expect(JSON.stringify(matches).includes('compat-second'), '正则结果缺少样本行');
      });
      await check('files.archive', async () => {
        const source = `${dir}/source`;
        const zip = `${dir}/fixture.zip`;
        const target = `${dir}/unpacked`;
        await Tools.Files.mkdir(source, true);
        await Tools.Files.write(`${source}/inside.txt`, TEXT);
        await Tools.Files.zip(source, zip, false);
        await Tools.Files.unzip(zip, target);
        expect((await Tools.Files.read(`${target}/inside.txt`)).content === TEXT, '解压内容或目录层级不匹配');
      });
      await check('media.path', async () => {
        await Tools.Files.writeBinary(image, PNG);
        expect((await Tools.Files.readBinary(image)).contentBase64 === PNG, '二进制回读不匹配');
        assertMedia(await Tools.Media.registerFromPath({ type: 'image', path: image }));
      });
      const port = params.fixture_port;
      if (port === undefined || port === null || port === '') {
        for (const id of ['net.http', 'net.transfer', 'net.visit', 'net.browser']) skip(id, '需启动本机回环服务并提供 fixture_port');
      } else if (!/^\d+$/.test(String(port)) || !Number.isInteger(Number(port)) || Number(port) < 1024 || Number(port) > 65535) {
        await check('net.fixture_port', () => expect(false, '端口须为 1024 至 65535 的整数'));
      } else {
        const origin = `http://127.0.0.1:${Number(port)}`;
        await check('net.http', async () => {
          const ok = await Tools.Net.httpGet(`${origin}/ok`);
          expect(ok.statusCode === 200 && ok.content === 'operit2-ok' && ok.contentBase64 === 'b3Blcml0Mi1vaw==', 'GET 状态、正文或 Base64 不匹配');
          const post = await Tools.Net.httpPost(`${origin}/echo`, { text: '兼容' });
          expect(post.statusCode === 200 && post.content === '{"text":"兼容"}', 'HTTP POST 的 JSON 正文不匹配');
          const raw = await Tools.Net.http({ url: `${origin}/echo`, method: 'POST', headers: { 'Content-Type': 'text/plain; charset=utf-8' }, body: '兼容\nprobe' });
          expect(raw.statusCode === 200 && raw.content === '兼容\nprobe', '普通 HTTP 的文本正文不匹配');
          const missing = await Tools.Net.http({ url: `${origin}/missing`, method: 'GET' });
          expect(missing.statusCode === 404, 'HTTP 404 回执不匹配');
        });
        await check('net.transfer', async () => {
          const downloaded = `${dir}/downloaded.txt`;
          await Tools.Files.download(`${origin}/download`, downloaded, { 'X-Operit-Selftest': '1' });
          expect((await Tools.Files.read(downloaded)).content === 'operit2-ok', '下载正文或请求头不匹配');
          const response = await Tools.Net.uploadFile({ url: `${origin}/upload`, files: [{ field_name: 'fixture', file_path: text, file_name: 'fixture.txt', content_type: 'text/plain' }] });
          expect(response.statusCode === 200 && response.content === 'operit2-upload', 'multipart 文件或回执不匹配');
        });
        await check('net.visit', async () => {
          const first = await Tools.Net.visit(`${origin}/fixture.html`);
          expect(first.content.includes('Operit2 fixture') && first.links[0]?.url === `${origin}/linked.html`, '网页正文或链接不匹配');
          expect(typeof first.visitKey === 'string' && first.visitKey.length > 0, '网页回执缺少 visitKey');
          const linked = await Tools.Net.visit({ visit_key: first.visitKey, link_number: 1 });
          expect(linked.content.includes('Operit2 linked page'), '按链接编号读取失败');
        });
        if (params.browser === true) {
          await check('net.browser', async () => {
            await Tools.Net.browserNavigate(`${origin}/fixture.html`);
            const snapshot = await Tools.Net.browserSnapshot();
            expect(JSON.stringify(snapshot).includes('Operit2 fixture'), '浏览器快照缺少测试内容');
            await Tools.Net.browserDialog({ action: 'get' });
          });
        } else {
          skip('net.browser', 'browser=true 时打开并检查浏览器测试页');
        }
      }
    } finally {
      await check('files.cleanup', async () => {
        await Tools.Files.deleteFile(dir, true);
        expect((await Tools.Files.exists(dir)).exists === false, '临时目录仍存在');
      });
    }
  }
  const passed = checks.filter(item => item.status === 'pass').length;
  const failed = checks.filter(item => item.status === 'fail').length;
  const skipped = checks.length - passed - failed;
  // success 是宿主的调用状态字段，检查失败也要返回完整报告。
  return { allPassed: failed === 0, passed, failed, skipped, checks };
}

exports.run_checks = runChecks;