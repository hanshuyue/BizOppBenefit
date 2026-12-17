<script setup lang="ts">
import { ref } from 'vue'
import { ElPopover } from 'element-plus'
import { CopyDocument, Delete, EditPen, MoreFilled, Tickets } from '@element-plus/icons-vue'
import ModuleExport from './ModuleExport.vue'
import type { CustomModule } from '../api/modules'
export type ModuleAction='edit'|'permissions'|'copy'|'move'|'archive'|'open'
defineProps<{item:CustomModule,busy:boolean}>()
const emit=defineEmits<{action:[key:ModuleAction]}>()
const popover=ref<InstanceType<typeof ElPopover>>()
function run(key:ModuleAction){
  popover.value?.hide()
  emit('action',key)
}
</script>
<template>
  <div class="row-tools">
    <el-button link type="primary" :icon="EditPen" :disabled="busy" @click="run('edit')">编辑表单</el-button>
    <el-button link :disabled="busy" @click="run('permissions')">角色权限</el-button>
    <el-button link :disabled="busy" @click="run('move')">改名 / 移动</el-button>
    <ElPopover ref="popover" trigger="click" placement="bottom-end" :width="162" :show-arrow="false" :disabled="busy" :popper-style="{padding:'6px',borderRadius:'12px'}">
      <template #reference>
        <button type="button" class="more" :disabled="busy" :aria-label="item.menuLabel+' 更多操作'" title="更多操作（填报、复制、导出、删除）"><MoreFilled/></button>
      </template>
      <div class="commands">
        <el-button link :icon="Tickets" :disabled="!item.enabled" @click="run('open')">新增填报</el-button>
        <el-button link :icon="CopyDocument" @click="run('copy')">复制模块</el-button>
        <ModuleExport :item="item" fields-only/>
        <el-button link type="danger" :icon="Delete" @click="run('archive')">删除二级标题</el-button>
      </div>
    </ElPopover>
  </div>
</template>
<style scoped>
.row-tools{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.row-tools .el-button,.commands .el-button{margin:0!important;font-size:13px}
.more{border:0;display:grid;place-items:center;width:30px;height:30px;cursor:pointer;border-radius:7px;color:#52657d;background:transparent}
.more svg{width:17px}
.commands{display:grid;gap:2px}
.commands .el-button{justify-content:flex-start;padding:10px 12px;border-radius:7px}
.commands .el-button:hover,.more:hover{background:#eef4ff}
.commands .el-button:last-child{border-top:1px solid #eef1f6}
</style>
