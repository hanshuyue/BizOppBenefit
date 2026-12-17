<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  MAX_IMPORT_FILE_SIZE,
  opportunityImportApi,
  type CommitResponse,
  type ImportFieldSpec,
  type ImportMetaResponse,
  type RecognizedOpportunity,
  type RecognizeResponse,
  type TableMeta,
} from '../api/opportunityImport'
import { wanToYuan, yuanToWan } from '../utils/money'

const props = defineProps<{
  role: string
  allIndustries: string[]
  industries: string[]
  existingRows: any[]
}>()

const emit = defineEmits<{
  imported: []
  'open-opportunity': [id: number]
  'fill-form': [item: RecognizedOpportunity]
  'open-model-settings': []
}>()

const meta = ref<ImportMetaResponse | null>(null)
const metaLoading = ref(false)

const sourceTab = ref<'file' | 'text'>('file')
const selectedFile = ref<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const dragOver = ref(false)
const recognizeMode = ref<'auto' | 'table' | 'document'>('auto')
const instruction = ref('')
const pastedText = ref('')

const recognizing = ref(false)
const remapping = ref(false)
const committing = ref(false)
const result = ref<RecognizeResponse | null>(null)
const tableMeta = ref<TableMeta | null>(null)
const items = ref<RecognizedOpportunity[]>([])
const commitReceipt = ref<CommitResponse | null>(null)

// Table controls
const activeSheetIndex = ref<number>(0)
const headerRowInput = ref<number>(1)
const amountUnit = ref<string>('AUTO')
const appendUnmappedToOverview = ref(false)
const mappingDraft = ref<Record<string, string>>({})

// Batch helpers
const batchIndustry = ref('')

// Detail editor dialog
const editDialogVisible = ref(false)
const editingRowId = ref<string | null>(null)
const editStageTab = ref<'initial' | 'progress' | 'closure'>('initial')

const allowedIndustries = computed(() =>
  props.role === 'ADMIN' ? props.allIndustries : props.industries
)

const districtOptions = computed(() =>
  meta.value?.districts?.length
    ? meta.value.districts
    : ['德城区', '陵城区', '乐陵市', '禹城市', '宁津县', '庆云县', '临邑县', '齐河县', '平原县', '夏津县', '武城县', '天衢新区', '战客']
)

const categoryOptions = computed(() =>
  meta.value?.categories?.length ? meta.value.categories : ['重点项目（300万以上）', 'AICT项目', '卡位项目']
)

const purchaseOptions = computed(() =>
  meta.value?.purchaseMethods?.length ? meta.value.purchaseMethods : ['直签', '招投标']
)

const fundingOptions = computed(() =>
  meta.value?.fundingSources?.length ? meta.value.fundingSources : ['专项债', '财政资金', '自筹资金', '其他']
)

const businessStatusOptions = computed(() =>
  meta.value?.businessStatuses?.length ? meta.value.businessStatuses : ['跟进', '暂停', '签约', '终止']
)

const progressStatusOptions = computed(() =>
  meta.value?.progressStatuses?.length ? meta.value.progressStatuses : ['需求沟通', '方案递送', '达成合作意向']
)

const closureStatusOptions = computed(() =>
  meta.value?.closureStatuses?.length ? meta.value.closureStatuses : ['已甄选', '已立项', '已签约', '已终止']
)

const fieldSpecs = computed<ImportFieldSpec[]>(() => meta.value?.fields || [])

const isSelectedTabular = computed(() => {
  if (!selectedFile.value) return false
  const ext = fileExtension(selectedFile.value.name)
  return ['xlsx', 'xls', 'csv'].includes(ext)
})

const editingItem = computed(() =>
  items.value.find((item) => item.rowId === editingRowId.value) || null
)

const editingAmountWan = computed<number | null>({
  get: () => (editingItem.value ? yuanToWan(editingItem.value.amount) : null),
  set: (val) => {
    if (!editingItem.value) return
    editingItem.value.amount = wanToYuan(val)
    editingItem.value.amountWan = val
  },
})

const writableExistingRows = computed(() =>
  props.existingRows.filter(
    (row) => props.role === 'ADMIN' || props.industries.includes(row.industry)
  )
)

function fileExtension(filename: string): string {
  const dot = filename.lastIndexOf('.')
  return dot < 0 ? '' : filename.slice(dot + 1).toLowerCase()
}

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

function stageLabel(stage: string): string {
  return stage === 'initial' ? '初始' : stage === 'progress' ? '攻坚' : '闭环'
}

function isRowReady(item: RecognizedOpportunity): boolean {
  if (!item.name.trim()) return false
  if (!item.industry.trim()) return false
  if (props.role !== 'ADMIN' && !props.industries.includes(item.industry)) return false
  if (item.action !== 'CREATE' && !item.targetId && !item.code.trim()) return false
  return true
}

function rowIssues(item: RecognizedOpportunity): string[] {
  const issues: string[] = []
  if (!item.name.trim()) issues.push('缺少商机名称')
  if (!item.industry.trim()) issues.push('缺少行业')
  else if (props.role !== 'ADMIN' && !props.industries.includes(item.industry)) {
    issues.push(`无“${item.industry}”行业写入权限`)
  }
  if (item.action !== 'CREATE' && !item.targetId && !item.code.trim()) {
    issues.push('请选择待更新的已有商机')
  }
  return issues
}

