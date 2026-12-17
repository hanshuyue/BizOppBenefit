import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import ts from 'typescript'

function settings() {
  const source = readFileSync('src/components/ModelSettings.vue', 'utf8').split('<script setup lang="ts">')[1].split('</script>')[0].replace(/^import .*$/gm, '')
  const calls = [], messages = [], discoveryCalls = [], testCalls = []
  const modelProviders = [{id:'deepseek',name:'DeepSeek',baseUrl:'https://api.deepseek.com',aliases:['deepseek'],suggestedModels:['deepseek-chat']},{id:'custom',name:'自定义',baseUrl:'',aliases:[],suggestedModels:[]}]
  const modelOrigin = url => {try{return new URL(url).origin}catch{return ''}}
  const detectModelProvider = (url,name='') => url ? (modelOrigin(url)==='https://api.deepseek.com'?'deepseek':'custom') : name.toLowerCase().includes('deepseek')?'deepseek':'custom'
  const context = { modelProviders, modelOrigin, detectModelProvider, crypto: { randomUUID: () => 'new-model' }, ref: value => ({ value }), computed: fn => ({ get value() { return fn() } }), onMounted: () => {}, ElMessage: Object.fromEntries(['error','warning','success'].map(key => [key, text => messages.push(text)])), ElMessageBox: { confirm: async () => {} }, Event: class {}, window: { dispatchEvent() {} }, modelSettingsApi: { get: async () => ({ data: { activeModelId: 'one', models: [{id:'one',name:'模型一',baseUrl:'https://one.example.com',model:'one',hasKey:true},{id:'two',name:'模型二',baseUrl:'https://two.example.com',model:'two',hasKey:true}] } }), update: async value => calls.push(JSON.parse(JSON.stringify(value))), available: async profile => {discoveryCalls.push({...profile});return {data:{models:['model-a','model-b']}}}, test: async (p, target) => {testCalls.push({prompt:p,target});return {data:{reply:'测试成功',latencyMs:123,model:target?.model||'one'}}} } }
  const compiled = ts.transpileModule(source + '\n globalThis.state = {load,add,remove,save,test,testEditing,setActive,applySuggestedModel,models,activeModelId,editingId,editing,dirty,prompt,reply,testError,testLatencyMs,fetchModels,selectProvider,nameChanged,connectionChanged,syncProvider,providerId,availableModels,discoveryError,discoveryHint,discovering,canReuseKey,selectedModel,modelNameChanged,chooseAvailableModel}', { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.None } }).outputText
  vm.runInNewContext(compiled, context)
  return { ...context.state, calls, messages, discoveryCalls, testCalls, modelSettingsApi:context.modelSettingsApi }
}
test('切换当前模型时提交整个列表，并让空密钥保留在服务端', async () => {
  const s=settings();await s.load();s.activeModelId.value='two';await s.save()
  assert.equal(s.calls[0].activeModelId,'two');assert.equal(s.calls[0].models.length,2)
  assert.equal(s.calls[0].models[0].apiKey,'');assert.equal(s.calls[0].models[1].apiKey,'')
})
test('新模型缺少密钥时禁止提交；删除当前模型后选中剩余模型', async () => {
  const s=settings();await s.load();s.add();await s.save();assert.equal(s.calls.length,0)
  await s.remove();assert.equal(s.models.value.length,2)
  s.editingId.value='one';await s.remove();assert.equal(s.activeModelId.value,'two')
})
test('发送自定义测试问题不会将配置标记为未保存', async () => {
  const s=settings();await s.load();s.prompt.value='测试问题';await s.test();assert.equal(s.dirty.value,false);assert.equal(s.reply.value,'测试成功')
})

test('按服务商选择地址并获取真实列表，获取本身不保存配置', async () => {
  const s=settings();await s.load();await s.fetchModels()
  assert.equal(s.discoveryCalls[0].id,'one');assert.equal(s.discoveryCalls[0].apiKey,'')
  assert.deepEqual(Array.from(s.availableModels.value),['model-a','model-b']);assert.equal(s.dirty.value,false);assert.equal(s.calls.length,0)
  s.selectProvider('deepseek');assert.equal(s.editing.value.baseUrl,'https://api.deepseek.com');assert.equal(s.editing.value.model,'');assert.equal(s.canReuseKey(s.editing.value),false)
  await s.fetchModels();assert.equal(s.discoveryCalls.length,1);assert.match(s.discoveryError.value,/API Key/)
})
test('新配置名称识别 DeepSeek，仍可手动填写自定义模型并保存', async () => {
  const s=settings();await s.load();s.add();s.editing.value.name='DeepSeek 日常问答';s.nameChanged()
  assert.equal(s.providerId.value,'deepseek');assert.equal(s.editing.value.baseUrl,'https://api.deepseek.com')
  s.editing.value.apiKey='new-key';s.editing.value.model='custom-model';await s.save()
  assert.equal(s.calls[0].models[2].model,'custom-model')
})
test('切换编辑配置后丢弃过期的模型列表响应，失败保留当前模型', async () => {
  const s=settings();await s.load();let finish
  s.modelSettingsApi.available=()=>new Promise(resolve=>{finish=resolve})
  const pending=s.fetchModels();s.editingId.value='two';s.syncProvider();finish({data:{models:['wrong-profile-model']}});await pending
  assert.equal(s.availableModels.value.length,0)
  s.modelSettingsApi.available=async()=>{throw {response:{data:{message:'服务未提供列表，可手动填写'}}}}
  await s.fetchModels();assert.equal(s.editing.value.model,'two');assert.match(s.discoveryError.value,/手动填写/)
})


test('模型名直接输入后可立即保存，列表选择只辅助填入且不覆盖后续手填', async () => {
  const s=settings();await s.load()
  s.editing.value.model='manual-without-enter';s.modelNameChanged();await s.save()
  assert.equal(s.calls[0].models[0].model,'manual-without-enter')
  await s.fetchModels();s.chooseAvailableModel('model-b');assert.equal(s.editing.value.model,'model-b')
  s.editing.value.model='manual-after-selection';s.modelNameChanged();assert.equal(s.selectedModel.value,'')
  s.chooseAvailableModel('not-in-list');assert.equal(s.editing.value.model,'manual-after-selection')
})

test('未保存的新配置可直接测试连通性并展示耗时，且不修改已保存配置', async () => {
  const s=settings();await s.load()
  s.add();s.selectProvider('deepseek');s.applySuggestedModel('deepseek-chat');s.editing.value.apiKey='draft-key'
  s.prompt.value='你好';await s.testEditing()
  assert.equal(s.calls.length,0)
  assert.equal(s.testCalls[0].target.model,'deepseek-chat')
  assert.equal(s.testCalls[0].target.apiKey,'draft-key')
  assert.equal(s.reply.value,'测试成功');assert.equal(s.testLatencyMs.value,123)
  s.setActive('two');assert.equal(s.activeModelId.value,'two');assert.equal(s.dirty.value,true)
})
