import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import ts from 'typescript'

test('重新打开时先隐藏草稿；历史加载失败保持隐藏，撤权记录不再恢复', async () => {
 const component=readFileSync('src/components/SystemAssistant.vue','utf8')
 assert.match(component,/<div v-if="draft && historyVerified" class="draft">/)
 const script=component.slice(component.indexOf('const open=ref'),component.indexOf('async function saveDraft()'))
 const pending=[]
 const context={ref:value=>({value}),onMounted:()=>{},onBeforeUnmount:()=>{},api:{get:()=>new Promise((resolve,reject)=>pending.push({resolve,reject}))}}
 const source=ts.transpileModule(`${script}\n({openAssistant,loadHistory,draft,historyVerified,messages})`,{compilerOptions:{target:ts.ScriptTarget.ES2022}}).outputText
 const app=vm.runInNewContext(source,context)
 app.draft.value={id:7,text:'待保存的跟进摘要'}
 app.historyVerified.value=true
 app.openAssistant()
 assert.equal(app.historyVerified.value,false)
 pending[0].reject(new Error('网络中断'))
 await new Promise(setImmediate)
 assert.equal(app.historyVerified.value,false)
 assert.equal(app.draft.value.text,'待保存的跟进摘要')
 const reload=app.loadHistory()
 pending[1].resolve({data:[{id:7,question:'商机跟进摘要：测试',answer:'已隐藏',hidden:true}]})
 await reload
 assert.equal(app.historyVerified.value,true)
 assert.equal(app.draft.value,null)
})
