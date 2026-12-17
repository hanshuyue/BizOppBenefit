<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Search, Download, Plus, FolderOpened } from '@element-plus/icons-vue'
const props = defineProps<{ rows: any[], role: string, industries: string[] }>()
defineEmits<{ open: [row: any], create: [], 'export-all': [], 'export-special': [], 'export-one': [id: number], 'change-status': [row: any, status: string], delete: [row: any] }>()
function amountInWan(value: number | null) { return value == null ? '' : (value / 10000).toFixed(6).replace(/\.?0+$/, '') }
const followStages = ['需求沟通','方案递送','达成合作意向']
function statusValue(row:any) { return row.business_status === '跟进' && followStages.includes(row.progress_status) ? `跟进·${row.progress_status}` : row.business_status }
const keyword = ref('')
const filteredRows = computed(() => { const q=keyword.value.trim().toLowerCase(); return q ? props.rows.filter(row=>[row.code,row.name,row.industry,row.district,row.owner_display_name,row.owner].some(value=>String(value||'').toLowerCase().includes(q))) : props.rows })
const pageSize = 30
const page = ref(1)
const pageRows = computed(() => filteredRows.value.slice((page.value - 1) * pageSize, page.value * pageSize))
watch(keyword, () => { page.value = 1 })
watch(() => filteredRows.value.length, count => {
 page.value = Math.min(page.value, Math.max(1, Math.ceil(count / pageSize)))
})
</script>
<template>
<div><div class="bar"><div><h2>商机列表</h2><p class="hint">查看并管理权限范围内的商机</p></div><div class="list-actions"><el-button :icon="Download" v-if="role==='ADMIN' || role==='SUPERVISOR'" @click="$emit('export-all')">导出全部商机（Excel）</el-button><el-button :icon="Download" @click="$emit('export-special')">导出专项债商机</el-button><el-button type="primary" :icon="Plus" @click="$emit('create')">新建商机</el-button></div></div>
<div class="search-line">
  <el-input aria-label="搜索商机" v-model="keyword" :prefix-icon="Search" clearable placeholder="搜索商机编号、名称、行业、区县或负责人"/>
  <span aria-live="polite">{{keyword.trim()?'匹配':'共'}} <b>{{filteredRows.length}}</b> 条商机</span>
</div>
<el-table class="opportunities" :data="pageRows" @row-click="$emit('open', $event)">
  <template #empty>
    <div class="empty-list"><FolderOpened/><strong>{{keyword.trim()?'没有匹配的商机':'暂无商机'}}</strong>
      <el-button v-if="keyword.trim()" type="primary" link @click="keyword=''">清空搜索</el-button>
    </div>
  </template>
<el-table-column prop="code" class-name="opportunity-code" label="编号" width="150" show-overflow-tooltip/><el-table-column prop="name" class-name="opportunity-name" label="商机名称" min-width="160" show-overflow-tooltip/><el-table-column prop="industry" label="行业" width="96"/><el-table-column label="金额（万元）" min-width="126" align="right" header-align="right"><template #default="scope">{{amountInWan(scope.row.amount)}}</template></el-table-column><el-table-column label="商机状态" min-width="190"><template #default="scope"><el-select size="small" class="stage-select" :class="{'is-signed':scope.row.business_status==='签约','is-paused':scope.row.business_status==='暂停','is-ended':scope.row.business_status==='终止'}" :disabled="role!=='ADMIN' && !industries.includes(scope.row.industry)" :model-value="statusValue(scope.row)" @click.stop @change="$emit('change-status', scope.row, $event)"><el-option v-if="scope.row.business_status==='跟进' && !followStages.includes(scope.row.progress_status)" label="跟进（待选择阶段）" value="跟进" disabled/><el-option v-for="v in followStages" :key="v" :label="`跟进 · ${v}`" :value="`跟进·${v}`"/><el-option v-for="v in ['暂停','签约','终止']" :key="v" :label="v" :value="v"/></el-select></template></el-table-column><el-table-column prop="owner_display_name" label="负责人" width="100" show-overflow-tooltip/><el-table-column label="跟进记录" min-width="180" show-overflow-tooltip><template #default="scope">{{scope.row.followUpFailed ? '加载失败' : (scope.row.latestFollowUp || '暂无跟进记录')}}</template></el-table-column><el-table-column label="操作" width="124" fixed="right"><template #default="scope"><el-button link type="primary" @click.stop="$emit('export-one', scope.row.id)">导出</el-button><el-button v-if="role==='ADMIN' || industries.includes(scope.row.industry)" link type="danger" @click.stop="$emit('delete', scope.row)">删除</el-button></template></el-table-column></el-table><el-pagination v-if="filteredRows.length > pageSize" v-model:current-page="page" :page-size="pageSize" :total="filteredRows.length" layout="total, prev, pager, next"/></div>
</template>

<style scoped>
.search-line{display:flex;align-items:center;flex-wrap:wrap;gap:10px 16px;justify-content:space-between;color:var(--text-sub);font-size:13px}
.search-line .el-input{max-width:420px;flex:1 1 260px}
.search-line b{color:var(--brand);font-variant-numeric:tabular-nums}
.empty-list{display:grid;justify-items:center;gap:10px;padding:36px 0;line-height:1.6}
.empty-list svg{width:42px;color:#7c9bca}
.empty-list strong{font-weight:500;color:var(--text-sub)}
.opportunities :deep(.el-table__row){cursor:pointer}
.opportunities :deep(.opportunity-name .cell){font-weight:600;color:#183c69}
.opportunities :deep(.opportunity-code .cell){color:#586d87;font-size:13px}
.stage-select{--stage-bg:#eaf2ff;--stage-fg:#2156ab}
.stage-select.is-signed{--stage-bg:#e2f7ef;--stage-fg:#096749}
.stage-select.is-paused{--stage-bg:#fff4da;--stage-fg:#86500b}
.stage-select.is-ended{--stage-bg:#eff1f5;--stage-fg:#536175}
.stage-select :deep(.el-select__wrapper){background:var(--stage-bg);box-shadow:none;border-radius:7px;min-height:28px}
.stage-select :deep(.el-select__wrapper.is-focused){box-shadow:0 0 0 1px var(--stage-fg) inset}
.stage-select :deep(.el-select__selected-item),.stage-select :deep(.el-select__caret){color:var(--stage-fg)}
.list-actions{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.list-actions :deep(.el-button+.el-button){margin-left:0}
:deep(.opportunity-code .cell){white-space:nowrap;word-break:normal;overflow:hidden;text-overflow:ellipsis}
@media(max-width:700px){
  .list-actions{width:100%}
  .list-actions :deep(.el-button){padding-inline:9px;font-size:12px}
}
</style>
