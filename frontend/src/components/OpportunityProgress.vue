<script setup lang="ts">
type ProgressForm = { partner:string; overview:string; blockers:string; progressStatus:string; genericProjectCode:string }
type FollowUp = { id:number; created_at:string; actor_display_name:string|null; content:string; next_plan:string|null }
type HistoryEntry = { created_at:string; actor_display_name:string|null; details:string }
defineProps<{ progress:ProgressForm; editing:boolean; saving:boolean; followSaving:boolean; followUps:FollowUp[]; history:HistoryEntry[]; recordsLoading:{history:boolean;followUps:boolean}; recordsError:{history:boolean;followUps:boolean}; formatTime:(value:string)=>string }>()
const followContent = defineModel<string>('followContent', { required:true })
const nextPlan = defineModel<string>('nextPlan', { required:true })
const emit = defineEmits<{ save:[]; 'add-follow-up':[]; 'retry-records':[] }>()
</script>
<template>
<section><h2>项目推进</h2><el-form label-width="120px"><el-form-item label="合作伙伴"><el-input v-model="progress.partner" :disabled="!editing" maxlength="300"/></el-form-item><el-form-item label="项目概述"><el-input v-model="progress.overview" :disabled="!editing" type="textarea" maxlength="2000"/></el-form-item><el-form-item label="卡点与等待事项"><el-input v-model="progress.blockers" :disabled="!editing" type="textarea" maxlength="2000"/></el-form-item><el-form-item label="泛项目编码"><el-input v-model="progress.genericProjectCode" :disabled="!editing" maxlength="100"/></el-form-item><el-button v-if="editing" type="primary" :loading="saving" @click="emit('save')">保存项目推进</el-button></el-form></section>
<section><h2>跟进记录</h2><template v-if="editing"><el-input v-model="followContent" :disabled="followSaving" type="textarea" placeholder="跟进内容" maxlength="2000"/><el-input v-model="nextPlan" :disabled="followSaving" placeholder="下一步计划" maxlength="1000"/><el-button type="primary" :loading="followSaving" @click="emit('add-follow-up')">添加跟进</el-button></template><p v-if="recordsLoading.followUps" role="status">正在加载跟进记录…</p>
<p v-else-if="recordsError.followUps">跟进记录加载失败 <el-button link type="primary" @click="emit('retry-records')">重试</el-button></p>
<p v-else-if="!followUps.length">暂无跟进记录</p>
<el-timeline v-else><el-timeline-item v-for="item in followUps" :key="item.id" :timestamp="formatTime(item.created_at)">{{item.actor_display_name || '未知人员'}}：{{item.content}}；下一步：{{item.next_plan || '无'}}</el-timeline-item></el-timeline><h2>修改记录</h2>
<p v-if="recordsLoading.history" role="status">正在加载修改记录…</p>
<p v-else-if="recordsError.history">修改记录加载失败 <el-button link type="primary" @click="emit('retry-records')">重试</el-button></p>
<p v-else-if="!history.length">暂无修改记录</p>
<el-timeline v-else><el-timeline-item v-for="(entry,i) in history" :key="i" :timestamp="formatTime(entry.created_at)">{{entry.actor_display_name || '未知人员'}}：{{entry.details}}</el-timeline-item></el-timeline></section>
</template>
