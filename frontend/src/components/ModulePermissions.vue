<script setup lang="ts">
import type { ModuleAccess,ModulePermissions } from '../api/modules'
const policy=defineModel<ModulePermissions>({required:true})
const roles={support:'支撑经理',client:'客户经理'}
function changeScope(rule:ModuleAccess,scope:ModuleAccess['scope']){
  rule.scope=scope
  if(scope==='none'){
    rule.editOwn=false
    rule.exportRecords=false
  }
}
</script>
<template>
  <div class="permissions">
    <p>管理员可管理全部菜单、模块和记录。部门经理可查看、修改和导出全部记录，不能创建模块或新增填报。</p>
    <div class="matrix">
      <table>
        <thead><tr><th>业务角色</th><th>新增填报</th><th>记录目录</th><th>修改记录</th><th>导出</th></tr></thead>
        <tbody>
          <tr class="fixed"><th scope="row">管理员<small>固定权限</small></th><td>允许</td><td>全部记录</td><td>全部记录</td><td>全部</td></tr>
          <tr class="fixed"><th scope="row">部门经理<small>固定权限</small></th><td>不允许</td><td>全部记录</td><td>全部记录</td><td>全部</td></tr>
          <tr v-for="(name,key) in roles" :key="key">
            <th scope="row">{{name}}<small v-if="policy[key].scope==='none'">{{policy[key].submit?'仅填报':'不可见'}}</small></th>
            <td><el-switch v-model="policy[key].submit" :aria-label="name+'新增填报'"/></td>
            <td>
              <el-select :model-value="policy[key].scope" :aria-label="name+'记录范围'" popper-class="module-options"
                @change="changeScope(policy[key],$event)">
                <el-option label="不开放" value="none"/><el-option label="本人记录" value="own"/><el-option label="全部记录" value="all"/>
              </el-select>
            </td>
            <td><el-switch v-model="policy[key].editOwn" :disabled="policy[key].scope==='none'" :aria-label="name+'修改本人记录'"/><small v-if="policy[key].editOwn">仅本人</small></td>
            <td><el-switch v-model="policy[key].exportRecords" :disabled="policy[key].scope==='none'" :aria-label="name+'导出记录'"/></td>
          </tr>
        </tbody>
      </table>
    </div>
    <p>支撑经理和客户经理仅能修改本人记录，同时关闭新增填报和记录目录可隐藏模块。单条和批量导出均受记录范围限制。</p>
    <p class="warning">全部记录包含本模块所有人的历史填报，跨行业、跨部门。请核对授权范围。</p>
    <p>自注册账号确认角色前最多查看本人记录。管理员可在「系统管理 › 账号管理」确认模块角色。</p>
  </div>
</template>
<style scoped>
.permissions{font-size:13px;color:#536780;line-height:1.65}
.fixed{background:#f8faff}.fixed td{font-size:13px}.matrix{overflow:auto;border:1px solid #dce6f2;border-radius:12px}
table{width:100%;min-width:520px;border-collapse:collapse;text-align:center;background:#fff}
th,td{padding:11px 6px;color:#274363}
thead th{background:#f2f6fc;font-size:13px}
tbody tr{border-top:1px solid #eaf0f8}
small{display:block;font-weight:400;color:#64748b}
.el-select{width:126px}
.warning{background:#fff7e7;color:#854506;border-radius:8px;padding:8px 12px}
</style>
