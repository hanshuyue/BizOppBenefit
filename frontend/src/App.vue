<script setup lang="ts">
import { computed, ref, reactive, onMounted, onBeforeUnmount, watch, defineAsyncComponent } from 'vue'
import { api } from './api/client'
import { isCurrentSessionUnauthorized } from './utils/sessionGuard.mjs'
const SystemAssistant = defineAsyncComponent(() => import('./components/SystemAssistant.vue'))
const EcosystemManagement = defineAsyncComponent(() => import('./components/EcosystemManagement.vue'))
const ecosystemView = ref<{refresh: () => void} | null>(null)
const SolutionLibrary = defineAsyncComponent(() => import('./components/SolutionLibrary.vue'))
const solutionView = ref<{refresh: () => Promise<void>} | null>(null)
const ProjectDashboard = defineAsyncComponent(() => import('./components/ProjectDashboard.vue'))
const OpportunityList = defineAsyncComponent(() => import('./components/OpportunityList.vue'))
const OpportunityImport = defineAsyncComponent(() => import('./components/OpportunityImport.vue'))
const OpportunityInitialForm = defineAsyncComponent(() => import('./components/OpportunityInitialForm.vue'))
const OpportunityProgress = defineAsyncComponent(() => import('./components/OpportunityProgress.vue'))
const OpportunityClosure = defineAsyncComponent(() => import('./components/OpportunityClosure.vue'))
const ModelSettings = defineAsyncComponent(() => import('./components/ModelSettings.vue'))
const OpportunitySummary = defineAsyncComponent(() => import('./components/OpportunitySummary.vue'))
const summaryView = ref<{clearSummary: () => void} | null>(null)
const UserManagement = defineAsyncComponent(() => import('./components/UserManagement.vue'))
const OperationLogs = defineAsyncComponent(() => import('./components/OperationLogs.vue'))
import { authApi } from './api/auth'
import { loginErrorMessage, registrationErrorMessage } from './utils/authErrors'
import { userApi } from './api/user'
import { opportunityApi } from './api/opportunity'
import { dashboardStage } from './utils/dashboard'
import { mergeSavedOpportunity } from './utils/opportunitySave'
import { ElMessage, ElMessageBox } from 'element-plus'
const username=ref(''), displayName=ref(''), password=ref(''), logged=ref(false), role=ref(''), industries=ref<string[]>([]), rows=ref<any[]>([]), history=ref<any[]>([]), selected=ref<number|null>(null), users=ref<any[]>([])
const calculatorUrl=import.meta.env.BASE_URL + 'ict-benefit-calculator.html'
function canWriteIndustry(industry:string){return role.value==='ADMIN' || industries.value.includes(industry)}
import PlatformMark from './components/PlatformMark.vue'
import SidebarGroup from './components/SidebarGroup.vue'
import { House, ArrowRight, SwitchButton, Setting, Briefcase, Collection, Tools, SetUp, Files, Menu as ModuleIcon } from '@element-plus/icons-vue'
import { customMenuMarks } from './components/menuMarks'
const revealedModule=ref('')
watch(logged, () => { revealedModule.value='' })
function revealPublished(id:string){
  const item=publishedModules.value.find(m=>m.id===id)
  if(!item || activePage.value!=='module-builder') return
  revealedModule.value=id
}
import { publicGroups, type CustomModule } from './api/modules'
const ModuleDirectory = defineAsyncComponent(() => import('./components/ModuleDirectory.vue'))
const ModuleRecordForm = defineAsyncComponent(() => import('./components/ModuleRecordForm.vue'))
const modules = ref<CustomModule[]>([])
const ModuleManager = defineAsyncComponent(() => import('./components/ModuleManager.vue'))
const publishedModules = computed(()=>modules.value.filter(m=>m.enabled && !m.archived))
const menuGroups = computed(()=>{
  const groups = new Map<string,CustomModule[]>()
  for(const item of publishedModules.value){
    const name=item.menuGroup || '自定义模块'
    if(!groups.has(name)) groups.set(name,[])
    groups.get(name)!.push(item)
  }
  return groups
})
const customGroups = computed(()=>[...menuGroups.value.keys()].filter(name=>!publicGroups.includes(name)))
const groupMarks = computed(()=>customMenuMarks(customGroups.value))
const directoryModules=computed(()=>publishedModules.value.filter(m=>m.access?.scope!=='none'))
const selectedModule = computed(()=>publishedModules.value.find(m=>m.access?.submit!==false && 'module-'+m.id===activePage.value))
const inDirectory = computed(()=>activePage.value==='directory' || activePage.value.startsWith('directory-'))
const directoryItem = computed(()=>directoryModules.value.find(m=>'directory-'+m.id===activePage.value))
const modulePath = computed(()=>{
  const item=selectedModule.value ?? directoryItem.value
  return item ? [item.menuGroup,item.menuLabel,directoryItem.value?'记录目录':'新增填报'].join(' / ') : ''
})
const moduleTitle = computed(()=>{
  if(directoryItem.value) return directoryItem.value.menuLabel+'目录'
  if(inDirectory.value) return '全部目录'
  return activePage.value==='module-builder'?'智能模块管理':selectedModule.value?.name
})
const moduleForm=ref<{dirty:boolean,busy:boolean}|null>(null)
let moduleRequest=0
async function refreshModules(restore=false){
  const request=++moduleRequest
  try {
    const result=await api.get<CustomModule[]>('/modules',{timeout:10000})
    if(request!==moduleRequest || !logged.value) return
    if(moduleForm.value?.dirty || moduleForm.value?.busy) {
      const current=selectedModule.value
      const updated=result.data.find(m=>m.id===current?.id && m.enabled && m.access?.submit)
      if(current && updated && updated.revision!==current.revision && JSON.stringify(updated.access)===JSON.stringify(current.access)){
        result.data=result.data.map(m=>m.id===current.id?current:m)
      }
    }
    modules.value=result.data
    if(inDirectory.value && !directoryItem.value) activePage.value='directory'
    const page=sessionStorage.getItem(pageKey)
    if(activePage.value.startsWith("module-") && activePage.value!=="module-builder" && !selectedModule.value) activePage.value="opportunities"
    if(restore && page && publishedModules.value.some(m=>(m.access?.submit!==false && 'module-'+m.id===page) || (m.access?.scope!=='none' && 'directory-'+m.id===page))) activePage.value=page
  } catch {
    if((restore || activePage.value==="module-builder") && logged.value) ElMessage.warning('自定义模块暂时无法加载，将自动重试')
  }
}
watch(logged, (ok,_,cleanup)=>{
  if(!ok){moduleRequest++; modules.value=[]; return}
  void refreshModules(true)
  const timer=window.setInterval(()=>{if(!document.hidden) void refreshModules()},30000)
  cleanup(()=>window.clearInterval(timer))
})
const activePage=ref('opportunities'), stage=ref('initial'), registering=ref(false), registrationBusy=ref(false), editing=ref(false)
const avatar=ref(''), avatarDialog=ref(false), avatarBusy=ref(false), savingOpportunity=ref(false), savingFollowUp=ref(false), deletingOpportunity=ref(false)
async function uploadAvatar(event:Event){const input=event.target as HTMLInputElement; const file=input.files?.[0]; if(!file)return; if(!['image/jpeg','image/png'].includes(file.type)||file.size>2000000){ElMessage.warning('请选择 2MB 以内的 JPG 或 PNG 图片');input.value='';return} avatarBusy.value=true; try{const data=new FormData();data.append('file',file);await authApi.uploadAvatar(data);avatar.value=(await authApi.me()).data.avatar;avatarDialog.value=false;ElMessage.success('头像已更新')}catch{ElMessage.error('头像上传失败，请检查图片或服务')}finally{avatarBusy.value=false;input.value=''}}
async function resetAvatar(){avatarBusy.value=true;try{await authApi.resetAvatar();avatar.value='';avatarDialog.value=false;ElMessage.success('已恢复默认头像')}catch{ElMessage.error('操作失败')}finally{avatarBusy.value=false}}

async function openDashboardProject(row:any){await choose(row,dashboardStage(row))}
const registration=reactive({username:'',displayName:'',password:'',industries:[] as string[],role:'CLIENT'})
const allIndustries=['党政','执法','交通','教育','医疗','工业能源','农商','金融','互联网','未分类']
const progress=reactive({partner:'',overview:'',blockers:'',progressStatus:'',genericProjectCode:''}), closure=reactive({closureStatus:'',closureDate:'',closureSummary:''})
const followUps=ref<any[]>([]), followContent=ref(''), nextPlan=ref('')
const form=reactive({code:'',name:'',industry:'',district:'',groupName:'',amount:null as number|null,version:0,category:'',purchaseMethod:'',tenderDate:'',fundingSource:'',competitor:'',budgetScore:'',relationshipScore:'',urgencyScore:''})
const newUser=reactive({username:'',displayName:'',password:'',role:'CLIENT',industries:[] as string[]})
const passwordSaving = ref(false)
const passForm = reactive({ oldPassword: '', newPassword: '', confirmation: '' })

