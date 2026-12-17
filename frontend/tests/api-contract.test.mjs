import { after, before, test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'

let yuanToWan, wanToYuan, mergeSavedOpportunity, solutionSaveErrorMessage, solutionActionErrorMessage, MAX_SOLUTION_FILE_SIZE
let loginErrorMessage, registrationErrorMessage, detectModelProvider
let server, api, ecosystemApi, solutionApi, modelSettingsApi, authApi, userApi, opportunityApi, opportunityImportApi, dashboardStage, dashboardStatus, districtStatistics, industryStatistics, stageAmountSummary, formatAmountWan, solutionFileErrorMessage
let requests = []

before(async () => {
  server = await createServer({ configFile: false, cacheDir: 'node_modules/.vite-test-cache', server: { middlewareMode: true, hmr: false }, appType: 'custom' })
  ;({ detectModelProvider } = await server.ssrLoadModule('/src/utils/modelProviders.ts'))
  ;({ yuanToWan, wanToYuan } = await server.ssrLoadModule('/src/utils/money.ts'))
  ;({ mergeSavedOpportunity } = await server.ssrLoadModule('/src/utils/opportunitySave.ts'))
  ;({ api } = await server.ssrLoadModule('/src/api/client.ts'))
  ;({ ecosystemApi } = await server.ssrLoadModule('/src/api/ecosystem.ts'))
  ;({ solutionApi, solutionFileErrorMessage, solutionSaveErrorMessage, solutionActionErrorMessage, MAX_SOLUTION_FILE_SIZE } = await server.ssrLoadModule('/src/api/solution.ts'))
  ;({ modelSettingsApi } = await server.ssrLoadModule('/src/api/modelSettings.ts'))
  ;({ authApi } = await server.ssrLoadModule('/src/api/auth.ts'))
  ;({ loginErrorMessage, registrationErrorMessage } = await server.ssrLoadModule('/src/utils/authErrors.ts'))
  ;({ userApi } = await server.ssrLoadModule('/src/api/user.ts'))
  ;({ opportunityApi } = await server.ssrLoadModule('/src/api/opportunity.ts'))
  ;({ opportunityImportApi } = await server.ssrLoadModule('/src/api/opportunityImport.ts'))
  ;({ dashboardStage, dashboardStatus, districtStatistics, industryStatistics, stageAmountSummary, formatAmountWan } = await server.ssrLoadModule('/src/utils/dashboard.ts'))
  api.defaults.adapter = async (config) => {
    requests.push(config)
    return { data: {}, status: 200, statusText: 'OK', headers: {}, config }
  }
})

after(async () => { await server?.close() })

function last(method, url) {
  const request = requests.pop()
  assert.equal(request.method, method)
  assert.equal(request.baseURL, '/api')
  assert.equal(request.url, url)
  return request
}

test('登录和注册限流时提示稍后重试', () => {
  assert.match(loginErrorMessage(429), /频繁.*稍后/)
  assert.match(registrationErrorMessage(429), /频繁.*稍后/)
  assert.match(loginErrorMessage(401), /账号或密码/)
  assert.match(registrationErrorMessage(409), /已存在/)
  assert.match(loginErrorMessage(undefined), /网络/)
})

test('生态库请求保留筛选、版本和表单参数', async () => {
  const query = { keyword: '伙伴', industry: '教育', page: 2, size: 20 }
  await ecosystemApi.list(query)
  assert.deepEqual(last('get', '/ecosystem').params, query)
  await ecosystemApi.industries()
  last('get', '/ecosystem/industries')
  const form = { partnerName: '测试', industry: '教育', version: 3 }
  await ecosystemApi.create(form)
  assert.deepEqual(JSON.parse(last('post', '/ecosystem').data), form)
  await ecosystemApi.update(12, form)
  assert.deepEqual(JSON.parse(last('put', '/ecosystem/12').data), form)
  await ecosystemApi.delete(12, 3)
  assert.deepEqual(last('delete', '/ecosystem/12').params, { version: 3 })
})

test('方案库保留上传、下载和评价请求', async () => {
  await solutionApi.list('方案')
  assert.deepEqual(last('get', '/solutions').params, { keyword: '方案' })
  const form = new FormData()
  form.append('name', '测试方案')
  await solutionApi.create(form)
  assert.equal(last('post', '/solutions').data, form)
  await solutionApi.update(8, form)
  assert.equal(last('put', '/solutions/8').data, form)
  await solutionApi.delete(8, 2)
  assert.deepEqual(last('delete', '/solutions/8').params, { version: 2 })
  await solutionApi.detail(8)
  last('get', '/solutions/8')
  await solutionApi.file(8, true)
  const file = last('get', '/solutions/8/file')
  assert.deepEqual(file.params, { preview: true })
  assert.equal(file.responseType, 'blob')
  await solutionApi.review(8, { score: 5, comment: '好' })
  assert.deepEqual(JSON.parse(last('post', '/solutions/8/reviews').data), { score: 5, comment: '好' })
})

test('模型设置保留请求内容并共用认证客户端', async () => {
  api.defaults.headers.common.Authorization = 'Bearer test-token'
  await modelSettingsApi.get()
  assert.equal(last('get', '/model-settings').headers.Authorization, 'Bearer test-token')
  const settings = { baseUrl: 'https://example.test', model: 'demo', apiKey: 'test-key' }
  await modelSettingsApi.update(settings)
  assert.deepEqual(JSON.parse(last('put', '/model-settings').data), settings)
  await modelSettingsApi.test('测试')
  assert.deepEqual(JSON.parse(last('post', '/model-settings/test').data), { prompt: '测试' })
  await modelSettingsApi.test('草稿测试', { id: 'one', baseUrl: 'https://example.test/v1', model: 'demo', apiKey: '' })
  assert.deepEqual(JSON.parse(last('post', '/model-settings/test').data), { prompt: '草稿测试', id: 'one', baseUrl: 'https://example.test/v1', model: 'demo', apiKey: '' })
  await modelSettingsApi.available({id:'one',name:'演示',baseUrl:'https://example.test/v1',model:'',apiKey:''})
  const discovery=last('post','/model-settings/available-models')
  assert.deepEqual(JSON.parse(discovery.data),{id:'one',baseUrl:'https://example.test/v1',apiKey:''});assert.equal(discovery.timeout,35000)
  delete api.defaults.headers.common.Authorization
})

test('认证接口保持登录、资料和退出请求契约', async () => {
  const registration = { username: '13800000000', displayName: '测试用户', password: 'test-password', role: 'CLIENT', industries: ['教育'] }
  await authApi.register(registration)
  assert.deepEqual(JSON.parse(last('post', '/auth/register').data), registration)
  const credentials = { username: 'test-user', password: 'test-password' }
  await authApi.login(credentials)
  assert.deepEqual(JSON.parse(last('post', '/auth/login').data), credentials)
  await authApi.me()
  last('get', '/auth/me')
  await authApi.changePassword({ oldPassword: 'old-test', newPassword: 'new-test' })
  assert.deepEqual(JSON.parse(last('post', '/auth/password').data), { oldPassword: 'old-test', newPassword: 'new-test' })
  const form = new FormData()
  form.append('file', new Blob(['test'], { type: 'image/png' }), 'avatar.png')
  await authApi.uploadAvatar(form)
  assert.equal(last('put', '/auth/avatar').data, form)
  await authApi.resetAvatar()
  last('delete', '/auth/avatar')
  await authApi.logout()
  last('post', '/auth/logout')
})

test('账号管理接口保持创建、状态和授权请求契约', async () => {
  await userApi.list()
  last('get', '/users')
  const user = { username: 'test-user', displayName: '测试', password: 'test-password', role: 'CLIENT', industries: ['教育'] }
  await userApi.create(user)
  assert.deepEqual(JSON.parse(last('post', '/users').data), user)
  await userApi.setEnabled(7, false)
  const status = last('put', '/users/7/enabled')
  assert.deepEqual(status.params, { value: false })
  assert.equal(status.data, null)
  await userApi.accountHistory(7)
  last('get', '/users/7/account-history')
  await userApi.enabledHistory(7)
  last('get', '/users/7/enabled-history')
  await userApi.industryHistory(7)
  last('get', '/users/7/industry-history')
  await userApi.roleHistory(7)
  last('get', '/users/7/role-history')
  await userApi.updateRole(7, 'SUPPORT')
  assert.deepEqual(JSON.parse(last('put', '/users/7/role').data), { role: 'SUPPORT' })
  await userApi.resetPassword(7, 'new-test-password')
  assert.deepEqual(JSON.parse(last('put', '/users/7/password').data), { newPassword: 'new-test-password' })
  await userApi.industries(7)
  last('get', '/users/7/industries')
  await userApi.updateIndustries(7, ['教育'])
  assert.deepEqual(JSON.parse(last('put', '/users/7/industries').data), { industries: ['教育'] })
})

test('商机读取及导出接口保持请求路径和文件类型', async () => {
  await opportunityApi.list()
  last('get', '/opportunities')
  await opportunityApi.exportSpecialBonds()
  assert.equal(last('get', '/opportunities/special-bonds/export.xlsx').responseType, 'blob')
  await opportunityApi.updateStatus(12, '搁置', 3)
  assert.deepEqual(JSON.parse(last('put', '/opportunities/12/status').data), { status: '搁置', version: 3 })
  await opportunityApi.delete(12, 4)
  assert.deepEqual(last('delete', '/opportunities/12').params, { version: 4 })
  await opportunityApi.history(12)
  last('get', '/opportunities/12/history')
  await opportunityApi.followUps(12)
  last('get', '/opportunities/12/follow-ups')
  await opportunityApi.exportExcel()
  assert.equal(last('get', '/opportunities/export.xlsx').responseType, 'blob')
  await opportunityApi.exportExcel(12)
  assert.equal(last('get', '/opportunities/12/export.xlsx').responseType, 'blob')
})

test('商机写入保留请求参数和版本号', async () => {
  const form = { code: 'T-1', name: '测试', industry: '教育', amount: null, tenderDate: null, version: 2 }
  await opportunityApi.create(form)
  assert.deepEqual(JSON.parse(last('post', '/opportunities').data), form)
  await opportunityApi.update(12, form)
  assert.deepEqual(JSON.parse(last('put', '/opportunities/12').data), form)
  const progress = { partner: '伙伴', overview: '概述', blockers: '', progressStatus: '', genericProjectCode: '', version: 2 }
  await opportunityApi.updateProgress(12, progress)
  assert.deepEqual(JSON.parse(last('put', '/opportunities/12/progress').data), progress)
  const closure = { closureStatus: '完成', closureDate: null, closureSummary: '总结', version: 3 }
  await opportunityApi.updateClosure(12, closure)
  assert.deepEqual(JSON.parse(last('put', '/opportunities/12/closure').data), closure)
  await opportunityApi.addFollowUp(12, { content: '跟进', nextPlan: '计划' })
  assert.deepEqual(JSON.parse(last('post', '/opportunities/12/follow-ups').data), { content: '跟进', nextPlan: '计划' })
})

test('商机版本冲突向页面传递原始错误', async () => {
  const original = api.defaults.adapter
  const conflict = { response: { status: 409 } }
  try {
    api.defaults.adapter = async () => { throw conflict }
    await assert.rejects(opportunityApi.updateProgress(12, { version: 1 }), error => error === conflict)
  } finally {
    api.defaults.adapter = original
  }
})

test('商机模型辅助请求保持场景和伙伴参数', async () => {
  await opportunityApi.scenes(12)
  last('get', '/opportunities/12/scenes')
  await opportunityApi.summary(12)
  last('post', '/opportunities/12/summary')
  await opportunityApi.partners(12, '智慧园区')
  assert.deepEqual(JSON.parse(last('post', '/opportunities/12/partners').data), { scene: '智慧园区' })
})

test('驾驶舱阶段判断保留闭环优先与现有初始记录规则', () => {
  assert.equal(dashboardStage({}), 'initial')
  assert.equal(dashboardStage({ overview: '项目概述' }), 'progress')
  assert.equal(dashboardStage({ mobile_initial: true, overview: '初始概述' }), 'initial')
  assert.equal(dashboardStage({ mobile_initial: true, overview: '初始概述', latestFollowUp: '已跟进' }), 'progress')
  assert.equal(dashboardStage({ partner: '伙伴', closure_summary: '已闭环' }), 'closure')
})

test('方案附件错误提示区分不存在、不支持预览与网络故障', () => {
  assert.equal(solutionFileErrorMessage(404, true), '方案不存在或暂无附件')
  assert.equal(solutionFileErrorMessage(422, true), '此附件无法预览，请下载查看')
  assert.equal(solutionFileErrorMessage(undefined, true), '预览失败，请检查网络或稍后重试')
  assert.equal(solutionFileErrorMessage(500, false), '下载失败，请检查网络或稍后重试')
})
test('商机金额在元和万元之间换算，保留分及空值', () => {
  assert.equal(yuanToWan(12345.67), 1.234567)
  assert.equal(wanToYuan(1.234567), 12345.67)
  assert.equal(wanToYuan(0.000001), 0.01)
  assert.equal(yuanToWan(null), null)
  assert.equal(wanToYuan(null), null)
})

test('看板按商机状态分组，未知状态不会被隐藏', () => {
  for (const status of ['跟进','暂停','签约','终止']) assert.equal(dashboardStatus({ business_status: status }), status)
  assert.equal(dashboardStatus({ business_status: '其他' }), '未识别')
  assert.equal(dashboardStatus({}), '未识别')
})

test('保存结果立即更新本地列表，刷新失败时仍保留最新版本', () => {
  const rows = [{ id: 1, version: 2, name: '旧名称', latestFollowUp: '跟进' }]
  const updated = mergeSavedOpportunity(rows, { id: 1, version: 3, name: '已保存' })
  assert.deepEqual(updated, [{ id: 1, version: 3, name: '已保存', latestFollowUp: '跟进' }])
  assert.equal(rows[0].version, 2)
  assert.deepEqual(mergeSavedOpportunity(updated, { id: 2, version: 0, name: '新商机' }).map(row => row.id), [2, 1])
})

test('方案附件上限及保存异常提示', () => {
  assert.equal(MAX_SOLUTION_FILE_SIZE, 10 * 1024 * 1024)
  assert.match(solutionSaveErrorMessage(413), /10MB/)
  assert.match(solutionSaveErrorMessage(409), /更新/)
  assert.match(solutionSaveErrorMessage(502), /未确认/)
  assert.match(solutionSaveErrorMessage(undefined), /未确认/)
})

test('方案删除与评价区分版本冲突和结果不确定', () => {
  assert.match(solutionActionErrorMessage(409, '删除'), /更新/)
  assert.match(solutionActionErrorMessage(409, '评价'), /冲突/)
  assert.match(solutionActionErrorMessage(503, '删除'), /未确认/)
  assert.match(solutionActionErrorMessage(undefined, '评价'), /未确认/)
})

test('区县统计按阶段和状态计数并保留未填写区县', () => {
 const result=districtStatistics([{district:'德城区',business_status:'跟进',progress_status:'需求沟通'},{district:'德城区',business_status:'暂停'},{district:'',business_status:'签约',closure_status:'已签约'}])
 assert.deepEqual(result[0],{name:'德城区',total:2,initial:1,progress:1,closure:0,follow:1,paused:1,signed:0,terminated:0,amountFen:0n,missingAmount:2})
 assert.equal(result[1].name,'未填写区县');assert.equal(result[1].closure,1);assert.equal(result[1].signed,1)
 assert.deepEqual(districtStatistics([]),[])
})


test('行业统计按四种商机状态计数并保留未填写行业', () => {
 const result=industryStatistics([{industry:'金融',business_status:'跟进'},{industry:'金融',business_status:'终止'},{industry:'',business_status:'签约'}])
 const finance=result.find(item=>item.name==='金融')
 assert.deepEqual([finance.follow,finance.paused,finance.signed,finance.terminated],[1,0,0,1])
 assert.equal(result.find(item=>item.name==='未填写行业').signed,1)
})


test('阶段金额汇总按当前阶段分类，空金额单独统计且按分精确相加', () => {
 const data=stageAmountSummary([
  {amount:10000.01}, {amount:0}, {amount:null},
  {amount:230000,overview:'已跟进'}, {amount:'0.09',partner:'测试'},
  {amount:50000.01,closure_status:'已签约',overview:'已跟进'},
 ])
 assert.deepEqual(data.stages.map(row=>[row.stage,row.count,row.missing,formatAmountWan(row.amountFen)]),[
  ['initial',3,1,'1.000001'],['progress',2,0,'23.000009'],['closure',1,0,'5.000001']
 ])
 assert.deepEqual([data.total.count,data.total.missing,formatAmountWan(data.total.amountFen)],[6,1,'29.000011'])
 assert.equal(formatAmountWan(stageAmountSummary([]).total.amountFen),'0')
})


test('区县和行业金额各自分组，按分求和并排除未填金额', () => {
 const rows=[{district:'德城区',industry:'教育',amount:10000.01},{district:'德城区',industry:'教育',amount:'0.09'},{district:'德城区',industry:'医疗',amount:null},{district:'',industry:'教育',amount:20000}]
 const districts=districtStatistics(rows),industries=industryStatistics(rows)
 const district=districts.find(row=>row.name==='德城区'),education=industries.find(row=>row.name==='教育')
 assert.equal(formatAmountWan(district.amountFen),'1.00001');assert.equal(district.missingAmount,1)
 assert.equal(formatAmountWan(education.amountFen),'3.00001');assert.equal(education.missingAmount,0)
 assert.equal(industries.find(row=>row.name==='医疗').missingAmount,1)
})


test('终止商机保留数量但不计入阶段、区县和行业金额', () => {
 const rows=[
  {district:'德城区',industry:'教育',business_status:'跟进',amount:10000},
  {district:'德城区',industry:'教育',business_status:'终止',amount:90000,closure_status:'终止'},
  {district:'德城区',industry:'教育',business_status:'终止',amount:null},
  {district:'德城区',industry:'教育',business_status:'暂停',amount:20000},
  {district:'德城区',industry:'教育',business_status:'签约',amount:30000},
 ]
 const stage=stageAmountSummary(rows), district=districtStatistics(rows)[0], industry=industryStatistics(rows)[0]
 assert.equal(stage.total.count,5);assert.equal(stage.total.missing,0);assert.equal(formatAmountWan(stage.total.amountFen),'6')
 assert.equal(stage.stages.find(row=>row.stage==='closure').count,1)
 for(const group of [district,industry]){assert.equal(group.total,5);assert.equal(group.terminated,2);assert.equal(group.missingAmount,0);assert.equal(formatAmountWan(group.amountFen),'6')}
 const restarted=stageAmountSummary([{business_status:'跟进',amount:90000}]);assert.equal(formatAmountWan(restarted.total.amountFen),'9')
})


test('服务商识别优先使用地址，自定义代理不会因模型名称被改成官方地址', () => {
  assert.equal(detectModelProvider('', 'DeepSeek 日常问答'), 'deepseek')
  assert.equal(detectModelProvider('', '通义千问'), 'qwen')
  assert.equal(detectModelProvider('', '智谱 GLM'), 'zhipu')
  assert.equal(detectModelProvider('', 'Kimi 长文本'), 'moonshot')
  assert.equal(detectModelProvider('', '火山方舟 豆包'), 'volcengine')
  assert.equal(detectModelProvider('', '硅基流动 DeepSeek'), 'siliconflow')
  assert.equal(detectModelProvider('', 'OpenRouter DeepSeek'), 'openrouter')
  assert.equal(detectModelProvider('', 'GPT 问答'), 'openai')
  assert.equal(detectModelProvider('https://api.siliconflow.cn/v1', 'DeepSeek'), 'siliconflow')
  assert.equal(detectModelProvider('https://proxy.example.com/v1', 'DeepSeek'), 'custom')
})

test('商机智能导入接口保持路径、超时和请求参数契约', async () => {
  await opportunityImportApi.meta()
  last('get', '/opportunities/import/meta')
  const form = new FormData()
  form.append('mode', 'auto')
  await opportunityImportApi.recognizeFile(form)
  const fileReq = last('post', '/opportunities/import/recognize-file')
  assert.equal(fileReq.data, form)
  assert.equal(fileReq.timeout, 150000)
  await opportunityImportApi.recognizeText('测试商机文本', '金额单位万元')
  const textReq = last('post', '/opportunities/import/recognize-text')
  assert.deepEqual(JSON.parse(textReq.data), { text: '测试商机文本', instruction: '金额单位万元' })
  assert.equal(textReq.timeout, 150000)
  const remapPayload = { headers: ['名称'], rows: [['测试']], mapping: { '0': 'name' }, amountUnit: 'WAN', appendUnmappedToOverview: false }
  await opportunityImportApi.remap(remapPayload)
  assert.deepEqual(JSON.parse(last('post', '/opportunities/import/remap').data), remapPayload)
  const commitItems = [{ action: 'CREATE', name: '测试商机', industry: '教育' }]
  await opportunityImportApi.commit(commitItems)
  assert.deepEqual(JSON.parse(last('post', '/opportunities/import/commit').data), { items: commitItems })
})