function revalidateRow(item: RecognizedOpportunity) {
  item.industryAllowed = !item.industry || props.role === 'ADMIN' || props.industries.includes(item.industry)
  const missing: string[] = []
  if (!item.name.trim()) missing.push('商机名称')
  if (!item.industry.trim()) missing.push('行业')
  item.missingFields = missing
  if (!isRowReady(item)) item.selected = false
}

const stats = computed(() => {
  const total = items.value.length
  const ready = items.value.filter(isRowReady).length
  const selectedCount = items.value.filter((item) => item.selected && isRowReady(item)).length
  const duplicateCount = items.value.filter((item) => item.targetId != null).length
  const issueCount = total - ready
  return { total, ready, selectedCount, duplicateCount, issueCount }
})

async function loadMeta() {
  metaLoading.value = true
  try {
    meta.value = (await opportunityImportApi.meta()).data
  } catch {
    ElMessage.error('加载商机导入配置失败，请刷新重试')
  } finally {
    metaLoading.value = false
  }
}

function onModelSettingsUpdated() {
  void loadMeta()
}

onMounted(() => {
  void loadMeta()
  window.addEventListener('model-settings-updated', onModelSettingsUpdated)
})

onBeforeUnmount(() => {
  window.removeEventListener('model-settings-updated', onModelSettingsUpdated)
})

function acceptFile(file: File | undefined | null) {
  if (!file) return
  if (file.size > MAX_IMPORT_FILE_SIZE) {
    ElMessage.warning('文件大小不能超过 10MB')
    return
  }
  const ext = fileExtension(file.name)
  const supported = meta.value?.supportedExtensions || [
    'xlsx', 'xls', 'csv', 'docx', 'pdf', 'pptx', 'txt', 'md', 'json', 'png', 'jpg', 'jpeg', 'webp',
  ]
  if (!supported.includes(ext)) {
    ElMessage.warning(`暂不支持 .${ext || '未知'} 格式，请上传 Excel、CSV、Word、PDF、PPT、TXT/MD 或图片`)
    return
  }
  selectedFile.value = file
  commitReceipt.value = null
}

function handleFileInput(event: Event) {
  const input = event.target as HTMLInputElement
  acceptFile(input.files?.[0])
  input.value = ''
}

function handleDrop(event: DragEvent) {
  dragOver.value = false
  acceptFile(event.dataTransfer?.files?.[0])
}

function clearFile() {
  selectedFile.value = null
  result.value = null
  tableMeta.value = null
  items.value = []
  commitReceipt.value = null
}

function applyRecognizeResponse(data: RecognizeResponse) {
  result.value = data
  items.value = data.items.map((item) => ({ ...item }))
  commitReceipt.value = null
  if (data.tableMeta) {
    tableMeta.value = data.tableMeta
    activeSheetIndex.value = data.tableMeta.activeSheetIndex
    headerRowInput.value = data.tableMeta.headerRow
    amountUnit.value = data.tableMeta.amountUnit || 'AUTO'
    mappingDraft.value = { ...data.tableMeta.mapping }
    appendUnmappedToOverview.value = false
  } else {
    tableMeta.value = null
    mappingDraft.value = {}
  }
  if (items.value.length === 1) {
    openEditor(items.value[0]!)
  }
}

async function runFileRecognition(useAi: boolean, customSheet?: number, customHeaderRow?: number) {
  if (!selectedFile.value) {
    ElMessage.warning('请先选择需要导入的商机文件')
    return
  }
  if (useAi && meta.value && !meta.value.model.configured) {
    ElMessage.warning('当前尚未配置大模型 API Key，请先在“大模型设置”中配置，或对表格使用“仅按规则解析”')
    return
  }
  recognizing.value = true
  try {
    const formData = new FormData()
    formData.append('file', selectedFile.value)
    formData.append('mode', recognizeMode.value)
    formData.append('useAi', String(useAi))
    formData.append('amountUnit', amountUnit.value)
    if (customSheet !== undefined) formData.append('sheetIndex', String(customSheet))
    if (customHeaderRow !== undefined) formData.append('headerRow', String(customHeaderRow))
    if (instruction.value.trim()) formData.append('instruction', instruction.value.trim())

    const { data } = await opportunityImportApi.recognizeFile(formData)
    applyRecognizeResponse(data)
    ElMessage.success(`识别完成，共识别出 ${data.items.length} 条商机`)
  } catch (error: any) {
    const msg = error?.response?.data?.message || '文件识别失败，请检查文件格式或大模型连接配置'
    ElMessage.error(msg)
  } finally {
    recognizing.value = false
  }
}

async function runTextRecognition() {
  if (!pastedText.value.trim()) {
    ElMessage.warning('请先输入或粘贴商机内容')
    return
  }
  if (meta.value && !meta.value.model.configured) {
    ElMessage.warning('当前尚未配置大模型 API Key，请管理员先在“大模型设置”中完成配置')
    return
  }
  recognizing.value = true
  try {
    const { data } = await opportunityImportApi.recognizeText(pastedText.value.trim(), instruction.value.trim())
    applyRecognizeResponse(data)
    ElMessage.success(`大模型识别完成，共抽取 ${data.items.length} 条商机`)
  } catch (error: any) {
    const msg = error?.response?.data?.message || '文本识别失败，请检查大模型配置或稍后重试'
    ElMessage.error(msg)
  } finally {
    recognizing.value = false
  }
}

