<script setup lang="ts">
import { computed, type Component } from 'vue'

import { useSidebarExpansion } from './useSidebarExpansion'
import { ArrowRight, EditPen, Tickets } from '@element-plus/icons-vue'
import type { CustomModule } from '../api/modules'

const props=defineProps<{ name:string, label:string, icon?:Component, badge?:number, current:boolean, direct?:string, items?:CustomModule[], activePage?:string, revealId?:string }>()
const emit=defineEmits<{open:[page:string]}>()
const activeModule = computed(()=>props.items?.find(item=>
  props.activePage==='module-'+item.id || props.activePage==='directory-'+item.id
)?.id)
const highlighted = computed(()=>props.current || !!activeModule.value)
const targetModule=computed(()=>activeModule.value ?? props.items?.find(item=>item.id===props.revealId)?.id)
const { expanded, openedModules, toggleModule }=useSidebarExpansion(targetModule)
</script>

<template>
  <div class="menu-section">
    <button type="button" class="section-toggle" :class="{current:highlighted}"
      :aria-label="label" :title="label" :aria-expanded="direct?undefined:expanded" :aria-current="direct && current?'page':undefined"
      :aria-controls="direct?undefined:'menu-'+name" @click="direct?emit('open',direct):expanded=!expanded">
      <i class="menu-mark" aria-hidden="true">
        <component v-if="icon" :is="icon"/>
        <template v-else>{{badge}}</template>
      </i>
      <span class="section-label">{{label}}</span>
      <svg class="section-chevron" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path d="M6 4l4 4-4 4" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>
      </svg>
    </button>
    <div v-if="!direct" class="fold" :inert="!expanded" :class="{expanded}">
    <div :id="'menu-'+name" class="section-links">
      <div class="link-list">
        <slot/>
        <div v-for="item in items" :key="item.id" class="module-branch">
          <button type="button" class="subnav module-heading" :class="{selected:activeModule===item.id}"
            :aria-expanded="openedModules.has(item.id)" :aria-controls="'actions-'+item.id"
            :title="item.menuLabel" @click="toggleModule(item.id)">
            <span>{{item.menuLabel}}</span>
            <ArrowRight class="section-chevron" aria-hidden="true"/>
          </button>
          <div class="fold" :class="{expanded:openedModules.has(item.id)}" :inert="!openedModules.has(item.id)">
            <div class="section-links" :id="'actions-'+item.id" role="group" :aria-label="item.menuLabel">
              <div class="module-links">
                <button v-if="item.access?.submit!==false" type="button" class="subnav module-action" :class="{active:activePage==='module-'+item.id}"
                  :aria-current="activePage==='module-'+item.id?'page':undefined"
                  :title="item.menuLabel+' · 新增填报'" @click="emit('open','module-'+item.id)">
                  <EditPen aria-hidden="true"/><span>新增填报</span>
                </button>
                <button v-if="item.access?.scope!=='none'" type="button" class="subnav module-action" :class="{active:activePage==='directory-'+item.id}"
                  :aria-current="activePage==='directory-'+item.id?'page':undefined"
                  :title="item.menuLabel+' · 记录目录'" @click="emit('open','directory-'+item.id)">
                  <Tickets aria-hidden="true"/><span>记录目录</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
    </div>
  </div>
</template>

<style scoped>
.menu-section{margin:2px 0}
.menu-section .section-toggle{display:flex;align-items:center;width:100%;color:var(--nav-heading);font-weight:600;font-size:15px;padding:10px 12px;gap:10px;border-radius:10px;background:transparent;transition:background .18s ease,color .18s ease}
.menu-section .section-toggle:hover{color:var(--nav-accent);background:var(--nav-hover)}
.section-toggle .section-label{flex:1;min-width:0;margin:0;text-align:center;overflow-wrap:anywhere;line-height:1.35}
.menu-section .section-toggle[aria-expanded=true]{color:var(--nav-heading);font-weight:600;background:var(--nav-expanded)}
.menu-section .section-toggle.current{color:var(--nav-accent);background:var(--nav-selected)}
.menu-mark{display:grid;place-items:center;width:17px;height:17px;flex:none;font:600 12px system-ui;color:var(--nav-icon);transition:color .18s ease}
.menu-mark svg{width:17px;height:17px}
.section-toggle:hover .menu-mark,.section-toggle.current .menu-mark,.section-toggle[aria-expanded=true] .menu-mark{color:var(--nav-accent)}
.section-chevron{width:17px;height:17px;flex:none;color:var(--nav-muted);transition:transform .2s ease,color .2s ease}
.section-toggle:hover .section-chevron{color:var(--nav-accent)}
[aria-expanded=true] > .section-chevron{transform:rotate(90deg);color:var(--nav-muted)}
.fold{display:grid;grid-template-rows:0fr;visibility:hidden;transition:grid-template-rows .2s ease,visibility .2s ease}
.fold.expanded{grid-template-rows:1fr;visibility:visible}
.section-links{min-height:0;overflow:hidden}
.link-list{display:flex;flex-direction:column;gap:2px;margin:4px 0 6px 21px;padding-left:10px;border-left:1px solid var(--nav-rail)}
.section-links :deep(button.subnav){position:relative;display:flex;align-items:center;width:100%;min-height:36px;padding:8px 12px;text-align:left;color:var(--nav-text);background:transparent;line-height:1.4;border-radius:8px;transition:background .16s ease,color .16s ease}
.section-links :deep(button.subnav span){margin:0;font-size:14px;overflow-wrap:anywhere}
.section-links :deep(button.subnav:hover){color:var(--nav-accent);background:var(--nav-hover)}
.section-links :deep(button.subnav.active){background:var(--nav-selected);color:var(--nav-accent);font-weight:600}
.section-links :deep(button.subnav.active)::before{content:'';position:absolute;left:-12px;top:7px;bottom:7px;width:3px;border-radius:3px;background:var(--nav-indicator)}
.section-links button.module-heading{justify-content:space-between;gap:6px}
.section-links button.module-heading.selected,.section-links button.module-heading[aria-expanded=true]{color:var(--nav-accent);font-weight:600}
.module-heading .section-chevron{width:13px;height:13px}
.module-links{display:grid;gap:2px;margin:3px 0 6px 16px;border-left:1px solid var(--nav-rail);padding-left:8px}
.section-links button.module-action{min-height:34px;padding:7px 9px}
.section-links button.module-action.active::before{left:-10px}
.section-links button.module-action span{font-size:14px}
.module-action svg{width:15px;height:15px;flex:none;margin-right:8px}
.menu-section :deep(button:focus-visible){outline:2px solid var(--nav-indicator);outline-offset:-2px}
@media(max-width:700px){
  .menu-section .section-toggle{justify-content:center;padding:12px 0;gap:3px}
  .module-action svg{display:none}
  .module-links{margin:2px 0 6px;padding:2px 0;border:0;background:var(--nav-expanded);border-radius:7px}
  .section-links button.module-heading{flex-direction:column;gap:2px}
  .section-links button.module-action{padding:7px 1px}
  .section-links button.module-action span{font-size:12px}
  .section-chevron{width:12px;height:12px}
  .link-list{margin:2px 0 4px;padding-left:0;border-left:0}
  .section-links :deep(button.subnav){justify-content:center;padding:7px 2px;text-align:center;line-height:16px}
  .section-links :deep(button.subnav.active)::before{display:none}
  .section-links :deep(button.subnav span){display:block;font-size:12px}
}
@media(prefers-reduced-motion:reduce){.fold,.menu-mark,.section-chevron,.section-links :deep(button.subnav){transition:none}}
</style>
