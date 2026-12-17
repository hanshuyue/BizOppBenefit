<script setup lang="ts">
import { computed, nextTick, ref, shallowRef } from 'vue'
import { ArrowUp, ArrowDown, Calendar, Cellphone, CircleCheck, Delete, Document, EditPen, Finished, Grid, Lock, Message, Plus, Rank, Select, Star, User, View } from '@element-plus/icons-vue'
import { isChoice, cleanOptions, type Field } from '../api/modules'
import { kinds, limit, place, type Kind, type Source } from './fieldLayout'
import ModuleWidget from './ModuleWidget.vue'

const fields=defineModel<Field[]>({required:true})
const props=defineProps<{locked:number,name:string}>()
const icons={text:EditPen,memo:Document,number:Grid,date:Calendar,person:User,select:Select,radio:CircleCheck,multi:Finished,rating:Star,phone:Cellphone,email:Message}
const dragging=shallowRef<Source>()
const gap=ref(-1)
const canvas=ref<HTMLElement>(), preview=ref<HTMLElement>()
let sequence=0
const ids=new WeakMap<Field,number>()
function id(field:Field){
  if(!ids.has(field)) ids.set(field,++sequence)
  return ids.get(field)!
}
const active=ref<number>()
const samples=ref<Record<number,string>>({})
const full=computed(()=>fields.value.length>=limit)
function focusField(f:Field){
  active.value=id(f)
  preview.value?.querySelector('[data-field="'+id(f)+'"]')?.scrollIntoView({block:'nearest'})
}
function insert(source:Source,position=fields.value.length){
  const index=place(fields.value,source,position,props.locked)
  if(index===undefined) return
  const f=fields.value[index]
  nextTick(()=>{
    focusField(f)
    const row=canvas.value?.querySelector('[data-field="'+id(f)+'"]')
    row?.scrollIntoView({block:'nearest'})
    if('kind' in source) row?.querySelector('input')?.select()
  })
}
function start(event:DragEvent,source:Source){
  if(!event.dataTransfer) return
  dragging.value=source
  event.dataTransfer.effectAllowed='kind' in source?'copy':'move'
  event.dataTransfer.setData('application/x-module-field','field')
}
function over(event:DragEvent){
  if(!dragging.value || !canvas.value) return
  event.preventDefault()
  if(event.dataTransfer) event.dataTransfer.dropEffect='kind' in dragging.value?'copy':'move'
  const rows=Array.from(canvas.value.querySelectorAll('.field-card'))
  const index=rows.findIndex(row=>{
    const rect=row.getBoundingClientRect()
    return event.clientY<rect.top+rect.height/2
  })
  gap.value=Math.max(props.locked,index<0?rows.length:index)
}
function stop(){dragging.value=undefined;gap.value=-1}
function drop(event:DragEvent){
  over(event)
  if(dragging.value && gap.value>=0) insert(dragging.value,gap.value)
  stop()
}
function changeType(f:Field,type:Kind){
  if(f.label===kinds[f.type]) f.label=kinds[type]
  f.type=type
  if(isChoice(f) && !f.options?.length) f.options=['选项一','选项二']
  delete samples.value[id(f)]
}
function remove(i:number){
  if(i<props.locked) return
  delete samples.value[id(fields.value[i])]
  fields.value.splice(i,1)
}
</script>

