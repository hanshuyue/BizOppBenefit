import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'
import { createSSRApp, ref, nextTick, effectScope } from 'vue'
import { ID_INJECTION_KEY, ZINDEX_INJECTION_KEY } from 'element-plus'
import { renderToString } from 'vue/server-renderer'

let server, Directory, Form, install
before(async () => {
  server = await createServer({
    configFile: false, plugins: [vue()], cacheDir: 'node_modules/.vite-directory-test', optimizeDeps:{noDiscovery:true,include:[]},
    server: { middlewareMode: true, hmr: false }, appType: 'custom'
  })
  install = (await server.ssrLoadModule('/src/element.ts')).installElementComponents
  Directory = (await server.ssrLoadModule('/src/components/ModuleDirectory.vue')).default
  Form = (await server.ssrLoadModule('/src/components/ModuleRecordForm.vue')).default
})
after(async () => { await server?.close() })
async function render(component, props) {
  const app = createSSRApp(component, props)
  app.provide(ZINDEX_INJECTION_KEY,{current:0})
  app.provide(ID_INJECTION_KEY,{prefix:1,current:0})
  install(app)
  return renderToString(app)
}

const item = {
  id:'sample', name:'走访登记表', menuGroup:'客户服务', menuLabel:'走访登记',
  fields:[{label:'客户名称',type:'text',required:true}], recordCount:36, revision:1
}
test('目录按分组显示，普通用户不显示管理员统计', async () => {
  const props = {modules:[item],admin:false}
  const html = await render(Directory, props)
  assert.match(html,/客户服务/)
  assert.match(html,/走访登记/)
  assert.doesNotMatch(html,/36 条记录|提交记录/)
  assert.match(await render(Directory,{...props,admin:true}),/36 条记录/)
  assert.doesNotMatch(await render(Directory,{modules:[],admin:false}),/智能模块管理/)
})
test('填报和记录分开，目录详情提供去填报及导出入口', async () => {
  const html = await render(Form,{module:item})
  assert.match(html,/客户名称/)
  assert.match(html,/提交记录/)
  assert.doesNotMatch(html,/导出 Excel|我的记录|全部记录|<table/)
  const detail = await render(Directory,{modules:[item],selected:item,admin:false})
  assert.match(detail,/去填报/)
  assert.match(detail,/我的记录/)
  assert.match(detail,/导出 Excel/)
  assert.match(detail,/搜索所有字段内容/)
  assert.match(detail,/字段筛选/)
  assert.doesNotMatch(detail,/提交记录<\/button>|客户名称必填|保存修改/)
})

test('多个分组和模块可同时展开，切换页面和发布不会关闭已有菜单',async()=>{
  const {useSidebarExpansion}=await server.ssrLoadModule('/src/components/useSidebarExpansion.ts')
  const scope=effectScope()
  const target=ref()
  const [a,b]=scope.run(()=>[useSidebarExpansion(target),useSidebarExpansion(ref())])
  try {
    a.expanded.value=true
    a.toggleModule('first')
    b.expanded.value=true
    b.toggleModule('other')
    a.toggleModule('second')
    target.value='new'
    await nextTick()
    target.value=undefined
    await nextTick()
    assert.equal(a.expanded.value,true)
    assert.equal(b.expanded.value,true)
    assert.deepEqual([...a.openedModules],['first','second','new'])
    a.toggleModule('second')
    a.expanded.value=false
    await nextTick()
    assert.equal(b.expanded.value,true)
    assert.deepEqual([...b.openedModules],['other'])
    a.expanded.value=true
    assert.deepEqual([...a.openedModules],['first','new'])
  } finally { scope.stop() }
})

test('三级菜单首次加载时展开当前模块，只高亮当前目录', async () => {
  const Sidebar = (await server.ssrLoadModule('/src/components/SidebarGroup.vue')).default
  const html = await render(Sidebar, {
    name:'group',label:'客户服务',current:false,activePage:'directory-sample',
    items:[item,{...item,id:'second',menuLabel:'回访'}]
  })
  const captions = [...html.matchAll(/<button[^>]*module-action[^>]*>(.*?)<\/button>/gs)].map(m=>m[1].replace(/<[^>]+>/g,'').trim())
  assert.deepEqual(captions,['新增填报','记录目录','新增填报','记录目录'])
  assert.match(html,/aria-expanded="true" aria-controls="actions-sample"/)
  assert.match(html,/aria-expanded="false" aria-controls="actions-second"/)
  assert.match(html,/id="actions-sample" role="group" aria-label="走访登记"/)
  assert.equal(html.match(/aria-current="page"/g)?.length,1)
  assert.match(html,/aria-current="page"[^>]*title="走访登记 · 记录目录"/)
})

