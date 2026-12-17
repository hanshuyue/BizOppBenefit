<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { modelSettingsApi, type ModelProfile } from '../api/modelSettings'
import { modelProviders, modelOrigin, detectModelProvider } from '../utils/modelProviders'

const models = ref<ModelProfile[]>([])
const activeModelId = ref(''), editingId = ref(''), savedActiveId = ref(''), savedActiveName = ref('')
const busy = ref(false), loaded = ref(false), dirty = ref(false)
const testing = ref(false), reply = ref(''), testError = ref(''), testLatencyMs = ref<number | null>(null), testedModelName = ref(''), prompt = ref('')
const editing = computed(() => models.value.find(p => p.id === editingId.value))
const providerId = ref('custom'), availableModels = ref<string[]>([]), discoveryError = ref(''), discoveryHint = ref(''), discovering = ref(false)
const savedOrigins = ref<Record<string, string>>({})
const selectedModel = ref('')
let discoveryGeneration = 0

const currentProvider = computed(() => modelProviders.find(p => p.id === providerId.value))
const suggestedModels = computed(() => currentProvider.value?.suggestedModels || [])
const providerHint = computed(() => currentProvider.value?.hint || '')
const activeProfile = computed(() => models.value.find(p => p.id === activeModelId.value))

function providerNameFor(profile: ModelProfile): string {
  const id = detectModelProvider(profile.baseUrl, profile.name)
  return modelProviders.find(p => p.id === id)?.name || '自定义接口'
}

function canReuseKey(profile: ModelProfile) {
  return !!profile.hasKey && !!savedOrigins.value[profile.id] && savedOrigins.value[profile.id] === modelOrigin(profile.baseUrl)
}

function hasEffectiveKey(profile: ModelProfile) {
  return !!profile.apiKey?.trim() || canReuseKey(profile)
}

function isProfileComplete(profile: ModelProfile) {
  return !!profile.name.trim() && !!profile.baseUrl.trim() && !!profile.model.trim() && hasEffectiveKey(profile)
}

function resetAvailable() {
  discoveryGeneration++
  availableModels.value = []
  selectedModel.value = ''
  discoveryError.value = ''
  discoveryHint.value = ''
}

function resetTestFeedback() {
  reply.value = ''
  testError.value = ''
  testLatencyMs.value = null
  testedModelName.value = ''
}

function modelNameChanged() {
  selectedModel.value = ''
  dirty.value = true
}

function chooseAvailableModel(name: string) {
  if (!editing.value || !availableModels.value.includes(name)) return
  editing.value.model = name
  selectedModel.value = name
  dirty.value = true
}

function applySuggestedModel(name: string) {
  if (!editing.value) return
  editing.value.model = name
  selectedModel.value = ''
  dirty.value = true
}

function syncProvider() {
  resetAvailable()
  resetTestFeedback()
  providerId.value = editing.value ? detectModelProvider(editing.value.baseUrl, editing.value.name) : 'custom'
}

function selectForEdit(id: string) {
  if (editingId.value === id) return
  editingId.value = id
  syncProvider()
}

function setActive(id: string) {
  if (activeModelId.value === id) return
  activeModelId.value = id
  dirty.value = true
}

function nameChanged() {
  dirty.value = true
  if (editing.value && !editing.value.baseUrl.trim()) {
    const id = detectModelProvider('', editing.value.name)
    if (id !== 'custom') selectProvider(id)
  }
}

function selectProvider(id: string) {
  const profile = editing.value, provider = modelProviders.find(p => p.id === id)
  if (!profile || !provider) return
  providerId.value = id
  resetAvailable()
  if (!provider.baseUrl) return
  if (modelOrigin(profile.baseUrl) !== modelOrigin(provider.baseUrl)) {
    profile.apiKey = ''
    profile.model = ''
  }
  profile.baseUrl = provider.baseUrl
  if (!profile.name.trim() || profile.name === '新模型') profile.name = provider.name
  dirty.value = true
}

function connectionChanged() {
  dirty.value = true
  resetAvailable()
  providerId.value = editing.value ? detectModelProvider(editing.value.baseUrl) : 'custom'
}