function clearPasswordForm() {
 Object.assign(passForm, { oldPassword: '', newPassword: '', confirmation: '' })
}

async function changePassword() {
 if (passwordSaving.value) return
 const { oldPassword, newPassword, confirmation } = passForm
 if (!oldPassword || !newPassword.trim() || newPassword.length < 8 || newPassword.length > 72) {
  ElMessage.warning('请输入当前密码和 8 至 72 位新密码')
  return
 }
 if (newPassword !== confirmation) {
  ElMessage.warning('两次输入的新密码不一致')
  return
 }
 passwordSaving.value = true
 try {
  await authApi.changePassword({ oldPassword, newPassword })
  clearSession()
  ElMessage.success('密码已修改，请使用新密码登录')
 } catch (error: any) {
  const status = error.response?.status
  if (status === 400) ElMessage.error('修改失败，请检查当前密码和新密码长度')
  else if (status !== 401) ElMessage.error('修改结果未确认，请尝试使用新密码登录')
 } finally {
  passwordSaving.value = false
 }
}

const sessionKey='bizopp.session', pageKey='bizopp.page'
let opportunityFormSession=0
const restoring=ref(true), restoreFailed=ref(false), loginBusy=ref(false)
function clearSession(){ syncCursor=''; rowsGeneration++; sessionStorage.removeItem(sessionKey); sessionStorage.removeItem(pageKey); delete api.defaults.headers.common.Authorization; avatar.value=''; displayName.value=''; avatarDialog.value=false; clearPasswordForm(); logged.value=false; rows.value=[]; users.value=[]; role.value=''; industries.value=[]; activePage.value='opportunities'; reset() }
api.interceptors.response.use(response=>response, error=>{ if(isCurrentSessionUnauthorized(error.response?.status, error.config?.url, error.config?.headers?.Authorization, sessionStorage.getItem(sessionKey))){ clearSession(); ElMessage.warning('登录已过期，请重新登录') } return Promise.reject(error) })
watch(activePage, value => {
 revealedModule.value=''
 if (value !== 'profile') clearPasswordForm()
 if (logged.value) sessionStorage.setItem(pageKey, value)
})
async function restoreSession(){
  restoring.value=true; restoreFailed.value=false
  const token=sessionStorage.getItem(sessionKey)
  if(!token){restoring.value=false; return}
  api.defaults.headers.common.Authorization=`Bearer ${token}`
  try{
    const me=(await authApi.me()).data
    username.value=me.username; displayName.value=me.displayName?.trim() || ''; role.value=me.role; industries.value=me.industries; avatar.value=me.avatar || ''
    await load(); logged.value=true
    const page=sessionStorage.getItem(pageKey)
    if(page && ['opportunities','import','dashboard','solutions','ecosystem','summary','users','operation-logs','model-settings','profile','ict-calculator','directory','module-builder'].includes(page) && (!['users','operation-logs','model-settings','module-builder'].includes(page) || role.value==='ADMIN')) activePage.value=page
  }catch(e:any){ if(e.response?.status!==401){restoreFailed.value=true} }
  finally{restoring.value=false}
}
let syncTimer: ReturnType<typeof setTimeout> | undefined
let syncActive=false, syncInFlight=false, syncCursor=''
async function refreshVisibleRows(){
  if(!syncActive || syncInFlight)return
  if(!logged.value || document.hidden || !['opportunities','dashboard','summary'].includes(activePage.value) || savingOpportunity.value || deletingOpportunity.value){syncTimer=setTimeout(refreshVisibleRows,2000);return}
  syncInFlight=true
  let delay=0
  try {
    const response=await api.get('/opportunities/changes',{params:{cursor:syncCursor},timeout:35000})
    syncCursor=response.data.cursor
    if(response.data.changed && logged.value && !document.hidden && ['opportunities','dashboard','summary'].includes(activePage.value) && !savingOpportunity.value && !deletingOpportunity.value){
      const generation=rowsGeneration
      const result=await opportunityApi.list()
      if(logged.value && generation===rowsGeneration)rows.value=result.data.map((row:any)=>({...row,latestFollowUp:row.latest_follow_up || '',followUpFailed:false}))
    }else if(response.data.changed)syncCursor=''
  }catch{syncCursor='';delay=5000}
  finally{syncInFlight=false;if(syncActive)syncTimer=setTimeout(refreshVisibleRows,delay)}
}
onMounted(()=>{restoreSession();syncActive=true;refreshVisibleRows()})
onBeforeUnmount(()=>{syncActive=false;if(syncTimer)clearTimeout(syncTimer)})
function formatTime(value:string){ if(!value)return ''; const d=new Date(value); return Number.isNaN(d.getTime()) ? value : new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false}).format(d).replace(/\//g,'-') }
let rowsGeneration=0
async function load(){ rowsGeneration++; rows.value=(await opportunityApi.list()).data.map((row:any)=>({...row,latestFollowUp:row.latest_follow_up || '',followUpFailed:false})); if(role.value==='ADMIN') users.value=(await userApi.list()).data }
async function register(){
 if(registrationBusy.value)return
 if(!/^1[0-9]{10}$/.test(registration.username)){ElMessage.warning('请输入11位手机号');return}
 registrationBusy.value=true
 try {
  try { await authApi.register(registration) } catch(e:any){ ElMessage.error(registrationErrorMessage(e.response?.status)); return }
  username.value=registration.username; password.value=registration.password
  Object.assign(registration,{username:'',displayName:'',password:'',industries:[],role:'CLIENT'})
  registering.value=false
  if(await login(true)) ElMessage.success('注册成功，已登录')
 } finally { registrationBusy.value=false }
}
async function exportExcel(id?:number){ try { const response=await opportunityApi.exportExcel(id); const url=URL.createObjectURL(response.data); const link=document.createElement('a'); link.href=url; link.download=id?`商机-${id}.xlsx`:'全部商机.xlsx'; link.click(); setTimeout(()=>URL.revokeObjectURL(url),1000) } catch { ElMessage.error('导出失败，请检查权限或稍后重试') } }
async function exportSpecialBonds(){try{const response=await opportunityApi.exportSpecialBonds();const url=URL.createObjectURL(response.data);const link=document.createElement('a');link.href=url;link.download='专项债商机.xlsx';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000)}catch{ElMessage.error('专项债商机导出失败，请检查权限或稍后重试')}}
async function changeOpportunityStatus(row:any,value:string){const [status,progressStatus]=value.split('·');if(row.business_status===status && (!progressStatus || row.progress_status===progressStatus))return;
 if (status === '跟进' && row.business_status && row.business_status !== '跟进') {
  try {
   await ElMessageBox.confirm(`确定将「${row.name}」从${row.business_status}恢复为跟进？`, '恢复跟进', {
    type: 'warning', confirmButtonText: '恢复跟进', cancelButtonText: '取消',
   })
  } catch { return }
 }
 try{await opportunityApi.updateStatus(row.id,status,row.version,progressStatus);await load();ElMessage.success('商机状态已更新')}catch(e:any){ElMessage.error(e.response?.status===409?'数据已更新，请刷新后重试':'状态更新失败');await load().catch(()=>{})}}
