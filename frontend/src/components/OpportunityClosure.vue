<script setup lang="ts">
type ClosureForm = { closureStatus:string; closureDate:string; closureSummary:string }
defineProps<{ closure:ClosureForm; editing:boolean; saving:boolean }>()
const emit = defineEmits<{ save:[] }>()
</script>
<template>
<section><h2>闭环信息</h2><el-form label-width="120px"><el-form-item label="项目状态"><el-select v-model="closure.closureStatus" :disabled="!editing" clearable><el-option v-for="v in ['已甄选','已立项','已签约','已终止']" :key="v" :label="v" :value="v"/></el-select></el-form-item><el-form-item label="时间"><el-date-picker v-model="closure.closureDate" :disabled="!editing" type="date" format="YYYY年MM月DD日" value-format="YYYY-MM-DD"/></el-form-item><el-form-item label="项目成败总结"><el-input v-model="closure.closureSummary" :disabled="!editing" type="textarea" maxlength="2000"/></el-form-item><el-button v-if="editing" type="primary" :loading="saving" @click="emit('save')">保存闭环信息</el-button></el-form></section>
</template>