async function fetchModels() {
  const profile = editing.value
  if (!profile || discovering.value || busy.value) return
  if (!profile.baseUrl.trim() || (!canReuseKey(profile) && !profile.apiKey?.trim())) {
    discoveryError.value = '请先填写接口地址和对应服务商的 API Key'
    return
  }
  resetAvailable()
  const generation = discoveryGeneration, id = profile.id
  discovering.value = true
  try {
    const { data } = await modelSettingsApi.available(profile)
    if (generation !== discoveryGeneration || editingId.value !== id) return
    availableModels.value = data.models
    discoveryHint.value = data.models.length
      ? `已获取 ${data.models.length} 个模型，可输入名称搜索；请选择支持对话的模型。`
      : '服务未返回可选模型，可手动填写模型名称。'
  } catch (error: any) {
    if (generation === discoveryGeneration && editingId.value === id) {
      discoveryError.value = error?.response?.data?.message || error?.response?.data?.detail || '获取模型列表失败，请检查连接或手动填写模型名称'
    }
  } finally {
    discovering.value = false
  }
}

async function load() {
  busy.value = true
  try {
    const { data } = await modelSettingsApi.get()
    models.value = data.models.map(p => ({ ...p, apiKey: '' }))
    savedOrigins.value = Object.fromEntries(data.models.map(p => [p.id, modelOrigin(p.baseUrl)]))
    activeModelId.value = data.activeModelId
    savedActiveId.value = data.activeModelId
    editingId.value = data.activeModelId
    savedActiveName.value = models.value.find(p => p.id === data.activeModelId)?.name || ''
    loaded.value = true
    dirty.value = false
    syncProvider()
  } catch {
    ElMessage.error('模型设置加载失败，请重新加载')
  } finally {
    busy.value = false
  }
}

function add() {
  const id = crypto.randomUUID()
  models.value.push({ id, name: '新模型', baseUrl: '', model: '', apiKey: '', hasKey: false })
  editingId.value = id
  dirty.value = true
  syncProvider()
}

async function remove() {
  const selected = editing.value
  if (!selected || models.value.length === 1) return
  try {
    await ElMessageBox.confirm(`删除“${selected.name}”？点击“保存并应用”后正式生效。`, '删除模型配置', { type: 'warning' })
  } catch {
    return
  }
  models.value = models.value.filter(p => p.id !== selected.id)
  if (activeModelId.value === selected.id) activeModelId.value = models.value[0]!.id
  editingId.value = activeModelId.value
  dirty.value = true
  syncProvider()
}

async function save() {
  const invalid = models.value.find(p => !isProfileComplete(p))
  if (invalid) {
    editingId.value = invalid.id
    syncProvider()
    ElMessage.warning(`请先完善“${invalid.name || '未命名模型'}”的显示名称、接口地址、模型名称和 API Key`)
    return
  }
  busy.value = true
  try {
    await modelSettingsApi.update({
      activeModelId: activeModelId.value,
      models: models.value.map(p => ({
        id: p.id,
        name: p.name.trim(),
        baseUrl: p.baseUrl.trim(),
        model: p.model.trim(),
        apiKey: p.apiKey || '',
      })),
    })
    models.value.forEach(p => { p.apiKey = ''; p.hasKey = true })
    window.dispatchEvent(new Event('model-settings-updated'))
    ElMessage.success('模型列表和当前选择已保存并生效')
    await load()
  } catch (error: any) {
    if (!error?.response || error.response.status === 503) {
      ElMessage.warning('保存结果待确认，请重新加载设置并查看操作记录')
    } else {
      ElMessage.error(error?.response?.data?.message || '保存失败，请检查每个模型的地址、名称和密钥')
    }
  } finally {
    busy.value = false
  }
}

async function test() {
  busy.value = true
  testing.value = true
  resetTestFeedback()
  try {
    const { data } = await modelSettingsApi.test(prompt.value)
    reply.value = data.reply
    testLatencyMs.value = data.latencyMs ?? null
    testedModelName.value = data.model || activeProfile.value?.model || ''
    ElMessage.success('模型连接成功')
  } catch (error: any) {
    const msg = error?.response?.data?.message || '连接失败，请检查已保存的地址、模型、密钥和网络'
    testError.value = msg
    ElMessage.error(msg)
  } finally {
    testing.value = false
    busy.value = false
  }
}