test('有表单日期时显示周期筛选，导出按钮标明所选周期', async () => {
  const dated={...item, fields:[...item.fields,{label:'填写日期',type:'date',required:false}]}
  const detail=await render(Directory,{modules:[dated],selected:dated,admin:false})
  assert.match(detail,/周期筛选/)
  assert.match(detail,/开始日期/)
  assert.match(detail,/结束日期/)
  assert.match(detail,/填写日期/)
  const Export=(await server.ssrLoadModule('/src/components/ModuleExport.vue')).default
  const period={index:1,unit:'quarter',year:2024,part:4}
  assert.match(await render(Export,{item:dated,query:{keyword:'',filters:[],period}}),/导出2024年第4季度/)
  assert.match(await render(Export,{item:dated,recordId:'sample-id'}),/单独导出该条记录/)
  assert.match(await render(Directory,{modules:[item],selected:item,admin:false}),/模块添加日期字段后/)
})

test('发布同组二级标题后直接展开新模块的填报和目录入口',async()=>{
  const Sidebar=(await server.ssrLoadModule('/src/components/SidebarGroup.vue')).default
  const html=await render(Sidebar,{
    name:'group',label:'客户服务',current:false,activePage:'module-builder',
    revealId:'new',items:[item,{...item,id:'new',menuLabel:'售后回访'}]
  })
  assert.match(html,/aria-expanded="true" aria-controls="actions-new"/)
  assert.match(html,/aria-expanded="false" aria-controls="actions-sample"/)
  assert.match(html,/售后回访 · 新增填报/)
  assert.match(html,/售后回访 · 记录目录/)
  assert.doesNotMatch(html,/aria-current="page"/)
})

test('菜单树可管理空分组和已有模块，管理员可操作其他管理员创建的模块',async()=>{
  const Tree=(await server.ssrLoadModule('/src/components/ModuleTree.vue')).default
  const props={titles:['客户服务','空分组'],owned:['客户服务','空分组'],items:[{...item,mine:true,enabled:true}],busy:false}
  const html=await render(Tree,props)
  assert.match(html,/暂无自定义二级标题/)
  assert.match(html,/改名 \/ 移动/)
  assert.match(html,/修改一级标题/)
  assert.match(html,/新增二级标题/)
  assert.match(await render(Tree,{...props,owned:[],items:[item]}),/改名 \/ 移动|修改一级标题|编辑表单/)
  const Manager=(await server.ssrLoadModule('/src/components/ModuleManager.vue')).default
  assert.match(await render(Manager,{items:[],refresh:async()=>{}}),/新增一级标题/)
})

test('编辑记录时回显选项和星级，联系方式使用电话和邮箱输入框',async()=>{
  const fields=['select','radio','multi','rating','phone','email'].map(type=>({label:type,type,options:['客户','渠道']}))
  const answers=['客户','渠道','客户、渠道','4','13800000000','test@example.com'].map(value=>({value,display:value}))
  const html=await render(Form,{module:{...item,fields},record:{id:'r',answers}})
  assert.match(html,/value="渠道"[^>]*checked type="radio"/)
  assert.match(html,/aria-valuenow="4"/)
  for(const name of ['el-select','el-radio-group','el-checkbox-group','el-rate','type="tel"','type="email"','保存修改'])
    assert.ok(html.includes(name),name)
  assert.equal(html.match(/type="checkbox"[^>]*checked/g)?.length,2)
})

test('仅填报和只读角色只显示被授权的菜单，禁止导出时不显示按钮',async()=>{
  const Sidebar=(await server.ssrLoadModule('/src/components/SidebarGroup.vue')).default
  const params={name:'group',label:'客户服务',current:false}
  const read={...item,access:{scope:'all',submit:false,editOwn:false,exportRecords:false}}
  const submit={...item,access:{...read.access,scope:'none',submit:true}}
  const readMenu=await render(Sidebar,{...params,items:[read]})
  assert.doesNotMatch(readMenu,/新增填报/)
  assert.match(readMenu,/记录目录/)
  const submitMenu=await render(Sidebar,{...params,items:[submit]})
  assert.match(submitMenu,/新增填报/)
  assert.doesNotMatch(submitMenu,/记录目录/)
  const detail=await render(Directory,{modules:[read],selected:read,admin:false})
  assert.match(detail,/全部记录/)
  assert.doesNotMatch(detail,/去填报|导出 Excel/)
})

