<script setup lang="ts">
import { ChatDotRound } from '@element-plus/icons-vue'
import { ref, nextTick, watch, onMounted, onBeforeUnmount } from 'vue'
import { api } from '../api/client'
const open=ref(false), question=ref(''), busy=ref(false), errorMessage=ref(''), settingsNotice=ref('')
const mode=ref<'chat'|'followup'|'completeness'|'industry'>('chat')
const draft=ref<{id:number,text:string}|null>(null)
const historyVerified=ref(false)
function selectMode(value:typeof mode.value){mode.value=value; question.value=value==='industry'?'行业分析':''; errorMessage.value=''}
let settingsVersion=0
function openAssistant(){open.value=true;messages.value=[];historyVerified.value=false;void loadHistory()}
function settingsUpdated(){ settingsVersion++; errorMessage.value=''; settingsNotice.value='模型设置已更新，下次发送将使用新设置。' }
let refreshTimer: ReturnType<typeof setInterval> | undefined
function refreshVisibleHistory(){ if(open.value && !busy.value && !historyBusy.value) void loadHistory() }
onMounted(() => { window.addEventListener('model-settings-updated',settingsUpdated); window.addEventListener('focus',refreshVisibleHistory); refreshTimer=setInterval(refreshVisibleHistory,5000) })
onBeforeUnmount(() => { window.removeEventListener('model-settings-updated',settingsUpdated); window.removeEventListener('focus',refreshVisibleHistory); if(refreshTimer)clearInterval(refreshTimer) })
const messages=ref<{role:string,text:string,id?:number,editable?:boolean}[]>([])
const messageList=ref<HTMLElement | null>(null)
const historyBusy=ref(false)
let historyRequest=0
async function loadHistory(){
 const request=++historyRequest; historyBusy.value=true
 try{const rows=(await api.get('/assistant/history')).data; if(request===historyRequest){messages.value=rows.flatMap((row:any)=>[{role:'user',text:row.question,id:row.id},{role:'assistant',text:row.answer,id:row.id,editable:!row.hidden && String(row.question).startsWith('商机跟进摘要：')}]);if(draft.value && !rows.some((row:any)=>row.id===draft.value?.id && !row.hidden))draft.value=null;historyVerified.value=true}}
 catch{if(request===historyRequest){messages.value=[];historyVerified.value=false;errorMessage.value='问答记录加载失败，请稍后重试。'}}
 finally{if(request===historyRequest)historyBusy.value=false}
}
async function saveDraft(){
 if(!draft.value || busy.value || historyBusy.value || !draft.value.text.trim())return
 const current=draft.value;historyBusy.value=true
 try{await api.put(`/assistant/history/${current.id}`,{answer:current.text});draft.value=null;settingsNotice.value='跟进摘要已保存。';await loadHistory()}
 catch(e:any){if(e.response?.status===403 || e.response?.status===404)draft.value=null;errorMessage.value=e.response?.status===403?'当前无权修改该记录。':'保存失败，请稍后重试。'}
 finally{historyBusy.value=false}
}
async function clearHistory(){
 if(busy.value || historyBusy.value || !messages.value.length || !window.confirm('确定清空当前账号的全部问答记录吗？'))return
 historyBusy.value=true
 try{await api.delete('/assistant/history');messages.value=[];draft.value=null;errorMessage.value='';settingsNotice.value='问答记录已清空。'}
 catch{errorMessage.value='清空失败，请稍后重试。'}
 finally{historyBusy.value=false}
}
watch([open, () => messages.value.length, busy], async () => { await nextTick(); if (messageList.value) messageList.value.scrollTop=messageList.value.scrollHeight })
async function ask(){
 const q=question.value.trim(); if(!q||busy.value)return
 const requestVersion=settingsVersion
 busy.value=true; errorMessage.value=''; settingsNotice.value=''
 try{
  const data=(await api.post('/assistant',{question:q,mode:mode.value})).data
  if(requestVersion!==settingsVersion){settingsNotice.value='模型设置已更新；此条回复使用更新前的设置。'}
  messages.value.push({role:'user',text:q,id:data.id},{role:'assistant',text:data.reply,id:data.id,editable:mode.value==='followup'}); if(mode.value==='followup'){draft.value={id:data.id,text:data.reply};historyVerified.value=true}
  if(question.value.trim()===q)question.value=''
 }catch(e:any){
  if(requestVersion!==settingsVersion){settingsNotice.value='模型设置已更新，请重新发送问题。';return}
  const status=e.response?.status
  errorMessage.value=status===503?'模型服务未配置或暂不可用，请联系管理员检查设置。':status===502?'模型服务连接失败，请检查模型配置和网络。':status===401?'登录已过期，请重新登录。':status===404?'未找到可查看的商机，请输入完整商机编号。':'查询失败，请检查模型配置与网络后重试。'
 }finally{busy.value=false}
}
</script>
<template>
<div class="assistant">
  <button v-if="!open" class="assistant-toggle" type="button" aria-label="打开智能问答客服" @click="openAssistant"><span class="assistant-icon" aria-hidden="true"><ChatDotRound/></span><span>智能问答客服</span></button>
  <div v-if="open" class="assistant-panel" role="dialog" aria-label="智能问答客服">
    <header><div class="assistant-heading"><span class="assistant-icon" aria-hidden="true"><ChatDotRound/></span><strong>智能问答客服</strong></div><div class="header-actions"><button type="button" :disabled="busy || historyBusy || !messages.length" @click="clearHistory">清空记录</button><button type="button" class="close-button" aria-label="关闭智能问答客服" @click="open=false">×</button></div></header>
    <div class="assistant-modes" aria-label="助手功能"><button v-for="item in [{id:'chat',label:'智能问答'},{id:'followup',label:'跟进摘要'},{id:'completeness',label:'资料检查'},{id:'industry',label:'行业分析'}]" :key="item.id" type="button" :class="{active:mode===item.id}" :disabled="busy" @click="selectMode(item.id as typeof mode)">{{item.label}}</button></div><p class="assistant-hint">{{mode==='chat'?'输入完整编号或名称查询。':mode==='industry'?'汇总当前账号可查看的商机，金额按万元统计。':'请输入完整商机编号。'}} 跟进摘要和智能问答会将匹配信息发送给已配置的模型服务。</p>
    <div ref="messageList" class="messages" role="log" aria-live="polite"><p v-if="historyBusy">正在加载问答记录…</p><p v-else-if="!messages.length">例如：查询商机编号 ABC-001 的进展</p><div v-for="(m,i) in messages" :key="i" :class="['chat-message', m.role==='user' ? 'chat-message-user' : 'chat-message-reply']"><strong>{{m.role==='user'?'我':'智能问答客服'}}</strong><p>{{m.text}}</p><button v-if="m.editable" type="button" class="edit-draft" @click="draft={id:m.id!,text:m.text}">编辑摘要</button></div><p v-if="busy">正在查询…</p></div>
    <div v-if="draft && historyVerified" class="draft"><label>跟进摘要（可编辑并保存）<textarea v-model="draft.text" rows="4" /></label><button type="button" :disabled="historyBusy || busy || !draft.text.trim()" @click="saveDraft">保存修改</button><button type="button" @click="draft=null">收起</button></div>
    <div v-if="errorMessage || settingsNotice" :class="['assistant-status', {error: !!errorMessage}]" role="status">{{errorMessage || settingsNotice}}</div>
    <form @submit.prevent="ask"><textarea v-model="question" maxlength="1000" :placeholder="mode==='industry'?'点击发送生成行业分析':mode==='chat'?'输入编号和问题':'输入完整商机编号'" rows="3"></textarea><button :disabled="busy || historyBusy || !question.trim()">发送</button></form>
  </div>
