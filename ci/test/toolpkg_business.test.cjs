'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const { kong, kotlinScript } = require('./helpers/toolpkg_contract.cjs');

// 从实际执行器入口进入 JS 桥，只替换原生宿主边界，不执行设备操作或访问模型。
function fixture(reply = () => ({})) {
  const calls = [], pending = new Map();
  const context = vm.createContext({ setTimeout, clearTimeout, NativeInterface: {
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
  run(kotlinScript('JsToolPkgGlobals','buildToolPkgGlobalsScript'));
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
      context.__operitExecuteScriptFunction(id,params,`exports.check = async (event) => { ${body} };`,'check',null,null,api);
    });
  }
  function incoming(source,id,params,mainRuntimeId,fn='__operit_toolpkg_runtime_dispatch__',version='2.0.1') {
    return new Promise((resolve,reject)=>{
      pending.set(id,{resolve,reject});
      context.__operitExecuteScriptFunction(id,params,source,fn,null,null,
        {apiVersion:version,businessOwner:params.__operit_ui_package_name,mainRuntimeId});
    });
  }
  return {calls,context,execute,incoming};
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

test('二代提供商、输入框插槽和公开方法保留导出身份，不触发回调或泄漏至一代',async()=>{
  const {execute,context}=fixture();
  const providers=[],extensions=[];
  context.NativeInterface.registerToolPkgV2Extension=raw=>extensions.push(JSON.parse(raw));
  context.NativeInterface.registerToolPkgAiProvider=raw=>providers.push(JSON.parse(raw));
  const result=await execute(`
    const handle={function:exports.check};
    ToolPkg.registerAiProvider({id:'account',displayNames:{zh:'账号'},category:'vendor',
      listModels:handle,sendMessage:handle,testConnection:handle,calculateInputTokens:handle,
      usage:handle,checkin:handle,authMethods:[{id:'web',kind:'oauth',label:'Login',start:handle,complete:handle}]});
    ToolPkg.registerChatComposerSlot({id:'panel',slot:'above_input',screen:exports.check,order:-100,keepAlive:true});
    ToolPkg.registerApi({name:'agents.request',function:exports.check});
    ToolPkg.registerCoreCommand({id:'goal',name:'goal',function:exports.check});
    return true;`,'reg','2.0.1','example',{__operit_registration_mode:true});
  assert.equal(result,true);
  assert.equal(providers[0].authMethods[0].complete.function,'check');
  assert.equal(providers[0].usage.function,'check');assert.equal(providers[0].checkin.function,'check');
  assert.deepEqual(extensions[0].definition,{id:'panel',slot:'above_input',screen:'dist/main.js',order:-100,keepAlive:true,screenExport:'check'});
  assert.equal(extensions[1].definition.name,'agents.request');assert.equal(extensions[1].definition.function,'check');
  assert.equal(extensions[2].kind,'registerCoreCommand');
  assert.deepEqual(await execute(`return [typeof ToolPkg.registerApi,typeof ToolPkg.registerChatComposerSlot];`,'old','1.1.0'),['undefined','undefined']);
});

test('跨包调用只传公开名和载荷，目标只接收宿主构造的事件，负业务回执仍保留',async()=>{
  const {execute,calls}=fixture(c=>c.params.payload);
  const data=await execute(`return ToolPkg.callDependency('agents','agents.request',{ok:false,n:0});`);
  assert.deepEqual(data,{ok:false,n:0});
  assert.deepEqual(calls[0].params,{packageName:'agents',methodName:'agents.request',payload:data});
  const event={callerPackage:'caller',payload:data};
  const raw=await execute(`return {success:false,value:event};`,'api','2.0.0','agents',
    {event:'__operit_public_api',eventPayload:{requestJson:JSON.stringify(event)}});
  assert.notEqual(raw,null);
  assert.deepEqual(raw.publicResult,{success:false,value:event});
});

test('IPC 同名频道按包和运行上下文隔离，旧的取消函数不会删除替换后的处理器',async()=>{
  const {execute}=fixture();
  const first=`const dispose=ToolPkg.ipc.on('read',()=>0);ToolPkg.ipc.on('read',(_,meta)=>meta.packageTarget);dispose();return true;`;
  await execute(first,'r1','2.0.0','owner.a');
  await execute(`ToolPkg.ipc.on('read',()=>42);return true;`,'r2','2.0.1','owner.b');
  assert.equal(await execute(`return ToolPkg.ipc.call('read');`,'a','2.0.0','owner.a'),'owner.a');
  assert.equal(await execute(`return ToolPkg.ipc.call('read');`,'b','2.0.1','owner.b'),42);
  assert.equal(await execute(`return ToolPkg.ipc.off('read');`,'off','2.0.0','owner.a'),true);
  assert.equal(await execute(`return ToolPkg.ipc.call('read');`,'again','2.0.1','owner.b'),42);
});

test('二代悬浮窗绑定原会话，应用内窗口不被误开为系统覆盖层',async()=>{
  const {context,execute}=fixture();const commands=[];
  context.NativeInterface.invokeToolPkgFloatingWindowCommand=(cb,id,op,json)=>{
    commands.push([id,op,JSON.parse(json)]);
    context[cb](JSON.stringify({success:true,value:'shown'}),false);
  };
  const result=await execute(`const f=ToolPkg.ui.floatingWindows;let code;
    try { await f.open({id:'b',route:'panel',applicationOnly:true}); } catch(e) { code=e.code; }
    return [await f.set('a',{route:'panel'}),code];`,'page');
  assert.deepEqual(result,['shown','UNSUPPORTED_CAPABILITY']);
  assert.deepEqual(commands,[['page','set',{id:'a',content:{route:'panel'}}]]);
});

test('资源和 WASM 按所属包读取，二代可选设备能力拒绝时其余入口仍可调用',async()=>{
  const {calls,execute}=fixture(c=>c.name==='wasm.read'?[0,255,128]:c.params.packageName);
  const result=await execute(`const codes=[];
    for(const fn of [()=>ToolPkg.wasm.open('a'),()=>Tools.UI.captureFrame(true,'other'),()=>ToolPkg.ui.floatingWindows.open({applicationOnly:true})]) {
      try {await fn()} catch(e){codes.push(e.code)}
    }
    return [codes,await ToolPkg.readResource('asset'),await ToolPkg.readResourceFromPackage('target','file'),
      Array.from(await ToolPkg.wasm.read('module'))];`);
  assert.deepEqual(result,[Array(3).fill('UNSUPPORTED_CAPABILITY'),'lab.test','target',[0,255,128]]);
  assert.deepEqual(calls.map(c=>c.name),['resource','resource','wasm.read']);
});

test('两版 WASM 同步实例按调用归属传输字节，卸载不关闭显式实例，关闭后不可调用', async () => {
  for (const version of ['2.0.0','2.0.1']) {
    const {context,execute} = fixture();
    const buffer = new Uint8Array(33000), actions = [];
    context.NativeInterface.toolPkgWasmForCall = (id, raw) => {
      assert.equal(id,'owner');
      const {op,moduleId,handle,args,offset,length,bytes} = JSON.parse(raw);
      assert.equal(moduleId,'m');
      actions.push(op);
      const result = {success:true};
      if (op === 'open') result.handle='instance';
      else if (op !== 'unload') {
        assert.equal(handle,'instance');
        if (op === 'validate' && offset+length > buffer.length) return JSON.stringify({success:false,message:'out of bounds'});
        if (op === 'call') result.results=args;
        if (op === 'write') buffer.set(bytes,offset);
        if (op === 'read') result.bytes=Array.from(buffer.slice(offset,offset+length));
      }
      return JSON.stringify(result);
    };
    const actual = await execute(`const w=await ToolPkg.wasm.open('m');
      const data=new Uint8Array(33000);data[0]=1;data[32999]=255;w.writeMemory(0,data);
      const copy=w.readMemory(0,33000);copy[0]=88;
      let bounds=false, closed=false, live, imports;
      try{w.writeMemory(1,data)}catch(e){bounds=e.message.includes('bounds')}
      try{w.memory()}catch(e){live=e.code}
      try{await ToolPkg.wasm.open('m',{env:{}})}catch(e){imports=e.code}
      ToolPkg.wasm.unload('m');
      const value=w.call('echo',[{type:'i64',value:'9007199254740993'}]);
      const first=w.readMemory(0,1)[0]; w.close();w.close();
      try{w.call('next')}catch(e){closed=e.message.includes('closed')}
      return [first,copy[32999],value,bounds,closed,live,imports];`,'owner',version);
    assert.deepEqual(actual,[1,255,'9007199254740993',true,true,'UNSUPPORTED_CAPABILITY','UNSUPPORTED_CAPABILITY']);
    assert.equal(actions.filter(x=>x==='write').length,3);
    assert.equal(actions.filter(x=>x==='close').length,1);
  }
});

test('二代导航保留嵌套参数，拒绝会被 JSON 静默改写的值，不触发动作', async () => {
  const {context, execute, calls} = fixture();
  const entries = [];
  context.NativeInterface.registerToolPkgNavigationEntry = raw => entries.push(JSON.parse(raw));
  for (const version of ['2.0.0', '2.0.1']) {
    await execute(`
      const item = {enabled:false, value:null};
      ToolPkg.registerNavigationEntry({id:'page', surface:'workspace_file', route:'toolpkg:lab.test:ui:file',
        params:{extensions:['pdf','tar.gz'], extra:[item,item,0,'9223372036854775807']}});
      return true;
    `, 'nav', version, 'lab.test', {__operit_registration_mode:true});
    const item = {enabled:false, value:null};
    assert.deepEqual(entries.at(-1).params, {extensions:['pdf','tar.gz'], extra:[item,item,0,'9223372036854775807']});
  }
  for (const bad of ['undefined', 'Infinity', 'new Date()', '[()=>true]', 'BigInt(1)', 'cycle', '[,1]', 'Symbol()']) {
    await assert.rejects(execute(`
      const cycle = {}; cycle.value = cycle;
      ToolPkg.registerNavigationEntry({id:'file', surface:'chat_attachments', route:'toolpkg:lab.test:ui:file', params:${bad}});
      return true;
    `), /registerNavigationEntry.params/);
  }
  assert.equal(entries.length,2);
  await execute(`
    ToolPkg.registerNavigationEntry({id:'meter', surface:'app_bar', action:exports.check});
    return true;
  `, 'top', '2.0.1', 'lab.test', {__operit_registration_mode:true});
  assert.deepEqual(entries[2], {id:'meter',surface:'app_bar',action:'check'});
  assert.equal(entries.length,3);
  assert.deepEqual(calls,[]);
});

test('二代配置同文件合并，具名文件独立，显式和调用结束均等待落盘', async () => {
  const saved = {};
  const {execute,calls} = fixture(({name,params}) => {
    if (name==='config.read') return {value: saved[params.file] ?? null};
    if (name==='config.write') { saved[params.file]=JSON.parse(params.value);return null; }
    throw new Error(name);
  });
  assert.deepEqual(await execute(`const [a,b]=await Promise.all([PluginConfig.use({n:0,z:1}),PluginConfig.use('config',{})]);
    a.n=1;b.n=2;delete a.z; await PluginConfig.flush(b);
    const other=await PluginConfig.use('a/b',{n:5});other.n++;
    return [a===b,b.n];`),[true,2]);
  assert.deepEqual(saved,{'config.json':{n:2},'a_b.json':{n:6}});
  assert.equal(calls.length,4);
  assert.deepEqual(await execute('return PluginConfig.use({n:0,q:3})','read'),{n:2,q:3});
  await assert.rejects(execute('await PluginConfig.flush({});'), /PluginConfig value/);
});
test('页面首帧结束后仍向主实例发送，目标键不漂移', async () => {
  const {context,execute}=fixture();
  const sent=[];
  context.NativeInterface.invokeToolPkgIpcAsync=(cb,...args)=>{sent.push(args);context[cb](JSON.stringify({success:true,value:42}),false);};
  await execute(`globalThis.later=()=>ToolPkg.ipc.call('cmd2',{n:1});return true;`,'ui','2.0.0','demo',{
    __operit_toolpkg_runtime_kind:'ui',__operit_compose_execution_context_key:'toolpkg_compose_dsl:sample'});
  assert.equal(await context.later(),42);
  assert.deepEqual(sent[0].slice(0,5),['demo','toolpkg_compose_dsl:sample','','','cmd2']);
});
test('上下文注册、别名、包隔离和取消', async () => {
  const {execute}=fixture();
  const body=`RuntimeContext.register({plus:x=>x+2,n:1});
    const c=new AbortController();let total=0;c.signal.addEventListener('abort',()=>total++);
    c.abort('stop');c.abort('again');
    return [await withContext('main',{v:40},()=>({result:plus(v)})),c.signal.reason,total,getCallerParticipantId()];`;
  assert.deepEqual(await execute(body,'a','2.0.1','one',{__operit_package_caller_participant_id:'p'}),[{result:42},'stop',1,'p']);
  await assert.rejects(execute(`return RuntimeContext.withContext('main',{},()=>({v:plus(2)}));`,'b','2.0.1','two'),/plus/);
  await assert.rejects(execute(`return withContext('main',{'x.y':1},()=>({}));`), /identifier/);
  assert.deepEqual(await execute('return [typeof RuntimeContext,typeof PluginConfig,typeof console.verbose];','v1','1.1.0'),['undefined','undefined','undefined']);
});
test('本地路由保留接收者，流关闭通知生成器',async()=>{
  const {execute}=fixture();
  assert.deepEqual(await execute(`class Local {constructor(){this.n=9;}}
    const obj=new Local();let aborted=false;
    const wrap=(name,fn)=>ToolPkg.route({binding:0})(fn,{name,kind:'method',addInitializer:f=>f.call(obj)});
    const method=wrap('read',async function(k){return k+this.n});
    const watch=wrap('watch',async function*(k,signal){try{yield this.n}finally{aborted=signal.aborted;}});
    const it=watch.call(obj,'local');const v=await it.next();await it.return();return [await method.call(obj,'x'),v.value,aborted];`),['x9',9,true]);
});

test('单机聊天桥：版本、顺序、投递和定时保留原始请求，流关闭只释放所属句柄', async () => {
  const {calls,execute}=fixture(({name,params})=>{
    if(name.endsWith('.open')) return {handle:name};
    if(name.endsWith('.next')) return {done:false,value:params.handle};
    return true;
  });
  await execute(`const chat=Tools.Chat;
    await chat.getMessageRevision('cx',{messageTimestamp:123,variantIndex:0});
    await chat.reorder(['b','a']);await chat.promoteToRoot('b');
    await chat.deliverPrepared({chatId:'cx',text:'你好',notify:false,timestamp:10});
    await chat.scheduleMessage({id:'later',title:'n',chatId:'cx',text:'x',timestamp:3000});
    await chat.listScheduledMessages();await chat.cancelScheduledMessage('later');
    for await (const item of chat.watchExtensions({parentChatId:'cx'})) break;
    for await (const item of chat.sendMessageStreaming({kind:'submit',runtime:'main',chatId:'cx',notifyReply:false,turn:{kind:'execute'},input:{text:'Q',replyToMessageTimestamp:null,attachments:[]}})) break;
    return 1;`,'chat','2.0.0');
  assert.deepEqual(calls.map(c=>c.name),['chat.revision','chat.reorder','chat.promote','chat.deliver','chat.schedule','chat.scheduled','chat.unschedule','chat.observe.open','chat.observe.next','chat.observe.close','chat.stream.open','chat.stream.next','chat.stream.close']);
  assert.equal(calls[0].params.params.variantIndex,0);
  assert.equal(calls[3].params.notify,false);
  assert.equal(calls[9].params.handle,'chat.observe.open');
  assert.equal(calls[12].params.handle,'chat.stream.open');
});

test('审批请求、设备窗口和浮窗媒体按发起页面转交，拒绝无效决定',async()=>{
  const {context,execute,calls}=fixture(({name})=> name==='approval.list' ? [{requestId:'x',chatId:'c'}] : true);
  const ops=[];
  context.NativeInterface.invokeToolPkgFloatingWindowCommand=(cb,id,op,raw)=>{
    ops.push([op,id,JSON.parse(raw)]);
    const value=({recordingLevel:0.75,recordingHasSpeech:true,record:{audio:[1,2]},captureCameraFrame:null})[op];
    context[cb](JSON.stringify({success:true,value}),false);
  };
  const reply=await execute(`const p=ToolPkg.toolPermissions; const [item]=await p.list();
    await p.respond(item.chatId,item.requestId,'deny');
    await Tools.UI.listWindows();await Tools.UI.focusWindow('task:1',false);
    const f=ToolPkg.ui.floatingWindows;
    await f.setFullscreen('win',false);
    const output=[await f.recordingLevel('win'),await f.recordingHasSpeech('win'),await f.captureCameraFrame('win'),await f.record('win',{silenceMs:900})];
    await f.finishRecording('win');await f.cancelRecording('win');return output;`,'owned');
  assert.deepEqual(reply,[0.75,true,null,{audio:[1,2]}]);
  assert.deepEqual(calls.map(c=>c.name),['approval.list','approval.respond','window.list','window.focus']);
  assert.deepEqual(calls[1].params,{chatId:'c',requestId:'x',result:'deny'});
  assert.deepEqual(calls[3].params,{window_id:'task:1',close_windows:false});
  assert.equal(ops.length,7);assert.ok(ops.every(([,id,p])=>id==='owned'&&p.id==='win'));
  await assert.rejects(execute(`await ToolPkg.toolPermissions.respond('c','x','forever')`),/approval decision/);
  assert.equal(calls.length,4);
});
test('运行时工具目录、二进制和详细日志使用当前调用', async()=>{
  const {context,execute}=fixture();const log=[];
  Object.assign(context.NativeInterface,{
    toolPkgCatalogForCall:id=>JSON.stringify({tools:[{name:id}]}),
    logInfoForCall:(id,text)=>log.push([id,text]),
    toolPkgBinaryForCall:(id,op,value,key)=>[id,op,value,key].join(':')
  });
  const data=await execute(`console.verbose(2,'check');const b=CryptoJS.binary;
    return [getToolCatalog().tools[0].name,b.randomHex(16),b.md5('AA=='),b.encryptAesEcb('AP8=','k'),b.decryptAesEcb('AA==','k')];`,'api');
  assert.deepEqual(data,['api','api:randomHex:16:','api:md5:AA==:','api:encryptAesEcb:AP8=:k','api:decryptAesEcb:AA==:k']);
  assert.deepEqual(log,[['api','[V2] check']]);
});

test('页面与独立主引擎双向 IPC：冷启动注册与既有页面上下文，不读已销毁的调用栈',async()=>{
  const ui=fixture(), main=fixture();
  const key='toolpkg_compose_dsl:lab:page:1';
  let n=0;
  function connect(from,to,target,source) {
    from.context.NativeInterface.invokeToolPkgIpcAsync=(cb,owner,caller,contextKey,kind,channel,payload)=>{
      assert.equal(owner,'lab');assert.equal(kind,target);
      const params={__operit_ui_package_name:owner,__operit_toolpkg_runtime_kind:target,
        __operit_execution_context_key:contextKey||'toolpkg_main:lab',__operit_toolpkg_ipc_channel:channel,
        __operit_toolpkg_ipc_caller_context_key:caller,__operit_toolpkg_ipc_payload_json:payload,
        __operit_script_screen:target==='main'?'main.js':'',__operit_inline_function_name:'__operit_toolpkg_runtime_dispatch__',
        __operit_inline_function_source:'async function(){throw new Error("wrong dispatch")}'};
      to.incoming(source,'ipc'+(++n),params).then(value=>from.context[cb](JSON.stringify({success:true,value}),false),
        err=>from.context[cb](err.message,true));
    };
  }
  connect(ui,main,'main',`RuntimeContext.register({twice:x=>x*2});
    ToolPkg.ipc.on('read',async (p,meta)=>withContext('ui',{x:p.x},()=>({text:label(x)}),{targetContextKey:meta.callerContextKey}));`);
  connect(main,ui,'ui','');
  await ui.execute(`RuntimeContext.register({label:x=>'ui:'+x});
    globalThis.testIpc=async()=>[await withContext('main',{x:21},()=>({n:twice(x)})),
      await ToolPkg.ipc.call('read',{x:7},{targetRuntime:'main'})];return true;`,
    'start','2.0.1','lab',{__operit_toolpkg_runtime_kind:'ui',__operit_compose_execution_context_key:key});
  assert.deepEqual(JSON.parse(JSON.stringify(await ui.context.testIpc())),[{n:42},{text:'ui:7'}]);
  assert.equal(n,3);
});

function mainEntry(owner, channel, value = null) {
  const params = {__operit_ui_package_name:owner, __operit_script_screen:'main.js'};
  if (channel) Object.assign(params, {
    __operit_execution_context_key:'toolpkg_main:'+owner, __operit_toolpkg_runtime_kind:'main',
    __operit_toolpkg_ipc_channel:channel, __operit_toolpkg_ipc_payload_json:JSON.stringify(value),
    __operit_toolpkg_ipc_caller_context_key:'settings:'+owner,
    __operit_inline_function_name:'__operit_toolpkg_runtime_dispatch__',
    __operit_inline_function_source:'async function(){throw Error("unexpected inline dispatch")}',
  });
  return params;
}

test('生命周期、并发 IPC 和延迟刷新共用主实例，不反复关窗、开窗或导出资源', async () => {
  for (const version of ['2.0.0','2.0.1']) {
    const {context, incoming, calls} = fixture(({name})=>name==='resource'?'idle.gif':{});
    const windows = [];
    context.NativeInterface.invokeToolPkgFloatingWindowCommand=(cb,id,op,raw)=>{
      windows.push([id,op,JSON.parse(raw).id]);
      context[cb](JSON.stringify({success:true,value:'ok'}),false);
    };
    context.NativeInterface.readToolPkgTextResource=(_,name)=>name==='lib.js'
      ? `globalThis.loaded=(globalThis.loaded||0)+1; exports.id='pet';` : null;
    const source=`const win=ToolPkg.ui.floatingWindows, id=require('./lib.js').id;
      let ready, visible=true, seq=0;
      function init(){return ready || (ready=(async()=>{
        await win.set(id,null);await win.open({id,route:'pet',state:{sprite:''}});
        const sprite=await ToolPkg.readResource('anim','idle.gif',true);
        await win.update(id,{},{sprite});
      })())}
      exports.resume=()=>{init();return true};
      globalThis.tick=()=>visible && win.update(id,{},{frame:++seq});
      ToolPkg.ipc.on('read',async p=>{await init();return [p,++seq,visible]});
      ToolPkg.ipc.on('hide',async()=>{visible=false;await win.close(id);return true});`;
    let serial=0;
    const send=(channel,value)=>incoming(source,'req'+(++serial),mainEntry('demo',channel,value),'engine',undefined,version);
    const resume=()=>incoming(source,'req'+(++serial),mainEntry('demo'),'engine','resume',version);
    await resume();
    const values=await Promise.all(Array.from({length:16},(_,i)=>send('read',i)));
    assert.deepEqual(values.map(a=>a[0]),Array.from({length:16},(_,i)=>i));
    assert.equal(new Set(values.map(a=>a[1])).size,16);
    await resume();await context.tick();await send('hide');await context.tick();
    assert.equal((await send('read',42))[2],false);
    assert.equal(context.loaded,1);
    assert.deepEqual(windows.map(x=>x[1]),['set','open','update','update','close']);
    assert.ok(windows.every(([id,,name])=>id==='engine' && name==='pet'));
    assert.deepEqual(calls.map(c=>[c.id,c.name]),[['engine','resource']]);
  }
});

test('主实例不借用对话身份，调用参数不能选择常驻实例或覆盖其频道',async()=>{
  const {context,incoming,execute,calls}=fixture(()=>({}));
  const src=`let n=0;globalThis.wake=async()=>{await Tools.System.getDeviceInfo();return getChatId()};
    ToolPkg.ipc.on('value',p=>[p,++n,getChatId()||null]);`;
  const read=(id,scope)=>incoming(src,id,mainEntry('demo','value',id),scope);
  assert.deepEqual(await read('first','mainA'),['first',1,null]);
  const chat=execute(`ToolPkg.ipc.on('value',()=>99);await new Promise(r=>{globalThis.releaseChat=r});
    await Tools.System.getDeviceInfo();return true;`,'chat','2.0.1','demo',{
      mainRuntimeId:'mainA',__operit_package_chat_id:'chat',__operit_toolpkg_runtime_kind:'main'});
  assert.equal(await context.wake(),undefined);
  context.releaseChat();await chat;
  assert.deepEqual(calls.map(c=>c.id),['mainA','chat']);
  assert.deepEqual(await read('second','mainA'),['second',2,null]);
  assert.deepEqual(await read('new','mainB'),['new',1,null]);
});

test('主入口加载失败不发布半成品，重试时依赖和 IPC 注册一起重建',async()=>{
  const {context,incoming}=fixture();
  context.NativeInterface.readToolPkgTextResource=()=>`globalThis.count=(globalThis.count||0)+1;exports.n=globalThis.count;`;
  const src=`const n=require('./counter.js').n;
    if(n===1){ToolPkg.ipc.on('broken',()=>123);throw Error('first mount');}
    ToolPkg.ipc.on('read',()=>n);`;
  const send=(id,channel)=>incoming(src,id,mainEntry('demo',channel,{}),'scope');
  await assert.rejects(send('a','read'),/first mount/);
  assert.equal(await send('b','read'),2);
  await assert.rejects(send('c','broken'),/not registered/);
  assert.equal(await send('d','read'),2);
});
