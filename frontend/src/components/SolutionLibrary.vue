<script setup lang="ts">
import { onActivated, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { solutionApi, solutionFileErrorMessage, solutionSaveErrorMessage, solutionActionErrorMessage, MAX_SOLUTION_FILE_SIZE } from '../api/solution'
const props = defineProps<{ allIndustries: string[], formatTime: (value: string) => string, username: string, role: string, industries: string[] }>()
const listLoading = ref(false)
const listError = ref(false)
let listSequence = 0

async function loadSolutions() {
 const sequence = ++listSequence
 listLoading.value = true
 listError.value = false
 try {
  const { data } = await solutionApi.list(solutionKeyword.value.trim())
  if (sequence === listSequence) solutions.value = data
 } catch {
  if (sequence === listSequence) {
   solutions.value = []
   listError.value = true
  }
 } finally {
  if (sequence === listSequence) listLoading.value = false
 }
}
const solutionEditId=ref<number|null>(null), solutionVersion=ref(0)
let solutionDetailSession=0
function closeSolutionDetail(){solutionDetailSession++;solutionDetail.value=null}
function openSolutionCreate(){solutionEditId.value=null;Object.assign(solutionForm,{code:'',name:'',keywords:'',category:'项目',industry:''});solutionFile.value=null;solutionFileInvalid.value=false;solutionDialog.value=true}
function openSolutionEdit(row:any){solutionEditId.value=row.id;solutionVersion.value=row.version;Object.assign(solutionForm,{code:row.code,name:row.name,keywords:row.keywords||'',category:row.category,industry:row.industry});solutionFile.value=null;solutionFileInvalid.value=false;solutionDialog.value=true}
async function deleteSolution(row:any){
 if(solutionDeleting.value)return
 solutionDeleting.value=true
 try{
  try{await ElMessageBox.confirm(`确定删除方案“${row.name}”吗？删除后将不再显示。`,'删除方案',{confirmButtonText:'删除',cancelButtonText:'取消',type:'warning'})}catch{return}
  try{await solutionApi.delete(row.id,row.version)}catch(e:any){ElMessage.error(solutionActionErrorMessage(e.response?.status,'删除'));return}
  solutions.value=solutions.value.filter(item=>item.id!==row.id);ElMessage.success('方案已删除')
  await loadSolutions()
 }finally{solutionDeleting.value=false}
}
function pickSolutionFile(event:Event){const input=event.target as HTMLInputElement;const file=input.files?.[0]||null;solutionFileInvalid.value=!!file && file.size>MAX_SOLUTION_FILE_SIZE;solutionFile.value=solutionFileInvalid.value?null:file;if(solutionFileInvalid.value){input.value='';ElMessage.warning('文件不能超过 10MB，请重新选择')}}
async function createSolution(){if(solutionLoading.value)return;if(solutionFileInvalid.value){ElMessage.warning('请重新选择不超过 10MB 的文件');return}if(!solutionForm.code.trim()||!solutionForm.name.trim()||!solutionForm.industry){ElMessage.warning('请填写编号、名称并选择行业');return}solutionLoading.value=true;try{const payload=new FormData();Object.entries(solutionForm).forEach(([k,v])=>payload.append(k,v));if(solutionFile.value)payload.append('file',solutionFile.value);if(solutionEditId.value){payload.append('version',String(solutionVersion.value));await solutionApi.update(solutionEditId.value,payload)}else await solutionApi.create(payload);solutionDialog.value=false;ElMessage.success('方案已保存');await loadSolutions()}catch(e:any){ElMessage.error(solutionSaveErrorMessage(e.response?.status))}finally{solutionLoading.value=false}}
async function showSolution(row:any){const session=++solutionDetailSession;try{const result=await solutionApi.detail(row.id);if(session!==solutionDetailSession)return;solutionDetail.value=result.data;const ownReview=result.data.reviews.find((review:any)=>review.username===props.username);reviewForm.score=ownReview?.score ?? 0;reviewForm.comment=ownReview?.comment ?? '';await loadSolutions()}catch{if(session===solutionDetailSession)ElMessage.error('获取方案详情失败')}}
const previewFile = ref<{ name: string; url?: string; type: string; text?: string } | null>(null)
let previewSession = 0

async function fileSolution(row: any, preview: boolean) {
 const session = preview ? ++previewSession : 0
 try {
  const { data: blob } = await solutionApi.file(row.id, preview)
  const name = row.file_name || '方案文件'
  if (preview) {
   const type = blob.type
   const isText = type.startsWith('text/plain')
   const text = isText ? await blob.text() : undefined
   if (session !== previewSession) return
   clearPreview()
   previewFile.value = { name, type, text, url: isText ? undefined : URL.createObjectURL(blob) }
   return
  }
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  await loadSolutions()
 } catch (error: any) {
  if (!preview || session === previewSession) {
   ElMessage.error(solutionFileErrorMessage(error.response?.status, preview))
  }
 }
}

function clearPreview() {
 if (previewFile.value?.url) URL.revokeObjectURL(previewFile.value.url)
 previewFile.value = null
}

function closePreview() {
 previewSession++
 clearPreview()
}
async function reviewSolution(){
 if(!solutionDetail.value || reviewLoading.value)return
 if (!reviewForm.score) { ElMessage.warning('请选择评分'); return }
 const id=solutionDetail.value.id, session=solutionDetailSession;reviewLoading.value=true
 try{
  try{await solutionApi.review(id,{...reviewForm})}catch(e:any){ElMessage.error(solutionActionErrorMessage(e.response?.status,'评价'));return}
  ElMessage.success('评价已保存')
  try{const detail=(await solutionApi.detail(id)).data;if(solutionDetailSession===session && solutionDetail.value?.id===id)solutionDetail.value=detail;await loadSolutions()}
  catch{ElMessage.warning('评价已保存，但页面刷新失败，请重新打开方案')}
 }finally{reviewLoading.value=false}
}
const solutions=ref<any[]>([]), solutionKeyword=ref(''), solutionDialog=ref(false), solutionDetail=ref<any>(null), solutionLoading=ref(false), solutionDeleting=ref(false), reviewLoading=ref(false), solutionFileInvalid=ref(false), solutionFile=ref<File|null>(null), reviewForm=reactive({score:0,comment:''})
const solutionForm=reactive({code:'',name:'',keywords:'',category:'项目',industry:''})
onActivated(loadSolutions)
onBeforeUnmount(()=>{listSequence++;solutionDetailSession++;closePreview()})
defineExpose({ refresh: loadSolutions })
</script>
<template>
<section><div class="bar"><div><h2>方案库</h2><p class="hint">按名称、编号或关键词查找方案</p></div><el-button type="primary" @click="openSolutionCreate">新增方案</el-button></div><div class="eco-filters"><el-input v-model="solutionKeyword" clearable placeholder="输入方案名称、编号或关键词" @keyup.enter="loadSolutions"/><el-button type="primary" @click="loadSolutions">查询</el-button></div><div v-if="listError" role="alert"><span>方案列表加载失败</span> <el-button link type="primary" @click="loadSolutions">重试</el-button></div>
<el-table v-else v-loading="listLoading" :data="solutions" :empty-text="listLoading ? '正在加载方案…' : '暂无方案'" border><el-table-column prop="code" label="编号" min-width="100"/><el-table-column prop="name" label="方案名称" min-width="170"/><el-table-column prop="keywords" label="方案关键词" min-width="150"/><el-table-column prop="category" label="方案分类" width="100"/><el-table-column prop="industry" label="行业" width="100"/><el-table-column prop="owner_display_name" label="归属人" width="110"/><el-table-column label="创建时间" min-width="170"><template #default="scope">{{formatTime(scope.row.created_at)}}</template></el-table-column><el-table-column prop="downloads" label="下载量" width="90"/><el-table-column prop="views" label="详情打开次数" width="115"/><el-table-column label="评分" width="100"><template #default="scope">{{scope.row.rating==null?'暂无评分':Number(scope.row.rating).toFixed(1)+' 分'}}</template></el-table-column><el-table-column label="操作" width="300" fixed="right"><template #default="scope"><el-button link type="primary" @click="showSolution(scope.row)">详情与评价</el-button><el-button v-if="role==='ADMIN' || industries.includes(scope.row.industry)" link type="primary" @click="openSolutionEdit(scope.row)">编辑</el-button><el-button v-if="role==='ADMIN' || (username===scope.row.owner && industries.includes(scope.row.industry))" link type="danger" :disabled="solutionDeleting" @click="deleteSolution(scope.row)">删除</el-button><el-button v-if="scope.row.file_name" link type="primary" @click="fileSolution(scope.row,true)">预览</el-button><el-button v-if="scope.row.file_name" link type="primary" @click="fileSolution(scope.row,false)">下载</el-button></template></el-table-column></el-table><el-dialog v-model="solutionDialog" destroy-on-close :close-on-click-modal="!solutionLoading" :close-on-press-escape="!solutionLoading" :show-close="!solutionLoading" :title="solutionEditId ? '编辑方案' : '新增方案'" width="min(620px, 92vw)"><el-form label-width="100px"><el-form-item label="编号" required><el-input v-model="solutionForm.code" maxlength="80"/></el-form-item><el-form-item label="方案名称" required><el-input v-model="solutionForm.name" maxlength="200"/></el-form-item><el-form-item label="方案关键词"><el-input v-model="solutionForm.keywords" maxlength="500"/></el-form-item><el-form-item label="方案分类"><el-select v-model="solutionForm.category"><el-option label="项目" value="项目"/><el-option label="产品" value="产品"/></el-select></el-form-item><el-form-item label="行业" required><el-select v-model="solutionForm.industry"><el-option v-for="i in (role==='ADMIN' ? allIndustries : industries)" :key="i" :label="i" :value="i"/></el-select></el-form-item><el-form-item label="方案文件"><input type="file" @change="pickSolutionFile"/><p class="hint">文件不超过 10MB；支持预览 PDF、DOCX、PPTX、XLS/XLSX、PNG、JPEG、GIF、WebP、BMP 和 UTF-8 文本（TXT、MD、CSV、TSV、LOG、JSON、XML）。编辑时不选择文件则保留原附件。</p></el-form-item></el-form><template #footer><el-button :disabled="solutionLoading" @click="solutionDialog=false">取消</el-button><el-button type="primary" :loading="solutionLoading" @click="createSolution">保存</el-button></template></el-dialog><el-dialog :model-value="!!solutionDetail" title="方案详情与评价" width="min(680px, 92vw)" @close="closeSolutionDetail"><div v-if="solutionDetail"><el-descriptions :column="1" border><el-descriptions-item label="编号">{{solutionDetail.code}}</el-descriptions-item><el-descriptions-item label="方案名称">{{solutionDetail.name}}</el-descriptions-item><el-descriptions-item label="关键词">{{solutionDetail.keywords || '未填写'}}</el-descriptions-item><el-descriptions-item label="分类 / 行业">{{solutionDetail.category}} / {{solutionDetail.industry}}</el-descriptions-item><el-descriptions-item label="归属人">{{solutionDetail.owner_display_name || '未填写姓名'}}</el-descriptions-item><el-descriptions-item label="附件">{{solutionDetail.file_name || '暂无附件'}}</el-descriptions-item></el-descriptions><h3>评价</h3><el-rate v-model="reviewForm.score" :disabled="reviewLoading"/><el-input v-model="reviewForm.comment" :disabled="reviewLoading" type="textarea" maxlength="1000" placeholder="填写评价（选填）"/><el-button type="primary" :loading="reviewLoading" @click="reviewSolution">提交评价</el-button><p class="hint">每人保留一条评价，再次提交将更新原评价。</p><div v-for="review in solutionDetail.reviews" :key="review.username" class="partner-card"><strong>{{review.reviewer_display_name || '未填写姓名'}} · {{review.score}} 分</strong><p>{{review.comment || '未填写文字评价'}}　{{formatTime(review.updated_at)}}</p></div></div></el-dialog><el-dialog :model-value="!!previewFile" title="方案预览" width="min(1000px, 94vw)" @close="closePreview">
  <template v-if="previewFile">
    <p class="hint">{{ previewFile.name }}</p>
    <pre v-if="previewFile.text !== undefined" class="attachment-text">{{ previewFile.text || '附件暂无可显示的文本' }}</pre>
    <img v-else-if="previewFile.type.startsWith('image/')" :src="previewFile.url" alt="方案预览" class="attachment-image"/>
    <iframe v-else :src="previewFile.url" title="方案文件预览" class="attachment-pdf"></iframe>
  </template>
</el-dialog></section>
</template>

<style scoped>
.attachment-text {
 max-height: 70vh;
 overflow: auto;
 padding: 16px;
 background: #f5f7fa;
 white-space: pre-wrap;
 overflow-wrap: anywhere;
 tab-size: 8;
 line-height: 1.6;
}
.attachment-image { display: block; max-width: 100%; max-height: 70vh; margin: auto; }
.attachment-pdf { width: 100%; height: 70vh; border: 0; }
</style>