async function deleteOpportunity(row:any){
 if(!row || deletingOpportunity.value)return
 deletingOpportunity.value=true
 try{
  try{await ElMessageBox.confirm(`确定删除商机“${row.name}”吗？删除后将不再显示。`,'删除商机',{confirmButtonText:'删除',cancelButtonText:'取消',type:'warning'})}catch{return}
  try{await opportunityApi.delete(row.id,row.version)}catch(e:any){if(!e.response || e.response.status>=500)ElMessage.warning('删除结果未确认，请刷新列表核对');else ElMessage.error(e.response.status===409?'数据已更新，请刷新后重试':'删除失败，请检查权限');return}
  rows.value=rows.value.filter(item=>item.id!==row.id)
  if(selected.value===row.id){reset();activePage.value='opportunities'}
  ElMessage.success('商机已删除')
  try{await load()}catch{ElMessage.warning('商机已删除，但列表刷新失败，请稍后刷新')}
 }finally{deletingOpportunity.value=false}
}
async function login(afterRegistration=false){
 if(loginBusy.value)return false
 loginBusy.value=true
 let authenticated=false
 try {
  const r=await authApi.login({username:username.value.trim(),password:password.value})
  authenticated=true
  api.defaults.headers.common.Authorization=`Bearer ${r.data.token}`
  const me=(await authApi.me()).data
  username.value=me.username; displayName.value=me.displayName?.trim() || ''; role.value=me.role; industries.value=me.industries; avatar.value=me.avatar || ''
  sessionStorage.setItem(sessionKey,r.data.token); logged.value=true; password.value=''
  try { await load() } catch(e:any) { if(e.response?.status!==401) ElMessage.warning('已登录，但数据加载失败，请刷新页面重试') }
  return logged.value
 } catch(e:any) {
  delete api.defaults.headers.common.Authorization
  ElMessage.error(afterRegistration ? '注册成功，但自动登录失败，请直接登录' : authenticated ? '登录成功，但账号信息加载失败，请检查网络后重试' : loginErrorMessage(e.response?.status))
  return false
 } finally { loginBusy.value=false }
}
const recordsLoading = reactive({ history: false, followUps: false })
const recordsError = reactive({ history: false, followUps: false })

async function loadOpportunityRecords(id = selected.value, session = opportunityFormSession) {
 if (id === null) return
 async function loadKind(kind: 'history' | 'followUps') {
  recordsLoading[kind] = true
  recordsError[kind] = false
  try {
   const { data } = await opportunityApi[kind](id!)
   if (session === opportunityFormSession) {
    if (kind === 'history') history.value = data
    else followUps.value = data
   }
  } catch {
   if (session === opportunityFormSession) recordsError[kind] = true
  } finally {
   if (session === opportunityFormSession) recordsLoading[kind] = false
  }
 }
 await Promise.all([loadKind('history'), loadKind('followUps')])
}

let savedDraft = ''
function draftSnapshot() {
 return JSON.stringify({ form, progress, closure })
}
function rememberDraft() { savedDraft = draftSnapshot() }
function hasUnsavedDraft() {
 if(moduleForm.value?.dirty) return true
 return activePage.value === 'new' && ((editing.value && savedDraft !== draftSnapshot())
  || !!followContent.value.trim() || !!nextPlan.value.trim())
}
let confirmingDraft = false
async function mayLeaveDraft() {
 if (moduleForm.value?.busy || savingOpportunity.value || savingFollowUp.value || confirmingDraft) return false
 if (!hasUnsavedDraft()) return true
 confirmingDraft = true
 try {
  await ElMessageBox.confirm(moduleForm.value?.dirty?'当前填报尚未提交，确定放弃已填内容？':'当前商机有未保存的内容。确定放弃这些修改？', '未保存的修改', {
   type: 'warning', confirmButtonText: '放弃修改', cancelButtonText: '继续编辑',
  })
  return true
 } catch {
  return false
 } finally {
  confirmingDraft = false
 }
}

async function navigate(page: string) {
 if (page !== activePage.value && await mayLeaveDraft()) {
  if (activePage.value === 'new') reset()
  activePage.value = page
 }
}

async function switchStage(next: string) {
 if (stage.value === next || !await mayLeaveDraft()) return
 const baseline = JSON.parse(savedDraft)
 Object.assign(form, baseline.form)
 Object.assign(progress, baseline.progress)
 Object.assign(closure, baseline.closure)
 followContent.value = ''
 nextPlan.value = ''
 stage.value = next
}

function warnBeforeUnload(event: BeforeUnloadEvent) {
 if (hasUnsavedDraft() || savingOpportunity.value || savingFollowUp.value) event.preventDefault()
}
onMounted(() => window.addEventListener('beforeunload', warnBeforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnBeforeUnload))

async function startNewOpportunity() {
 if (!await mayLeaveDraft()) return
 reset()
 editing.value = true
 stage.value = 'initial'
 activePage.value = 'new'
}

async function fillFromImport(item: any) {
 if (!await mayLeaveDraft()) return
 reset()
 Object.assign(form, {
  code: item.code || '',
  name: item.name || '',
  industry: (role.value === 'ADMIN' || industries.value.includes(item.industry)) ? (item.industry || '') : (industries.value[0] || ''),
  district: item.district || '',
  groupName: item.groupName || '',
  amount: item.amount ?? null,
  version: 0,
  category: item.category || '',
  purchaseMethod: item.purchaseMethod || '',
  tenderDate: item.tenderDate || '',
  fundingSource: item.fundingSource || '',
  competitor: item.competitor || '',
  budgetScore: item.budgetScore || '',
  relationshipScore: item.relationshipScore || '',
  urgencyScore: item.urgencyScore || '',
 })
 Object.assign(progress, {
  partner: item.partner || '',
  overview: item.overview || '',
  blockers: item.blockers || '',
  progressStatus: item.progressStatus || '',
  genericProjectCode: item.genericProjectCode || '',
 })
 Object.assign(closure, {
  closureStatus: item.closureStatus || '',
  closureDate: item.closureDate || '',
  closureSummary: item.closureSummary || '',
 })
 followContent.value = item.followUpContent || ''
 nextPlan.value = item.nextPlan || ''
 editing.value = true
 stage.value = 'initial'
 activePage.value = 'new'
 const hasExtraStage = !!(progress.partner || progress.overview || progress.blockers || progress.genericProjectCode || closure.closureStatus || closure.closureDate || closure.closureSummary)
 ElMessage.success(hasExtraStage
  ? '已将识别内容填入商机对应字段；保存初始阶段后可继续切换至攻坚/闭环阶段核对并保存'
  : '已将识别内容填入新建商机表单，请核对后保存')
}

async function openImportedOpportunity(id: number) {
 let row = rows.value.find(r => r.id === id)
 if (!row) {
  await load().catch(() => {})
  row = rows.value.find(r => r.id === id)
 }
 if (row) await choose(row, 'initial')
 else ElMessage.warning('未在当前权限范围内找到该商机，请刷新商机目录查看')
}

