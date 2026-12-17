import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import { parse } from '@vue/compiler-dom'
import { parse as parseSfc } from '@vue/compiler-sfc'

const html = readFileSync('public/ict-benefit-calculator.html', 'utf8')
const calculations = html.slice(html.indexOf('function buildModel('), html.indexOf('function buildConstraintItems('))
const exportHelper = html.slice(html.indexOf('function buildExportReport('), html.indexOf("$('exportBtn').addEventListener"))
const engine = vm.runInNewContext(`${calculations}\n${exportHelper}\n({buildModel, computeMetrics, solveMaxCost, solveMinRevenue, buildExportReport, getLimits, checkFinancial})`)
const base = { projectType:'nonAdvance', mode:'coop', years:5, highValue:false, discount:0.04, depLife:5, itRevRate:0.06, ctRevRate:0.06, itCostRate:0.13, ctCostRate:0.06, ctRevenue:0, ctCost:0 }
const close = (actual, expected, tolerance=1e-4) => assert.ok(Math.abs(actual-expected)<tolerance, `${actual} != ${expected}`)

test('非垫资：100万元含税收入按8%毛利率独立核算最大支出', () => {
  const result=engine.solveMaxCost({...base,itRevenue:100})
  assert.equal(result.feasible,true)
  close(result.x, 100 / 1.06 * 0.92 * 1.13)
  close(result.metrics.overallMargin,0.08)
  close(result.model.totalRev,100/1.06)
})

test('垫资分年比例、税额与投资折旧符合独立计算', () => {
  const cfg={...base,projectType:'advance',mode:'invest',years:3,depLife:2,itRevenue:106,ctRevenue:0,nominalIT:113,ctCost:0,revSchedule:[20,30,50]}
  const model=engine.buildModel(cfg)
  close(model.itRev,100); close(model.nominalIT,100); close(model.taxITRev,6); close(model.taxITCost,13)
  for (const [actual, expected] of [[model.revIT,[20,30,50]],[model.costITNominal,[100,0,0]],[model.dep,[50,50,0]]]) actual.forEach((value,index)=>close(value,expected[index]))
})

test('最低收入方向按含税成本与8%毛利率独立计算', () => {
  const result=engine.solveMinRevenue({...base,nominalIT:113})
  assert.equal(result.feasible,true)
  close(result.itRevenue, 100 / 0.92 * 1.06)
})

test('导出报告只列参与当前方向的已知参数和结果', () => {
  const result=engine.solveMinRevenue({...base,nominalIT:113})
  const report=engine.buildExportReport(result,'costToRev','body{}','<p>最低收入：115.22万元</p>','测试时间')
  assert.match(report,/已知IT支出（含税）<\/th><td>113 万元/)
  assert.doesNotMatch(report,/已知IT收入（含税）/)
  assert.match(report,/最低收入：115.22万元/)
  assert.match(report,/<!doctype html>/i)
})