<template>
  <div class="designer" @dragend="stop">
    <div class="library panel">
      <header>组件库</header>
      <div class="hint">点击添加或拖至中间</div>
      <div class="tools">
        <button v-for="(label,type) in kinds" :key="type" type="button" :disabled="full" :draggable="!full"
          :aria-label="'添加'+label" @click="insert({kind:type})" @dragstart="start($event,{kind:type})">
          <component :is="icons[type]"/>{{label}}
        </button>
      </div>
    </div>
    <div class="panel layout">
      <header>字段配置 <span>{{fields.length}} / {{limit}}</span></header>
      <div v-if="locked || full" class="notice">{{full?'已达到 30 个字段上限。':''}}{{locked?'原字段已有记录，名称、类型和顺序已锁定，可追加新字段。':''}}</div>
      <div ref="canvas" class="canvas" :class="{dragging:!!dragging}" @dragover="over" @drop.prevent="drop"
        @dragleave="!canvas?.contains($event.relatedTarget as Node) && (gap=-1)">
        <div v-for="(f,i) in fields" :key="id(f)" :data-field="id(f)" class="field-card"
          :class="{active:active===id(f),before:gap===i}" @focusin="focusField(f)" @click="focusField(f)">
          <div class="top">
            <span class="handle" :draggable="i>=locked" :title="i<locked?'历史字段':'拖动排序'" @dragstart="start($event,{index:i})">
              <Lock v-if="i<locked"/><Rank v-else/>
            </span>
            <b>{{String(i+1).padStart(2,'0')}}</b>
            <el-checkbox v-model="f.required" size="small" :aria-label="f.label+'必填'">必填</el-checkbox>
            <button type="button" title="上移" :disabled="i<=locked" @click="insert({index:i},i-1)"><ArrowUp/></button>
            <button type="button" title="下移" :disabled="i<locked || i===fields.length-1" @click="insert({index:i},i+2)"><ArrowDown/></button>
            <button type="button" title="删除字段" :disabled="i<locked" @click.stop="remove(i)"><Delete/></button>
          </div>
          <div class="inputs">
            <el-input v-model="f.label" :disabled="i<locked" maxlength="40" placeholder="字段名称" :aria-label="'字段名称'+(i+1)"/>
            <el-select :model-value="f.type" popper-class="module-options" :disabled="i<locked" aria-label="控件类型" @change="changeType(f,$event)">
              <el-option v-for="(label,key) in kinds" :key="key" :value="key" :label="label"/>
            </el-select>
          </div>
          <div v-if="isChoice(f)" class="options">
            <el-input type="textarea" :rows="3" :aria-label="f.label+'选项'" :model-value="f.options?.join('\n')" placeholder="每行一个选项"
              @update:model-value="(v:string)=>{f.options=v.split('\n');delete samples[id(f)]}"/>
            每行一个选项，最多 30 项，每项最多 40 字。{{i<locked?'请保留已有选项。':''}}
          </div>
        </div>
        <div class="drop-zone" :class="{before:gap===fields.length,empty:!fields.length}">
          <Plus/>{{full?'拖动字段调整顺序':fields.length?'拖到这里追加字段':'从左侧拖入组件，开始设计表单'}}
        </div>
      </div>
    </div>
    <div class="panel preview">
      <header><View/>实时预览 <el-button link type="primary" @click="samples={}">清空试填</el-button></header>
      <div class="sheet" ref="preview">
        <strong>{{name.trim() || '未命名表单'}}</strong>
        <div class="hint">可直接试填，预览数据不会保存</div>
        <el-form label-position="top" @submit.prevent>
          <el-form-item v-for="(f,i) in fields" :key="id(f)" :data-field="id(f)" :class="{selected:active===id(f)}"
            :label="f.label || '字段 '+(i+1)" :required="f.required">
            <el-date-picker v-if="f.type==='date'" v-model="samples[id(f)]" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" style="width:100%"/>
            <el-select v-else-if="f.type==='person'" v-model="samples[id(f)]" clearable filterable placeholder="选择示例人员">
              <el-option label="示例人员一" value="1"/><el-option label="示例人员二" value="2"/>
            </el-select>
            <ModuleWidget v-else :key="f.type" v-model="samples[id(f)]" :field="{...f,options:[...new Set(cleanOptions(f))]}"/>
          </el-form-item>
        </el-form>
        <div v-if="!fields.length" class="blank">添加字段后，表单将在此显示</div>
        <el-button v-else type="primary" disabled>提交记录</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.designer{display:grid;grid-template-columns:205px minmax(336px,1.15fr) minmax(286px,1fr);gap:14px;height:min(59vh,650px);min-height:310px;color:#203a5c}
.panel{min-width:0;border:1px solid #dfe7f2;border-radius:14px;display:flex;flex-direction:column;overflow:hidden;background:white}
header{display:flex;align-items:center;gap:7px;min-height:48px;padding:0 16px;font-weight:600;border-bottom:1px solid #eaf0f7;flex:none}
header span,.hint,.notice,.options,.blank,.drop-zone{font-size:12px;line-height:1.65;color:#627791;font-weight:400}
header span,header .el-button{margin-left:auto}
.designer svg{width:16px;height:16px;flex:none}
.library,.sheet,.canvas{overflow:auto;scrollbar-width:thin}
.library .hint{padding:12px 12px 0}
.tools{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;padding:12px}
.designer button:not(.el-button){font:inherit;border:0;color:inherit;cursor:pointer}
.tools button{display:grid;justify-items:center;gap:6px;padding:11px 0;background:#f5f8fd;border-radius:9px;font-size:13px!important;cursor:grab!important}
.tools svg,header svg{color:#2966cf;width:18px!important;height:18px!important}
.tools button:not(:disabled):hover,.top button:not(:disabled):hover{background:#e5efff;color:#1255bd;box-shadow:inset 0 0 0 1px #afccff}
.designer button:disabled{opacity:.45;cursor:not-allowed!important}
.layout{background:#f5f8fc}
.layout header{background:white}
.notice{padding:8px 14px;background:#fff6e1;color:#825017}
.canvas{padding:12px;flex:1}
.canvas.dragging{background:#eaf2ff}
.field-card,.drop-zone{position:relative;border-radius:10px;background:white;border:1px solid #dce5f0;padding:10px 12px}
.field-card{margin-bottom:12px;box-shadow:0 2px 4px #233f6806}
.field-card.active{border-color:#79aaf6;box-shadow:0 0 0 2px #d8e8ff}
.before:before{position:absolute;content:'';height:3px;top:-8px;left:0;right:0;background:#2563eb;border-radius:5px}
.top,.handle,.top button,.drop-zone{display:flex;align-items:center;justify-content:center;gap:6px}
.top{margin-bottom:7px;color:#59708d}
.top b{margin-right:auto;font-size:12px}
.handle[draggable=true]{cursor:grab}
.top button{padding:4px;background:none;border-radius:6px}
.top .el-checkbox{margin-right:8px}
.inputs{display:grid;grid-template-columns:minmax(0,1fr) 122px;gap:9px}
.options{margin-top:8px}
.drop-zone{border:1px dashed #a9c2e2;padding:18px 8px;color:#426797}
.drop-zone.empty{height:75%;flex-direction:column;gap:12px}
.sheet{padding:18px}
.sheet strong{font-size:17px}
.sheet .hint{margin:5px 0 16px}
.sheet .el-form-item{padding:6px 8px;margin:0 -8px 6px;border-radius:8px}
.sheet .selected{background:#eff6ff}
.sheet :deep(.el-form-item__label){height:auto;line-height:1.5}
.blank{text-align:center;padding:40px 0}
@media(max-width:980px){.designer{grid-template-columns:1fr 1fr;grid-template-rows:auto minmax(0,1fr);height:62vh}.library{grid-column:1/-1}.library header,.library .hint{display:none}.tools{display:flex;overflow:auto;padding:8px}.tools button{min-width:76px;padding:7px 0}.inputs{grid-template-columns:1fr}}
@media(max-width:700px){.designer{display:flex;flex-direction:column;height:auto}.library{flex:none}.canvas,.sheet{max-height:46vh;flex:auto}.panel{flex-shrink:0}.top{gap:3px}.drop-zone.empty{height:auto}}
</style>