</div>
</template>
<style scoped>
.assistant{position:fixed;right:24px;bottom:20px;z-index:1000}
.assistant-toggle,.assistant form button{background:linear-gradient(135deg,#2563eb,#1d4ed8);color:white;border:0;border-radius:999px;padding:10px 18px;cursor:pointer;transition:transform .16s ease,box-shadow .16s ease}
.assistant-toggle{display:flex;align-items:center;gap:8px;box-shadow:0 8px 24px rgba(37,99,235,.32);font-weight:600;font-size:13.5px}
.assistant-toggle:hover{transform:translateY(-2px);box-shadow:0 12px 28px rgba(37,99,235,.4)}
.assistant-icon svg{width:17px;height:17px}.assistant-icon{display:grid;place-items:center;width:24px;height:24px;flex:none;border-radius:50%;background:rgba(255,255,255,.22);color:white;font-size:14px}
.assistant-panel{width:min(420px,calc(100vw - 40px));height:min(640px,calc(100dvh - 48px));background:white;border:1px solid #e2e8f0;border-radius:16px;box-shadow:0 20px 50px rgba(15,23,42,.18);display:flex;flex-direction:column;overflow:hidden}
.assistant header{display:flex;align-items:center;justify-content:space-between;padding:14px 16px;background:linear-gradient(135deg,#0f172a,#1e293b);color:white}
.assistant-heading,.header-actions{display:flex;align-items:center;gap:10px}
.assistant header button{background:none;border:0;color:#cbd5e1;cursor:pointer;padding:4px;font-size:12.5px}
.assistant header button:hover{color:#fff}
.assistant header .close-button{font-size:22px;line-height:1}
.assistant-hint{font-size:12px;color:#64748b;padding:6px 14px 4px;margin:0;line-height:1.5}
.messages{overflow:auto;min-width:0;min-height:0;flex:1;padding:12px 14px;background:#f8fafc;font-size:13px;display:flex;flex-direction:column;gap:8px}
.chat-message{box-sizing:border-box;max-width:88%;min-width:0;flex:none;padding:10px 12px;margin:0;background:white;border:1px solid #e5eaf2;border-radius:12px;overflow-wrap:anywhere;align-self:flex-start}
.chat-message-reply{border-top-left-radius:3px;box-shadow:0 2px 6px rgba(15,23,42,.04)}
.chat-message-user{background:var(--brand,#2563eb);border-color:transparent;align-self:flex-end;border-top-right-radius:3px}
.chat-message-user strong{display:none}
.chat-message.chat-message-user p{color:white;margin:0}
.chat-message strong{font-size:11.5px;color:#64748b}
.chat-message p{white-space:pre-wrap;line-height:1.6;margin:4px 0 0;color:#0f172a}
.assistant-modes{display:flex;gap:6px;padding:10px 14px 4px;flex-wrap:wrap}
.assistant-modes button{border:1px solid #e2e8f0;background:#fff;color:#475569;border-radius:999px;padding:5px 11px;cursor:pointer;font-size:12px;font-weight:500;transition:all .15s}
.assistant-modes button.active{background:#eff6ff;color:#2563eb;border-color:#93c5fd;font-weight:600}
.draft{flex:none;padding:10px 14px;background:#f8fbff;border-top:1px solid #e5eaf2;font-size:12px}
.draft label{display:block;color:#334155;font-weight:600}
.draft textarea{display:block;box-sizing:border-box;width:100%;margin-top:6px;border:1px solid #cbd5e1;border-radius:8px;padding:8px}
.edit-draft{border:0;background:none;color:#2563eb;cursor:pointer;padding:4px 0 0;font-size:12px}
.draft button{border:0;background:none;color:#2563eb;cursor:pointer;margin-right:10px;padding:6px 0}
.assistant-status{flex:none;margin:0 14px 8px;padding:8px 10px;border-radius:8px;background:#eff6ff;color:#1d4ed8;font-size:12px;line-height:1.5;overflow-wrap:anywhere}
.assistant-status.error{background:#fef2f2;color:#b91c1c}
.assistant form{display:flex;flex:none;gap:8px;padding:12px 14px;border-top:1px solid #e5eaf2;background:#fff}
.assistant form button{border-radius:10px;padding:0 16px;font-weight:600;font-size:13px}
.assistant textarea{flex:1;resize:none;border:1px solid #cbd5e1;border-radius:10px;padding:8px 10px;min-width:0;font-family:inherit;font-size:13px}
.assistant textarea:focus{outline:none;border-color:#2563eb}
.assistant-toggle:focus-visible{outline:3px solid #93c5fd;outline-offset:3px}
@media(max-width:700px){
  .assistant{right:12px;bottom:14px}
  .assistant-toggle{padding:10px;gap:0}
  .assistant-toggle span:last-child{display:none}
  .assistant-panel{box-sizing:border-box;width:min(420px,calc(100vw - 24px));height:min(640px,calc(100dvh - 28px))}
  .assistant header{padding:12px}
  .assistant-heading,.header-actions{gap:5px;font-size:14px}
}
</style>