function reset(){ opportunityFormSession++; selected.value=null; Object.assign(form,{code:'',name:'',industry:role.value==='ADMIN'?'':(industries.value[0]||''),district:'',groupName:'',amount:null,version:0,category:'',purchaseMethod:'',tenderDate:'',fundingSource:'',competitor:'',budgetScore:'',relationshipScore:'',urgencyScore:''}); Object.assign(progress,{partner:'',overview:'',blockers:'',progressStatus:'',genericProjectCode:''}); Object.assign(closure,{closureStatus:'',closureDate:'',closureSummary:''}); history.value=[]; followUps.value=[]; followContent.value=''; nextPlan.value=''; rememberDraft() }
async function choose(row:any, targetStage:'initial'|'progress'|'closure'='initial'){ if(!await mayLeaveDraft())return; const formSession=++opportunityFormSession; try { activePage.value='new'; stage.value=targetStage; editing.value=false; selected.value=row.id; Object.assign(form,{code:row.code,name:row.name,industry:row.industry,district:row.district||'',groupName:row.group_name||'',amount:row.amount,version:row.version,category:row.category||'',purchaseMethod:row.purchase_method||'',tenderDate:row.tender_date||'',fundingSource:row.funding_source||'',competitor:row.competitor||'',budgetScore:row.budget_score||'',relationshipScore:row.relationship_score||'',urgencyScore:row.urgency_score||''}); Object.assign(progress,{partner:row.partner||'',overview:row.overview||'',blockers:row.blockers||'',progressStatus:row.progress_status||'',genericProjectCode:row.generic_project_code||''}); Object.assign(closure,{closureStatus:row.closure_status||'',closureDate:row.closure_date||'',closureSummary:row.closure_summary||''}); history.value=[]; followUps.value=[]; followContent.value=''; nextPlan.value=''; rememberDraft(); await loadOpportunityRecords(row.id, formSession) } catch { if(opportunityFormSession===formSession) ElMessage.error('读取商机失败') } }
async function cancelEdit(){ const row=rows.value.find(r=>r.id===selected.value); if(row) await choose(row,stage.value as 'initial'|'progress'|'closure') }
async function refreshAfterOpportunitySave(){ try { await load() } catch { ElMessage.warning('商机已保存，但列表刷新失败，请稍后刷新页面') } }
function opportunitySaveError(e:any, creating:boolean){ if(!e.response || e.response.status>=500){ ElMessage.warning('保存结果未确认，请先刷新并核对商机后再重试'); return } if(e.response.status===409){ ElMessage.error(creating?'商机编号已存在，请检查后重试':'商机已被修改，请重新打开后再保存'); return } ElMessage.error(e.response.data?.message || '保存失败，请检查输入及权限') }
async function save(){
 if(savingOpportunity.value)return
 savingOpportunity.value=true
 const id=selected.value, formSession=opportunityFormSession, payload={...form,tenderDate:form.tenderDate || null}
 try {
  const result=id ? await opportunityApi.update(id,payload) : await opportunityApi.create(payload)
  rows.value=mergeSavedOpportunity(rows.value,result.data)
  const hasPrefilledExtra=!id && !!(progress.partner || progress.overview || progress.blockers || progress.genericProjectCode || closure.closureStatus || closure.closureDate || closure.closureSummary)
  if(opportunityFormSession===formSession && activePage.value==='new' && selected.value===id){ selected.value=result.data.id; form.version=result.data.version; editing.value=hasPrefilledExtra; rememberDraft() }
  ElMessage.success('保存成功，可以继续填写其他阶段')
  await refreshAfterOpportunitySave()
  if (opportunityFormSession===formSession) await loadOpportunityRecords()
 } catch(e:any){ opportunitySaveError(e,!id); if(e.response?.status===409 && id) await load().catch(()=>{}) } finally { savingOpportunity.value=false }
}
async function saveStage(kind:'progress'|'closure'){
 const id=selected.value, formSession=opportunityFormSession
 if(!id || savingOpportunity.value)return
 savingOpportunity.value=true
 try {
  const result=kind==='progress' ? await opportunityApi.updateProgress(id,{...progress,version:form.version}) : await opportunityApi.updateClosure(id,{...closure,closureDate:closure.closureDate||null,version:form.version})
  rows.value=mergeSavedOpportunity(rows.value,result.data)
  if(opportunityFormSession===formSession && activePage.value==='new' && selected.value===id){ form.version=result.data.version; editing.value=false; rememberDraft(); void loadOpportunityRecords() }
  ElMessage.success('保存成功')
  await refreshAfterOpportunitySave()
  if (opportunityFormSession===formSession) await loadOpportunityRecords()
 } catch(e:any){ opportunitySaveError(e,false); if(e.response?.status===409) await load().catch(()=>{}) } finally { savingOpportunity.value=false }
}
async function addFollowUp(){
 if(savingFollowUp.value)return
 if(!followContent.value.trim()){ElMessage.warning('请填写跟进内容');return}
 const id=selected.value, formSession=opportunityFormSession; if(!id)return
 savingFollowUp.value=true
 try {
  try { await opportunityApi.addFollowUp(id,{content:followContent.value,nextPlan:nextPlan.value}) }
  catch(e:any){
   if(!e.response || e.response.status>=500) ElMessage.warning('跟进保存结果未确认，请先核对跟进记录再重试')
   else ElMessage.error('跟进保存失败，请检查内容及权限')
   return
  }
  if(opportunityFormSession===formSession && selected.value===id){
   followContent.value=''; nextPlan.value=''
   await loadOpportunityRecords(id, formSession)
  }
  await load().catch(()=>{}); ElMessage.success('跟进已保存')
 } finally { savingFollowUp.value=false }
}
async function createUser(){ try { await userApi.create(newUser); Object.assign(newUser,{username:'',displayName:'',password:'',role:'CLIENT',industries:[]}); await load(); ElMessage.success('账号创建成功') } catch(e:any){ ElMessage.error(e.response?.data?.message || '创建失败，请检查输入') } }
async function logout(){ if(!await mayLeaveDraft())return; try { await authApi.logout() } finally { clearSession() } }
</script>
<template><div v-if="restoring || restoreFailed" class="login-page" style="display:flex;align-items:center;justify-content:center"><div v-if="restoring">正在恢复登录状态…</div><div v-else>暂时无法连接服务，请检查网络后重试。 <el-button type="primary" @click="restoreSession">重试</el-button><el-button @click="clearSession(); restoreFailed=false">返回登录</el-button></div></div><div v-else-if="!logged" class="login-page" :class="{registering}"><div class="brand-mark"><span class="brand-symbol"><PlatformMark/></span><span>商机管理平台<small>商机全流程管理</small></span></div><div class="login-layout"><section class="intro"><div class="eyebrow"><span></span> 商机全流程管理</div><h1>让每一个商机<br/><em>都有迹可循。</em></h1><p>从机会发现到项目推进，汇聚团队协作与业务信息，<br class="desktop-break"/>让项目进展清晰可见。</p><div class="intro-line"></div><div class="intro-foot"><span>发现机会</span><i></i><span>协同推进</span><i></i><span>沉淀价值</span></div><div class="visual" aria-hidden="true"><div class="orbit orbit-one"></div><div class="orbit orbit-two"></div><div class="visual-core"><span>商机管理</span><strong>商机全周期</strong><small>协同 · 可视 · 留痕</small></div><div class="visual-dot dot-one"></div><div class="visual-dot dot-two"></div></div></section><section class="login-card"><div class="card-top"><span>欢迎使用</span><span class="card-index">{{registering ? '02 / 注册' : '01 / 登录'}}</span></div><h2>{{registering ? "注册账号" : "欢迎登录"}}</h2><p class="card-subtitle">{{registering ? "注册完成后即可登录" : "请输入账号和密码，进入工作台"}}</p><form v-if="!registering" @submit.prevent="login()"><label for="account">账号</label><el-input id="account" v-model="username" placeholder="请输入手机号或已有账号" autocomplete="username" size="large"/><label for="password">密码</label><el-input id="password" v-model="password" type="password" placeholder="请输入密码" autocomplete="current-password" show-password size="large"/><el-button type="primary" native-type="submit" class="login-button" :loading="loginBusy">登 录 <span class="login-arrow" aria-hidden="true">→</span></el-button></form><form v-else @submit.prevent="register"><label for="reg-username">手机号</label><el-input id="reg-username" v-model="registration.username" placeholder="请输入11位手机号" inputmode="numeric" maxlength="11" autocomplete="tel"/><label for="reg-displayName">姓名</label><el-input id="reg-displayName" v-model="registration.displayName" placeholder="请输入姓名" autocomplete="off"/><label for="reg-password">密码</label><el-input id="reg-password" v-model="registration.password" type="password" placeholder="至少 8 位" autocomplete="new-password" show-password/><label for="reg-role">角色</label><el-select id="reg-role" v-model="registration.role"><el-option label="客户经理" value="CLIENT"/><el-option label="支撑经理" value="SUPPORT"/><el-option label="部门经理" value="SUPERVISOR"/></el-select><label for="reg-industries">申请行业</label><el-select id="reg-industries" v-model="registration.industries" multiple collapse-tags collapse-tags-tooltip placeholder="选择行业"><el-option v-for="i in allIndustries" :key="i" :label="i" :value="i"/></el-select><el-button type="primary" native-type="submit" class="login-button" :loading="registrationBusy">注册并登录</el-button></form><div class="login-switch"><button type="button" @click="registering=!registering">{{registering ? '返回登录' : '没有账号？申请注册'}}</button></div><div class="card-note"><span class="note-dot"></span>如需帮助，请联系系统管理员</div></section></div><footer class="login-footer"><span>商机管理平台</span><span>专注业务 · 高效协同</span></footer></div><div v-else class="app-shell"><aside class="sidebar"><nav class="sidebar-menu" aria-label="工作空间"><div class="side-brand"><span class="side-icon"><PlatformMark/></span><div><strong>商机管理平台</strong><small>商机全流程管理</small></div></div><div class="nav-label">工作空间</div>
  <SidebarGroup :items="menuGroups.get(publicGroups[0])" :active-page="activePage" :reveal-id="revealedModule" @open="navigate" name="business" label="商机管理" :icon="Briefcase" :current="['dashboard','new','import','opportunities'].includes(activePage)">
    <button title="项目驾驶舱" aria-label="项目驾驶舱" class="subnav" :class="{active:activePage==='dashboard'}" @click="navigate('dashboard')"><span>项目驾驶舱</span></button>
    <button title="新建商机" aria-label="新建商机" class="subnav" :class="{active:activePage==='new'}" @click="startNewOpportunity"><span>新建商机</span></button>
    <button title="商机导入" aria-label="商机导入" class="subnav" :class="{active:activePage==='import'}" @click="navigate('import')"><span>商机导入</span></button>
    <button title="商机目录" aria-label="商机目录" class="subnav" :class="{active:activePage==='opportunities'}" @click="navigate('opportunities')"><span>商机目录</span></button>
  </SidebarGroup>
  <SidebarGroup :items="menuGroups.get(publicGroups[1])" :active-page="activePage" :reveal-id="revealedModule" @open="navigate" name="library" label="解决方案库" :icon="Collection" :current="['solutions','ecosystem'].includes(activePage)">
    <button title="方案库" aria-label="方案库" class="subnav" :class="{active:activePage==='solutions'}" @click="activePage==='solutions' ? solutionView?.refresh() : navigate('solutions')"><span>方案库</span></button>
    <button title="生态库" aria-label="生态库" class="subnav" :class="{active:activePage==='ecosystem'}" @click="activePage==='ecosystem' ? ecosystemView?.refresh() : navigate('ecosystem')"><span>生态库</span></button>
  </SidebarGroup>
  <SidebarGroup :items="menuGroups.get(publicGroups[2])" :active-page="activePage" :reveal-id="revealedModule" @open="navigate" name="project" label="项目工具" :icon="Tools" :current="['ict-calculator','summary'].includes(activePage)">
    <button title="ICT项目收益测算" aria-label="ICT项目收益测算" class="subnav" :class="{active:activePage==='ict-calculator'}" @click="navigate('ict-calculator')"><span>ICT项目收益测算</span></button>
    <button title="项目基本情况" aria-label="项目基本情况" class="subnav" :class="{active:activePage==='summary'}" @click="activePage==='summary' ? summaryView?.clearSummary() : navigate('summary')"><span>项目基本情况</span></button>
  </SidebarGroup>
  <SidebarGroup v-if="role==='ADMIN'" name="module-management" label="智能模块管理" :icon="ModuleIcon"
    :current="activePage==='module-builder'" direct="module-builder" @open="navigate"/>
  <SidebarGroup v-if="role==='ADMIN'" name="admin" label="系统管理" :icon="SetUp" :current="['model-settings','users','operation-logs'].includes(activePage)">
    <button title="大模型设置" aria-label="大模型设置" class="subnav" :class="{active:activePage==='model-settings'}" @click="navigate('model-settings')"><span>大模型设置</span></button>
    <button title="账号管理" aria-label="账号管理" class="subnav" :class="{active:activePage==='users'}" @click="navigate('users')"><span>账号管理</span></button>
    <button title="操作记录" aria-label="操作记录" class="subnav" :class="{active:activePage==='operation-logs'}" @click="navigate('operation-logs')"><span>操作记录</span></button>
  </SidebarGroup>
  <SidebarGroup v-for="group in customGroups" :key="group"
    :name="'custom-'+encodeURIComponent(group)" :label="group" v-bind="groupMarks.get(group)" :current="selectedModule?.menuGroup===group"
    :items="menuGroups.get(group)" :active-page="activePage" :reveal-id="revealedModule" @open="navigate"/>
