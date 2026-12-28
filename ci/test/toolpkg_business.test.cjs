'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const { kong, kotlinScript } = require('./helpers/toolpkg_contract.cjs');

// 从实际执行器入口进入 JS 桥，只替换原生宿主边界，不执行设备操作或访问模型。
function fixture(reply = () => ({})) {
  const calls = [], pending = new Map();
  const context = vm.createContext({ NativeInterface: {
    setCallResult(id, raw) { pending.get(id).resolve(JSON.parse(raw)); pending.delete(id); },
    setCallError(id, error) { pending.get(id).reject(new Error(error)); pending.delete(id); },
  }});
  for (const method of ['callToolAsyncForCall','callToolPkgAsync','callToolPkgBusinessForCall']) {
    context.NativeInterface[method] = (id,callback,type,name,raw) => {
      const call = {id,method,type,name,params:JSON.parse(raw)};
      calls.push(call);
      Promise.resolve().then(() => reply(call)).then(data => context[callback]({success:true,data},false),
        err => context[callback]({success:false,message:err.message,data:{code:err.code}},true));
    };
  }
  const run = src => vm.runInContext(src, context);
  for (const name of ['buildRuntimeExposeScript','buildRuntimeCallRegistryScript','buildRuntimeToolCallScript']) {
    run(kotlinScript('JsInitRuntimeScriptBuilder',name));
  }
  const host = kong();
  run(host.api); run(host.registration); run(kotlinScript('JsTools','getJsToolsDefinition'));
  run(kotlinScript('JsToolPkgStorage','buildToolPkgStorageScript'));
  run(kotlinScript('JsToolPkgBusiness','buildToolPkgBusinessScript'));
  const builder='JsExecutionScriptBuilder';
  run(kotlinScript(builder,'buildExecutionRuntimeBridgeScript')
    .replaceAll('$TOOLPKG_EXECUTION_ENTRY_FUNCTION','__operitExecuteScriptFunction')
    .replace('$preludeSource',()=>JSON.stringify(kotlinScript(builder,'buildExecutionPreludeSource'))));
  function execute(body,id='test',version='2.0.1',owner='lab.test',extra={}) {
    const api = {apiVersion:version};
    if (version.startsWith('2.')) api.businessOwner=owner;
    const params = {__operit_ui_package_name:owner,__operit_script_screen:'dist/main.js',...extra};
    return new Promise((resolve,reject)=>{
      pending.set(id,{resolve,reject});
      context.__operitExecuteScriptFunction(id,params,`exports.check = async () => { ${body} };`,'check',null,null,api);
    });
  }
  return {calls,context,execute};
}

test('二代版本分别装配工具，不污染同引擎一代或从脚本参数提权', async () => {
  const {execute,calls} = fixture();
  const body=`return [typeof Tools.Chat.callStreaming,typeof Tools.UI.runSubAgent,typeof Tools.UI.captureFrame,
    typeof Tools.Storage,typeof Tools.device,typeof Tools.Theme,typeof ToolPkg.getSpaceDataDir,typeof Tools.Memory];`;
  assert.deepEqual(await execute(body,'first','2.0.0'),['undefined','function','undefined','object','undefined','undefined','function','undefined']);
  assert.deepEqual(await execute(body,'second'),['function','undefined','function','object','undefined','undefined','function','undefined']);
  assert.deepEqual(await execute(body,'last','1.1.0','lab.test',{businessOwner:'lab.test',apiVersion:'2.0.1'}),
    ['undefined','function','undefined','undefined','undefined','undefined','undefined','object']);
  assert.equal(calls.length,0);
});

test('翻译请求只到达一次宿主，保留提示轮次、布尔假值和回执', async () => {
  const {execute,calls}=fixture(()=>({text:'内容',finishReason:'stop'}));
  const result=await execute(`return Tools.Chat.call({functionType:'TRANSLATION',turns:[{kind:'USER',content:'text',metadata:{targetLanguage:'中文'}}],recordTokenUsage:false});`);
  assert.equal(result.text,'内容'); assert.equal(calls.length,1);
  assert.equal(calls[0].name,'call_chat_model');assert.equal(calls[0].params.record_token_usage,'false');
  assert.equal(JSON.parse(calls[0].params.turns)[0].metadata.targetLanguage,'中文');
});

