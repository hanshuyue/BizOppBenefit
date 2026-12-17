<script setup lang="ts">
import ModuleActions, { type ModuleAction } from './ModuleActions.vue'
import ModulePermissions from './ModulePermissions.vue'
import ModuleTree from './ModuleTree.vue'
import FieldDesigner from './FieldDesigner.vue'
import ModuleWidget from './ModuleWidget.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Refresh, List, Delete, Grid, Folder } from '@element-plus/icons-vue'
import { copyPermissions, cleanOptions, isChoice, publicGroups, type CustomModule, type Field } from '../api/modules'
import { api } from '../api/client'

const props=defineProps<{items:CustomModule[],refresh:()=>Promise<void>}>()
const emit=defineEmits<{open:[id:string], published:[id:string]}>()
const query=ref(''), status=ref(''), mine=ref(false), page=ref(1)
const view=ref<'tree'|'list'|'trash'>('tree')
const trash=computed(()=>view.value==='trash')
const filtering=computed(()=>!!query.value.trim() || !!status.value || mine.value)
watch(trash,reset)
function act(key:ModuleAction,item:CustomModule){
  switch(key){
    case 'edit':return edit(item)
    case 'copy':return edit(item,true)
    case 'permissions':return openPermissions(item)
    case 'move':return openMove(item)
    case 'open':return emit('open',item.id)
    case 'archive':return manage(item,true)
  }
}
const activeItems=computed(()=>props.items.filter(m=>!m.archived))
const archivedItems=computed(()=>props.items.filter(m=>m.archived))
const filtered=computed(()=>(trash.value?archivedItems.value:activeItems.value).filter(m=>
  (!mine.value || m.mine) && (!status.value || String(m.enabled)===status.value)
  && [m.name,m.menuGroup,m.menuLabel].some(x=>x?.toLowerCase().includes(query.value.trim().toLowerCase()))))
const visible=computed(()=>filtered.value.slice((page.value-1)*10,page.value*10))
watch([query,status,mine],()=>page.value=1)
watch(filtered,items=>page.value=Math.min(page.value,Math.max(1,Math.ceil(items.length/10))))
function reset(){query.value='';status.value='';mine.value=false;page.value=1}