</nav><div class="personal-navigation">
  <button :class="{active:activePage==='profile'}" :aria-current="activePage==='profile' ? 'page' : undefined" aria-label="个人设置" title="个人设置" @click="navigate('profile')"><Setting aria-hidden="true"/> <span>个人设置</span></button>
</div></aside><main class="workspace"><header class="workspace-header"><div><small class="workspace-path"><House aria-hidden="true"/>工作空间<ArrowRight aria-hidden="true"/><span>{{modulePath || moduleTitle || (activePage==='dashboard'?'项目驾驶舱':activePage==='opportunities'?'商机目录':activePage==='import'?'商机导入':activePage==='new'?'商机填报':activePage==='users'?'账号管理':activePage==='operation-logs'?'操作记录':activePage==='model-settings'?'大模型设置':activePage==='summary'?'项目基本情况':activePage==='solutions'?'方案库':activePage==='ecosystem'?'生态库':activePage==='ict-calculator'?'ICT项目收益测算':'个人设置')}}</span></small><h1>{{moduleTitle || (activePage==='dashboard'?'项目驾驶舱':activePage==='opportunities'?'商机目录':activePage==='import'?'商机导入':activePage==='new'?(selected?'商机详情':'新建商机'):activePage==='users'?'账号管理':activePage==='operation-logs'?'操作记录':activePage==='model-settings'?'大模型设置':activePage==='summary'?'项目基本情况':activePage==='solutions'?'方案库':activePage==='ecosystem'?'生态库':activePage==='ict-calculator'?'ICT项目收益测算':'个人设置')}}</h1></div><div class="profile"><div class="profile-avatar"><img v-if="avatar" :src="avatar" alt="用户头像"/><span v-else>{{displayName.slice(0,1) || '我'}}</span></div><div class="profile-info"><strong>{{displayName || '未填写姓名'}}</strong><small>{{role==='ADMIN'?'管理员':role==='SUPERVISOR'?'部门经理':role==='SUPPORT'?'支撑经理':'客户经理'}}</small></div><el-button class="profile-logout" title="退出登录" aria-label="退出登录" :icon="SwitchButton" @click="logout"><span class="logout-label">退出登录</span></el-button></div></header><el-dialog v-model="avatarDialog" title="设置头像" width="min(420px, 92vw)"><div class="avatar-settings"><div class="avatar-preview"><img v-if="avatar" :src="avatar" alt="当前头像"/><span v-else>{{displayName.slice(0,1) || '我'}}</span></div><p>上传 JPG 或 PNG 图片，大小不超过 2MB</p><label class="avatar-upload">选择图片<input type="file" accept="image/jpeg,image/png" :disabled="avatarBusy" @change="uploadAvatar"/></label><el-button :loading="avatarBusy" @click="resetAvatar">使用默认头像</el-button></div></el-dialog><div class="content-panel"><iframe v-if="logged" v-show="activePage==='ict-calculator'" class="calculator-frame" :src="calculatorUrl" title="ICT项目收益测算计算器"></iframe><ModuleManager v-if="activePage==='module-builder' && role==='ADMIN'" :items="modules" :refresh="refreshModules" @published="revealPublished" @open="id=>navigate('module-'+id)"/>
<ModuleDirectory v-if="inDirectory" :modules="directoryModules" :selected="directoryItem" :admin="role==='ADMIN'" @navigate="navigate"/>
<section v-if="selectedModule" :key="activePage+'-'+selectedModule.revision" class="module-entry">
  <div class="bar">
    <h2>新增记录</h2>
    <el-button v-if="selectedModule.access?.scope!=='none'" :icon="Files" @click="navigate('directory-'+selectedModule.id)">查看填报记录</el-button>
  </div>
  <p class="hint" v-if="selectedModule.access?.scope==='none'">你可以提交填报，当前角色没有记录目录权限。</p>
  <p class="hint" v-else>提交后可在「{{selectedModule.menuLabel}} › 记录目录」查看{{selectedModule.access?.scope==='all'?'全部':'本人'}}记录。{{selectedModule.access?.editAll?'可修改全部记录。':selectedModule.access?.editOwn?'可修改本人记录。':''}}{{selectedModule.access?.exportRecords?'可导出可见记录。':''}}</p>
  <ModuleRecordForm ref="moduleForm" :module="selectedModule"/>