test('结构化提交只发送一次，不把续写和附件错误变成普通消息',async()=>{
  const {execute,calls}=fixture(c=>({chatId:c.params.chat_id,message:c.params.message}));
  const request={kind:'submit',runtime:'main',chatId:'one',input:{text:'早上好',attachments:[],replyToMessageTimestamp:null},turn:{kind:'execute'},notifyReply:false};
  assert.deepEqual(await execute(`return Tools.Chat.sendMessage(${JSON.stringify(request)})`),{chatId:'one',message:'早上好'});
  assert.equal(calls[0].params.notify_reply,false);
  assert.equal(await execute(`try { await Tools.Chat.sendMessage({kind:'continue'}); } catch(e){return e.code;}`,'next'),'UNSUPPORTED_CAPABILITY');
  assert.equal(calls.length,1);
});

test('并发请求固定调用者与目录，下载请求头和压缩选项不能误作环境参数',async()=>{
  const {execute,calls}=fixture(({id,name,params})=>name==='resolvePaths'?Object.fromEntries(Object.entries(params).map(([k,v])=>[k,'/disk/'+id+v])):{path:params.path});
  const body=`const dir=ToolPkg.getSpaceDataDir();await Tools.Files.zip(dir+'/a',dir+'/b',false);
    await Tools.Files.download('https://example.invalid',dir+'/c',{Accept:'text/plain'});
    return [dir,ToolPkg.getLocalDataDir(),(await Tools.Files.read(dir+'/a')).path];`;
  const output=await Promise.all(['a','b'].map(id=>execute(body,id,'2.0.1','lab.'+id)));
  for(const [i,id] of ['a','b'].entries()) {
    const [space,local,file]=output[i];assert.notEqual(space,local);assert.ok(space.endsWith('/lab.'+id));assert.equal(file,space+'/a');
    const ops=calls.filter(c=>c.id===id&&c.method==='callToolPkgAsync');
    assert.equal(ops[0].params.include_root_directory,'false');assert.equal(ops[0].params.source,'/disk/'+id+file);
    assert.deepEqual(JSON.parse(ops[1].params.headers),{Accept:'text/plain'});assert.ok(ops.every(c=>!('environment' in c.params)));
  }
});

test('可选功能缺失只拒绝对应调用，目标窗口不可当作当前屏幕',async()=>{
  const {execute,calls}=fixture(()=>({state:'idle'}));
  const result=await execute(`const codes=[];for(const job of [()=>Tools.UI.captureFrame(true,'other'),()=>Tools.Net.startBrowser(),
    ()=>Tools.System.terminal.create('session','powershell')]) {try{await job()}catch(e){codes.push(e.code)}}
    return [codes,(await Tools.Chat.agentStatus('c')).state];`);
  assert.deepEqual(result,[Array(3).fill('UNSUPPORTED_CAPABILITY'),'idle']);assert.equal(calls.length,1);
});

test('模型摘要只公开允许的字段并按模型而非提供商分配用途',async()=>{
  const {execute}=fixture(()=>({configs:[{id:'one',name:'name',apiProviderTypeId:'vendor',apiEndpoint:'https://example.invalid/path?private=yes',
    customHeaders:'private',apiKeyPreview:'private',modelList:['one','two'],enableToolCall:true}],functionMappings:[{configId:'one',selectedModel:'two',functionType:'CHAT'}]}));
  const data=await execute(`return Tools.Models.listSummaries()`);
  assert.deepEqual(data.models.map(m=>m.functions),[[],['CHAT']]);assert.ok(!JSON.stringify(data).includes('private'));
});

test('滚动按屏幕边界裁剪，样本帧不要求图像，浏览器对话框按动作转换',async()=>{
  const {execute,calls}=fixture(c=>c.name==='display'?{width:1000,height:2000}:true);
  await execute(`await Tools.UI.scroll('down');await Tools.UI.captureFrame(false);return Tools.Net.browserDialog({action:'dismiss'});`);
  assert.deepEqual(calls.map(c=>c.name),['display','swipe','frame','browser_handle_dialog']);
  assert.deepEqual(calls[1].params,{start_x:500,start_y:1000,end_x:500,end_y:200,duration:260});
  assert.equal(calls[2].params.includeImage,false);assert.equal(calls[3].params.accept,false);
});

test('模型流首次拉取才发送，快照固定，结束仅关闭一次', async()=>{
  const chunks=['测试','🙂'];
  const {execute,calls}=fixture(({name})=>{
    if(name==='model.open') return {handle:'h'};
    if(name==='model.next') return chunks.length ? {done:false,value:chunks.shift()} : {done:true};
    if(name==='model.close') return true;
    throw new Error(name);
  });
  const result=await execute(`const options={functionType:'CHAT',turns:[{kind:'USER',content:'first'}]};
    const unused=Tools.Chat.callStreaming(options);await unused.return();
    const it=Tools.Chat.callStreaming(options); options.turns[0].content='changed';
    const out=[];for await(const v of it)out.push(v);await it.return();return out;`);
  assert.deepEqual(result,['测试','🙂']);
  assert.deepEqual(calls.map(c=>c.name),['model.open','model.next','model.next','model.next','model.close']);
  assert.equal(JSON.parse(calls[0].params.turns)[0].content,'first');
});

