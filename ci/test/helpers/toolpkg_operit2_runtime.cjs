'use strict';

const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const sourceRoot = path.resolve(__dirname,
  '../../../app/src/main/java/com/ai/assistance/operit/core/tools/javascript');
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

function runtime(nativeOverrides = {}) {
  const calls = [];
  const finish = new Map();
  const modules = new Map();
  const sandbox = vm.createContext({
    NativeInterface: {
      callToolAsync(callback, type, name, params) {
        this.callToolAsyncForCall(sandbox.__operitCurrentCallId, callback, type, name, params);
      },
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
      ...nativeOverrides,
    },
  });
  const evaluate = (source) => vm.runInContext(source, sandbox);
  const init = 'JsInitRuntimeScriptBuilder.kt';
  evaluate(script(init, 'buildRuntimeExposeScript'));
  evaluate(script(init, 'buildRuntimeCallRegistryScript'));
  evaluate(script(init, 'buildRuntimeToolCallScript'));
  evaluate(script('JsToolPkgApiRuntime.kt', 'buildToolPkgApiRuntimeScript'));
  const tools = script('JsTools.kt', 'getJsToolsDefinition');
  evaluate(tools);
  evaluate(script('JsToolPkgRegistration.kt', 'buildToolPkgRegistrationBridgeScript'));
  evaluate(script('JsOperit2Tools.kt', 'getJsOperit2ToolsDefinition'));
  const bridge = 'JsExecutionScriptBuilder.kt';
  evaluate(script(bridge, 'buildExecutionRuntimeBridgeScript')
    .replaceAll('$TOOLPKG_EXECUTION_ENTRY_FUNCTION', entry)
    .replace('$preludeSource', () => JSON.stringify(script(bridge, 'buildExecutionPreludeSource'))));

  function execute(callId, apiVersion, source, {
    functionName = 'main', packageId = 'example.operit2', modulePath = 'dist/main.js', params = {},
  } = {}) {
    return new Promise((resolve, reject) => {
      finish.set(callId, { resolve, reject });
      sandbox[entry](callId, {
        ...params,
        __operit_ui_package_name: packageId,
        __operit_script_screen: modulePath,
      }, source, functionName, null, null, { apiVersion });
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


module.exports = { runtime, script };
