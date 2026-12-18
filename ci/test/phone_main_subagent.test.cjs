'use strict';

const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const load = file => fs.readFileSync(path.join(__dirname, '../..', file), 'utf8');
const script = load('app/src/main/assets/packages/automatic_ui_subagent.js');

test('内置主屏插件与示例保持同步', () => {
    assert.equal(script, load('plugins/examples/automatic_ui_subagent.js'));
});

async function invoke(run, mode = 'main_screen') {
    const calls = [];
    const results = [];
    const sandbox = {
        exports: {}, getState: () => mode, complete: out => results.push(out),
        Tools: {
            System: { listApps() { throw Error('主屏不应预先枚举应用'); } },
            UI: { async runSubAgent(...args) { calls.push(args); return run(); } },
        },
    };
    vm.runInNewContext(script, sandbox);
    const target = 'com.android.bbkcalculator';
    await sandbox.exports.run_subagent_main({ intent: '实际按键', target_app: target, max_steps: 12 });
    assert.deepEqual(calls, [['实际按键', 12, 'default', target]]);
    assert.equal(results.length, 1);
    return results[0];
}

test('系统应用包名直接传到主屏；虚拟屏设置不改变显式主屏请求', async () => {
    for (const mode of ['main_screen', 'virtual_display']) {
        const result = await invoke(() => ({ executionSuccess: true }), mode);
        assert.equal(result.success, true);
    }
});

test('原生未完成、数据缺失和字符串布尔值都不能变成成功', async () => {
    for (const executionSuccess of [false, undefined, 'true']) {
        const result = await invoke(() => ({ executionSuccess, executionError: '未验证读数' }));
        assert.equal(result.success, false);
        assert.equal(result.message, '未验证读数');
    }
    assert.equal((await invoke(() => null)).success, false);
});

test('原生桥接拒绝时保留原因及诊断数据，不再重复发起任务', async () => {
    const data = { executionSuccess: false, executionSteps: 2 };
    const result = await invoke(() => { throw { message: '窗口变化', data }; });
    assert.equal(result.success, false);
    assert.equal(result.message, '窗口变化');
    assert.equal(result.data, data);
});
