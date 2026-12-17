<script setup lang="ts">
import ModuleExport from './ModuleExport.vue'
import { Search, Filter, RefreshLeft } from '@element-plus/icons-vue'
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'
import ModuleRecordForm from './ModuleRecordForm.vue'
import { isChoice } from '../api/modules'
import type { CustomModule, ModuleRecord, ModuleSearch } from '../api/modules'

const props = defineProps<{ module: CustomModule, admin:boolean }>()
const allRecords=computed(()=>props.module.access?.scope==='all' || props.admin)
const canExport=computed(()=>props.module.access?.exportRecords!==false)
const editing=ref<ModuleRecord>()
const saving=ref(false)
const rows=ref<ModuleRecord[]>([])
const page=ref(1), total=ref(0), loading=ref(false)
const path='/modules/'+props.module?.id+'/records'
const expanded=ref(false), keyword=ref('')
const applied=ref<ModuleSearch>()
const emptyFilters=()=>props.module.fields.map((_,index)=>({index,text:'',lower:'',upper:''}))
const criteria=ref(emptyFilters())
const dates=computed(()=>props.module.fields.map((f,index)=>({...f,index})).filter(f=>f.type==='date'))
const defaultDate=()=>dates.value.find(f=>f.label==='填写日期')?.index ?? dates.value[0]?.index
const dateIndex=ref(defaultDate())
const today=new Date()
const unit=ref<'range'|'day'|'month'|'quarter'|'year'>('range')
const day=ref(''), start=ref(''), end=ref('')
const missingDay=computed(()=>unit.value==='day' && !day.value)
const year=ref(String(today.getFullYear()))
const month=ref(today.getMonth()+1), quarter=ref(Math.floor(today.getMonth()/3)+1)
const draft=computed<ModuleSearch|undefined>(()=>{
  const filters=criteria.value.map(c=>({
    index:c.index,text:c.text?.trim()||'',lower:c.lower?.trim()||'',upper:c.upper?.trim()||''
  }))
  const index=dateIndex.value
  const mode=unit.value
  if(index!==undefined && (mode==='range' || mode==='day')){
    // 同一字段同时使用快捷日期和高级筛选时，取两个区间的交集。
    const rule=filters[index]
    const lower=mode==='day'?day.value:start.value
    const upper=mode==='day'?day.value:end.value
    if(lower && lower>rule.lower) rule.lower=lower
    if(upper && (!rule.upper || upper<rule.upper)) rule.upper=upper
  }
  const period=mode!=='range' && mode!=='day' && dateIndex.value!==undefined ? {
    index:dateIndex.value, unit:mode, year:Number(year.value),
    part:mode==='month'?month.value:mode==='quarter'?quarter.value:1
  } : undefined
  const query={keyword:keyword.value.trim(),filters:filters.filter(c=>c.text || c.lower || c.upper),period}
  return query.keyword || query.filters.length || period ? query : undefined
})
const pending=computed(()=>missingDay.value || JSON.stringify(draft.value)!==JSON.stringify(applied.value))
function apply(){
  if(missingDay.value) return ElMessage.warning('请选择具体日期')
  if(draft.value?.filters.some(c=>props.module.fields[c.index].type==='date' && c.upper && c.lower>c.upper)){
    return ElMessage.warning('请检查起止日期及字段筛选，日期范围没有交集')
  }
  void load(1,draft.value??null)
}
function reset(){
  unit.value='range'
  day.value=start.value=end.value=''
  dateIndex.value=defaultDate()
  year.value=String(today.getFullYear())
  month.value=today.getMonth()+1
  quarter.value=Math.floor(today.getMonth()/3)+1
  keyword.value=''
  criteria.value=emptyFilters()
  void load(1,null)
}
async function load(pageNo:number, query:ModuleSearch|null=applied.value??null){
  if(loading.value)return
  loading.value=true
  try {
    const params={page:pageNo}
    const {data}=query ? await api.post(path+'/search',query,{params}) : await api.get(path,{params})
    rows.value=data.rows
    total.value=data.total
    page.value=pageNo
    applied.value=query??undefined
  } catch(e:any) {
    ElMessage.error(e.response?.status===400?'请检查日期或数字格式，下限不能大于上限':'查询失败，请重试')
  } finally {loading.value=false}
}
onMounted(()=>load(1))
function afterEdit(){
  editing.value=undefined
  void load(page.value)
}
</script>

