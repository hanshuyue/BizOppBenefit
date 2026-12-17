<script setup lang="ts">
import { computed } from 'vue'
import type { Field } from '../api/modules'
import { cleanOptions } from '../api/modules'
const props=defineProps<{field:Field}>()
const value=defineModel<string>({default:''})
const options=computed(()=>cleanOptions(props.field))
const multiple=computed({
  get:()=>value.value ? value.value.split('、') : [],
  set:(items:string[])=>{value.value=items.join('、')}
})
const stars=computed({
  get:()=>Number(value.value)||0,
  set:(n:number)=>{value.value=n?String(n):''}
})
</script>

<template>
  <el-select v-if="field.type==='select'" v-model="value" clearable filterable popper-class="module-options" :placeholder="'请选择'+field.label">
    <el-option v-for="item in options" :key="item" :value="item" :label="item"/>
  </el-select>
  <div v-else-if="field.type==='radio'" class="choices">
    <el-radio-group v-model="value" :aria-label="field.label">
      <el-radio v-for="item in options" :key="item" :value="item">{{item}}</el-radio>
    </el-radio-group>
    <el-button v-if="value && !field.required" link @click="value=''">清空</el-button>
  </div>
  <el-checkbox-group v-else-if="field.type==='multi'" v-model="multiple" :aria-label="field.label">
    <el-checkbox v-for="item in options" :key="item" :value="item">{{item}}</el-checkbox>
  </el-checkbox-group>
  <el-rate v-else-if="field.type==='rating'" v-model="stars" clearable :aria-label="field.label"/>
  <el-input v-else v-model="value" :type="field.type==='memo'?'textarea':field.type==='phone'?'tel':field.type==='email'?'email':'text'"
    :maxlength="field.type==='memo'?2000:field.type==='phone'?11:200"
    :placeholder="field.type==='number'?'请输入数字':field.type==='phone'?'请输入 11 位手机号':'请输入'+field.label"/>
</template>

<style scoped>
.choices,.el-checkbox-group,.el-radio-group{display:flex;align-items:center;flex-wrap:wrap;gap:4px 18px;max-width:100%}
.el-checkbox,.el-radio{margin:0;white-space:normal;overflow-wrap:anywhere;min-height:32px;height:auto}
</style>
