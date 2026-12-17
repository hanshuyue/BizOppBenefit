<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { userApi } from '../api/user'
const props = defineProps<{ users: any[], username: string, allIndustries: string[], refresh: () => Promise<void>, clearSession: () => void, formatTime: (value: string) => string }>()
const roleUser=ref<any>(null), selectedRole=ref(''), roleHistoryUser=ref<any>(null), roleHistory=ref<any[]>([]), industryHistoryUser=ref<any>(null), industryHistory=ref<any[]>([]), enabledHistoryUser=ref<any>(null), enabledHistory=ref<any[]>([]), accountHistoryUser=ref<any>(null), accountHistory=ref<any[]>([])
const resetUser=ref<any>(null), resetPassword=ref(''), editUser=ref<any>(null), editIndustries=ref<string[]>([])
async function saveResetPassword(){try{await userApi.resetPassword(resetUser.value.id,resetPassword.value);const self=resetUser.value.username===props.username;resetUser.value=null;resetPassword.value='';if(self){props.clearSession();ElMessage.success('密码已修改，请重新登录')}else ElMessage.success('密码已重置')}catch{ElMessage.error('重置失败，请确认密码至少 8 位')}}
async function toggleUser(u:any){try{await userApi.setEnabled(u.id,!u.enabled);await props.refresh()}catch{ElMessage.error('操作失败，不能禁用当前账号')}}
const deletedUsers = ref<any[]>([])
const deletedDialog = ref(false)
const deletedLoading = ref(false)
const deletedError = ref(false)
const transferSource = ref<any>(null)
const transferTarget = ref<number>()
const transferLoading = ref(false)

async function openDeletedUsers() {
 deletedDialog.value = true
 deletedLoading.value = true
 deletedError.value = false
 try { deletedUsers.value = (await userApi.deletedUsers()).data }
 catch { deletedUsers.value = []; deletedError.value = true }
 finally { deletedLoading.value = false }
}

function openTransfer(user: any) {
 transferTarget.value = undefined
 transferSource.value = user
}

async function transferOwnership() {
 if (!transferSource.value || transferTarget.value === undefined || transferLoading.value) return
 transferLoading.value = true
 try {
  const { data } = await userApi.transferOwnership(transferSource.value.id, transferTarget.value)
  transferSource.value = null
  ElMessage.success(`已转交 ${data.opportunities} 条商机、${data.solutions} 条方案`)
  await props.refresh().catch(() => ElMessage.warning('转交已完成，列表刷新失败'))
 } catch (error: any) {
  ElMessage.error(error.response?.status === 409 ? '请核对接收账号状态和行业授权' : '转交结果未确认，请刷新后核对')
 } finally {
  transferLoading.value = false
 }
}

const deletingUserId = ref<number | null>(null)

async function deleteUser(user: { id: number; username: string; display_name: string }) {
 if (deletingUserId.value !== null || user.username === props.username) return
 deletingUserId.value = user.id
 try {
  try {
   await ElMessageBox.confirm(
    `删除「${user.display_name}」（${user.username}）？该账号将退出登录并从账号列表移除，已有业务记录会保留。`,
    '删除账号',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
   )
  } catch { return }

  try {
   await userApi.delete(user.id)
  } catch {
   ElMessage.error('删除未确认，请刷新列表核对后重试')
   return
  }

  try {
   await props.refresh()
   ElMessage.success('账号已删除')
  } catch {
   ElMessage.warning('账号已删除，列表刷新失败，请重新打开账号管理')
  }
 } finally {
  deletingUserId.value = null
 }
}