test('注册页面角色和行业字段均实际出现在表单中', () => {
  const source=readFileSync('src/App.vue','utf8')
  const template=parseSfc(source).descriptor.template.content
  const ast=parse(template)
  const labels=[]; const options=[]
  function walk(node,inert=false) {
    if(node.type===1){
      const inertHere=inert || (node.tag==='template' && !node.props.some(p=>p.type===7))
      if(node.tag==='label' && !inertHere) labels.push(node.children.map(c=>c.content||'').join(''))
      if(node.tag==='el-option' && !inertHere){const label=node.props.find(p=>p.type===6 && p.name==='label');if(label?.value)options.push(label.value.content)}
      for(const child of node.children)walk(child,inertHere)
    }else for(const child of node.children||[])walk(child,inert)
  }
  walk(ast)
  assert.ok(labels.includes('申请行业')); for(const role of ['客户经理','支撑经理','部门经理'])assert.ok(options.includes(role))
})

 test('导出操作生成包含测算结果的 HTML 文件', async () => {
  const handlers = {}
  const anchors = []
  let savedBlob, revoked=false
  const result=engine.solveMaxCost({...base,itRevenue:100})
  const document={
    querySelector:()=>({textContent:'body{}'}),
    getElementById:id=>id==='resultPanel'?{innerHTML:'<p>最大测算IT支出 98.08 万元</p>'}:{addEventListener:(_type,handler)=>{handlers[id]=handler}},
    createElement:()=>{const anchor={click(){this.clicked=true},remove(){this.removed=true}};anchors.push(anchor);return anchor},
    body:{appendChild(){}},
  }
  const listener=html.slice(html.indexOf("$('exportBtn').addEventListener"),html.indexOf("$('resetBtn').addEventListener"))
  const sandbox={document,Blob,getLimits:engine.getLimits,URL:{createObjectURL(blob){savedBlob=blob;return 'blob:test'},revokeObjectURL(){revoked=true}},setTimeout:fn=>fn(),state:{lastResult:result,direction:'revToCost'},run(){},alert(){throw new Error('不应提示输入无效')}}
  vm.runInNewContext(`const $ = id => document.getElementById(id); ${exportHelper}\n${listener}`,sandbox)
  handlers.exportBtn()
  assert.equal(anchors[0].download,'ICT项目收益测算结果.html')
  assert.equal(anchors[0].clicked,true);assert.equal(anchors[0].removed,true);assert.equal(revoked,true)
  const output=await savedBlob.text()
  assert.match(output,/已知IT收入（含税）/);assert.match(output,/最大测算IT支出 98\.08 万元/)
 })


test('投资模式利润应扣除当年 CT 支出和 IT 折旧', () => {
  const cfg={...base,projectType:'advance',mode:'invest',years:2,depLife:2,itRevenue:212,ctRevenue:0,nominalIT:113,ctCost:53,revSchedule:[50,50]}
  const m=engine.buildModel(cfg)
  close(m.profit[0],0); close(m.profit[1],50)
})

test('首年没有任何收支时回收期不能被误判为零', () => {
  const cfg={...base,projectType:'advance',mode:'coop',years:3,itRevenue:106,ctRevenue:0,nominalIT:113,ctCost:0,revSchedule:[0,0,100],costSchedule:[0,100,0]}
  const m=engine.buildModel(cfg), metrics=engine.computeMetrics(m,cfg)
  close(metrics.staticPayback,3)
  assert.ok(metrics.dynamicPayback === Infinity)
})


test('前两年均无收支时继续等待实际开始回收', () => {
  const cfg={...base,projectType:'advance',mode:'coop',years:4,itRevenue:106,ctRevenue:0,nominalIT:113,ctCost:0,revSchedule:[0,0,0,100],costSchedule:[0,0,100,0]}
  const m=engine.buildModel(cfg), metrics=engine.computeMetrics(m,cfg)
  close(metrics.staticPayback,4)
  assert.equal(metrics.dynamicPayback,Infinity)
})


test('高价值 CT 收入占比大于10%即可，不应额外提高门槛', () => {
  const cfg={...base,projectType:'advance',highValue:true,itRevenue:89.995,ctRevenue:10.005}
  const result=engine.solveMaxCost(cfg)
  close(result.metrics.ctShare,0.10005,1e-10)
  assert.equal(result.feasible,true)
})


test('自定义毛利门槛同时影响正向和反向求解', () => {
 const limits={itMargin:0.20,overallMargin:0.08,npvr:0,highNpvr:0.12,irr:0.04,ctShare:0.10,payback:5,factor:0.94}
 const forward=engine.solveMaxCost({...base,limits,itRevenue:100})
 close(forward.x,100/1.06*0.80*1.13)
 const reverse=engine.solveMinRevenue({...base,limits,nominalIT:113})
 close(reverse.itRevenue,100/0.80*1.06)
})

