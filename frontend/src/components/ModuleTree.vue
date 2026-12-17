<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import ModuleActions, { type ModuleAction } from './ModuleActions.vue'
import { ArrowRight, Folder, Plus, Document, EditPen, Delete } from '@element-plus/icons-vue'
import type { CustomModule } from '../api/modules'
const props=defineProps<{titles:string[], owned:string[], items:CustomModule[],busy:boolean, matches?:CustomModule[], query?:string, filtered?:boolean}>()
const emit=defineEmits<{
  add:[title:string],rename:[title:string],remove:[title:string],
  action:[key:ModuleAction,item:CustomModule]
}>()
const normalCollapsed=ref(new Set<string>())
const searchCollapsed=ref(new Set<string>())
const collapsed=computed(()=>props.filtered?searchCollapsed.value:normalCollapsed.value)
watch(()=>props.query,()=>searchCollapsed.value.clear())
const branches=computed(()=>props.titles.map(title=>{
  const rows=props.items.filter(m=>m.menuGroup===title)
  return {title,owned:props.owned.includes(title),items:(props.matches??rows).filter(m=>!m.archived && m.menuGroup===title),
    canRemove:!rows.some(m=>!m.archived),archived:rows.filter(m=>m.archived).length}
}).filter(g=>!props.filtered || g.items.length || (props.query && g.canRemove && g.title.toLowerCase().includes(props.query.toLowerCase()))))
function toggle(title:string){
  if(collapsed.value.has(title)) collapsed.value.delete(title)
  else collapsed.value.add(title)
}
</script>
<template>
  <div class="tree">
    <div v-if="!branches.length" class="empty-state" role="status">
      <Folder/>
      <strong>{{filtered?'没有匹配的模块':'创建第一个菜单分组'}}</strong>
      <span>{{filtered?'请调整搜索条件或重置筛选。':'先新增一级标题，再为它添加二级标题和填报表单。'}}</span>
    </div>
    <section v-for="g in branches" :key="g.title" class="branch">
      <div class="branch-head">
        <button type="button" class="title" :aria-expanded="!collapsed.has(g.title)" @click="toggle(g.title)">
          <ArrowRight class="arrow"/><Folder/>{{g.title}}<small>{{g.items.length}}</small>
        </button>
        <el-button type="primary" link :icon="Plus" :disabled="busy" @click="collapsed.delete(g.title);emit('add',g.title)">新增二级标题</el-button>
        <template v-if="g.owned">
          <el-button link :icon="EditPen" title="修改一级标题" :aria-label="'修改一级标题 '+g.title" :disabled="busy" @click="emit('rename',g.title)">改名</el-button>
          <el-button link :icon="Delete" :aria-label="'删除一级标题 '+g.title" :title="g.canRemove?'删除空分组':'请先移出全部模块或将其放入回收站'" :disabled="busy || !g.canRemove" @click="emit('remove',g.title)">删除</el-button>
        </template>
      </div>
      <div v-show="!collapsed.has(g.title)">
        <div v-for="item in g.items" :key="item.id" class="leaf">
          <span class="doc"><Document/></span>
          <div class="caption">
            <div><strong>{{item.menuLabel}}</strong><span class="status" :class="{live:item.enabled}">{{item.enabled?'已发布':'已停用'}}</span></div>
            <small>{{item.name!==item.menuLabel?item.name+' · ':''}}{{item.fields.length}} 个字段　{{item.recordCount??0}} 条记录{{item.creator?'　·　'+item.creator+' 创建':''}}</small>
          </div>
          <ModuleActions :item="item" :busy="busy" @action="emit('action',$event,item)"/>
        </div>
        <div v-if="!g.items.length" class="empty">暂无自定义二级标题</div>
        <div v-if="g.archived" class="empty">回收站内还有 {{g.archived}} 个模块，恢复时会自动补回原分组。</div>
      </div>
    </section>
  </div>
</template>
<style scoped>
.tree{border:1px solid #dee6f0;border-radius:12px;overflow:hidden}
.branch+.branch{border-top:1px solid #dee6f0}
.branch-head,.leaf{display:flex;align-items:center;flex-wrap:wrap;gap:12px;padding:10px 18px}
.branch-head{background:#f5f8fd;min-height:30px}
.title,.caption{flex:1 1 160px;min-width:0}
.title{display:flex;align-items:center;gap:9px;font:inherit;font-weight:600;color:#1e385e;text-align:left;border:0;background:none;cursor:pointer;padding:4px 0;overflow-wrap:anywhere}
.title svg,.doc svg{width:18px;flex:none;color:#3875c9}
.title .arrow{width:12px;transition:transform .2s;color:#556883}
.title[aria-expanded=true] .arrow{transform:rotate(90deg)}
.title small{color:#526987;background:#e6edf7;border-radius:6px;font-size:12px;padding:2px 7px}
.caption{display:grid;gap:5px}
.caption>div{display:flex;align-items:center;flex-wrap:wrap;gap:9px}
.caption small,.empty,.empty-state{color:#61738b;font-size:13px;line-height:1.55}
.leaf,.empty{margin-left:24px;border-left:1px solid #dce5f1;padding:14px 18px 14px 23px;position:relative}
.leaf:before{content:'';position:absolute;left:0;top:50%;width:15px;border-bottom:1px solid #dce5f1}
.leaf+.leaf{border-top:1px solid #eef2f8}
.leaf:hover{background:#f9fbff}
.doc{display:grid;place-items:center;width:34px;height:36px;background:#edf4ff;border-radius:9px}
.status{display:inline-flex;align-items:center;gap:5px;font-size:12px;color:#64748b}
.status:before{content:'';width:6px;height:6px;border-radius:50%;background:currentColor}
.status.live{color:#12825f}
.branch-head .el-button{margin:0;font-size:13px}
.empty-state{display:grid;justify-items:center;gap:8px;padding:48px 15px;text-align:center}
.empty-state svg{width:40px;color:#6996df}.empty-state strong{font-size:16px;color:#213d60}
@media(max-width:760px){.leaf,.branch-head{padding:12px;gap:8px}.leaf{margin-left:12px}.doc,.leaf:before{display:none}.caption{flex-basis:100%}}
</style>