const dialog=ref(false), busy=ref(false), tab=ref('base')
const source=ref<CustomModule>()
const permissions=ref(copyPermissions())
const permissionTarget=ref<CustomModule>()
function openPermissions(item:CustomModule){
  permissionTarget.value=item
  permissions.value=copyPermissions(item.permissions)
}
function savePermissions(){
  const item=permissionTarget.value
  if(!item) return
  const {id,name,menuGroup,menuLabel,revision,fields,enabled,sortOrder}=item
  void run(()=>api.put('/modules/'+id,{name,menuGroup,menuLabel,revision,fields,enabled,sortOrder,permissions:permissions.value}),'角色权限已更新')
}
const name=ref(''), enabled=ref(true), order=ref(0), fields=ref<Field[]>([])
const group=ref('自定义模块'), alias=ref(''), creatingGroup=ref(false)
const owned=ref<string[]>([])
async function loadGroups(){
  try { owned.value=(await api.get<string[]>('/modules/groups')).data }
  catch { ElMessage.error('一级标题加载失败，请刷新重试') }
}
onMounted(loadGroups)
const titles=computed(()=>[...new Set([...owned.value,...activeItems.value.map(m=>m.menuGroup)])])
const groups=computed(()=>[...new Set([...titles.value,...publicGroups,'自定义模块'])])
const renaming=ref(false), current=ref(''), replacement=ref('')
const moving=ref<CustomModule>(), destination=ref(''), newLabel=ref('')
const reserved=[...publicGroups,'系统管理','账号管理','智能模块管理','目录汇总','个人设置']
function openTitle(title=''){
  current.value=title
  replacement.value=title
  renaming.value=true
}
async function removeGroup(title:string){
  try{await ElMessageBox.confirm('确认删除一级标题「'+title+'」？回收站中的模块和记录会保留。','删除一级标题',{type:'warning'})}catch{return}
  await run(()=>api.delete('/modules/groups',{params:{title}}),'一级标题已删除')
}
function openMove(item:CustomModule){
  moving.value=item
  destination.value=item.menuGroup
  newLabel.value=item.menuLabel
}
function moveModule(){
  const m=moving.value, label=newLabel.value.trim()
  if(!m || !label || !destination.value) return
  const data={name:m.name,fields:m.fields,enabled:m.enabled,revision:m.revision,sortOrder:m.sortOrder,
    menuGroup:destination.value,menuLabel:label}
  void run(()=>api.put('/modules/'+m.id,data),'二级标题已更新',()=>m.enabled?m.id:undefined)
}
const affected=computed(()=>props.items.filter(m=>m.menuGroup===current.value).length)
function renameGroup(){
  const title=replacement.value.trim()
  if(!title || current.value===title) return
  if(reserved.includes(title) || titles.value.includes(title)){
    ElMessage.warning('该标题已存在或属于系统保留名称，请换一个名称')
    return
  }
  if(!current.value){
    void run(()=>api.post('/modules/groups',{title}),'一级标题已创建')
    return
  }
  void run(()=>api.put('/modules/groups/rename',{current:current.value,replacement:title}),'一级标题已修改')
}
const menuLabel=computed(()=>alias.value.trim() || name.value.trim())
const locked=computed(()=>source.value?.recordCount ? source.value.fields.length : 0)
function edit(m?:CustomModule,copy=false){
  source.value=copy?undefined:m
  permissions.value=copyPermissions(m?.permissions)
  name.value=m ? (copy?m.name.slice(0,35)+'（副本）':m.name) : ''
  group.value=m?.menuGroup || '自定义模块'
  alias.value=copy || m?.menuLabel===m?.name ? '' : m?.menuLabel || ''
  creatingGroup.value=false
  enabled.value=copy?false:m?.enabled??true
  order.value=m?.sortOrder??0
  fields.value=m?m.fields.map(f=>({...f})):[]
  tab.value='base'
  dialog.value=true
}
function addSibling(title:string){
  edit()
  group.value=title
}
function next(){
  if(!name.value.trim() || !Number.isInteger(order.value)){
    tab.value='base'
    ElMessage.warning('请填写模块名称和排序')
    return false
  }
  if(!group.value.trim() || ['系统管理','账号管理','智能模块管理','目录汇总','个人设置'].includes(group.value.trim())){
    tab.value='base'
    ElMessage.warning('请选择或填写一级标题，不能使用系统保留名称')
    return false
  }
  if(activeItems.value.some(m=>m.id!==source.value?.id && m.menuGroup===group.value.trim() && m.menuLabel===menuLabel.value)){
    tab.value='base'
    ElMessage.warning('该一级标题下已有同名菜单，请修改二级标题')
    return false
  }
  if(tab.value==='base'){tab.value='fields';return false}
  if(!fields.value.length){
    tab.value='fields'
    ElMessage.warning('请先添加一个表单组件')
    return false
  }
  const labels=fields.value.map(f=>f.label.trim())
  if(labels.some(x=>!x) || new Set(labels).size!==labels.length){
    tab.value='fields'
    ElMessage.warning('请填写字段名称，名称不能重复')
    return false
  }
  for(const [i,field] of fields.value.entries()){
    if(!isChoice(field)) continue
    const options=cleanOptions(field)
    if(!options.length || options.length>30 || options.some(x=>x.length>40 || x.includes('、')) || new Set(options).size!==options.length){
      tab.value='fields'
      ElMessage.warning('「'+field.label+'」需要 1 至 30 个不重复选项，每项最多 40 字，不能含顿号')
      return false
    }
    if(i<locked.value && source.value?.fields[i].options?.some(x=>!options.includes(x))){
      tab.value='fields'
      ElMessage.warning('已有记录，请保留「'+field.label+'」原有选项，可追加选项')
      return false
    }
  }
  if(tab.value==='fields'){tab.value='permissions';return false}
  tab.value='preview'
  return true
}
async function refreshAll(){ await Promise.all([props.refresh(),loadGroups()]) }
async function run(action:()=>Promise<unknown>,message:string,publishedId?:()=>string|undefined){
  if(busy.value)return
  busy.value=true
  try{
    await action()
    permissionTarget.value=undefined
    moving.value=undefined
    renaming.value=false
    dialog.value=false
    ElMessage.success(message)
    await refreshAll()
    const id=publishedId?.()
    if(id) emit('published',id)
  }catch(e:any){
    const code=e.response?.status
    ElMessage.error(code===409?'模块名称或菜单位置已被占用，或版本已变更，请检查最新列表':code===403?'无权操作此模块':'操作失败，请检查配置或刷新重试')
    if(code===409) await refreshAll()
  }finally{busy.value=false}
}
function save(){
  if(!next())return
  const m=source.value
  const data={name:name.value.trim(),permissions:permissions.value,menuGroup:group.value.trim(),menuLabel:menuLabel.value,fields:fields.value.map(f=>({...f,options:cleanOptions(f)})),enabled:enabled.value,sortOrder:order.value,revision:m?.revision}
  let savedId:string|undefined
  void run(async()=>{
    const result=m?await api.put('/modules/'+m.id,data):await api.post('/modules',data)
    if(data.enabled) savedId=result.data.id
  },enabled.value?'已保存并发布':'已保存，模块处于停用状态',()=>savedId)
}
function restore(m:CustomModule){
  void run(()=>api.post('/modules/'+m.id+'/restore',null,{params:{revision:m.revision}}),'已恢复至模块列表，启用后按角色权限开放')
}
async function manage(m:CustomModule,remove=false){
  const verb=remove?'删除':m.enabled?'停用':'启用'
  const note=remove?'模块将从侧边栏移除，字段和 '+m.recordCount+' 条记录会保留，可从回收站恢复。':m.enabled?'侧边栏入口将隐藏，历史记录会保留。':'启用后按模块角色权限开放。'
  try{await ElMessageBox.confirm('确定'+verb+'「'+m.name+'」吗？'+note,verb+'模块',{confirmButtonText:verb,cancelButtonText:'取消',type:'warning'})}
  catch{return}
  const url='/modules/'+m.id
  await run(()=>remove?api.delete(url,{params:{revision:m.revision}}):api.put(url,{
    name:m.name,menuGroup:m.menuGroup,menuLabel:m.menuLabel,fields:m.fields,sortOrder:m.sortOrder,revision:m.revision,enabled:!m.enabled
  }),'已'+verb+'模块',()=>!remove && !m.enabled ? m.id : undefined)
}
</script>