test('自定义净现值率、IRR、回收期和CT占比实际参与判断', () => {
 const metrics={itMargin:0.25,overallMargin:0.20,npvr:0.13,staticPayback:2,dynamicPayback:2,irr:0.08}
 const limits={itMargin:0.20,overallMargin:0.15,npvr:0.10,highNpvr:0.15,irr:0.09,ctShare:0.20,payback:3,factor:0.80}
 assert.equal(engine.checkFinancial(metrics,{...base,limits}),true)
 assert.equal(engine.checkFinancial(metrics,{...base,limits:{...limits,payback:2}}),false)
 assert.equal(engine.checkFinancial(metrics,{...base,highValue:true,limits}),false)
 assert.equal(engine.checkFinancial(metrics,{...base,mode:'invest',limits}),false)
 const cfg={...base,projectType:'advance',highValue:true,itRevenue:90,ctRevenue:10,limits:{...limits,highNpvr:0,ctShare:0.20}}
 assert.equal(engine.solveMaxCost(cfg).feasible,false)
 const model=engine.buildModel({...cfg,nominalIT:113})
 close(model.actualIT,model.nominalIT*0.8)
})

test('导出报告记录自定义管控要求', () => {
 const result=engine.solveMaxCost({...base,itRevenue:100,limits:{itMargin:0.20,overallMargin:0.08,payback:4}})
 const report=engine.buildExportReport(result,'revToCost','','结果','时间')
 assert.match(report,/IT毛利率下限<\/th><td>20.00%/)
 assert.match(report,/回收期上限<\/th><td>4 年/)
})

test('连续输入分年比例时不重建输入框，同时即时更新合计', () => {
 const tableCode=html.slice(html.indexOf('function renderWeightTable('),html.indexOf('function run()'))
 const handlerCode=html.slice(html.indexOf("document.addEventListener('input', (e) => {"),html.indexOf("$('highValueCheck').addEventListener"))
 let writes=0, handler
 const elements={revScheduleSum:{innerHTML:''},costScheduleSum:{innerHTML:''}}
 for(const id of ['revScheduleBody','costScheduleBody']) Object.defineProperty(elements,id,{value:{set innerHTML(_value){writes++}}})
 const state={years:2,revSchedule:[0,0],costSchedule:[0,0]}
 const document={getElementById:id=>elements[id],addEventListener:(_event,callback)=>{handler=callback}}
 vm.runInNewContext(`const $=id=>document.getElementById(id); const padSchedule=a=>a; const num=v=>Number(v)||0; ${tableCode}\n${handlerCode}\nrenderRevSchedule();renderCostSchedule()`,{document,state})
 const initialWrites=writes
 for(const [name,values] of [['rev-weight-input',['2','25']],['cost-weight-input',['3','37']]]) for(const value of values) handler({target:{classList:{contains:n=>n===name},dataset:{index:'0'},value}})
 assert.equal(writes,initialWrites)
 assert.equal(state.revSchedule[0],25);assert.equal(state.costSchedule[0],37)
 assert.match(elements.revScheduleSum.innerHTML,/25\.0%/);assert.match(elements.costScheduleSum.innerHTML,/37\.0%/)
})

test('管控要求加载后点击测算能使用统一配置', async () => {
  const code=html.slice(html.indexOf('const limitFields='),html.indexOf('loadLimits();',html.indexOf('const limitFields='))+'loadLimits();'.length)
  const elements=new Map()
  const element=id=>{if(!elements.has(id))elements.set(id,{value:'',disabled:true,hidden:true,textContent:'',addEventListener(type,fn){this[type]=fn}});return elements.get(id)}
  const limits={itMargin:.03,overallMargin:.08,npvr:0,highNpvr:.12,irr:.04,ctShare:.1,payback:null,factor:.94}
  const context=vm.createContext({$:element,sessionStorage:{getItem:()=> 'test-token'},fetch:async url=>({ok:true,json:async()=>url.endsWith('/me')?{role:'ADMIN'}:limits})})
  vm.runInContext(code,context)
  await new Promise(resolve=>setImmediate(resolve))
  assert.equal(element('limitItMargin').value,3)
  assert.equal(element('limitItMargin').disabled,false)
  assert.equal(element('saveLimits').hidden,false)
  assert.equal(vm.runInContext('savedLimits.itMargin',context),.03)
  assert.match(html,/if \(!savedLimits\)/)
})