function handleColumnMappingChange(colIndex: number, nextField: string) {
  const key = String(colIndex)
  const next = { ...mappingDraft.value }
  // Keep each system field mapped to at most one column
  if (nextField) {
    for (const [k, v] of Object.entries(next)) {
      if (v === nextField && k !== key) delete next[k]
    }
    next[key] = nextField
  } else {
    delete next[key]
  }
  mappingDraft.value = next
  void applyRemap()
}

async function applyRemap() {
  if (!tableMeta.value || remapping.value) return
  remapping.value = true
  try {
    const { data } = await opportunityImportApi.remap({
      headers: tableMeta.value.headers,
      rows: tableMeta.value.rows,
      mapping: mappingDraft.value,
      amountUnit: amountUnit.value,
      appendUnmappedToOverview: appendUnmappedToOverview.value,
    })
    items.value = data.items.map((item) => ({ ...item }))
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || '重新映射字段失败')
  } finally {
    remapping.value = false
  }
}

async function reloadSheet(useAi: boolean) {
  await runFileRecognition(useAi, activeSheetIndex.value, headerRowInput.value)
}

function selectAllReady(checked: boolean) {
  for (const item of items.value) {
    item.selected = checked && isRowReady(item)
  }
}

function applyBatchIndustry() {
  if (!batchIndustry.value) {
    ElMessage.warning('请先选择要批量设置的行业')
    return
  }
  let changed = 0
  for (const item of items.value) {
    if (item.selected || !item.industry) {
      item.industry = batchIndustry.value
      revalidateRow(item)
      if (isRowReady(item)) item.selected = true
      changed++
    }
  }
  ElMessage.success(`已为 ${changed} 条记录设置行业为“${batchIndustry.value}”`)
}

function applyDuplicateMode(mode: 'UPDATE_FILL' | 'UPDATE_OVERWRITE' | 'NEW_CODE') {
  let count = 0
  for (const item of items.value) {
    if (item.targetId == null) continue
    if (mode === 'NEW_CODE') {
      item.action = 'CREATE'
      item.targetId = null
      item.code = ''
    } else {
      item.action = mode
    }
    revalidateRow(item)
    count++
  }
  if (count === 0) ElMessage.info('当前没有重复编号的商机')
  else ElMessage.success(`已批量调整 ${count} 条重复编号商机的处理方式`)
}

function openEditor(item: RecognizedOpportunity) {
  editingRowId.value = item.rowId
  editStageTab.value = 'initial'
  editDialogVisible.value = true
}

function removeRow(rowId: string) {
  items.value = items.value.filter((item) => item.rowId !== rowId)
  if (editingRowId.value === rowId) {
    editDialogVisible.value = false
    editingRowId.value = null
  }
}

function onTargetOpportunityChange(item: RecognizedOpportunity, targetId: number | null) {
  item.targetId = targetId
  const found = props.existingRows.find((r) => r.id === targetId)
  item.existingName = found ? found.name : ''
  if (found && item.action === 'CREATE') {
    item.action = 'UPDATE_FILL'
  }
  revalidateRow(item)
}

function formatWanDisplay(amountYuan: number | null): string {
  if (amountYuan == null) return '—'
  return (amountYuan / 10000).toFixed(6).replace(/\.?0+$/, '')
}

async function commitSelected() {
  const chosen = items.value.filter((item) => item.selected && isRowReady(item))
  if (!chosen.length) {
    ElMessage.warning('请先勾选至少一条信息完整且有权限的商机')
    return
  }
  const createNum = chosen.filter((i) => i.action === 'CREATE').length
  const updateNum = chosen.length - createNum
  try {
    await ElMessageBox.confirm(
      `即将导入 ${chosen.length} 条商机（新建 ${createNum} 条${updateNum ? `，更新已有 ${updateNum} 条` : ''}），确认写入商机库吗？`,
      '确认导入商机',
      { type: 'info', confirmButtonText: '确认导入', cancelButtonText: '再核对一下' }
    )
  } catch {
    return
  }

  committing.value = true
  try {
    const payload = chosen.map((item) => ({
      action: item.action,
      targetId: item.action === 'CREATE' ? null : item.targetId,
      code: item.code.trim(),
      name: item.name.trim(),
      industry: item.industry.trim(),
      district: item.district.trim(),
      groupName: item.groupName.trim(),
      amount: item.amount,
      category: item.category.trim(),
      purchaseMethod: item.purchaseMethod.trim(),
      tenderDate: item.tenderDate || null,
      fundingSource: item.fundingSource.trim(),
      competitor: item.competitor.trim(),
      budgetScore: item.budgetScore.trim(),
      relationshipScore: item.relationshipScore.trim(),
      urgencyScore: item.urgencyScore.trim(),
      businessStatus: item.businessStatus || '跟进',
      progressStatus: item.progressStatus.trim(),
      partner: item.partner.trim(),
      overview: item.overview.trim(),
      blockers: item.blockers.trim(),
      genericProjectCode: item.genericProjectCode.trim(),
      followUpContent: item.followUpContent.trim(),
      nextPlan: item.nextPlan.trim(),
      closureStatus: item.closureStatus.trim(),
      closureDate: item.closureDate || null,
      closureSummary: item.closureSummary.trim(),
    }))
    const { data } = await opportunityImportApi.commit(payload)
    commitReceipt.value = data
    // Remove committed rows from pending workbench
    const committedIds = new Set(chosen.map((i) => i.rowId))
    items.value = items.value.filter((i) => !committedIds.has(i.rowId))
    emit('imported')
    ElMessage.success(`导入成功：新建 ${data.createdCount} 条，更新 ${data.updatedCount} 条`)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || '导入失败，请检查数据后重试')
  } finally {
    committing.value = false
  }
}
</script>