</section><KeepAlive><ProjectDashboard v-if="activePage==='dashboard'" :rows="rows" @open="openDashboardProject" /></KeepAlive><KeepAlive><OpportunityImport v-if="activePage==='import'" :role="role" :all-industries="allIndustries" :industries="industries" :existing-rows="rows" @imported="load" @open-opportunity="openImportedOpportunity" @fill-form="fillFromImport" @open-model-settings="navigate('model-settings')" /></KeepAlive><OpportunityList v-if="activePage==='opportunities'" :rows="rows" :role="role" :industries="industries" @open="choose" @create="startNewOpportunity" @export-all="exportExcel()" @export-special="exportSpecialBonds" @export-one="exportExcel($event)" @change-status="changeOpportunityStatus" @delete="deleteOpportunity" /><div v-if="activePage==='new'"><div class="detail-actions" v-if="selected"><div class="detail-actions-left"><el-button size="small" @click="navigate('opportunities')">← 返回商机目录</el-button><span class="mode-badge" :class="{editing}">{{editing ? '编辑模式' : '查看模式'}}</span></div><div class="detail-actions-right"><el-button v-if="!editing && canWriteIndustry(form.industry)" type="primary" @click="editing=true">编辑 / 完善信息</el-button><el-button v-else-if="editing" @click="cancelEdit">取消编辑</el-button><el-button v-if="canWriteIndustry(form.industry)" type="danger" plain :loading="deletingOpportunity" @click="deleteOpportunity(rows.find(r=>r.id===selected))">删除商机</el-button></div></div><div class="stage-tabs"><button :class="{active:stage==='initial'}" @click="switchStage('initial')">01　初始阶段</button><button :class="{active:stage==='progress'}" @click="switchStage('progress')">02　攻坚阶段</button><button :class="{active:stage==='closure'}" @click="switchStage('closure')">03　闭环阶段</button></div><p v-if="!selected && stage!=='initial'" class="stage-note">请先在初始阶段保存商机，再填写此阶段的信息。</p><OpportunityInitialForm v-if="stage==='initial'" :form="form" :selected="selected" :editing="editing" :saving="savingOpportunity" :role="role" :all-industries="allIndustries" :industries="industries" @save="save" /><OpportunityProgress v-if="selected && stage==='progress'" :progress="progress" :editing="editing" :saving="savingOpportunity" :follow-saving="savingFollowUp" :follow-ups="followUps" :history="history" :records-loading="recordsLoading" :records-error="recordsError" @retry-records="loadOpportunityRecords()" :format-time="formatTime" v-model:follow-content="followContent" v-model:next-plan="nextPlan" @save="saveStage('progress')" @add-follow-up="addFollowUp" /><OpportunityClosure v-if="selected && stage==='closure'" :closure="closure" :editing="editing" :saving="savingOpportunity" @save="saveStage('closure')" /></div><KeepAlive><SolutionLibrary v-if="activePage==='solutions'" ref="solutionView" :all-industries="allIndustries" :format-time="formatTime" :username="username" :role="role" :industries="industries" /></KeepAlive><ModelSettings v-if="activePage==='model-settings' && role==='ADMIN'" /><KeepAlive><EcosystemManagement v-if="activePage==='ecosystem'" ref="ecosystemView" :role="role" :industries="industries" /></KeepAlive><KeepAlive><OpportunitySummary v-if="activePage==='summary'" ref="summaryView" :rows="rows" /></KeepAlive><OperationLogs v-if="activePage==='operation-logs' && role==='ADMIN'" :format-time="formatTime" /><section v-if="activePage==='profile'" class="personal-settings">
  <section class="personal-settings-card" aria-labelledby="personal-avatar-label">
    <h2 id="personal-avatar-label">头像</h2>
    <div class="personal-avatar-row">
      <div class="avatar-preview">
        <img v-if="avatar" :src="avatar" alt="当前头像"/>
        <span v-else>{{displayName.slice(0,1) || '我'}}</span>
      </div>
      <el-button @click="avatarDialog=true">更换头像</el-button>
    </div>
  </section>
  <section class="personal-settings-card" aria-labelledby="personal-password-label">
    <h2 id="personal-password-label">修改密码</h2>
    <el-form label-position="top" :disabled="passwordSaving" @submit.prevent="changePassword">
      <el-form-item label="当前密码">
        <el-input v-model="passForm.oldPassword" type="password" autocomplete="current-password" show-password/>
      </el-form-item>
      <el-form-item label="新密码">
        <el-input v-model="passForm.newPassword" type="password" autocomplete="new-password" maxlength="72" placeholder="8 至 72 位" show-password/>
      </el-form-item>
      <el-form-item label="确认新密码">
        <el-input v-model="passForm.confirmation" type="password" autocomplete="new-password" maxlength="72" show-password/>
      </el-form-item>
      <el-button type="primary" native-type="submit" :loading="passwordSaving">保存新密码</el-button>
    </el-form>
  </section>