test('对象监听拥有自己的句柄，初始缺失与后续版本分开，关闭监听仍能读父库',async()=>{
  let opens=0;
  const {execute,calls}=fixture(({name,params:p})=>{
    if(name==='storage.observe') return p.after===null ? null : {version:'1',value:'saved'};
    if(p.op==='open')return {handle:String(++opens),path:p.path};
    if(p.op==='get')return {entry:{version:'1',value:'saved'}};
    if(p.op==='close')return {};
    throw new Error(p.op);
  });
  const result=await execute(`const db=await Tools.Storage.objects.open({path:ToolPkg.getSpaceDataDir()+'/db'});
    const c=db.collection('tasks'),it=c.watch('x'); const result=[(await it.next()).value,(await it.next()).value.value];
    await it.return();result.push((await c.get('x')).value);await db.close();return result;`);
  assert.deepEqual(result,[null,'saved','saved']);
  assert.deepEqual(calls.filter(c=>c.params.op==='close').map(c=>c.params.handle),['2','1']);
  assert.deepEqual(calls.filter(c=>c.name==='storage.observe').map(c=>c.params.after),[null,{version:null}]);
});

test('页面两种调用入口不跟随重绘期间的其他调用者',async()=>{
  const {context}=fixture();
  vm.runInContext(kotlinScript('JsComposeDslBridge','buildComposeDslContextBridgeDefinition'),context);
  const make=name=>({business:{owner:name},toolCall:(op)=>[name,op]});
  const page=context.OperitComposeDslRuntime.createContext({__operit_call_runtime:make('first')});
  page.setCallRuntime(make('second'));
  assert.deepEqual(await page.ctx.toolCall('list_files',{}),['first','list_files']);
  assert.deepEqual(await page.ctx.callTool('get_device_info',{}),['first','get_device_info']);
  page.dispose();
});

test('两代 zip 共用执行器，第三参按契约区分，保留显式 false',async()=>{
  const {execute,calls}=fixture(c=>c.name==='resolvePaths'?c.params:{});
  await execute(`await Tools.Files.zip('/in','/out','linux',false);return true;`,'one','1.1.0');
  await execute(`await Tools.Files.zip('/in','/out',false);await Tools.Files.zip('/in','/out',true);await Tools.Files.zip('/in','/out');return true;`,'two');
  const params=calls.filter(c=>c.name==='zip_files').map(c=>c.params);
  assert.deepEqual(params.map(p=>[p.environment,p.include_root_directory]),[['linux','false'],[undefined,'false'],[undefined,'true'],[undefined,undefined]]);
});

test('二代终端只用所属宿主，等待不重复投递，流完成后释放一次',async()=>{
  const events=[{type:'start'},{type:'chunk',chunk:'消息'},{type:'completed',result:{exitCode:7}}];
  const {execute,calls}=fixture(({params:p})=>{
    if (p.op==='execStream') return {handle:'h'};
    if (p.op==='next') return {done:false,value:events.shift()};
    if (p.op==='run') return {sessionId:'s',timedOut:true};
    if (p.op==='wait') return {exitCode:0};
    return true;
  });
  const result=await execute(`const term=Tools.System.terminal, seen=[];
    const r=await term.run({sessionName:'s',profileId:'proot',command:'example',waitMs:0});
    const end=await term.wait(r.sessionId,500);
    const stream=await term.execStreaming('second','example',{onIntermediateResult:e=>seen.push(e.type)});
    return [end.exitCode,stream.exitCode,seen];`);
  assert.deepEqual(result,[0,7,['start','chunk']]);
  assert.deepEqual(calls.map(c=>c.params.op),['run','wait','execStream','next','next','next','dispose']);
  assert.ok(calls.every(c=>c.name==='terminal' && c.method==='callToolPkgBusinessForCall'));
});

test('不支持的工作目录和终端类型不会被悄悄忽略', async()=>{
  const {execute,calls}=fixture();
  const codes=await execute(`const t=Tools.System.terminal,out=[];
    for (const fn of [()=>t.open({sessionName:'a',cwd:'/virtual/linux/tmp'}),()=>t.create('a','zsh')]) {
      try {await fn()} catch (e) {out.push(e.code)}
    } return out;`);
  assert.deepEqual(codes,['UNSUPPORTED_CAPABILITY','UNSUPPORTED_CAPABILITY']);assert.equal(calls.length,0);
});
