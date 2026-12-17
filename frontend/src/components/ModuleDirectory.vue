<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowLeft, ArrowRight, Document, EditPen, Search } from '@element-plus/icons-vue'
import type { CustomModule } from '../api/modules'
import CustomModules from './CustomModules.vue'

const props = defineProps<{modules:CustomModule[], selected?:CustomModule, admin:boolean}>()
const emit = defineEmits<{navigate:[page:string]}>()
const keyword = ref('')
const groups = computed(()=>{
  const map = new Map<string,CustomModule[]>()
  const query = keyword.value.trim().toLowerCase()
  for (const item of props.modules) {
    const terms = [item.name,item.menuGroup,item.menuLabel,...item.fields.map(f=>f.label)]
    if (query && !terms.some(term=>term.toLowerCase().includes(query))) continue
    const list = map.get(item.menuGroup) ?? []
    list.push(item)
    map.set(item.menuGroup,list)
  }
  return [...map].map(([name,items])=>({name,items}))
})
</script>

<template>
  <div class="directory">
    <template v-if="selected">
      <div class="toolbar">
        <el-button link type="primary" :icon="ArrowLeft" @click="emit('navigate','directory')">全部目录</el-button>
        <el-select :model-value="selected.id" filterable aria-label="切换模块" popper-class="module-options"
          @change="(id:string)=>emit('navigate','directory-'+id)">
          <el-option v-for="item in modules" :key="item.id" :value="item.id" :label="item.menuGroup+' / '+item.menuLabel"/>
        </el-select>
        <el-button v-if="selected.access?.submit!==false" type="primary" :icon="EditPen" @click="emit('navigate','module-'+selected.id)">去填报</el-button>
      </div>
      <CustomModules :key="selected.id+'-'+selected.revision+'-'+JSON.stringify(selected.access)" :module="selected" :admin="admin"/>
    </template>
    <template v-else>
      <div class="toolbar">
        <div>
          <h2>填报目录 <small>{{modules.length}} 个模块</small></h2>
          <p>{{admin?'可查看和导出全部填报记录':'各模块的数据范围和操作由角色权限决定'}}</p>
        </div>
        <el-input v-if="modules.length" v-model="keyword" :prefix-icon="Search" clearable
          aria-label="搜索目录" placeholder="搜索模块、菜单或字段"/>
      </div>
      <div v-if="!modules.length" class="empty">
        <h3>暂无已发布的模块</h3>
        <p>{{admin?'在智能模块管理中创建或启用模块后，目录会自动显示。':'管理员发布模块后，目录会自动显示。'}}</p>
        <el-button v-if="admin" type="primary" @click="emit('navigate','module-builder')">智能模块管理</el-button>
      </div>
      <div v-else-if="!groups.length" class="empty">
        没有匹配的目录 <el-button link type="primary" @click="keyword=''">清空搜索</el-button>
      </div>
      <div v-for="group in groups" :key="group.name" class="group">
        <h3>{{group.name}}</h3>
        <div class="entries">
          <button v-for="item in group.items" :key="item.id" type="button" @click="emit('navigate','directory-'+item.id)">
            <Document class="sheet" aria-hidden="true"/>
            <span><strong>{{item.menuLabel}}</strong>
              <small>{{item.name!==item.menuLabel?item.name+' · ':''}}{{item.fields.length}} 个字段{{admin && item.recordCount!=null?' · '+item.recordCount+' 条记录':''}}</small>
            </span>
            <ArrowRight class="arrow" aria-hidden="true"/>
          </button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.directory{color:var(--text-main);overflow-wrap:anywhere}
.toolbar{display:flex;align-items:center;gap:14px;flex-wrap:wrap;justify-content:space-between;border-bottom:1px solid var(--border);padding-bottom:18px}
.toolbar .el-input,.toolbar .el-select{width:min(100%,320px)}
h2,h3,p{margin:0}
h3{font-size:15px;margin:20px 0 12px}
small,p{color:var(--text-sub);font-size:13px;font-weight:400}
h2 small{margin-left:6px}
p{margin-top:6px}
.entries{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,270px),1fr));gap:12px}
.entries button{display:flex;align-items:center;gap:12px;padding:16px;background:#fff;border:1px solid var(--border);border-radius:12px;cursor:pointer;color:inherit;font:inherit;text-align:left;transition:border-color .18s,background .18s}
.entries button:hover,.entries button:focus-visible{background:#f7faff;border-color:#93bafa}
.sheet{width:20px;height:20px;flex:none;padding:10px;background:#edf4ff;color:var(--brand);border-radius:10px}
.arrow{width:15px;height:15px;flex:none;color:#7790ad;margin-left:auto}
.entries strong{display:block;font-size:15px;margin-bottom:5px}
.empty{text-align:center;padding:36px 0;color:var(--text-sub)}
.empty p{margin-bottom:18px}
@media(max-width:700px){.toolbar .el-select{order:3;width:100%}}
</style>
