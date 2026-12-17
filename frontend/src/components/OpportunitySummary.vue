<script setup lang="ts">
import { onActivated, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { opportunityApi } from '../api/opportunity'
defineProps<{ rows: any[] }>()
const summaryId=ref<number|null>(null), summaryResult=ref<any>(null), summaryBusy=ref(false), sceneOptions=ref<string[]>([]), chosenScene=ref(''), partnerResults=ref<any[]>([]), catalogIndustry=ref(''), partnerBusy=ref(false)
async function selectSummary(){ summaryResult.value=null; chosenScene.value=''; partnerResults.value=[]; sceneOptions.value=[]; if(!summaryId.value)return; try{const data=(await opportunityApi.scenes(summaryId.value)).data; sceneOptions.value=data.scenes; catalogIndustry.value=data.industry} catch{ElMessage.error('读取行业场景失败')} }
async function generateSummary(){ if(!summaryId.value){ ElMessage.warning('请先选择商机'); return } summaryBusy.value=true; summaryResult.value=null; partnerResults.value=[]; try { summaryResult.value=(await opportunityApi.summary(summaryId.value)).data; sceneOptions.value=summaryResult.value.scenes; catalogIndustry.value=summaryResult.value.industry; chosenScene.value=summaryResult.value.inferredScene||'' } catch(e:any){ ElMessage.error(e.response?.status===400?'请先在攻坚阶段填写并保存项目概述':'生成失败，请检查模型配置、服务或网络') } finally { summaryBusy.value=false } }
async function recommend(){ if(!summaryId.value || !chosenScene.value){ElMessage.warning('请选择商机及场景');return} partnerBusy.value=true; try{partnerResults.value=(await opportunityApi.partners(summaryId.value,chosenScene.value)).data.partners; if(!partnerResults.value.length)ElMessage.info('该行业场景暂无伙伴')}catch{ElMessage.error('推荐失败，请重新选择场景')}finally{partnerBusy.value=false} }
function clearSummary(){summaryResult.value=null}
onActivated(clearSummary)
defineExpose({clearSummary})
</script>
<template>
<section><h2>项目基本情况</h2><p class="hint">选择商机，生成简要项目介绍；也可在该行业的清单场景中自行选择。</p><el-select v-model="summaryId" filterable placeholder="选择商机" @change="selectSummary"><el-option v-for="row in rows" :key="row.id" :value="row.id" :label="row.code+' · '+row.name"/></el-select><el-button type="primary" :loading="summaryBusy" @click="generateSummary">生成项目简介与场景</el-button><div v-if="summaryResult" class="summary-result"><h3>项目简介</h3><p class="hint">根据项目概述生成，请人工核实。</p><p class="summary-text">{{summaryResult.summary}}</p><h3>模型分析场景</h3><p>{{summaryResult.inferredScene || '没有足够依据匹配清单场景，请自行选择。'}}</p></div><div v-if="summaryId" class="summary-result"><h3>选择推荐场景</h3><p class="hint">仅展示“{{catalogIndustry}}”行业在生态库中的场景；可调整模型选择的场景。</p><el-select v-model="chosenScene" filterable clearable placeholder="选择行业场景" @change="partnerResults=[]"><el-option v-for="scene in sceneOptions" :key="scene" :label="scene" :value="scene"/></el-select><el-button type="primary" :loading="partnerBusy" @click="recommend">推荐合作伙伴</el-button><p v-if="!sceneOptions.length" class="hint">该行业在清单中没有完全同名的场景，请核对行业名称。</p><div v-if="partnerResults.length"><h3>合作伙伴推荐</h3><p class="hint">来源：生态库；请人工核实。</p><div v-for="partner in partnerResults" :key="partner.name" class="partner-card"><strong>{{partner.name}}</strong><p>行业：{{partner.industry}}　｜　场景：{{partner.scene}}</p></div></div></div></section>
</template>