</section><UserManagement v-if="activePage==='users' && role==='ADMIN'" :users="users" :username="username" :all-industries="allIndustries" :refresh="load" :clear-session="clearSession" :format-time="formatTime" /></div></main><SystemAssistant /></div></template>
<style>
:root{--bg-canvas:#f3f6fb;--surface:#fff;--border:#dfe7f2;--text-main:#132943;--text-sub:#566b85;--brand:#205bd7;--brand-hover:#174bb8;--panel-shadow:0 2px 4px #20385e04,0 10px 32px #23437009;--el-text-color-primary:var(--text-main);--el-text-color-regular:#344964;--el-text-color-secondary:var(--text-sub);--el-border-color:#d6e0ed;--el-border-color-hover:#98b3da;--el-color-primary:var(--brand);--el-color-primary-light-3:#4b83ef;--el-color-primary-light-9:#eff6ff;--el-color-primary-dark-2:var(--brand-hover);--el-border-radius-base:8px}
body{margin:0;background:var(--bg-canvas);font-family:"PingFang SC","Microsoft YaHei",system-ui,-apple-system,sans-serif;color:var(--text-main);-webkit-font-smoothing:antialiased}
main{max-width:1100px;margin:32px auto;background:white;padding:32px;border-radius:10px}
.login{max-width:360px;margin:40px auto;display:grid;gap:15px}
.bar{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:12px;margin-bottom:16px}
.bar h2{margin:0;font-size:17px;font-weight:700;color:#0f172a}
.bar .hint{margin:4px 0 0}

.el-input,.el-select{max-width:500px}
</style>


<style>
.login-page{min-height:100dvh;box-sizing:border-box;background:radial-gradient(circle at 12% 18%,#dceaff 0%,#f5f9ff 52%,#eaf2fe 100%);color:#0f172a;padding:24px 6% 18px;display:flex;flex-direction:column;font-family:"PingFang SC","Microsoft YaHei",system-ui,sans-serif}.brand-mark{display:flex;gap:12px;align-items:center;font-weight:700;font-size:17px;letter-spacing:.6px}.brand-mark small{display:block;font-size:10px;letter-spacing:1.2px;color:#64748b;font-weight:500;margin-top:2px}.brand-symbol{width:38px;height:38px}.login-layout{max-width:1280px;width:100%;margin:auto;display:grid;grid-template-columns:minmax(0,1.15fr) minmax(360px,430px);gap:7%;align-items:center;padding:20px 0}.intro{position:relative;min-height:430px;padding:12px 0;overflow:hidden}.eyebrow{font-size:11px;letter-spacing:2.4px;font-weight:700;color:#3b82f6;display:flex;align-items:center;gap:10px}.eyebrow span{width:22px;height:2px;background:#2563eb;border-radius:2px}.intro h1{font-size:clamp(36px,3.8vw,54px);line-height:1.28;letter-spacing:1.5px;margin:24px 0 18px;font-weight:700;color:#0f172a}.intro h1 em{font-style:normal;color:#2563eb}.intro p{font-size:15px;line-height:1.9;color:#475569;margin:0;max-width:440px}.intro-line{width:48px;height:3px;background:#2563eb;border-radius:3px;margin:26px 0}.intro-foot{display:flex;gap:14px;align-items:center;font-size:13px;color:#64748b;letter-spacing:.8px}.intro-foot i{width:4px;height:4px;border-radius:50%;background:#94a3b8}.visual{position:absolute;right:0;bottom:0;width:196px;height:196px;opacity:.8;pointer-events:none}.orbit{position:absolute;border:1px solid #cbdcf3;border-radius:50%;inset:10px}.orbit-two{inset:34px;border-style:dashed;transform:rotate(30deg)}.visual-core{position:absolute;inset:46px;border:1px solid #d2e1f1;border-radius:50%;background:#e8f0fa;display:flex;align-items:center;justify-content:center;flex-direction:column;color:#1d4ed8;gap:4px}.visual-core span,.visual-core small{font-size:8px;letter-spacing:1px}.visual-core strong{font-size:15px}.visual-dot{position:absolute;width:9px;height:9px;background:#3b82f6;border:4px solid #dbeafe;border-radius:50%}.dot-one{top:30px;right:44px}.dot-two{bottom:34px;left:44px;width:6px;height:6px}.login-card{background:white;border-radius:20px;padding:32px 36px 26px;box-shadow:0 24px 68px #23467118,0 3px 8px #23467108;border:1px solid #dce7f6}.card-top{display:flex;justify-content:space-between;color:#94a3b8;font-size:11px;letter-spacing:1.4px;font-weight:600}.card-index{letter-spacing:0;color:#64748b}.login-card h2{font-size:26px;margin:22px 0 8px;color:#0f172a;font-weight:700}.card-subtitle{color:#64748b;font-size:13px;margin:0 0 24px}.login-card label{display:block;font-size:13px;font-weight:600;color:#334155;margin:14px 0 7px}.login-card .el-input{max-width:none}.login-card .el-input__wrapper{height:44px;background:#f8fafc;box-shadow:0 0 0 1px #e2e8f0 inset;border-radius:9px}.login-card .el-input__wrapper.is-focus{background:#fff;box-shadow:0 0 0 1.5px #2563eb inset}.login-button.el-button{position:relative;width:100%;height:46px;margin-top:24px;border:0;border-radius:10px;background:linear-gradient(135deg,#2563eb,#1d4ed8);font-size:15px;font-weight:600;letter-spacing:1.5px;box-shadow:0 8px 20px rgba(37,99,235,.22)}.login-button.el-button:hover{background:linear-gradient(135deg,#1d4ed8,#1e40af)}.login-button .login-arrow{display:inline-block;position:static;margin-left:8px;font-size:16px}.card-note{font-size:12px;color:#94a3b8;margin-top:20px;display:flex;align-items:center;gap:8px}.note-dot{width:6px;height:6px;border-radius:50%;background:#cbd5e1}.login-footer{display:flex;justify-content:space-between;color:#94a3b8;font-size:11px;letter-spacing:.8px;padding-top:8px}
.login-card,.intro{margin:0;box-sizing:border-box;min-width:0}
.login-card .el-input__wrapper,.login-card .el-select__wrapper{box-sizing:border-box}
.registering .login-card{padding-block:24px}
.registering .login-card h2{margin:12px 0 4px}
.registering .card-subtitle{margin-bottom:14px}
.registering .login-card label{margin:10px 0 5px}
.registering .el-input__wrapper,.registering .el-select__wrapper{height:38px;border-radius:8px}
.registering .login-button,.registering .card-note{margin-top:16px}
@media(max-width:1180px){.visual{display:none}}
@media(max-width:850px){.login-page{padding:20px}.login-layout{grid-template-columns:1fr;max-width:480px;gap:24px;padding:24px 0}.intro{min-height:auto;padding:0}.intro h1{font-size:32px;margin:16px 0 10px}.intro p{font-size:13px}.intro-line,.intro-foot,.visual{display:none}.login-card{padding:26px 22px}.login-card h2{margin-top:18px}.card-subtitle{margin-bottom:20px}.desktop-break{display:none}}
</style>

<style>
.login-switch{text-align:center;margin-top:16px}.login-switch button{border:0;background:none;color:#2563eb;cursor:pointer;font-size:13px;font-weight:500}.login-switch button:hover{text-decoration:underline}.login-card .el-select{width:100%}.app-shell{min-height:100vh;display:flex;background:radial-gradient(ellipse 80% 320px at 70% 0%,#e6efff 0%,transparent 100%),var(--bg-canvas)}.sidebar{width:232px;flex-shrink:0;background:linear-gradient(180deg,#f0f6ff 0%,#fafcff 320px,#f7faff 100%);color:var(--nav-text);min-height:100vh;padding:20px 14px 16px;box-sizing:border-box;display:flex;flex-direction:column;border-right:1px solid #d8e3f0}
.side-brand{display:flex;align-items:center;gap:11px;padding:4px 8px 20px;margin-bottom:10px;border-bottom:1px solid var(--nav-divider);color:var(--nav-heading)}
.side-icon{width:36px;height:36px}
.side-brand strong{font-size:15px;font-weight:700;letter-spacing:.3px;white-space:nowrap}
.side-brand small{display:block;font-size:12px;color:var(--nav-muted);letter-spacing:.4px;margin-top:2px}
.nav-label{font-size:12px;font-weight:600;letter-spacing:1px;color:var(--nav-muted);margin:8px 10px 8px}
.sidebar button{border:0;background:transparent;color:var(--nav-text);text-align:left;padding:10px 12px;border-radius:9px;cursor:pointer;font-size:14px;transition:background .16s ease,color .16s ease}
.sidebar button span{margin-left:8px;font-size:14px}
.sidebar button.active{background:var(--nav-selected);color:var(--nav-accent);font-weight:600}
.sidebar button:hover{background:var(--nav-hover);color:var(--nav-accent)}
.side-bottom{margin-top:auto;padding:16px 10px;color:#64748b;font-size:11px}.workspace{flex:1;min-width:0;max-width:none;margin:0;padding:24px clamp(18px,2.5vw,36px) 88px;background:transparent;border-radius:0}.workspace-header{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:20px}.workspace-header>div:first-child{min-width:0;overflow-wrap:anywhere}.workspace-header small{display:block;line-height:18px;color:#64748b;font-size:12px;font-weight:500}.workspace-header h1{font-size:24px;font-weight:700;letter-spacing:.01em;color:var(--text-main);margin:6px 0 0;line-height:1.35}.profile{display:flex;align-items:center;gap:12px;color:#475569;font-size:14px}.content-panel{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:24px 26px;box-shadow:var(--panel-shadow)}.content-panel section{margin-top:0}.content-panel h2{font-size:17px;font-weight:700;color:#0f172a}.hint{color:#64748b;font-size:13px}.content-panel .el-form{margin-top:20px}.content-panel .el-table{margin:14px 0}.el-table{border-radius:10px;overflow:hidden;border:1px solid var(--border);--el-table-header-bg-color:#f2f6fc;--el-table-header-text-color:#354b68;--el-table-row-hover-bg-color:#eff6ff;--el-table-border-color:#eaf0f7;--el-table-text-color:#354963}.el-table th.el-table__cell,.el-table th.el-table__cell>.cell{font-weight:600;font-size:13px;white-space:nowrap}.el-table th.el-table__cell>.cell{overflow:hidden;text-overflow:ellipsis}.el-table td.el-table__cell{font-variant-numeric:tabular-nums}.content-panel .el-input{margin:4px 0}.content-panel .el-timeline{margin-top:20px}@media(max-width:700px){.sidebar{width:68px;padding:16px 8px}.side-brand{padding:0 6px 18px;justify-content:center}.side-brand div,.nav-label,.sidebar button span,.side-bottom{display:none}.sidebar button{text-align:center;padding:12px 0}.workspace{padding:16px 12px 88px}.workspace-header h1{font-size:19px}.content-panel{padding:16px}}
</style>

<style>.stage-tabs{display:flex;gap:6px;border-bottom:1px solid #e5eaf2;margin-bottom:20px;flex-wrap:wrap}.stage-tabs button{border:0;background:transparent;color:#64748b;padding:11px 16px;cursor:pointer;font-size:14px;font-weight:500;border-bottom:2px solid transparent;transition:color .16s,border-color .16s}.stage-tabs button:hover{color:#0f172a}.stage-tabs button.active{color:#2563eb;border-color:#2563eb;font-weight:600}.stage-note{background:#f1f5f9;color:#475569;padding:14px 16px;border-radius:10px;font-size:13.5px}</style>

<style>.detail-actions{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px;color:#64748b;font-size:13px;margin-bottom:14px;padding-bottom:12px;border-bottom:1px solid #f1f5f9}.detail-actions-left,.detail-actions-right{display:flex;align-items:center;flex-wrap:wrap;gap:10px}.detail-actions-right .el-button+.el-button{margin-left:0}.mode-badge.editing{color:#975109;background:#fff4d9}.mode-badge{display:inline-flex;align-items:center;padding:3px 10px;border-radius:999px;background:#eff6ff;color:#2563eb;font-size:12px;font-weight:600}.reset-box{background:#f8fafc;border:1px solid #e5eaf2;padding:18px;border-radius:12px;margin:18px 0}</style>

<style>.summary-result{margin-top:32px}.summary-text{white-space:pre-wrap;line-height:1.9;color:#41556d}.partner-card{border:1px solid #e6edf5;border-radius:10px;padding:16px 18px;margin:12px 0;background:#f8fafc}.partner-card p{color:#75869a;font-size:13px;line-height:1.7;margin-bottom:0}</style>

<style>.eco-filters{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:20px 0}.eco-filters .el-input{max-width:280px}.eco-filters .el-select{width:180px}.ecosystem .el-pagination{margin-top:20px;justify-content:flex-end}</style>

<style>.dashboard-search{max-width:300px}.dashboard-note{padding:12px 15px;background:#f4f8fd;border-radius:8px;color:#647b96;font-size:13px;line-height:1.6}.dashboard-summary{display:flex;align-items:baseline;gap:8px;margin:22px 0;color:#718198;font-size:13px}.dashboard-summary strong{font-size:30px;color:#203b60}.dashboard-board{display:grid;grid-template-columns:repeat(4,minmax(220px,1fr));gap:16px;overflow-x:auto;padding-bottom:12px}.dashboard-column{background:#f4f7fb;border:1px solid #e6edf5;border-radius:12px;padding:14px;min-height:220px}.dashboard-column-head h3{font-size:15px;color:#263d5b;margin:2px 0 6px}.dashboard-column-head h3 span{font-size:12px;color:#507097;background:#e3ebf5;border-radius:12px;padding:3px 8px;margin-left:4px}.dashboard-column-head p{font-size:12px;color:#8898aa;margin:0 0 16px}.dashboard-empty{font-size:13px;text-align:center;color:#a4b2c1;padding:32px 0}.dashboard-card{display:flex;flex-direction:column;gap:9px;text-align:left;width:100%;padding:15px;margin-bottom:10px;border:1px solid #e3ebf4;border-radius:9px;background:white;cursor:pointer;color:#263d5b;box-shadow:0 2px 8px #243d5910}.dashboard-card:hover,.dashboard-card:focus-visible{border-color:#7ca8e3;box-shadow:0 4px 14px #396ca21c}.dashboard-card strong{font-size:15px;overflow-wrap:anywhere}.dashboard-code,.dashboard-meta,.dashboard-follow{font-size:12px;color:#8191a4;overflow-wrap:anywhere}.dashboard-status{align-self:flex-start;font-size:12px;color:#316db1;background:#edf5ff;padding:4px 8px;border-radius:5px}.dashboard-follow{display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;line-height:1.5}.dashboard-link{font-size:12px;color:#2869bc;margin-top:3px}@media(max-width:700px){.dashboard-search{max-width:100%}.dashboard-board{grid-template-columns:repeat(4,240px)}}</style>

<style>
.dashboard-board{grid-template-columns:repeat(3,minmax(240px,1fr));gap:20px;overflow-x:auto;padding:6px 2px 18px}.dashboard-column{position:relative;padding:18px;min-height:280px;border-radius:14px}.dashboard-column:not(:last-child):after{content:'→';position:absolute;z-index:1;right:-19px;top:35px;width:18px;text-align:center;color:#9aacbf;font-weight:700}.dashboard-initial{background:#eff6ff;border-color:#d4e5fb}.dashboard-progress{background:#fff8eb;border-color:#f5e2ba}.dashboard-closure{background:#effaf5;border-color:#cfeadd}.dashboard-column-head{border-bottom:1px solid #ffffffaa;margin-bottom:14px}.dashboard-column-head h3{font-size:16px;margin:2px 0 8px}.dashboard-column-head h3 span{float:right}.dashboard-initial .dashboard-column-head h3{color:#2866b5}.dashboard-progress .dashboard-column-head h3{color:#ae7110}.dashboard-closure .dashboard-column-head h3{color:#25805a}.dashboard-initial .dashboard-column-head h3 span,.dashboard-initial .dashboard-status{background:#dcecff;color:#2866b5}.dashboard-progress .dashboard-column-head h3 span,.dashboard-progress .dashboard-status{background:#ffedc8;color:#9d650e}.dashboard-closure .dashboard-column-head h3 span,.dashboard-closure .dashboard-status{background:#d9f2e5;color:#238159}.dashboard-card{border-color:#fff;padding:17px;box-shadow:0 3px 12px #294c6810}.dashboard-card:hover,.dashboard-card:focus-visible{transform:translateY(-2px);transition:transform .15s,box-shadow .15s}.dashboard-code{letter-spacing:.03em}.dashboard-link{border-top:1px solid #edf1f5;padding-top:10px;margin-top:3px}.dashboard-progress .dashboard-link{color:#a6701d}.dashboard-closure .dashboard-link{color:#25805a}@media(max-width:850px){.dashboard-board{grid-template-columns:repeat(3,260px)}}
</style>

<style>.profile{gap:10px;padding:6px 7px 6px 8px;border:1px solid #e3ebf4;border-radius:13px;background:#fff;box-shadow:0 4px 16px rgba(35,67,104,.05)}.profile-avatar{display:grid;place-items:center;width:36px;height:36px;flex:none;border-radius:50%;background:linear-gradient(145deg,#4385e9,#214cbb);color:white;font-weight:700;font-size:15px}.profile-info{display:flex;flex-direction:column;gap:3px;min-width:55px;max-width:145px}.profile-info strong{font-size:13px;color:#233d5d;overflow:hidden;text-overflow:ellipsis}.profile-info small{font-size:11px;color:var(--text-sub)}.profile .profile-logout{height:34px;border:0;border-left:1px solid #e8edf3;border-radius:0;padding:0 10px;color:#687d94;background:transparent}.profile .profile-logout:hover{color:#2167c5;background:#f4f8fd}@media(max-width:700px){.profile{gap:7px}.profile-info{max-width:90px;min-width:0}.profile .profile-logout{padding:0 6px;font-size:12px}}</style>

<style>.profile-avatar{overflow:hidden}.profile-avatar img,.avatar-preview img{width:100%;height:100%;object-fit:cover}.avatar-settings{text-align:center}.avatar-preview{width:76px;height:76px;display:grid;place-items:center;margin:auto;border-radius:20px;overflow:hidden;background:linear-gradient(145deg,#478fe7,#2465c4);color:white;font-weight:700;font-size:28px}.avatar-settings p{color:#8a9aac;font-size:13px;margin:16px 0}.avatar-upload{display:inline-block;background:#246ac9;color:#fff;border-radius:7px;padding:9px 15px;font-size:14px;cursor:pointer}.avatar-upload input{display:none}.dashboard-overview{display:grid;grid-template-columns:1.2fr repeat(3,1fr);gap:12px;margin:24px 0 28px}.overview-total,.overview-stage{display:flex;flex-direction:column;gap:10px;padding:17px 18px;border-radius:11px;background:#f7f9fc;border:1px solid #edf1f6}.overview-total{background:#eef4fd;border-color:#e0ebfa}.overview-label{font-size:12px;color:#7c8da3}.overview-label i{font-style:normal}.overview-stage .overview-label i{display:inline-block;width:7px;height:7px;border-radius:50%;margin-right:7px;background:#397bd4}.overview-progress .overview-label i,.overview-progress .overview-track b{background:#e9a32f}.overview-closure .overview-label i,.overview-closure .overview-track b{background:#35a674}.dashboard-overview strong{font-size:25px;line-height:1;color:#253e5c}.dashboard-overview strong small{font-size:12px;color:#99a9ba;font-weight:400}.overview-caption{font-size:11px;color:#91a3b8}.overview-track{height:4px;background:#e5ecf4;border-radius:4px;overflow:hidden}.overview-track b{display:block;height:100%;background:#397bd4;border-radius:4px}@media(max-width:850px){.dashboard-overview{grid-template-columns:repeat(2,1fr)}}</style>



<style>.calculator-frame{display:block;width:100%;height:calc(100vh - 180px);min-height:720px;border:0;border-radius:8px}</style>







<style scoped>
.sidebar {
 --nav-heading: #162e50;
 --nav-text: #263e5d;
 --nav-muted: #506581;
 --nav-accent: #104699;
 --nav-icon: #385b89;
 --nav-divider: #d4e1f1;
 --nav-rail: #bacde5;
 --nav-hover: #e5efff;
 --nav-expanded: #eaf2fe;
 --nav-selected: #dceaff;
 --nav-indicator: #2264cb;
 position: sticky;
 top: 0;
 align-self: flex-start;
 height: 100vh;
 height: 100dvh;
 min-height: 0;
}
.sidebar-menu {
 display: flex;
 flex: 1;
 flex-direction: column;
 min-height: 0;
 overflow: auto;
 scrollbar-width: thin;
 scrollbar-color: #afc3de transparent;
}
.sidebar-menu > * { flex: none; }
.personal-navigation { flex: none; padding-top: 12px; border-top:1px solid var(--nav-divider); }
.personal-navigation button { width:100%;display:flex;align-items:center;justify-content:center;gap:10px;font-weight:600 }
.personal-navigation button svg{width:18px;height:18px;color:var(--nav-icon)}
.personal-navigation button span{margin:0}
.personal-settings { display: grid; gap: 20px; max-width: 540px; }
.personal-settings-card { padding: 22px; border: 1px solid #e3ebf4; border-radius: 12px; }
.personal-settings-card h2 { margin: 0 0 18px; font-size: 16px; }
.personal-avatar-row { display: flex; align-items: center; gap: 16px; }
.personal-avatar-row .avatar-preview { margin: 0; flex: none; }
</style>
<style>
.module-options.el-popper{border-radius:12px;border:1px solid #e1e9f3;box-shadow:0 10px 28px rgba(22,52,87,.13)}
.module-options .el-select-dropdown__list{padding:6px}
.module-options .el-select-dropdown__item{border-radius:7px;padding:0 26px 0 12px;height:37px;line-height:37px;color:#344964}
.module-options .el-select-dropdown__item.is-hovering{background:#f3f7fc}
.module-options .el-select-dropdown__item.is-selected{color:#185fbe;background:#e8f2ff}
</style>

<style src="./workspace.css"></style>