<template>
  <div class="custom">
    <form class="search-panel" @submit.prevent="apply">
      <div v-if="dates.length" class="period-row">
        <strong>日期筛选</strong>
        <el-select v-model="dateIndex" class="date-field" :aria-label="'表单日期字段 '+module.fields[dateIndex ?? 0]?.label" popper-class="module-options">
          <el-option v-for="f in dates" :key="f.index" :label="f.label" :value="f.index"/>
        </el-select>
        <el-select v-model="unit" aria-label="周期筛选" popper-class="module-options">
          <el-option label="日期范围" value="range"/><el-option label="指定日期" value="day"/>
          <el-option label="月度" value="month"/><el-option label="季度" value="quarter"/><el-option label="年度" value="year"/>
        </el-select>
        <template v-if="unit==='range'">
          <el-date-picker v-model="start" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" aria-label="开始日期"/>
          <span>至</span>
          <el-date-picker v-model="end" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" aria-label="结束日期"/>
        </template>
        <el-date-picker v-else-if="unit==='day'" v-model="day" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" aria-label="指定日期"/>
        <template v-else>
          <el-date-picker v-model="year" type="year" format="YYYY 年" value-format="YYYY" :clearable="false" aria-label="年份" style="width:128px"/>
          <el-select v-if="unit==='month'" v-model="month" aria-label="月份" popper-class="module-options">
            <el-option v-for="n in 12" :key="n" :label="n+' 月'" :value="n"/>
          </el-select>
          <el-select v-if="unit==='quarter'" v-model="quarter" aria-label="季度" popper-class="module-options">
            <el-option v-for="n in 4" :key="n" :label="'第 '+n+' 季度'" :value="n"/>
          </el-select>
          <span>不含日期为空的记录</span>
        </template>
      </div>
      <div v-else class="period-row">模块添加日期字段后，可按月度、季度或年度筛选导出。</div>
      <div class="search-row">
        <el-input v-model="keyword" clearable maxlength="200" :prefix-icon="Search" placeholder="搜索所有字段内容" aria-label="搜索所有字段内容" @clear="apply"/>
        <el-button :icon="Filter" :aria-expanded="expanded" @click="expanded=!expanded">{{expanded?'收起筛选':'字段筛选'}}</el-button>
        <el-button type="primary" :loading="loading" native-type="submit">查询</el-button>
        <el-button :icon="RefreshLeft" :disabled="loading" @click="reset">重置</el-button>
      </div>
      <div v-if="expanded" class="conditions">
        <div v-for="(field,i) in module.fields" :key="i" class="condition">
          <strong>{{field.label}}</strong>
          <div v-if="field.type==='date'" class="range">
            <el-date-picker v-model="criteria[i].lower" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" :aria-label="field.label+'开始日期'"/>
            <span>至</span>
            <el-date-picker v-model="criteria[i].upper" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" :aria-label="field.label+'结束日期'"/>
          </div>
          <div v-else-if="field.type==='number'" class="range">
            <el-input v-model="criteria[i].lower" clearable maxlength="26" placeholder="最小值" :aria-label="field.label+'最小值'"/>
            <span>至</span>
            <el-input v-model="criteria[i].upper" clearable maxlength="26" placeholder="最大值" :aria-label="field.label+'最大值'"/>
          </div>
          <el-select v-else-if="isChoice(field) || field.type==='rating'" v-model="criteria[i].text" clearable filterable popper-class="module-options" placeholder="全部" :aria-label="field.label">
            <el-option v-for="option in field.type==='rating'?['1','2','3','4','5']:field.options" :key="option" :label="option" :value="option"/>
          </el-select>
          <el-input v-else v-model="criteria[i].text" clearable maxlength="200" :aria-label="field.label"
            :placeholder="field.type==='person'?'姓名或编号':'输入关键词'"/>
        </div>
      </div>
    </form>

      <el-dialog :model-value="!!editing" :title="'修改记录 · '+(editing?.owner??'')" width="min(760px, 94vw)" append-to-body
        :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" @close="editing=undefined">
        <ModuleRecordForm v-if="editing" :key="editing.id" :module="module" :record="editing"
          @cancel="editing=undefined" @saving="saving=$event" @saved="afterEdit"/>
      </el-dialog>
      <p v-if="module.access?.editAll" class="scope-note">可查看、修改和导出本模块全部记录。修改后保留原填报人。</p>
      <div class="actions"><h3>{{applied?'筛选结果':allRecords?'全部记录':'我的记录'}} · {{total}}</h3><el-button link type="primary" :disabled="loading" @click="load(1)">刷新</el-button><span v-if="pending" class="hint">条件已变更，请先查询再导出</span><ModuleExport v-if="canExport" :item="module" :query="applied" :disabled="loading || pending" style="margin-left:auto"/></div>
      <el-table v-loading="loading" :data="rows" :empty-text="applied?'暂无匹配记录，请调整筛选条件':allRecords?'该模块暂无填报记录':'你还没有提交记录'">
        <el-table-column v-for="(field,i) in module.fields" :key="i" :label="field.label" min-width="160">
          <template #default="{row}"><span class="answer">{{ row.answers[i]?.display || '—' }}</span></template>
        </el-table-column>
        <el-table-column prop="owner" label="填报人" min-width="120"/>
        <el-table-column prop="time" label="提交时间" min-width="200"/>
        <el-table-column v-if="canExport || module.access?.editOwn!==false" fixed="right" label="操作" width="148" align="center">
          <template #default="{row}">
            <el-button v-if="row.editable && module.access?.editOwn!==false" link type="primary" @click="editing=row">修改</el-button>
            <ModuleExport v-if="canExport" :item="module" :record-id="row.id" size="small" style="margin-left:8px"/>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-if="total>20" layout="prev, pager, next" :disabled="loading" :total="total" :page-size="20" :current-page="page" @current-change="load"/>
  </div>
