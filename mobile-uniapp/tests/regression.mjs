import {readFileSync, readdirSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {dirname,resolve,join} from 'node:path'
import {createRequire} from 'node:module'
import assert from 'node:assert/strict'
import vm from 'node:vm'
const root=resolve(dirname(fileURLToPath(import.meta.url)),'..')
const frontend=resolve(root,'../frontend')
const require=createRequire(join(frontend,'package.json'))
const {parse,compileTemplate,compileScript}=require('@vue/compiler-sfc')
const read=path=>readFileSync(resolve(root,path),'utf8').replace(/^\uFEFF/,'')
const importSource=src=>import('data:text/javascript;base64,'+Buffer.from(src).toString('base64'))
const importFile=path=>importSource(read(path))
const test=async(name,fn)=>{await fn();console.log('✓ '+name)}
await test('所有页面和组件可解析',()=>{
  const files=['App.vue','pages/index/index.vue',...readdirSync(join(root,'components')).filter(x=>x.endsWith('.vue')).map(x=>'components/'+x)]
  for(const file of files){const p=parse(read(file),{filename:file});assert.deepEqual(p.errors,[]);if(p.descriptor.template)assert.deepEqual(compileTemplate({source:p.descriptor.template.content,filename:file,id:'test'}).errors,[]);if(p.descriptor.script||p.descriptor.scriptSetup)compileScript(p.descriptor,{id:'test'})}
  JSON.parse(read('pages.json'));JSON.parse(read('manifest.json'))
})
await test('收益测算核心与电脑端保持一致',()=>{
  const desktop=readFileSync(join(frontend,'public/ict-benefit-calculator.html'),'utf8')
  const source=desktop.slice(desktop.indexOf('function buildModel(cfg)'),desktop.indexOf('function fmtStrictPct'))
  const mobile=read('common/calculator.js')
  assert.ok(mobile.includes(source),'计算核心与电脑端不一致，需要同步并验证')
  const check=desktop.slice(desktop.indexOf('function fmtStrictPct'),desktop.indexOf('\nfunction kpi('))
  assert.ok(mobile.includes(check),'管控判断与电脑端不一致，需要同步并验证')
})
await test('统计金额按分累加且排除终止项目',async()=>{
  const m=await importFile('common/statistics.js');assert.equal(m.addDigits('999999999999999999','1'),'1000000000000000000');assert.equal(m.formatWan(m.amountFen('1234567.89')),'123.456789')
  const g=m.statistics([{industry:'教育',amount:'100',business_status:'跟进'},{industry:'教育',amount:'200',business_status:'终止'},{industry:'教育',amount:null,business_status:'签约'}],'industry')[0];assert.equal(g.amount,'10000');assert.equal(g.missing,1);assert.equal(g.total,3)
})
await test('所属行业状态图仅统计本人分配行业',async()=>{
  const m=await importFile('common/industryStatus.js');const rows=[{industry:'教育',business_status:'跟进'},{industry:'教育',business_status:'签约'},{industry:'医疗',business_status:'暂停'},{industry:'教育',business_status:''},{industry:'交通',business_status:'终止'}];const r=m.industryStatusOverview(rows,['教育','教育']);assert.equal(r.total,3);assert.equal(r.counts['跟进'],1);assert.equal(r.counts['签约'],1);assert.equal(r.counts['其他或未填写'],1);assert.equal(r.counts['暂停'],0);assert.equal(m.industryStatusOverview(rows,[],'CLIENT').total,0);assert.equal(m.industryStatusOverview(rows,['教育'],'SUPPORT').total,3);for(const role of ['ADMIN','SUPERVISOR']){const all=m.industryStatusOverview(rows,[],role);assert.equal(all.total,5);assert.equal(all.allIndustries,true);assert.equal(all.counts['暂停'],1);assert.equal(all.counts['终止'],1)}assert.equal(m.industryStatusOverview(rows,[],'UNKNOWN').total,0)
})
await test('报告转义内容并区分不可行结果',async()=>{
  const core=await importFile('common/calculator.js'),report=await importFile('common/calculatorReport.js')
  const cfg={years:2,depLife:5,mode:'coop',projectType:'nonAdvance',highValue:false,itRevenue:100,ctRevenue:10,ctCost:2,itRevRate:.06,itCostRate:.06,ctRevRate:.06,ctCostRate:.06,limits:{itMargin:.03,overallMargin:.08,npvr:0,highNpvr:.12,irr:.04,ctShare:.1,payback:null,factor:.94}}
  const result=core.solveMaxCost(cfg),items=core.buildConstraintItems(result.metrics,result.cfg,result.model.nominalIT,result.model.actualIT)
  const html=report.buildHtmlReport(result,[{label:'<script>alert(1)</script>',value:'12'}],items,[[{label:'IT 收入',value:1}]])
  assert.match(html,/&lt;script&gt;/);assert.doesNotMatch(html,/<script>/);assert.match(html,/第 1 年/)
  const bad=report.buildHtmlReport({...result,feasible:false},[],[],[]);assert.match(bad,/不代表可行报价/);assert.doesNotMatch(bad,/最大 IT 测算支出（含税）：/)
})
await test('旧会话响应不覆盖新会话',async()=>{
  let token='old',pending;globalThis.uni={getStorageSync:()=>token,removeStorageSync:()=>{token=''},request:o=>{pending=o}}
  const src=read('common/api.js').replace(/^import .*$/m,'const prepareDocument=()=>Promise.reject(new Error("not used"))').replace(/\/\/ #ifdef APP-PLUS[\s\S]*?\/\/ #endif/,'')
  const api=await importSource(src),promise=api.request('/opportunities').catch(e=>e);token='new';pending.success({statusCode:401,data:{}});assert.equal((await promise).stale,true);assert.equal(token,'new');token='old';const success=api.request('/opportunities').catch(e=>e);token='new';pending.success({statusCode:200,data:[{id:1}]});assert.equal((await success).stale,true);assert.equal(token,'new')
})
await test('手机调试地址仅在开发模式启用且限制局域网',async()=>{
  const source=read('common/api.js').replace(/^import .*$/m,'const prepareDocument=()=>{}')
  const store={};globalThis.uni={getStorageSync:k=>store[k],setStorageSync:(k,v)=>store[k]=v,removeStorageSync:k=>delete store[k]}
  async function base(mode,enabled,address,release=''){
    const src=source.replace(/const ENABLE_LAN_DEBUG = (?:true|false)/,`const ENABLE_LAN_DEBUG = ${enabled}`).replace("http://192.0.2.2:8082/api",address).replace("const APP_API_BASE = 'http://192.0.2.1:3334/api'",`const APP_API_BASE = '${release}'`).replaceAll('process.env.NODE_ENV',JSON.stringify(mode))
    return (await importSource(src.replace(/\/\/ #ifndef APP-PLUS[\s\S]*?\/\/ #endif/,''))).apiBase()
  }
  assert.equal(await base('development',true,'http://192.0.2.2:8082/api'),'http://192.0.2.2:8082/api')
  await assert.rejects(base('development',true,'http://192.168.999.2:8082/api'),/局域网/)
  await assert.rejects(base('development',true,'http://192.0.2.1:3334/api'),/局域网/)
  await assert.rejects(base('production',true,'http://192.0.2.2:8082/api'),/接口地址/)
  await assert.rejects(base('production',false,'', 'https://user@host/api'),/接口地址/)
  assert.equal(await base('production',false,'','https://example.com/api'),'https://example.com/api')
  store['bizopp.uni.token']='旧令牌';store['bizopp.uni.endpoint']='http://old.example/api';assert.equal(await base('production',false,'','http://192.0.2.1:3334/api'),'http://192.0.2.1:3334/api');assert.equal(store['bizopp.uni.token'],undefined);assert.equal(store['bizopp.uni.endpoint'],'http://192.0.2.1:3334/api')
  await assert.rejects(base('production',false,'','http://example.com/api'),/接口地址/)
})
await test('手机测算流程与电脑端多场景一致',async()=>{
  const desktop=readFileSync(join(frontend,'public/ict-benefit-calculator.html'),'utf8')
  const code=desktop.slice(desktop.indexOf('function buildModel(cfg)'),desktop.indexOf('function fmtStrictPct'))
  const sandbox={};vm.runInNewContext(code+';globalThis.solveMaxCost=solveMaxCost;globalThis.solveMinRevenue=solveMinRevenue',sandbox)
  const limits={itMargin:.03,overallMargin:.08,npvr:0,highNpvr:.12,irr:.04,ctShare:.1,payback:null,factor:.94}
  const p=parse(read('components/Calculator.vue')),script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =')
  const mobile=await importFile('common/calculator.js'),ctxSandbox={...mobile,request:async()=>limits,uni:{},console};vm.runInNewContext(script,ctxSandbox);const c=ctxSandbox.component
  const scenarios=[{type:'nonAdvance',mode:'coop',direction:'revToCost',high:false},{type:'advance',mode:'coop',direction:'revToCost',high:true},{type:'advance',mode:'invest',direction:'costToRev',high:false},{type:'advance',mode:'invest',direction:'costToRev',high:true}]
  for(const x of scenarios){const ctx={...c.data(),$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);for(const [k,v] of Object.entries(c.computed))Object.defineProperty(ctx,k,{get:()=>v.call(ctx)})
    Object.assign(ctx,{projectType:x.type,mode:x.mode,direction:x.direction,highValue:x.high,years:'3',depLife:'5',revSchedule:x.type==='advance'?'20,30,50':'',costSchedule:x.type==='advance'&&x.mode==='coop'?'60,30,10':''})
    Object.assign(ctx.values,{itRevenue:'1000',nominalIT:'600',ctRevenue:'250',ctCost:'100',itRevenueRate:9,nominalITRate:13,ctRevenueRate:6,ctCostRate:9})
    await ctx.calculate();assert.ok(ctx.result,ctx.error)
    const cfg={projectType:x.type,mode:x.mode,years:3,depLife:5,highValue:x.high,discount:.04,itRevenue:1000,nominalIT:600,ctRevenue:250,ctCost:100,itRevRate:.09,itCostRate:.13,ctRevRate:.06,ctCostRate:.09,revSchedule:x.type==='advance'?[20,30,50]:null,costSchedule:x.type==='advance'&&x.mode==='coop'?[60,30,10]:null,limits}
    const expected=x.direction==='revToCost'?sandbox.solveMaxCost(cfg):sandbox.solveMinRevenue(cfg);assert.equal(ctx.result.feasible,expected.feasible);assert.equal(ctx.result.reason,expected.reason)
    for(const key of ['npv','npvr','itMargin','overallMargin','staticPayback','dynamicPayback'])assert.ok(Object.is(ctx.result.metrics[key],expected.metrics[key])||Math.abs(ctx.result.metrics[key]-expected.metrics[key])<1e-8,key)
    assert.ok(Math.abs((ctx.result.x??ctx.result.itRevenue)-(expected.x??expected.itRevenue))<1e-8)
  }
})
await test('收益测算分年权重、税率与重置',()=>{
  const p=parse(read('components/Calculator.vue')),script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =')
  const sandbox={console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data()};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);Object.defineProperty(ctx,'validYears',{get:()=>c.computed.validYears.call(ctx)})
  ctx.years='3';ctx.splitSchedule('revSchedule');assert.equal(ctx.revSchedule,'33.3,33.3,33.4');ctx.setScheduleValue('revSchedule',1,'20');assert.equal(ctx.revSchedule,'33.3,20,33.4');assert.deepEqual(Array.from(ctx.schedule('1,,3',3)),[1,0,3]);assert.equal(ctx.schedule(',,',3),null)
  ctx.direction='revToCost';ctx.setResultRate(4);assert.equal(ctx.values.nominalITRate,13);ctx.direction='costToRev';ctx.setResultRate(1);assert.equal(ctx.values.itRevenueRate,9);ctx.resetForm();assert.equal(ctx.years,'5');assert.equal(ctx.values.nominalITRate,6);assert.equal(ctx.revSchedule,'')
})
await test('行业授权读取失败时禁止覆盖',async()=>{
  const p=parse(read('components/UserManagement.vue'));let fail=true,calls=[];const request=async(path,method)=>{calls.push({path,method});if(fail)throw {message:'网络失败'};return ['教育']}
  const script=p.descriptor.script.content.replace(/import[^\n]+\n/,'').replace('export default','globalThis.component =')
  const sandbox={request,uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const component=sandbox.component,ctx={...component.data(),username:'admin',$emit(){}};for(const [k,v] of Object.entries(component.methods))ctx[k]=v.bind(ctx)
  await ctx.open({id:7,role:'CLIENT',username:'u'});assert.equal(ctx.industryLoaded,false);ctx.industries=['教育'];await ctx.saveIndustries();assert.equal(calls.length,1);fail=false;await ctx.readIndustries();await ctx.saveIndustries();assert.equal(calls.at(-1).method,'PUT')
})
await test('保存跟进时切换商机不覆盖新输入',async()=>{
  const p=parse(read('pages/index/index.vue')),queue=[];const request=(path,method,data)=>new Promise((resolve,reject)=>queue.push({path,method,data,resolve,reject}));const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =')
  const sandbox={request,OpportunityEditor:{},OpportunityDetails:{},Resources:{},OpportunitySummary:{},Assistant:{},Register:{},DashboardStats:{},IndustryStatus:{},UserManagement:{},AdminTools:{},CalculatorLimits:{},Calculator:{},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const component=sandbox.component,ctx={...component.data(),user:{role:'ADMIN'},selected:{id:1,version:0},detailReady:true,detailRequest:1,page:'detail',follow:'原商机跟进',nextPlan:'',$emit(){}};for(const [k,v] of Object.entries(component.methods))ctx[k]=v.bind(ctx);Object.defineProperty(ctx,'canWrite',{get:()=>component.computed.canWrite.call(ctx)})
  const tick=()=>new Promise(r=>setImmediate(r));const saving=ctx.addFollow();assert.equal(queue[0].path,'/opportunities/1/follow-ups');ctx.selected={id:2};ctx.detailRequest=2;ctx.follow='新商机输入';queue[0].resolve();await tick();assert.equal(queue[1].path,'/opportunities/1/follow-ups');queue[1].resolve([]);await tick();queue[2].resolve([]);await saving;assert.equal(ctx.selected.id,2);assert.equal(ctx.follow,'新商机输入')
})
await test('打开已删除商机时提示并刷新列表',async()=>{
  const p=parse(read('pages/index/index.vue')),calls=[];const request=async path=>{calls.push(path);if(path==='/opportunities/9')throw {status:404};if(path==='/opportunities/9/follow-ups')return [];if(path==='/opportunities')return [];throw Error(path)}
  const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =')
  const sandbox={request,OpportunityEditor:{},OpportunityDetails:{},Resources:{},OpportunitySummary:{},Assistant:{},Register:{},DashboardStats:{},IndustryStatus:{},UserManagement:{},AdminTools:{},CalculatorLimits:{},Calculator:{},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),user:{role:'ADMIN'},page:'list'};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx)
  await ctx.openDetail({id:9,name:'已删除'});assert.equal(ctx.detailUnavailable,true);assert.equal(ctx.detailReady,false);assert.equal(ctx.detailLoading,false);assert.ok(calls.includes('/opportunities'))
})
await test('商机列表失败与乱序响应的状态正确',async()=>{
  const p=parse(read('pages/index/index.vue')),queue=[];const request=path=>new Promise((resolve,reject)=>queue.push({path,resolve,reject}));const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =')
  const sandbox={request,OpportunityEditor:{},OpportunityDetails:{},Resources:{},OpportunitySummary:{},Assistant:{},Register:{},DashboardStats:{},IndustryStatus:{},UserManagement:{},AdminTools:{},CalculatorLimits:{},Calculator:{},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const component=sandbox.component,ctx={...component.data(),user:{role:'ADMIN'},$emit(){}};for(const [k,v] of Object.entries(component.methods))ctx[k]=v.bind(ctx)
  const bad=ctx.loadRows();queue[0].reject({message:'网络失败'});await bad;assert.equal(ctx.rowsState,'error');const first=ctx.loadRows(),second=ctx.loadRows();queue[2].resolve([{id:2}]);await second;queue[1].resolve([{id:1}]);await first;assert.equal(ctx.rowsState,'ready');assert.equal(ctx.rows[0].id,2)
})
await test('手机无扩展名路径按图片实际类型识别',async()=>{
  const p=parse(read('components/SolutionEditor.vue'));let chooser,inspector;const uni={chooseImage:o=>{chooser=o},getImageInfo:o=>{inspector=o},showToast(){}};const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={uni,requestForm:async()=>{},uploadSolution:async()=>{},console};vm.runInNewContext(script,sandbox);const component=sandbox.component,ctx={row:null,user:{role:'ADMIN'},$emit(){}};Object.assign(ctx,component.data.call(ctx));for(const [k,v] of Object.entries(component.methods))ctx[k]=v.bind(ctx);ctx.chooseImage();chooser.success({tempFiles:[{size:100}],tempFilePaths:['content://image/42']});assert.equal(ctx.busy,true);inspector.success({type:'jpeg'});inspector.complete();assert.equal(ctx.filePath,'content://image/42');assert.equal(ctx.busy,false);ctx.chooseImage();chooser.success({tempFiles:[{size:11*1024*1024}],tempFilePaths:['oversized.jpg']});assert.equal(ctx.filePath,'');assert.match(ctx.error,/不能超过/);ctx.chooseImage();chooser.success({tempFiles:[{size:100}],tempFilePaths:['content://image/43']});inspector.success({type:'heic'});inspector.complete();assert.equal(ctx.filePath,'');assert.match(ctx.error,/JPG 或 PNG/)
})
await test('文档扩展名和临时文件清理',async()=>{
  let saved=[],removeCallbacks=[];globalThis.uni={getStorageSync:()=>saved,setStorageSync:(key,value)=>{saved=value}};globalThis.plus={io:{PRIVATE_DOC:2,requestFileSystem:(type,ok)=>ok({root:{}}),resolveLocalFileSystemURL:(path,ok)=>{if(path==='download')ok({copyTo:(root,name,done)=>done({toLocalURL:()=>'file://'+name,remove:cb=>cb()})});else ok({remove:cb=>removeCallbacks.push(cb)})}}}
  const src=read('common/downloadFiles.js').replace(/\/\/ #ifndef APP-PLUS[\s\S]*?\/\/ #endif/g,'').replace(/\/\/ #ifdef APP-PLUS|\/\/ #endif/g,'');const m=await importSource(src);assert.match(await m.prepareDocument('download','xlsx'),/\.xlsx$/);assert.equal(saved.length,1);const old=saved[0];m.clearOldDocuments();await m.prepareDocument('download','pdf');assert.equal(saved.length,2);removeCallbacks[0]();assert.equal(saved.length,1);assert.notEqual(saved[0],old);assert.match(saved[0],/\.pdf$/);await assert.rejects(m.prepareDocument('download','exe'))
})
await test('只读商机详情覆盖三个阶段及金额精度',()=>{
  const p=parse(read('components/OpportunityDetails.vue')),sandbox={};vm.runInNewContext(p.descriptor.script.content.replace('export default','globalThis.component ='),sandbox);const c=sandbox.component,ctx={...c.data(),row:{amount:'1234567.89',budget_score:'优',partner:'伙伴甲',closure_summary:'已完成'}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);assert.equal(ctx.show({key:'amount',money:true}),'123.456789 万元');assert.equal(ctx.show({key:'budget_score'}),'优');assert.equal(ctx.show({key:'partner'}),'伙伴甲');assert.equal(ctx.show({key:'closure_summary'}),'已完成');assert.equal(ctx.show({key:'district'}),'未填写');assert.deepEqual(Array.from(ctx.sections,x=>x.key),['initial','progress','closure'])
})
await test('生态伙伴详情、分类筛选及分页',async()=>{
  const p=parse(read('components/Resources.vue')),calls=[];let fail=false;const request=async path=>{calls.push(path);if(fail)throw {message:'网络错误'};return path==='/ecosystem/industries'?['教育','医疗']:{items:[{id:1}],total:1}};const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={request,openRemoteFile(){},EcosystemEditor:{},SolutionEditor:{},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),user:{role:'ADMIN'},$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);Object.defineProperty(ctx,'industryOptions',{get:()=>c.computed.industryOptions.call(ctx)});ctx.tab='ecosystem';await ctx.loadCategories();ctx.page=3;await ctx.changeIndustry(1);assert.equal(ctx.industry,'教育');assert.equal(ctx.page,1);assert.match(calls.at(-1),/industry=%E6%95%99%E8%82%B2&page=1/);fail=true;await ctx.search();assert.equal(ctx.error,'网络错误');assert.equal(ctx.items.length,0);fail=false;ctx.industry='';ctx.categories=['全部分类（不限）'];await ctx.changeIndustry(1);assert.equal(ctx.industry,'全部分类（不限）');const item={id:8,partner_name:'伙伴甲',source_number:'A01',library_level:'省级',contact_phone:'123'};ctx.openEcoDetail(item);assert.equal(ctx.ecoValue('source_number'),'A01');assert.equal(ctx.ecoValue('library_level'),'省级');assert.equal(ctx.ecoValue('contact_phone'),'123');assert.equal(ctx.ecoValue('scene'),'未填写');ctx.closeEcoDetail();assert.equal(ctx.ecoDetail,null)
})
await test('方案评价返回后不会重新打开已关闭详情',async()=>{
  const p=parse(read('components/Resources.vue')),queue=[],toasts=[];const request=(path,method,data)=>new Promise((resolve,reject)=>queue.push({path,method,data,resolve,reject}));const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={request,openRemoteFile(){},EcosystemEditor:{},SolutionEditor:{},uni:{showToast:o=>toasts.push(o.title)},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),user:{role:'ADMIN'},$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);ctx.detail={id:4};ctx.detailSequence=1;ctx.comment='评价';const pending=ctx.review();assert.equal(queue[0].path,'/solutions/4/reviews');queue[0].resolve();await new Promise(r=>setImmediate(r));assert.equal(queue[1].path,'/solutions/4');ctx.closeDetail();queue[1].resolve({id:4,name:'旧方案'});await pending;assert.equal(ctx.detail,null);assert.equal(ctx.busy,false);assert.equal(toasts.at(-1),'评价已保存')
})
await test('断网恢复会话保留令牌，失效会话返回登录',async()=>{
  const p=parse(read('pages/index/index.vue'));let mode='offline',token='saved';const request=async path=>{if(mode==='offline')throw {message:'网络连接失败'};if(mode==='expired')throw {status:401};return path==='/auth/me'?{username:'user',role:'CLIENT',industries:[]}:[]};const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={request,getToken:()=>token,setToken:v=>{token=v},OpportunityEditor:{},OpportunityDetails:{},Resources:{},OpportunitySummary:{},Assistant:{},Register:{},DashboardStats:{},IndustryStatus:{},UserManagement:{},AdminTools:{},CalculatorLimits:{},Calculator:{},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);await ctx.retryRestore();assert.equal(ctx.restoreFailed,true);assert.equal(token,'saved');assert.match(ctx.restoreMessage,/网络连接失败/);mode='online';await ctx.retryRestore();assert.equal(ctx.restoreFailed,false);assert.equal(ctx.user.username,'user');assert.equal(ctx.rowsState,'ready');ctx.user=null;mode='expired';await ctx.retryRestore();assert.equal(token,'');assert.equal(ctx.restoreFailed,false);assert.match(ctx.error,/过期/)
})
await test('智能问答刷新失败保留本次答复并阻止误操作',async()=>{
  const p=parse(read('components/Assistant.vue'));let historyMode='ok',posts=0;const request=async(path,method)=>{if(path==='/assistant'){posts++;return {id:9,reply:'生成的回答'}}if(historyMode==='offline')throw {message:'网络不可用'};if(historyMode==='forbidden')throw {status:403};if(historyMode==='hidden')return [{id:8,question:'隐藏',answer:'隐藏',hidden:true}];return []};const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={request,uni:{showToast(){},showModal(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);await ctx.load();ctx.question='商机问题';historyMode='offline';await ctx.ask();assert.equal(posts,1);assert.equal(ctx.historyReady,false);assert.equal(ctx.history[0].answer,'生成的回答');assert.equal(ctx.history[0].local,true);assert.match(ctx.error,/回答已生成/);ctx.question='第二次';await ctx.ask();assert.equal(posts,1);historyMode='hidden';ctx.draft={id:8,text:'敏感草稿'};await ctx.load();assert.equal(ctx.draft,null);historyMode='forbidden';ctx.historyReady=true;ctx.question='第三次';await ctx.ask();assert.equal(ctx.history.length,0);assert.equal(ctx.historyReady,false)
})
await test('完整版本按电脑端字段创建并连续填写阶段',async()=>{
  const p=parse(read('components/OpportunityEditor.vue')),calls=[],events=[];let version=0;const request=async(path,method,data)=>{calls.push({path,method,data});if(path.endsWith('/follow-ups')&&method==='POST')return;if(path.endsWith('/follow-ups'))return [{id:91,content:'沟通'}];if(method==='POST')return {id:42,version:0,code:data.code,name:data.name,industry:data.industry};return {id:42,version:++version,code:'C-42',name:'完整商机',industry:'教育'}};const script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={request,uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={row:null,industryOptions:['教育'],defaultIndustry:'教育',followUps:[],fullCreateFlow:true,$emit(name,...args){events.push({name,args});if(name==='saved')this.row=args[0];if(name==='follow-saved')this.followUps=args[0]}};Object.assign(ctx,c.data.call(ctx));for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);assert.equal(ctx.initial.industry,'教育');Object.assign(ctx.initial,{code:'C-42',name:'完整商机',district:'德城区',groupName:'示例集团',category:'AICT项目',purchaseMethod:'直签',fundingSource:'自筹资金',competitor:'对手',budgetScore:'高',relationshipScore:'中',urgencyScore:'高'});ctx.amountWan='123.456789';await ctx.save();assert.equal(calls[0].path,'/opportunities');assert.equal(calls[0].method,'POST');assert.equal(calls[0].data.amount,'1234567.89');assert.equal(calls[0].data.groupName,'示例集团');assert.equal(calls[0].data.budgetScore,'高');assert.equal(events[0].args[1],true);assert.equal(ctx.tab,1);ctx.progress.partner='合作伙伴';ctx.progress.overview='项目概述';await ctx.save();assert.equal(calls[1].path,'/opportunities/42/progress');assert.equal(calls[1].data.version,0);ctx.followContent='沟通';ctx.nextPlan='复访';await ctx.saveFollow();assert.equal(calls[2].path,'/opportunities/42/follow-ups');assert.equal(calls[2].data.nextPlan,'复访');assert.equal(ctx.followUps[0].content,'沟通');ctx.tab=2;ctx.closure.closureStatus='已签约';ctx.closure.closureDate='2026-11-10';ctx.closure.closureSummary='完成';await ctx.save();assert.equal(calls.at(-1).path,'/opportunities/42/closure');assert.equal(calls.at(-1).data.version,1);assert.equal(calls.at(-1).data.closureSummary,'完成')
})
await test('新建入口提供完整填写和速填版本',()=>{
  const p=parse(read('pages/index/index.vue')),script=p.descriptor.script.content.replace(/^import .*$/gm,'').replace('export default','globalThis.component =');const sandbox={OpportunityEditor:{},OpportunityDetails:{},Resources:{},OpportunitySummary:{},Assistant:{},Register:{},DashboardStats:{},IndustryStatus:{},UserManagement:{},AdminTools:{},CalculatorLimits:{},Calculator:{},stopSpeech(){},uni:{showToast(){}},console};vm.runInNewContext(script,sandbox);const c=sandbox.component,ctx={...c.data(),user:{role:'CLIENT',industries:['教育']},$emit(){}};for(const [k,v] of Object.entries(c.methods))ctx[k]=v.bind(ctx);Object.defineProperty(ctx,'industryOptions',{get:()=>c.computed.industryOptions.call(ctx)});ctx.openCreate();assert.equal(ctx.page,'create');ctx.startFullCreate();assert.equal(ctx.page,'createfull');assert.equal(ctx.fullCreateFlow,true);ctx.closeEditor();assert.equal(ctx.page,'create');ctx.startQuickCreate();assert.equal(ctx.page,'quickcreate');assert.equal(ctx.form.industry,'教育');assert.equal(ctx.fullCreateFlow,false)
})
console.log('回归检查完成；不替代 HBuilderX 编译、接口联调和双平台真机测试。')