async function testEditing() {
  const profile = editing.value
  if (!profile || testing.value || busy.value) return
  if (!profile.baseUrl.trim() || !profile.model.trim() || !hasEffectiveKey(profile)) {
    testError.value = '请先填写当前配置的接口地址、模型名称和 API Key 后再测试'
    ElMessage.warning(testError.value)
    return
  }
  testing.value = true
  resetTestFeedback()
  try {
    const { data } = await modelSettingsApi.test(prompt.value, {
      id: profile.id,
      baseUrl: profile.baseUrl.trim(),
      model: profile.model.trim(),
      apiKey: profile.apiKey || '',
    })
    reply.value = data.reply
    testLatencyMs.value = data.latencyMs ?? null
    testedModelName.value = data.model || profile.model
    ElMessage.success(`配置“${profile.name}”连通性测试成功`)
  } catch (error: any) {
    const msg = error?.response?.data?.message || '连接失败，请检查当前配置的接口地址、模型名称和 API Key'
    testError.value = msg
    ElMessage.error(msg)
  } finally {
    testing.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="model-settings">
    <div class="settings-header">
      <div>
        <h2>大模型设置</h2>
        <p class="hint">
          统一管理多个 OpenAI Chat Completions 兼容模型，支持保存前直接连通测试；当前生效模型用于智能问答、项目简介生成和商机智能导入。
        </p>
      </div>
      <div class="header-actions">
        <el-tag v-if="loaded" type="success" effect="light">
          已生效：{{ savedActiveName || '未设置' }}
        </el-tag>
        <el-tag v-if="dirty" type="warning" effect="light">有未保存修改</el-tag>
        <el-button :disabled="busy" @click="load">重新加载</el-button>
        <el-button type="primary" :loading="busy" :disabled="!loaded" @click="save">保存并应用</el-button>
      </div>
    </div>

    <el-alert
      v-if="dirty"
      type="info"
      show-icon
      :closable="false"
      title="当前修改尚未写入系统，可先使用右侧“测试此配置（无需先保存）”验证连通性，确认无误后点击“保存并应用”。"
      class="dirty-banner"
    />

    <div v-if="loaded" class="settings-layout">
      <!-- Left: Model profiles list -->
      <aside class="profile-list-panel">
        <div class="panel-head">
          <strong>模型列表（{{ models.length }} / 30）</strong>
          <el-button size="small" type="primary" plain :disabled="busy || models.length >= 30" @click="add">
            ＋ 添加模型
          </el-button>
        </div>

        <div class="profile-cards">
          <div
            v-for="item in models"
            :key="item.id"
            class="profile-card"
            :class="{
              selected: item.id === editingId,
              active: item.id === activeModelId,
              incomplete: !isProfileComplete(item),
            }"
            @click="selectForEdit(item.id)"
          >
            <div class="card-row-top">
              <strong class="card-title">{{ item.name || '未命名配置' }}</strong>
              <div class="card-tags">
                <el-tag v-if="item.id === savedActiveId && item.id === activeModelId" size="small" type="success">
                  当前生效
                </el-tag>
                <el-tag v-else-if="item.id === activeModelId" size="small" type="primary">
                  待生效
                </el-tag>
              </div>
            </div>
            <div class="card-meta">
              <span class="model-id-text">{{ item.model || '未填写 Model ID' }}</span>
              <span class="provider-pill">{{ providerNameFor(item) }}</span>
            </div>
            <div class="card-row-bottom">
              <span class="key-badge" :class="{ ok: hasEffectiveKey(item) }">
                {{ item.apiKey?.trim() ? '已填入新密钥' : canReuseKey(item) ? '已保存密钥' : '待填写 API Key' }}
              </span>
              <el-button
                v-if="item.id !== activeModelId"
                link
                type="primary"
                size="small"
                :disabled="busy"
                @click.stop="setActive(item.id)"
              >
                设为当前使用
              </el-button>
            </div>
          </div>
        </div>
      </aside>

      <!-- Right: Selected profile editor + test workbench -->
      <div class="editor-column" v-if="editing">
        <div class="editor-card">
          <div class="panel-head">
            <div>
              <h3>配置详情 · {{ editing.name || '未命名模型' }}</h3>
              <p class="hint">各模型密钥独立加密保存于服务端本地配置，页面永不回显原文。</p>
            </div>
            <div class="card-head-actions">
              <el-button
                v-if="editing.id !== activeModelId"
                size="small"
                type="primary"
                plain
                :disabled="busy"
                @click="setActive(editing.id)"
              >
                设为当前使用
              </el-button>
              <el-button
                size="small"
                type="danger"
                plain
                :disabled="busy || models.length <= 1"
                @click="remove"
              >
                删除此配置
              </el-button>
            </div>
          </div>

          <el-form label-position="top" class="model-form" :disabled="busy">
            <div class="form-row-2">
              <el-form-item label="配置显示名称">
                <el-input
                  v-model="editing.name"
                  @input="nameChanged"
                  maxlength="100"
                  placeholder="例如：DeepSeek 商机识别 / 百炼视觉模型"
                />
              </el-form-item>
              <el-form-item label="模型服务商">
                <el-select :model-value="providerId" @change="selectProvider" style="width: 100%">
                  <el-option
                    v-for="provider in modelProviders"
                    :key="provider.id"
                    :value="provider.id"
                    :label="provider.name"
                  />
                </el-select>
              </el-form-item>
            </div>

            <p v-if="providerHint" class="provider-hint">{{ providerHint }}</p>

            <el-form-item label="接口地址（HTTPS）">
              <el-input
                v-model="editing.baseUrl"
                @input="connectionChanged"
                maxlength="500"
                placeholder="选择服务商自动填入，支持根路径、/v1 或完整 /chat/completions 地址"
              />
            </el-form-item>

            <el-form-item label="API Key">
              <el-input
                v-model="editing.apiKey"
                @input="connectionChanged"
                type="password"
                maxlength="500"
                autocomplete="new-password"
                show-password
                :placeholder="canReuseKey(editing) ? '已安全保存；留空继续沿用原密钥，填写则替换' : '请输入此服务商的 API Key'"
              />
            </el-form-item>
            <p v-if="editing.hasKey && !canReuseKey(editing)" class="warning-text">
              接口服务地址已变更，为保证密钥安全不会自动跨服务复用，请填写新服务商的 API Key。
            </p>

            <el-form-item label="模型名称 / Model ID">
              <el-input
                v-model="editing.model"
                @input="modelNameChanged"
                maxlength="150"
                placeholder="直接输入服务商提供的模型标识（如 deepseek-chat、qwen-plus），无需先拉取列表"
              />
            </el-form-item>

            <div v-if="suggestedModels.length" class="quick-chips">
              <span>常用参考：</span>
              <button
                v-for="name in suggestedModels"
                :key="name"
                type="button"
                class="chip-btn"
                :class="{ active: editing.model === name }"
                @click="applySuggestedModel(name)"
              >
                {{ name }}
              </button>
            </div>

            <div class="discovery-row">
              <el-button size="small" :loading="discovering" @click="fetchModels">
                {{ discovering ? '正在获取模型列表…' : '获取可选模型列表（GET /models）' }}
              </el-button>
              <span class="hint">实时从接口拉取，不改变已保存配置</span>
            </div>
            <p v-if="discoveryError" class="discovery-error" role="alert">{{ discoveryError }}</p>
            <p v-if="discoveryHint" class="hint" role="status">{{ discoveryHint }}</p>

            <el-form-item v-if="availableModels.length" label="从实时列表选择（选填，选中后自动填入上方文本框）">
              <el-select
                v-model="selectedModel"
                filterable
                style="width: 100%"
                @change="chooseAvailableModel"
                placeholder="输入关键词搜索并选择模型"
              >
                <el-option v-for="name in availableModels" :key="name" :value="name" :label="name" />
              </el-select>
            </el-form-item>

            <div class="save-bar">
              <el-button type="primary" :loading="busy" @click="save">保存并应用</el-button>
              <el-button v-if="dirty" :disabled="busy" @click="load">放弃修改</el-button>
            </div>
          </el-form>
        </div>

        <!-- Connection Test Card -->
        <div class="editor-card test-card">
          <div class="panel-head">
            <div>
              <h3>连通性测试</h3>
              <p class="hint">可在保存前直接测试当前编辑中的配置，确认地址、模型标识和 API Key 均可用后再点击“保存并应用”。</p>
            </div>
          </div>

          <el-form label-position="top" class="test-form">
            <el-form-item label="测试问题（选填）">
              <el-input
                v-model="prompt"
                type="textarea"
                :rows="2"
                maxlength="2000"
                show-word-limit
                :disabled="testing"
                placeholder="留空则发送默认连通性测试（要求回复：连接成功）"
              />
            </el-form-item>
            <div class="test-actions">
              <el-button type="primary" plain :loading="testing" :disabled="busy" @click="testEditing">
                {{ testing ? '正在连接模型服务…' : '测试此配置（无需先保存）' }}
              </el-button>
              <el-button :disabled="dirty || testing || busy" :loading="busy && testing" @click="test">
                测试当前已生效模型
              </el-button>
            </div>
          </el-form>

          <el-alert
            v-if="testError"
            type="error"
            show-icon
            :closable="false"
            :title="testError"
            class="test-result-alert"
          />

          <div v-if="reply" class="test-reply-box">
            <div class="test-reply-head">
              <strong>模型回复</strong>
              <div class="test-reply-meta">
                <el-tag v-if="testedModelName" size="small" effect="plain">{{ testedModelName }}</el-tag>
                <el-tag v-if="testLatencyMs != null" size="small" type="success" effect="light">
                  耗时 {{ testLatencyMs }} ms
                </el-tag>
              </div>
            </div>
            <p class="summary-text">{{ reply }}</p>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.model-settings {
  margin-top: 0 !important;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.settings-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.settings-header h2 {
  margin: 0 0 6px;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.dirty-banner {
  margin: 0;
}
.settings-layout {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}
.profile-list-panel,
.editor-card {
  border: 1px solid #e6edf5;
  border-radius: 10px;
  background: #fbfcfe;
  padding: 18px;
}
.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.panel-head h3 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #1c3350;
}
.card-head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.profile-cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 620px;
  overflow-y: auto;
}
.profile-card {
  background: #fff;
  border: 1px solid #e4ecf4;
  border-radius: 9px;
  padding: 12px 13px;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s, background-color 0.15s;
}
.profile-card:hover {
  border-color: #9ec0ef;
}
.profile-card.selected {
  border-color: #1762c8;
  background: #f4f8ff;
  box-shadow: 0 2px 10px rgba(23, 98, 200, 0.1);
}
.profile-card.incomplete {
  border-style: dashed;
}
.card-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.card-title {
  font-size: 14px;
  color: #1a314d;
  word-break: break-word;
}
.card-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 6px;
}
.model-id-text {
  font-family: ui-monospace, Consolas, monospace;
  font-size: 12px;
  color: #536982;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.provider-pill {
  font-size: 11px;
  color: #587291;
  background: #edf3fa;
  border-radius: 4px;
  padding: 2px 6px;
  flex-shrink: 0;
}
.card-row-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid #f0f4f8;
}
.key-badge {
  font-size: 11px;
  color: #b76b14;
}
.key-badge.ok {
  color: #2f7d4b;
}
.editor-column {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.model-form,
.test-form {
  margin-top: 4px !important;
}
.model-form :deep(.el-input),
.model-form :deep(.el-select) {
  max-width: none;
}
.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}
.provider-hint {
  margin: -4px 0 14px;
  font-size: 12px;
  color: #527196;
  background: #eff5fc;
  padding: 8px 12px;
  border-radius: 6px;
}
.warning-text {
  margin: -6px 0 12px;
  font-size: 12px;
  color: #b76b14;
}
.quick-chips {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin: -6px 0 14px;
  font-size: 12px;
  color: #6b7f95;
}
.chip-btn {
  border: 1px solid #d5e2f0;
  background: #fff;
  color: #355274;
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
  font-family: ui-monospace, Consolas, monospace;
}
.chip-btn:hover {
  border-color: #1762c8;
  color: #1762c8;
}
.chip-btn.active {
  background: #1762c8;
  border-color: #1762c8;
  color: #fff;
}
.discovery-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.discovery-error {
  color: #b43d32;
  font-size: 13px;
  line-height: 1.6;
  margin: 4px 0 10px;
}
.save-bar {
  display: flex;
  gap: 10px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid #eaeff5;
}
.test-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.test-result-alert {
  margin-top: 14px;
}
.test-reply-box {
  margin-top: 14px;
  border: 1px solid #dce8f5;
  border-radius: 8px;
  background: #fff;
  padding: 14px 16px;
}
.test-reply-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.test-reply-meta {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
@media (max-width: 960px) {
  .settings-layout {
    grid-template-columns: 1fr;
  }
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