</template>

<style scoped>
.custom{min-width:0;color:#233d5d;overflow-wrap:anywhere}
h3{font-size:16px}

.actions{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin:12px 0}
.custom .el-button+.el-button{margin-left:0}
.actions{margin:20px 0}.actions h3{margin:0}

.search-panel{margin-top:16px;background:#f6f8fc;padding:15px;border-radius:12px}
.period-row{display:flex;align-items:center;flex-wrap:wrap;gap:10px;margin-bottom:12px;font-size:13px;color:#536881}
.period-row :deep(.el-date-editor.el-input){width:150px;max-width:100%}
.period-row .el-select{width:120px;max-width:100%}
.period-row .date-field{width:178px}
.scope-note{font-size:13px;color:#536881;margin:16px 0 0}.hint{font-size:13px;color:#86551a}
.search-row,.range{display:flex;align-items:center;gap:8px}
.search-row{flex-wrap:wrap}
.search-row>.el-input{flex:1 1 220px;max-width:none}
.conditions{display:grid;gap:14px 20px;grid-template-columns:repeat(auto-fit,minmax(min(100%,350px),1fr));margin-top:15px;border-top:1px solid #e1e7ef;padding-top:15px}
.condition strong{display:block;font-size:13px;font-weight:500;margin-bottom:6px}
.range{color:#74839b;font-size:13px}
.range :deep(.el-input){width:0;flex:1;min-width:0}
.condition>.el-input{max-width:none}
@media(max-width:500px){.range{flex-direction:column;align-items:stretch}.range :deep(.el-input){width:100%}.range span{display:none}}
.answer{white-space:pre-wrap;overflow-wrap:anywhere}
</style>
