<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download } from '@element-plus/icons-vue'
import { api } from '../api/client'
import type { CustomModule, ModuleSearch } from '../api/modules'

const props = defineProps<{item:CustomModule, fieldsOnly?:boolean, query?:ModuleSearch, recordId?:string}>()
const periodName=computed(()=>{
  const p=props.query?.period
  if(!p) return ''
  const suffix=p.unit==='year'?'':p.unit==='quarter'?'第'+p.part+'季度':p.part+'月'
  return p.year+'年'+suffix
})
const exporting = ref(false)

async function download(){
  if(exporting.value) return
  exporting.value=true
  try {
    const path='/modules/'+props.item.id+'/export.xlsx'
    const query=props.recordId?{recordId:props.recordId}:props.query
    const suffix=props.recordId?'单条-'+props.recordId.slice(0,8):props.fieldsOnly?'字段配置':
      props.query?.period ? props.item.fields[props.query.period.index].label+'-'+periodName.value : query?'筛选结果':'填报记录'
    const {data}=query ? await api.post<Blob>(path,query,{responseType:'blob'}) : await api.get<Blob>(path,{
      params:{fieldsOnly:!!props.fieldsOnly},responseType:'blob'
    })
    const url=URL.createObjectURL(data)
    const link=document.createElement('a')
    const name=(props.item.name+'-'+suffix).replace(/[\\/:*?"<>|]/g,'_')
    link.download=name+'.xlsx'
    link.href=url
    link.click()
    window.setTimeout(()=>URL.revokeObjectURL(url),30000)
  } catch {
    ElMessage.error('导出失败，请刷新页面检查模块状态或稍后重试')
  } finally {exporting.value=false}
}
</script>

<template>
  <el-button :link="fieldsOnly || !!recordId" :plain="!fieldsOnly && !recordId" type="success" :icon="Download" :loading="exporting"
    :title="recordId?'单独导出该条记录':fieldsOnly?'仅导出字段配置':query?'导出全部筛选结果':'导出全部可见记录及字段配置'" @click="download">
    {{recordId?'导出':periodName?'导出'+periodName:fieldsOnly?'导出字段':query?'导出筛选结果':'导出 Excel'}}
  </el-button>
</template>