test('权限面板展示三个业务角色、仅填报状态和跨部门授权提示',async()=>{
  const Panel=(await server.ssrLoadModule('/src/components/ModulePermissions.vue')).default
  const {copyPermissions}=await server.ssrLoadModule('/src/api/modules.ts')
  const modelValue=copyPermissions()
  assert.equal(modelValue.supervisor.scope,'all')
  assert.equal(modelValue.supervisor.submit,false)
  assert.equal(modelValue.supervisor.editAll,true)
  modelValue.client={scope:'none',submit:true,editOwn:false,exportRecords:false}
  assert.equal(modelValue.support.scope,'own')
  const html=await render(Panel,{modelValue})
  assert.equal(html.match(/固定权限/g)?.length,2)
  assert.doesNotMatch(html,/aria-label="部门经理新增填报"/)
  for(const text of ['部门经理','支撑经理','客户经理','仅填报','跨行业、跨部门','确认模块角色']) assert.ok(html.includes(text))
})

test('管理页按分组显示命中项，过滤结果不会改变分组删除权限',async()=>{
  const Tree=(await server.ssrLoadModule('/src/components/ModuleTree.vue')).default
  const titles=['客户服务','内部协作']
  const items=[item,{...item,id:'other',menuLabel:'工单',menuGroup:'内部协作'}]
  const props={titles,owned:titles,items,busy:false,filtered:true,query:'走访',matches:[item]}
  const html=await render(Tree,props)
  assert.match(html,/走访登记 更多操作/)
  assert.match(html,/编辑表单/)
  assert.match(html,/角色权限/)
  assert.doesNotMatch(html,/内部协作/)
  assert.match(html,/请先移出全部模块/)
  assert.match(await render(Tree,{...props,matches:[]}),/没有匹配的模块/)
  const Manager=(await server.ssrLoadModule('/src/components/ModuleManager.vue')).default
  const page=await render(Manager,{items,refresh:async()=>{}})
  for(const label of ['菜单结构','模块列表','回收站','搜索模块名称或菜单标题']) assert.ok(page.includes(label))
})

test('拖入组件时生成独立字段，排序保护历史字段并限制总数',async()=>{
  const {place}=await server.ssrLoadModule('/src/components/fieldLayout.ts')
  const fields=[]
  for(const kind of ['date','text','radio','date']) place(fields,{kind},fields.length,0)
  const first=fields[0],last=fields[3]
  assert.equal(last.label,'日期2')
  assert.deepEqual(fields[2].options,['选项一','选项二'])
  assert.equal(place(fields,{index:3},0,1),1)
  assert.equal(fields[1],last)
  assert.equal(place(fields,{index:0},3,1),undefined)
  assert.equal(fields[0],first)
  assert.equal(place(fields,{index:1},4,1),3)
  assert.equal(fields[3],last)
  for(let i=0;i<32;i++) place(fields,{kind:'text'},0,1)
  assert.equal(fields.length,30)
  assert.equal(new Set(fields.map(f=>f.label)).size,30)
  assert.equal(fields[0],first)
})

test('字段设计器显示 11 种组件、拖入区域、试填预览和锁定说明',async()=>{
  const Designer=(await server.ssrLoadModule('/src/components/FieldDesigner.vue')).default
  const {kinds,place}=await server.ssrLoadModule('/src/components/fieldLayout.ts')
  const fields=[]
  const props={modelValue:fields,locked:0,name:'走访计划'}
  const empty=await render(Designer,props)
  assert.match(empty,/从左侧拖入组件/)
  for(const kind of Object.keys(kinds)) place(fields,{kind},fields.length,0)
  const html=await render(Designer,{...props,locked:1})
  assert.equal((html.match(/aria-label="添加/g)||[]).length,11)
  for(const label of ['走访计划','实时预览','清空试填','原字段已有记录','每行一个选项','选择示例人员']) assert.ok(html.includes(label),label)
})

test('只剩回收站模块的分组允许删除',async()=>{
  const Tree=(await server.ssrLoadModule('/src/components/ModuleTree.vue')).default
  const html=await render(Tree,{titles:['客户服务'],owned:['客户服务'],items:[{...item,archived:true}],busy:false})
  assert.match(html,/删除空分组/)
  assert.match(html,/恢复时会自动补回原分组/)
})

test('智能模块管理沿用一级标题样式，单击直达原有菜单树和页签',async()=>{
  const Manager=(await server.ssrLoadModule('/src/components/ModuleManager.vue')).default
  const html=await render(Manager,{items:[item],refresh:async()=>{}})
  assert.match(html,/aria-label="管理视图"/)
  assert.match(html,/class="branch-head"/)
  assert.doesNotMatch(html,/eco-filters/)
  const Sidebar=(await server.ssrLoadModule('/src/components/SidebarGroup.vue')).default
  const nav=await render(Sidebar,{name:'module-management',label:'智能模块管理',current:true,direct:'module-builder'})
  assert.match(nav,/class="[^"]*section-toggle/)
  assert.match(nav,/class="[^"]*current/)
  assert.match(nav,/aria-current="page"/)
  assert.doesNotMatch(nav,/aria-expanded|menu-module-management/)
})