async function showAccountHistory(user:any){try{accountHistory.value=(await userApi.accountHistory(user.id)).data;accountHistoryUser.value=user}catch{ElMessage.error('读取账号操作记录失败')}}
async function confirmModuleRole(user:any){
  const {id,username,role}=user
  try{
    await ElMessageBox.confirm('确认「'+username+'」的身份为'+roleLabel(role)+'？确认后该账号将获得对应智能模块权限，可能包括查看、修改或导出其他人的记录。','确认模块角色',{type:'warning',confirmButtonText:'确认授权',cancelButtonText:'取消'})
  }catch{return}
  try{
    await userApi.confirmModuleRole(id,role)
    await props.refresh()
    ElMessage.success('模块角色已确认')
  }catch{ElMessage.error('确认失败，请刷新账号列表后重试')}
}
function roleLabel(value:string){return ({CLIENT:'客户经理',SUPPORT:'支撑经理',SUPERVISOR:'部门经理',ADMIN:'管理员'} as Record<string,string>)[value] || value}
function accountEventLabel(value:string){return ({MODULE_ROLE_CONFIRMED:'管理员确认模块角色',SELF_REGISTERED:'用户自行注册',ADMIN_CREATED:'管理员创建账号',PASSWORD_RESET:'管理员重置密码',ADMIN_DELETED:'管理员删除账号',OWNERSHIP_TRANSFERRED:'业务已转出',OWNERSHIP_RECEIVED:'业务已接收',USERNAME_CHANGED:'管理员账号更名'} as Record<string,string>)[value] || value}
async function showEnabledHistory(user:any){try{enabledHistory.value=(await userApi.enabledHistory(user.id)).data;enabledHistoryUser.value=user}catch{ElMessage.error('读取账号状态记录失败')}}
async function showIndustryHistory(user:any){try{industryHistory.value=(await userApi.industryHistory(user.id)).data;industryHistoryUser.value=user}catch{ElMessage.error('读取行业授权记录失败')}}
function showIndustries(value:string){try{return JSON.parse(value).join('、') || '无'}catch{return '记录格式异常'}}
async function showRoleHistory(user:any){try{roleHistory.value=(await userApi.roleHistory(user.id)).data;roleHistoryUser.value=user}catch{ElMessage.error('读取角色变更记录失败')}}
async function saveUserRole(){if(!roleUser.value)return;try{await userApi.updateRole(roleUser.value.id,selectedRole.value);roleUser.value=null;await props.refresh();ElMessage.success('角色已更新，相关账号需重新登录；请核对行业授权')}catch{ElMessage.error('角色更新失败，不能修改自己的管理员角色')}}
async function editUserIndustries(u:any){try{editUser.value=u;editIndustries.value=(await userApi.industries(u.id)).data}catch{ElMessage.error('读取授权失败')}}
async function saveIndustries(){try{await userApi.updateIndustries(editUser.value.id,editIndustries.value);editUser.value=null;ElMessage.success('行业授权已更新')}catch{ElMessage.error('更新失败，请至少选择一个行业')}}
</script>
<template>
<section><div class="bar"><h2>账号管理</h2><el-button size="small" @click="openDeletedUsers">查看已删除账号</el-button></div><el-table :data="users"><el-table-column prop="username" label="手机号" width="144" show-overflow-tooltip class-name="phone-cell"/><el-table-column prop="display_name" label="姓名" min-width="96"/><el-table-column label="角色" width="135"><template #default="scope">{{scope.row.role==='ADMIN' ? '管理员' : scope.row.role==='SUPERVISOR' ? '部门经理' : scope.row.role==='SUPPORT' ? '支撑经理' : '客户经理'}}<div v-if="scope.row.module_role_confirmed===false || scope.row.module_role_confirmed===0"><el-button link size="small" type="primary" @click="confirmModuleRole(scope.row)">确认模块角色</el-button></div></template></el-table-column><el-table-column label="状态" width="84"><template #default="scope"><el-tag :type="scope.row.enabled ? 'success' : 'info'" size="small" effect="light">{{scope.row.enabled?'启用':'停用'}}</el-tag></template></el-table-column><el-table-column label="操作" min-width="340"><template #default="scope"><div class="user-actions"><el-button size="small" v-if="['CLIENT','SUPPORT','SUPERVISOR'].includes(scope.row.role)" @click="editUserIndustries(scope.row)">行业授权</el-button><el-button size="small" @click="roleUser=scope.row; selectedRole=scope.row.role">修改角色</el-button><el-button size="small" @click="showRoleHistory(scope.row)">角色记录</el-button><el-button size="small" @click="showIndustryHistory(scope.row)">授权记录</el-button><el-button size="small" @click="showEnabledHistory(scope.row)">状态记录</el-button><el-button size="small" @click="showAccountHistory(scope.row)">账号记录</el-button><el-button size="small" @click="resetUser=scope.row; resetPassword=''">重置密码</el-button><el-button size="small" @click="toggleUser(scope.row)">{{scope.row.enabled?'停用':'启用'}}</el-button><el-button size="small" v-if="!scope.row.enabled" @click="openTransfer(scope.row)">转交业务</el-button><el-button size="small" v-if="scope.row.username !== username" type="danger" plain :disabled="deletingUserId !== null" :loading="deletingUserId === scope.row.id" @click="deleteUser(scope.row)">删除</el-button></div></template></el-table-column></el-table><div v-if="accountHistoryUser" class="reset-box"><h3>{{accountHistoryUser.username}} 的账号操作记录</h3><el-table :data="accountHistory" empty-text="暂无账号操作记录"><el-table-column prop="actor" label="操作人"/><el-table-column label="操作"><template #default="scope">{{accountEventLabel(scope.row.event_type)}}</template></el-table-column><el-table-column label="时间"><template #default="scope">{{formatTime(scope.row.created_at)}}</template></el-table-column></el-table><el-button @click="accountHistoryUser=null">关闭</el-button></div><div v-if="enabledHistoryUser" class="reset-box"><h3>{{enabledHistoryUser.username}} 的账号状态记录</h3><el-table :data="enabledHistory" empty-text="暂无状态变更记录"><el-table-column prop="actor" label="操作人"/><el-table-column label="原状态"><template #default="scope">{{scope.row.old_enabled ? "启用" : "停用"}}</template></el-table-column><el-table-column label="新状态"><template #default="scope">{{scope.row.new_enabled ? "启用" : "停用"}}</template></el-table-column><el-table-column label="时间"><template #default="scope">{{formatTime(scope.row.changed_at)}}</template></el-table-column></el-table><el-button @click="enabledHistoryUser=null">关闭</el-button></div><div v-if="industryHistoryUser" class="reset-box"><h3>{{industryHistoryUser.username}} 的行业授权记录</h3><el-table :data="industryHistory" empty-text="暂无授权变更记录"><el-table-column prop="actor" label="操作人"/><el-table-column label="原行业"><template #default="scope">{{showIndustries(scope.row.old_industries)}}</template></el-table-column><el-table-column label="新行业"><template #default="scope">{{showIndustries(scope.row.new_industries)}}</template></el-table-column><el-table-column label="时间"><template #default="scope">{{formatTime(scope.row.changed_at)}}</template></el-table-column></el-table><el-button @click="industryHistoryUser=null">关闭</el-button></div><div v-if="roleHistoryUser" class="reset-box"><h3>{{roleHistoryUser.username}} 的角色变更记录</h3><el-table :data="roleHistory" empty-text="暂无角色变更记录"><el-table-column prop="actor" label="操作人"/><el-table-column label="原角色"><template #default="scope">{{roleLabel(scope.row.old_role)}}</template></el-table-column><el-table-column label="新角色"><template #default="scope">{{roleLabel(scope.row.new_role)}}</template></el-table-column><el-table-column label="时间"><template #default="scope">{{formatTime(scope.row.changed_at)}}</template></el-table-column></el-table><el-button @click="roleHistoryUser=null">关闭</el-button></div><div v-if="roleUser" class="reset-box"><h3>修改 {{roleUser.username}} 的角色</h3><el-select v-model="selectedRole"><el-option label="客户经理" value="CLIENT"/><el-option label="支撑经理" value="SUPPORT"/><el-option label="部门经理" value="SUPERVISOR"/><el-option label="管理员" value="ADMIN"/></el-select><el-button type="primary" @click="saveUserRole">保存角色</el-button><el-button @click="roleUser=null">取消</el-button><p class="hint">修改后该账号需重新登录；非管理员需要配置行业才能修改对应行业的信息。</p></div><div v-if="resetUser" class="reset-box"><h3>重置 {{resetUser.username}} 的密码</h3><el-input v-model="resetPassword" type="password" autocomplete="new-password" placeholder="新密码，至少 8 位" show-password/><el-button type="primary" @click="saveResetPassword">确认重置</el-button><el-button @click="resetUser=null; resetPassword=''">取消</el-button></div><div v-if="editUser"><h3>修改 {{editUser.username}} 的行业授权</h3><el-select v-model="editIndustries" multiple><el-option v-for="i in allIndustries" :key="i" :label="i" :value="i"/></el-select><el-button @click="saveIndustries">保存授权</el-button></div></section>
<el-dialog v-model="deletedDialog" title="已删除账号" width="min(680px, 92vw)">
  <p v-if="deletedError" role="alert">已删除账号加载失败 <el-button link @click="openDeletedUsers">重试</el-button></p>
  <el-table v-else v-loading="deletedLoading" :data="deletedUsers" empty-text="暂无已删除账号">
    <el-table-column prop="username" label="手机号" width="144" show-overflow-tooltip class-name="phone-cell"/>
    <el-table-column prop="display_name" label="姓名"/>
    <el-table-column label="操作" width="120">
      <template #default="scope"><el-button size="small" link type="primary" @click="openTransfer(scope.row)">转交业务</el-button></template>
    </el-table-column>
  </el-table>
</el-dialog>
<el-dialog :model-value="!!transferSource" title="转交业务" width="min(480px, 92vw)"
  :close-on-click-modal="!transferLoading" :close-on-press-escape="!transferLoading"
  :show-close="!transferLoading" @close="transferSource=null">
  <p>将 {{transferSource?.display_name}} 名下的现有商机和方案转交给接收人。接收人须具备相关行业授权。</p>
  <el-select v-model="transferTarget" filterable placeholder="选择接收人" :disabled="transferLoading">
    <el-option v-for="user in users.filter(user=>user.enabled)" :key="user.id" :value="user.id" :label="user.display_name + '（' + user.username + '）'"/>
  </el-select>
  <template #footer>
    <el-button :disabled="transferLoading" @click="transferSource=null">取消</el-button>
    <el-button type="primary" :loading="transferLoading" :disabled="transferTarget === undefined" @click="transferOwnership">确认转交</el-button>
  </template>
</el-dialog>
</template>

<style scoped>
:deep(.phone-cell .cell){white-space:nowrap;word-break:normal;font-variant-numeric:tabular-nums}
.user-actions { display: flex; flex-wrap: wrap; gap: 6px; }
.user-actions :deep(.el-button + .el-button) { margin-left: 0; }
</style>