<template>
  <div class="import-page">
    <div class="import-header">
      <div>
        <h2>商机智能导入</h2>
        <p class="hint">上传商机表格、方案文档、PDF 或图片（或直接粘贴文本），由大模型自动识别并填入商机对应阶段字段，核对后一键入库或填入新建表单。</p>
      </div>
      <div class="model-status" v-if="meta">
        <el-tag :type="meta.model.configured ? 'success' : 'warning'" effect="light">
          {{ meta.model.configured ? `识别模型：${meta.model.name}（${meta.model.model}）` : '未配置大模型 API Key' }}
        </el-tag>
        <el-button v-if="role === 'ADMIN'" link type="primary" @click="emit('open-model-settings')">
          切换 / 配置模型
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="meta && !meta.model.configured"
      type="warning"
      show-icon
      :closable="false"
      title="尚未配置可用的大模型 API Key"
      description="文档、图片和 AI 语义映射需要大模型支持。管理员可在左侧“大模型设置”中配置 API Key；Excel/CSV 表格仍可使用“仅按规则解析”快速导入。"
      class="import-alert"
    />

    <el-alert
      v-if="commitReceipt"
      type="success"
      show-icon
      class="import-alert"
      :title="`导入完成：成功新建 ${commitReceipt.createdCount} 条，更新 ${commitReceipt.updatedCount} 条商机`"
      @close="commitReceipt = null"
    >
      <div class="receipt-list">
        <div v-for="entry in commitReceipt.items.slice(0, 12)" :key="`${entry.action}-${entry.id}`" class="receipt-item">
          <el-tag size="small" :type="entry.action === 'CREATED' ? 'success' : 'primary'">
            {{ entry.action === 'CREATED' ? '新建' : '更新' }}
          </el-tag>
          <span class="receipt-code">{{ entry.code }}</span>
          <span class="receipt-name">{{ entry.name }}</span>
          <span class="receipt-industry">（{{ entry.industry }}）</span>
          <el-button link type="primary" size="small" @click="emit('open-opportunity', entry.id)">
            查看商机详情
          </el-button>
        </div>
        <p v-if="commitReceipt.items.length > 12" class="hint">
          其余 {{ commitReceipt.items.length - 12 }} 条可在“商机目录”或“项目驾驶舱”中查看。
        </p>
      </div>
    </el-alert>

    <section class="import-card">
      <div class="source-switch">
        <button type="button" :class="{ active: sourceTab === 'file' }" @click="sourceTab = 'file'">
          上传文件识别
        </button>
        <button type="button" :class="{ active: sourceTab === 'text' }" @click="sourceTab = 'text'">
          粘贴文本识别
        </button>
      </div>

      <template v-if="sourceTab === 'file'">
        <div
          class="drop-zone"
          :class="{ 'is-over': dragOver, 'has-file': !!selectedFile }"
          @dragover.prevent="dragOver = true"
          @dragleave.prevent="dragOver = false"
          @drop.prevent="handleDrop"
          @click="fileInput?.click()"
        >
          <input
            ref="fileInput"
            type="file"
            class="hidden-file-input"
            accept=".xlsx,.xls,.csv,.docx,.pdf,.pptx,.txt,.md,.json,.png,.jpg,.jpeg,.webp"
            @change="handleFileInput"
          />
          <template v-if="!selectedFile">
            <div class="drop-icon">⇧</div>
            <strong>点击选择文件，或将商机文件拖拽到此处</strong>
            <p>支持 Excel (.xlsx/.xls)、CSV、Word (.docx)、PDF、PPT (.pptx)、TXT/MD 及图片 (.png/.jpg/.webp)，单个文件不超过 10MB</p>
          </template>
          <template v-else>
            <div class="selected-file-row" @click.stop>
              <div>
                <strong>{{ selectedFile.name }}</strong>
                <small>{{ formatFileSize(selectedFile.size) }} · 点击上方区域可更换文件</small>
              </div>
              <el-button link type="danger" :disabled="recognizing" @click="clearFile">清除</el-button>
            </div>
          </template>
        </div>

        <div class="recognize-options">
          <div class="option-item">
            <label>识别模式</label>
            <el-select v-model="recognizeMode" :disabled="recognizing" style="width: 200px">
              <el-option label="自动判断（推荐）" value="auto" />
              <el-option label="表格批量识别（按列映射）" value="table" />
              <el-option label="文档全文抽取（大模型精读）" value="document" />
            </el-select>
          </div>
          <div class="option-item option-grow">
            <label>补充识别说明（选填）</label>
            <el-input
              v-model="instruction"
              :disabled="recognizing"
              maxlength="500"
              placeholder="例如：金额单位为万元、默认归属党政行业、忽略汇总行等"
              clearable
            />
          </div>
        </div>

        <div class="action-row">
          <el-button
            type="primary"
            :loading="recognizing"
            :disabled="!selectedFile"
            @click="runFileRecognition(true)"
          >
            {{ recognizing ? '大模型正在识别并匹配对应字段…' : '大模型智能识别' }}
          </el-button>
          <el-button
            v-if="isSelectedTabular"
            :disabled="recognizing || !selectedFile"
            @click="runFileRecognition(false)"
          >
            仅按规则快速解析表格
          </el-button>
          <span v-if="recognizing" class="hint">正在调用已配置的大模型分析文件内容，可能需要 5～30 秒，请勿关闭页面…</span>
        </div>
      </template>

      <template v-else>
        <el-input
          v-model="pastedText"
          type="textarea"
          :rows="7"
          maxlength="20000"
          show-word-limit
          :disabled="recognizing"
          placeholder="可直接粘贴客户需求邮件、微信/钉钉商机消息、会议纪要或招标公告内容，大模型会自动抽取并填入商机对应位置…"
        />
        <div class="recognize-options" style="margin-top: 12px">
          <div class="option-item option-grow">
            <label>补充识别说明（选填）</label>
            <el-input
              v-model="instruction"
              :disabled="recognizing"
              maxlength="500"
              placeholder="例如：该项目属于教育行业、预计金额单位为万元"
              clearable
            />
          </div>
        </div>
        <div class="action-row">
          <el-button
            type="primary"
            :loading="recognizing"
            :disabled="!pastedText.trim()"
            @click="runTextRecognition"
          >
            {{ recognizing ? '大模型正在识别…' : '大模型智能识别文本' }}
          </el-button>
        </div>
      </template>
    </section>

    <!-- Table Mapping Panel -->
    <section v-if="tableMeta" class="import-card">
      <div class="section-head">
        <div>
          <h3>表格字段对应配置</h3>
          <p class="hint">
            当前工作表：{{ tableMeta.activeSheetName }}（共 {{ tableMeta.totalDataRows }} 行数据{{ tableMeta.truncated ? '，已加载前 500 行' : '' }}）。调整任意列的对应字段会即时更新下方预览。
          </p>
        </div>
        <div class="table-controls">
          <el-select
            v-if="tableMeta.sheets.length > 1"
            v-model="activeSheetIndex"
            size="small"
            style="width: 170px"
            :disabled="recognizing"
          >
            <el-option
              v-for="s in tableMeta.sheets"
              :key="s.index"
              :value="s.index"
              :label="`${s.name}（${s.rowCount}行）`"
            />
          </el-select>
          <span class="mini-label">表头行</span>
          <el-input-number
            v-model="headerRowInput"
            :min="1"
            :max="30"
            size="small"
            :disabled="recognizing"
            style="width: 100px"
          />
          <el-button size="small" :loading="recognizing" @click="reloadSheet(true)">重新AI识别此表</el-button>
          <span class="mini-label">金额单位</span>
          <el-select v-model="amountUnit" size="small" style="width: 115px" :disabled="remapping" @change="applyRemap">
            <el-option label="自动判断" value="AUTO" />
            <el-option label="万元" value="WAN" />
            <el-option label="元" value="YUAN" />
            <el-option label="亿元" value="YI" />
          </el-select>
          <el-checkbox v-model="appendUnmappedToOverview" :disabled="remapping" @change="applyRemap">
            未映射列附加到项目概述
          </el-checkbox>
        </div>
      </div>

      <div class="mapping-grid">
        <div
          v-for="col in tableMeta.columns"
          :key="col.index"
          class="mapping-cell"
          :class="{ mapped: !!mappingDraft[String(col.index)] }"
        >
          <div class="mapping-source">
            <strong>{{ col.header }}</strong>
            <small v-if="col.samples.length">示例：{{ col.samples.join(' / ') }}</small>
            <small v-else>（空列）</small>
          </div>
          <el-select
            :model-value="mappingDraft[String(col.index)] || ''"
            clearable
            filterable
            size="small"
            placeholder="不导入此列"
            :disabled="remapping"
            style="width: 100%"
            @change="handleColumnMappingChange(col.index, $event || '')"
          >
            <el-option label="不导入此列" value="" />
            <el-option
              v-for="spec in fieldSpecs"
              :key="spec.key"
              :value="spec.key"
              :label="`[${stageLabel(spec.stage)}] ${spec.label}${spec.required ? ' *' : ''}`"
            />
          </el-select>
        </div>
      </div>
    </section>

    <!-- Recognized Results Workbench -->
    <section v-if="result" class="import-card">
      <div class="section-head">
        <div>
          <h3>识别结果与对应位置核对</h3>
          <p class="summary-banner">{{ result.summary }}</p>
        </div>
        <div class="stats-strip">
          <el-tag effect="plain">共识别 {{ stats.total }} 条</el-tag>
          <el-tag type="success" effect="light">已选待导入 {{ stats.selectedCount }} 条</el-tag>
          <el-tag v-if="stats.issueCount" type="warning" effect="light">待完善 {{ stats.issueCount }} 条</el-tag>
          <el-tag v-if="stats.duplicateCount" type="info" effect="light">匹配已有编号 {{ stats.duplicateCount }} 条</el-tag>
        </div>
      </div>

      <div class="bulk-toolbar" v-if="items.length">
        <div class="bulk-left">
          <el-button size="small" @click="selectAllReady(true)">全选可导入</el-button>
          <el-button size="small" @click="selectAllReady(false)">取消全选</el-button>
          <el-select v-model="batchIndustry" size="small" placeholder="批量指定行业" style="width: 140px" clearable>
            <el-option v-for="ind in allowedIndustries" :key="ind" :label="ind" :value="ind" />
          </el-select>
          <el-button size="small" :disabled="!batchIndustry" @click="applyBatchIndustry">应用行业</el-button>
          <template v-if="stats.duplicateCount">
            <el-button size="small" @click="applyDuplicateMode('UPDATE_FILL')">重复项：补充空字段</el-button>
            <el-button size="small" @click="applyDuplicateMode('NEW_CODE')">重复项：改新编号新建</el-button>
          </template>
        </div>
        <el-button
          type="primary"
          :loading="committing"
          :disabled="stats.selectedCount === 0"
          @click="commitSelected"
        >
          确认导入已选商机（{{ stats.selectedCount }}）
        </el-button>
      </div>

      <el-table :data="items" border empty-text="暂无待导入商机" class="import-table">
        <el-table-column width="48" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.selected" :disabled="!isRowReady(row)" />
          </template>
        </el-table-column>
        <el-table-column label="商机编号" min-width="130">
          <template #default="{ row }">
            <span>{{ row.code || '自动生成' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="商机名称" min-width="190">
          <template #default="{ row }">
            <div class="cell-strong">{{ row.name || '（未识别，请补充）' }}</div>
            <div v-if="row.groupName" class="cell-sub">{{ row.groupName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="行业" width="135">
          <template #default="{ row }">
            <el-select
              v-model="row.industry"
              size="small"
              placeholder="选择行业"
              style="width: 100%"
              @change="revalidateRow(row)"
            >
              <el-option v-for="ind in allowedIndustries" :key="ind" :label="ind" :value="ind" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="区县" width="105">
          <template #default="{ row }">{{ row.district || '—' }}</template>
        </el-table-column>
        <el-table-column label="金额（万元）" width="115">
          <template #default="{ row }">{{ formatWanDisplay(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="写入位置" width="165">
          <template #default="{ row }">
            <el-select v-model="row.action" size="small" style="width: 100%" @change="revalidateRow(row)">
              <el-option label="新建商机" value="CREATE" />
              <el-option label="更新已有（补空）" value="UPDATE_FILL" />
              <el-option label="更新已有（覆盖）" value="UPDATE_OVERWRITE" />
            </el-select>
            <div v-if="row.action !== 'CREATE' && row.existingName" class="cell-sub">
              目标：{{ row.existingName }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="核对状态" min-width="160">
          <template #default="{ row }">
            <template v-if="rowIssues(row).length">
              <el-tag type="danger" size="small">{{ rowIssues(row)[0] }}</el-tag>
            </template>
            <template v-else-if="row.warnings.length">
              <el-tag type="warning" size="small">可导入（{{ row.warnings.length }}条提示）</el-tag>
            </template>
            <template v-else>
              <el-tag type="success" size="small">字段就绪</el-tag>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEditor(row)">核对编辑</el-button>
            <el-button link type="primary" size="small" @click="emit('fill-form', row)">填入新建表单</el-button>
            <el-button link type="danger" size="small" @click="removeRow(row.rowId)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- Full 3-Stage Field Editor Dialog -->
    <el-dialog
      v-model="editDialogVisible"
      :title="editingItem ? `核对商机对应字段 · 第 ${editingItem.rowIndex} 条` : '核对商机字段'"
      width="min(780px, 94vw)"
      destroy-on-close
    >
      <template v-if="editingItem">
        <el-alert
          v-if="rowIssues(editingItem).length || editingItem.warnings.length"
          :type="rowIssues(editingItem).length ? 'error' : 'warning'"
          :closable="false"
          show-icon
          class="editor-alert"
        >
          <ul class="warning-list">
            <li v-for="(err, idx) in rowIssues(editingItem)" :key="`err-${idx}`">{{ err }}</li>
            <li v-for="(warn, idx) in editingItem.warnings" :key="`warn-${idx}`">{{ warn }}</li>
          </ul>
        </el-alert>

        <div class="editor-target-bar">
          <span>写入方式：</span>
          <el-select v-model="editingItem.action" size="small" style="width: 190px" @change="revalidateRow(editingItem)">
            <el-option label="新建为独立商机" value="CREATE" />
            <el-option label="更新已有商机（仅补充空字段）" value="UPDATE_FILL" />
            <el-option label="更新已有商机（覆盖已识别字段）" value="UPDATE_OVERWRITE" />
          </el-select>
          <el-select
            v-if="editingItem.action !== 'CREATE'"
            :model-value="editingItem.targetId"
            filterable
            clearable
            size="small"
            placeholder="选择要填入的目标已有商机"
            style="flex: 1; min-width: 220px"
            @change="onTargetOpportunityChange(editingItem, $event || null)"
          >
            <el-option
              v-for="opp in writableExistingRows"
              :key="opp.id"
              :value="opp.id"
              :label="`${opp.code} · ${opp.name}（${opp.industry}）`"
            />
          </el-select>
        </div>

        <el-tabs v-model="editStageTab">
          <el-tab-pane label="01 初始阶段" name="initial">
            <el-form label-width="105px" class="stage-form">
              <div class="form-grid">
                <el-form-item label="商机编号">
                  <el-input v-model="editingItem.code" maxlength="80" placeholder="留空将自动生成唯一编号" />
                </el-form-item>
                <el-form-item label="商机名称 *">
                  <el-input v-model="editingItem.name" maxlength="200" placeholder="必填" @input="revalidateRow(editingItem)" />
                </el-form-item>
                <el-form-item label="行业 *">
                  <el-select v-model="editingItem.industry" style="width: 100%" placeholder="必选" @change="revalidateRow(editingItem)">
                    <el-option v-for="ind in allowedIndustries" :key="ind" :label="ind" :value="ind" />
                  </el-select>
                </el-form-item>
                <el-form-item label="区县">
                  <el-select v-model="editingItem.district" filterable clearable style="width: 100%" placeholder="选择区县">
                    <el-option v-if="editingItem.district && !districtOptions.includes(editingItem.district)" :label="editingItem.district" :value="editingItem.district" />
                    <el-option v-for="d in districtOptions" :key="d" :label="d" :value="d" />
                  </el-select>
                </el-form-item>
                <el-form-item label="集团名称">
                  <el-input v-model="editingItem.groupName" maxlength="200" placeholder="甲方 / 客户单位" />
                </el-form-item>
                <el-form-item label="金额（万元）">
                  <el-input-number v-model="editingAmountWan" :min="0" :precision="6" style="width: 100%" />
                </el-form-item>
                <el-form-item label="项目分类">
                  <el-select v-model="editingItem.category" clearable style="width: 100%">
                    <el-option v-for="v in categoryOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="采购方式">
                  <el-select v-model="editingItem.purchaseMethod" clearable style="width: 100%">
                    <el-option v-for="v in purchaseOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="招标时间">
                  <el-date-picker
                    v-model="editingItem.tenderDate"
                    type="date"
                    format="YYYY年MM月DD日"
                    value-format="YYYY-MM-DD"
                    placeholder="选择日期"
                    style="width: 100%"
                  />
                </el-form-item>
                <el-form-item label="资金来源">
                  <el-select v-model="editingItem.fundingSource" clearable style="width: 100%">
                    <el-option v-for="v in fundingOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="预算评分">
                  <el-input v-model="editingItem.budgetScore" maxlength="100" />
                </el-form-item>
                <el-form-item label="客情评分">
                  <el-input v-model="editingItem.relationshipScore" maxlength="100" />
                </el-form-item>
                <el-form-item label="迫切程度">
                  <el-input v-model="editingItem.urgencyScore" maxlength="100" />
                </el-form-item>
              </div>
              <el-form-item label="竞对情况">
                <el-input v-model="editingItem.competitor" type="textarea" :rows="2" maxlength="1000" show-word-limit />
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane label="02 攻坚阶段" name="progress">
            <el-form label-width="115px" class="stage-form">
              <div class="form-grid">
                <el-form-item label="商机状态">
                  <el-select v-model="editingItem.businessStatus" style="width: 100%">
                    <el-option v-for="v in businessStatusOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="推进阶段">
                  <el-select v-model="editingItem.progressStatus" clearable style="width: 100%">
                    <el-option v-for="v in progressStatusOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="合作伙伴">
                  <el-input v-model="editingItem.partner" maxlength="300" />
                </el-form-item>
                <el-form-item label="泛项目编码">
                  <el-input v-model="editingItem.genericProjectCode" maxlength="100" />
                </el-form-item>
              </div>
              <el-form-item label="项目概述">
                <el-input v-model="editingItem.overview" type="textarea" :rows="4" maxlength="2000" show-word-limit />
              </el-form-item>
              <el-form-item label="卡点与等待事项">
                <el-input v-model="editingItem.blockers" type="textarea" :rows="2" maxlength="2000" show-word-limit />
              </el-form-item>
              <el-form-item label="初始跟进记录">
                <el-input v-model="editingItem.followUpContent" type="textarea" :rows="2" maxlength="2000" placeholder="填写后导入时自动生成一条跟进记录" />
              </el-form-item>
              <el-form-item label="下一步计划">
                <el-input v-model="editingItem.nextPlan" maxlength="1000" />
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane label="03 闭环阶段" name="closure">
            <el-form label-width="115px" class="stage-form">
              <div class="form-grid">
                <el-form-item label="闭环项目状态">
                  <el-select v-model="editingItem.closureStatus" clearable style="width: 100%">
                    <el-option v-for="v in closureStatusOptions" :key="v" :label="v" :value="v" />
                  </el-select>
                </el-form-item>
                <el-form-item label="闭环时间">
                  <el-date-picker
                    v-model="editingItem.closureDate"
                    type="date"
                    format="YYYY年MM月DD日"
                    value-format="YYYY-MM-DD"
                    placeholder="选择日期"
                    style="width: 100%"
                  />
                </el-form-item>
              </div>
              <el-form-item label="项目成败总结">
                <el-input v-model="editingItem.closureSummary" type="textarea" :rows="4" maxlength="2000" show-word-limit />
              </el-form-item>
            </el-form>
          </el-tab-pane>
        </el-tabs>

        <div class="dialog-foot">
          <el-button @click="emit('fill-form', editingItem); editDialogVisible = false">
            填入“新建商机”表单
          </el-button>
          <el-button
            type="primary"
            @click="if (isRowReady(editingItem)) editingItem.selected = true; editDialogVisible = false"
          >
            完成核对
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.import-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.import-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.import-header h2 {
  margin: 0 0 6px;
}
.model-status {
  display: flex;
  align-items: center;
  gap: 10px;
}
.import-alert {
  margin: 0;
}
.receipt-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 8px;
}
.receipt-item {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
}
.receipt-code {
  font-family: ui-monospace, Consolas, monospace;
  color: #355070;
}
.receipt-name {
  font-weight: 600;
  color: #1f334d;
}
.receipt-industry {
  color: #6f8196;
}
.import-card {
  margin-top: 0 !important;
  border: 1px solid #e6edf5;
  border-radius: 10px;
  padding: 20px;
  background: #fbfcfe;
}
.source-switch {
  display: inline-flex;
  gap: 4px;
  background: #eef3f9;
  padding: 4px;
  border-radius: 8px;
  margin-bottom: 16px;
}
.source-switch button {
  border: 0;
  background: transparent;
  color: #5b7089;
  padding: 8px 16px;
  border-radius: 6px;
  font-size: 13px;
  cursor: pointer;
}
.source-switch button.active {
  background: #fff;
  color: #1762c8;
  font-weight: 600;
  box-shadow: 0 1px 4px rgba(19, 36, 58, 0.08);
}
.drop-zone {
  border: 2px dashed #c8d7e8;
  border-radius: 10px;
  background: #fff;
  padding: 28px 20px;
  text-align: center;
  cursor: pointer;
  transition: border-color 0.2s, background-color 0.2s;
}
.drop-zone:hover,
.drop-zone.is-over {
  border-color: #1762c8;
  background: #f4f8ff;
}
.drop-zone.has-file {
  padding: 16px 20px;
  text-align: left;
}
.hidden-file-input {
  display: none;
}
.drop-icon {
  font-size: 28px;
  color: #1762c8;
  margin-bottom: 8px;
}
.drop-zone strong {
  display: block;
  color: #1d3553;
  font-size: 15px;
  margin-bottom: 6px;
}
.drop-zone p {
  margin: 0;
  color: #7c8fa4;
  font-size: 13px;
}
.selected-file-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.selected-file-row small {
  display: block;
  color: #7c8fa4;
  margin-top: 2px;
}
.recognize-options {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  margin-top: 16px;
}
.option-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.option-item label {
  font-size: 12px;
  color: #5c7086;
  font-weight: 600;
}
.option-grow {
  flex: 1;
  min-width: 240px;
}
.option-grow :deep(.el-input) {
  max-width: none;
}
.action-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 14px;
}
.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.section-head h3 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #1d3553;
}
.summary-banner {
  margin: 4px 0 0;
  font-size: 13px;
  color: #36506e;
  line-height: 1.6;
}
.table-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.mini-label {
  font-size: 12px;
  color: #60758c;
}
.mapping-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 10px;
}
.mapping-cell {
  background: #fff;
  border: 1px solid #e4ecf4;
  border-radius: 8px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.mapping-cell.mapped {
  border-color: #9ec0ef;
  background: #f6faff;
}
.mapping-source strong {
  display: block;
  font-size: 13px;
  color: #1f3652;
  word-break: break-all;
}
.mapping-source small {
  display: block;
  font-size: 11px;
  color: #7d90a5;
  margin-top: 3px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.stats-strip {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.bulk-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.bulk-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.import-table :deep(.el-select) {
  max-width: none;
}
.cell-strong {
  font-weight: 600;
  color: #1f3551;
}
.cell-sub {
  font-size: 12px;
  color: #7c8fa4;
  margin-top: 2px;
}
.editor-alert {
  margin-bottom: 12px;
}
.warning-list {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.6;
}
.editor-target-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  background: #f5f8fc;
  padding: 10px 14px;
  border-radius: 8px;
  margin-bottom: 12px;
  font-size: 13px;
  color: #3d5570;
}
.stage-form {
  margin-top: 8px !important;
}
.stage-form :deep(.el-input),
.stage-form :deep(.el-select),
.stage-form :deep(.el-input-number) {
  max-width: none;
}
.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 18px;
}
.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid #edf2f7;
}
@media (max-width: 720px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
