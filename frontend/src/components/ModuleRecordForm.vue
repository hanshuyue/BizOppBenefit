<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import ModuleWidget from './ModuleWidget.vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'
import type { CustomModule, ModuleRecord } from '../api/modules'

const props=defineProps<{module:CustomModule, record?:ModuleRecord}>()
const emit=defineEmits<{saved:[],cancel:[],saving:[busy:boolean]}>()
const busy=ref(false)
const people=ref<{id:number,display_name:string}[]>([])
const values=ref<string[]>(props.module.fields.map((_,i)=>props.record?.answers[i]?.value ?? ''))
const dirty=computed(()=>values.value.some((value,i)=>(value??'')!==(props.record?.answers[i]?.value??'')))
defineExpose({dirty,busy})
const path='/modules/'+props.module.id+'/records'
async function loadPeople(){
  if(people.value.length) return
  try {people.value=(await api.get('/modules/'+props.module.id+'/people')).data}
  catch {ElMessage.error('人员加载失败，请重新打开选择框')}
}
onMounted(()=>{
  if(props.record && props.module.fields.some(f=>f.type==='person')) void loadPeople()
})
async function submit(){
  if(!props.module || busy.value) return
  const missing=props.module.fields.find((f,i)=>f.required && !values.value[i]?.trim())
  if(missing) return ElMessage.warning('请填写'+missing.label)
  if(!values.value.some(v=>v?.trim())) return ElMessage.warning('请至少填写一项')
  const invalid=props.module.fields.find((f,i)=>f.type==='number' && values.value[i]?.trim() && !/^-?\d{1,16}(\.\d{1,8})?$/.test(values.value[i].trim()))
  if(invalid) return ElMessage.warning(invalid.label+' 最多支持 16 位整数和 8 位小数')
  const malformed=props.module.fields.find((field,i)=>{
    const value=values.value[i]?.trim()
    return value && ((field.type==='phone' && !/^1[3-9]\d{9}$/.test(value))
      || (field.type==='email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)))
  })
  if(malformed) return ElMessage.warning('请检查「'+malformed.label+'」的格式')
  busy.value=true
  emit("saving",true)
  try {
    const revision=props.module.revision
    if(props.record){
      await api.put(path+'/'+props.record.id,values.value,{params:{revision,version:props.record.version}})
    } else {
      await api.post(path,values.value,{params:{revision}})
      values.value=props.module.fields.map(()=>'')
    }
    ElMessage.success(props.record?'修改已保存':'提交成功')
    emit('saved')
  } catch(e:any) {
    ElMessage.error(e.response?.status===403?'填报权限已变更，请刷新模块':e.response?.status===409?'记录或表单已更新，请刷新后重新填写':'保存失败，请检查字段格式和所选人员是否有效')
  } finally {
    busy.value=false
    emit('saving',false)
  }
}
</script>
<template>
      <el-form label-position="top" :disabled="busy" @submit.prevent="submit">
        <div class="grid">
          <el-form-item v-for="(field,i) in module.fields" :key="i" :label="field.label" :required="field.required">
            <el-date-picker v-if="field.type==='date'" v-model="values[i]" value-format="YYYY-MM-DD" placeholder="选择日期" style="width:100%"/>
            <el-select popper-class="module-options" v-else-if="field.type==='person'" v-model="values[i]" filterable clearable placeholder="搜索姓名或编号" @visible-change="(open:boolean)=>open && loadPeople()">
              <el-option v-for="p in people" :key="p.id" :label="p.display_name+' (#'+p.id+')'" :value="String(p.id)"/>
            </el-select>
            <ModuleWidget v-else v-model="values[i]" :field="field"/>
          </el-form-item>
        </div>
        <el-button type="primary" native-type="submit"  :loading="busy">{{record?'保存修改':'提交记录'}}</el-button>
        <el-button v-if="record" @click="emit('cancel')">取消</el-button>
      </el-form>
</template>
<style scoped>
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(300px,100%),1fr));gap:0 24px}
.grid :deep(.el-select__wrapper),.grid :deep(.el-input__wrapper){border-radius:8px;min-height:38px}
.grid :deep(.el-form-item__label){font-weight:500;color:#344c67}
</style>