<template>
  <section class="manager">
    <div class="manager-head">
      <div class="views" role="group" aria-label="管理视图">
        <button type="button" :aria-pressed="view==='tree'" @click="view='tree'"><Folder/>菜单结构</button>
        <button type="button" :aria-pressed="view==='list'" @click="view='list'"><List/>模块列表</button>
        <button type="button" :aria-pressed="trash" @click="view='trash'"><Delete/>回收站 <span>{{archivedItems.length}}</span></button>
      </div>
      <div class="creation" v-if="!trash">
        <el-button :disabled="busy" :icon="Plus" @click="openTitle()">新增一级标题</el-button>
        <el-button :disabled="busy" :icon="Plus" type="primary" @click="edit()">新增二级标题</el-button>
      </div>
    </div>
    <div class="filters">
      <el-input v-model="query" clearable :prefix-icon="Search" placeholder="搜索模块名称或菜单标题" aria-label="搜索模块名称或菜单标题"/>
      <el-select v-if="!trash" popper-class="module-options" v-model="status" clearable placeholder="全部状态" aria-label="模块状态">
        <el-option label="已发布" value="true"/><el-option label="已停用" value="false"/>
      </el-select>
      <el-checkbox v-if="!trash" v-model="mine">仅看我创建的</el-checkbox>
      <el-button v-if="filtering" link type="primary" @click="reset">重置</el-button>
      <span class="count">{{filtered.length}} 个模块</span>
      <el-button :icon="Refresh" circle title="刷新列表" aria-label="刷新列表" @click="refreshAll"/>
    </div>
    <ModuleTree v-if="view==='tree'" :titles="titles" :owned="owned" :items="items" :busy="busy"
      :matches="filtered" :filtered="filtering" :query="query.trim()" @action="act"
      @add="addSibling" @rename="openTitle" @remove="removeGroup"/>
    <template v-else>
    <el-table :data="visible" row-key="id">
      <template #empty>{{trash?'回收站中没有匹配的模块':activeItems.length?'没有符合条件的模块':'暂无模块，点击「新增二级标题」创建第一个表单'}}</template>
      <el-table-column label="模块名称" min-width="180">
        <template #default="{row}">
          <div class="identity"><el-icon><Grid/></el-icon><div><b>{{row.name}}</b><div class="path">{{row.menuGroup}} › {{row.menuLabel}}</div>
            <el-button v-if="!trash" link size="small" type="primary" :icon="Plus" :disabled="busy"
              :title="'在「'+row.menuGroup+'」下新增二级标题'" @click="addSibling(row.menuGroup)">同组新增</el-button>
          </div></div>
        </template>
      </el-table-column>
      <el-table-column label="排序" prop="sortOrder" width="64" align="center"/>
      <el-table-column label="字段 / 记录" width="106" align="center">
        <template #default="{row}">{{row.fields.length}} / {{row.recordCount}}</template>
      </el-table-column>
      <el-table-column v-if="!trash" label="状态" width="110">
        <template #default="{row}">
          <el-switch :model-value="row.enabled" :disabled="busy" :aria-label="row.name+'启用状态'" @change="manage(row)"/>
          <span :class="{live:row.enabled}">{{row.enabled?'启用':'停用'}}</span>
        </template>
      </el-table-column>
      <el-table-column label="创建人" min-width="100">
        <template #default="{row}">{{row.mine?'我':row.creator}}</template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createdAt" width="156"/>
      <el-table-column v-if="trash" label="操作" fixed="right" width="130">
        <template #default="{row}">
          <el-button link type="primary" :icon="Refresh" :disabled="busy" @click="restore(row)">恢复模块</el-button>
        </template>
      </el-table-column>
      <el-table-column v-else label="操作" fixed="right" width="288">
        <template #default="{row}">
          <ModuleActions :item="row" :busy="busy" @action="act($event,row)"/>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :page-size="10" layout="total, prev, pager, next" :total="filtered.length"/>
    </template>
    <el-dialog :model-value="!!permissionTarget" :title="'角色权限 · '+(permissionTarget?.menuLabel??'')" width="min(700px,94vw)" append-to-body :close-on-click-modal="false" @close="permissionTarget=undefined">
      <ModulePermissions v-if="permissionTarget" v-model="permissions"/>
      <template #footer>
        <el-button :disabled="busy" @click="permissionTarget=undefined">取消</el-button>
        <el-button type="primary" :loading="busy" @click="savePermissions">保存权限</el-button>
      </template>
    </el-dialog>
    <el-dialog :model-value="!!moving" title="修改二级标题" width="min(450px,94vw)" append-to-body @close="moving=undefined">
      <div class="rename-fields">
        <label>所属一级标题
          <el-select v-model="destination" filterable popper-class="module-options">
            <el-option v-for="title in groups" :key="title" :label="title" :value="title"/>
          </el-select>
        </label>
        <label>二级标题<el-input v-model="newLabel" maxlength="40" show-word-limit @keyup.enter="moveModule"/></label>
        <span>调整菜单位置或名称会保留原表单和全部填报记录。</span>
      </div>
      <template #footer>
        <el-button @click="moving=undefined">取消</el-button>
        <el-button type="primary" :loading="busy" :disabled="!newLabel.trim()" @click="moveModule">保存修改</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="renaming" :title="current?'修改一级标题':'新增一级标题'" width="min(450px,94vw)" append-to-body :close-on-click-modal="false">
      <div class="rename-fields">
        <strong v-if="current">原标题 · {{current}}</strong>
        <label>新一级标题
          <el-input v-model="replacement" maxlength="40" show-word-limit placeholder="输入新的一级标题" @keyup.enter="renameGroup"/>
        </label>
        <span v-if="current">将同步修改此分组下全部 {{affected}} 个模块，包括其他管理员创建的模块、停用模块和回收站内的模块。</span>
        <span v-else>创建后可继续新增二级标题。空分组仅在管理页可见。</span>
      </div>
      <template #footer>
        <el-button @click="renaming=false">取消</el-button>
        <el-button type="primary" :loading="busy" :disabled="!replacement.trim() || replacement.trim()===current" @click="renameGroup">{{current?'保存修改':'确认新增'}}</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="dialog" :title="source?'编辑表单':'新增二级标题与表单'" :width="tab==='fields'?'min(1240px, 96vw)':'min(810px, 94vw)'" top="5vh" :close-on-click-modal="false" :show-close="!busy" :close-on-press-escape="!busy" append-to-body>
      <div class="studio">
        <el-tabs v-model="tab">
          <el-tab-pane label="基本信息" name="base">
            <el-form label-position="top" class="formgrid">
              <el-form-item label="模块名称" required class="wide">
                <el-input v-model="name" maxlength="40" show-word-limit placeholder="例如：客户走访登记"/>
              </el-form-item>
              <el-form-item required>
                <template #label>一级标题
                  <el-button type="primary" link size="small" @click="creatingGroup=!creatingGroup;group=creatingGroup?'':source?.menuGroup||groups[0]">{{creatingGroup?'选择已有分组':'新建分组'}}</el-button>
                </template>
                <el-input v-if="creatingGroup" v-model="group" aria-label="新一级标题" maxlength="40" placeholder="例如：客户服务"/>
                <el-select v-else v-model="group" filterable aria-label="一级标题" popper-class="module-options">
                  <el-option v-for="g in groups" :key="g" :value="g" :label="g"/>
                </el-select>
              </el-form-item>
              <el-form-item label="二级标题">
                <el-input v-model="alias" clearable maxlength="40" :placeholder="name.trim() || '默认使用模块名称'"/>
              </el-form-item>
              <el-form-item label="显示排序">
                <el-input-number v-model="order" :min="0" :max="9999" :precision="0" controls-position="right"/>
              </el-form-item>
              <el-form-item label="模块状态">
                <el-switch v-model="enabled" active-text="启用" inactive-text="停用"/>
              </el-form-item>
            </el-form>
            <div class="route"><span>菜单预览</span><b>{{group.trim() || '一级标题'}}　›　{{menuLabel || '二级标题'}}</b><span>›　新增填报 / 记录目录</span></div>
            <p>排序数字越小越靠前。{{enabled?'保存后按角色权限显示侧边栏入口。':'停用时仅在管理列表显示，可稍后启用。'}}</p>
          </el-tab-pane>
          <el-tab-pane :label="'字段配置（'+fields.length+'）'" name="fields">
            <FieldDesigner v-if="dialog" v-model="fields" :locked="locked" :name="name"/>
          </el-tab-pane>
          <el-tab-pane label="角色权限" name="permissions">
            <ModulePermissions v-model="permissions"/>
          </el-tab-pane>
          <el-tab-pane label="表单预览" name="preview">
            <h3>{{name || '未命名模块'}}</h3>
            <el-form label-position="top" class="formgrid" disabled>
              <el-form-item v-for="(f,i) in fields" :key="i" :label="f.label || '未命名字段'" :required="f.required" :class="{wide:f.type==='memo'}">
                <el-date-picker v-if="f.type==='date'" placeholder="选择日期" style="width:100%"/>
                <el-select popper-class="module-options" v-else-if="f.type==='person'" placeholder="搜索姓名或编号"/>
                <ModuleWidget v-else :key="f.type" :field="f"/>
              </el-form-item>
            </el-form>
          </el-tab-pane>
        </el-tabs>
      </div>
      <template #footer>
        <el-button :disabled="busy" @click="dialog=false">取消</el-button>
        <el-button v-if="tab!=='base'" :disabled="busy" @click="tab=tab==='preview'?'permissions':tab==='permissions'?'fields':'base'">上一步</el-button>
        <el-button v-if="tab!=='preview'" type="primary" @click="next">下一步</el-button>
        <el-button v-else type="primary" :loading="busy" @click="save">{{enabled?'保存并发布':'保存为停用'}}</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.path{font-size:12px;color:#71849c;line-height:1.5;margin-top:3px}
.manager,.studio{color:#203957;font-size:14px;overflow-wrap:anywhere}
.manager-head,.filters,.identity,.creation,.views,.views button,.route{display:flex;gap:12px;align-items:center;flex-wrap:wrap}
.manager-head{justify-content:space-between;border-bottom:1px solid #e5ebf4;padding-bottom:16px}
.views{gap:4px;padding:4px;border-radius:11px;background:#f0f4fa}
.views button{background:transparent;border:none;gap:7px;border-radius:8px;font:inherit;color:#50627b;cursor:pointer;padding:8px 13px;transition:background .15s,color .15s}
.views button:hover{color:#164fae}
.views button[aria-pressed=true]{background:#fff;color:#195ac2;font-weight:600;box-shadow:0 1px 4px #244b8120}
.views svg{width:16px}
.views span{font-size:12px}
.creation{gap:8px}
.creation .el-button,.filters .el-button{margin:0}
.creation .el-button{height:36px;border-radius:9px}
.filters{margin:18px 0;gap:12px}
.filters .el-input{flex:1 1 210px;max-width:320px;margin:0}
.filters .el-select{width:130px}
.filters .el-checkbox{margin:0}
.count{margin-left:auto;color:#63748b;font-size:13px;white-space:nowrap}
.route{background:#edf5ff;padding:12px 16px;border-radius:9px;color:#476484;font-size:13px}
.route b{color:#164c99;font-weight:600}
.studio :deep(.el-input__wrapper),.studio :deep(.el-select__wrapper),.filters :deep(.el-input__wrapper),.filters :deep(.el-select__wrapper){border-radius:8px;min-height:36px;box-sizing:border-box}
.studio :deep(.el-tabs__item){font-size:14px;height:45px}
.studio :deep(.el-form-item__label){font-weight:500;color:#314967}
.studio :deep(.el-form-item__label .el-button){margin-left:10px}
@media(max-width:760px){.views{width:100%;gap:2px}.views button{padding:8px 4px;font-size:13px;flex:1;justify-content:center;gap:4px}.views svg{display:none}.creation{width:100%}.creation .el-button{flex:1;padding:0 6px}.filters .el-input{max-width:none}}
.identity{flex-wrap:nowrap;gap:9px}.identity b{color:#243953;font-weight:550;word-break:break-all}
.identity .el-icon{background:#edf4ff;color:#3675d4;border-radius:7px;width:32px;height:32px;font-size:17px;flex:none}
.manager :deep(.el-table__cell){padding:13px 0}
.manager :deep(.el-button.is-link+.el-button){margin-left:6px}
.manager .el-switch{margin-right:6px}.live{color:#187959}
.rename-fields,.rename-fields label{display:grid;gap:10px;min-width:0}.rename-fields{gap:18px;line-height:1.6}.rename-fields span{font-size:13px;color:#60728a}
.el-pagination{justify-content:flex-end;margin-top:18px}
.studio{padding:0 8px;max-height:72vh;overflow:auto;min-height:285px}
.studio p{background:#f4f7fc;color:#58708c;padding:12px;line-height:1.6;border-radius:6px}
.formgrid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 22px;margin-top:8px}
.wide{grid-column:1/-1}
@media(max-width:650px){.formgrid{grid-template-columns:1fr}.studio{padding:0}}
</style>
