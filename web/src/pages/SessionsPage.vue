<script setup>
import {onActivated,onDeactivated,ref} from 'vue'
import {api} from '../api'
import {useConsole} from '../console'
const {run}=useConsole()
const sessions=ref([]),sessionOffset=ref(0),sessionDetail=ref(null),sessionMessages=ref([]),sessionMore=ref(false),sessionNext=ref(0),sessionSearch=ref('')
let detailSeq=0
function discardDetail(){detailSeq++;sessionDetail.value=null;sessionMessages.value=[]}
function sessionQuery(){const q=new URLSearchParams({offset:String(sessionOffset.value)});const text=sessionSearch.value.trim();if(text)q.set('q',text);return q.toString()}
async function loadSessions(){try{sessions.value=await run(()=>api('/admin/sessions?'+sessionQuery()))}catch{}}
function searchSessions(){sessionOffset.value=0;discardDetail();loadSessions()}
function resetSessionSearch(){sessionSearch.value='';searchSessions()}
async function viewSession(record,more=false){const seq=++detailSeq;try{const result=await run(()=>api('/admin/sessions/'+encodeURIComponent(record.memberId)+'/'+encodeURIComponent(record.sessionId)+'?offset='+(more?sessionNext.value:0)));if(seq!==detailSeq)return;sessionDetail.value=record;sessionMessages.value=more?[...sessionMessages.value,...result.messages]:result.messages;sessionNext.value=result.nextOffset;sessionMore.value=result.hasMore}catch{}}
function messageText(content){if(typeof content==='string')return content;if(Array.isArray(content))return content.map(part=>part.type==='text'?part.text:part.type==='image'?'[图片]':part.type==='file'?'[附件]':'').filter(Boolean).join('\n');return ''}
function escapeHtml(text){return String(text).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;')}
function escapeRegExp(text){return String(text).replace(/[.*+?^${}()|[\]\\]/g,'\\$&')}
function highlightMessageText(content){
  const text=messageText(content)
  if(!text)return escapeHtml('[非文本内容]')
  const q=sessionSearch.value.trim()
  if(!q)return escapeHtml(text)
  const re=new RegExp(escapeRegExp(q),'gi')
  let out='',last=0,match
  while((match=re.exec(text))!==null){
    out+=escapeHtml(text.slice(last,match.index))
    out+=`<mark class="session-hit">${escapeHtml(match[0])}</mark>`
    last=match.index+match[0].length
    if(match[0].length===0){re.lastIndex+=1;if(re.lastIndex>text.length)break}
  }
  return out+escapeHtml(text.slice(last))
}
// Opening the page starts again from the newest sessions; the search text is kept.
function enter(){discardDetail();sessionOffset.value=0;loadSessions()}
onActivated(enter)
// The drawer is rendered outside the page, so a kept-alive page has to close it itself.
onDeactivated(discardDetail)
defineExpose({enter,reload:loadSessions})
</script>

<template>
<section class="content-panel"><h2>会话查阅</h2><p class="muted">管理员可只读查看本组织成员的聊天正文，查看会记入操作记录。</p><div class="table-toolbar session-search"><a-input-search v-model="sessionSearch" allow-clear placeholder="搜索成员或正文内容" @search="searchSessions" @press-enter="searchSessions"/><a-button @click="resetSessionSearch">重置</a-button></div><a-table :data="sessions" :pagination="false" :bordered="false"><template #columns><a-table-column title="成员" data-index="memberName"/><a-table-column title="会话 ID" data-index="sessionId" ellipsis/><a-table-column title="创建时间"><template #cell="{record}">{{new Date(record.createdAt).toLocaleString()}}</template></a-table-column><a-table-column title="操作"><template #cell="{record}"><a-button type="text" @click="viewSession(record)">查看正文</a-button></template></a-table-column></template></a-table><a-space><a-button :disabled="sessionOffset===0" @click="sessionOffset-=50;loadSessions()">上一页</a-button><a-button :disabled="sessions.length&lt;50" @click="sessionOffset+=50;loadSessions()">下一页</a-button></a-space></section>
<a-drawer :visible="!!sessionDetail" title="会话正文" :width="720" :footer="false" @cancel="discardDetail"><p class="muted">{{sessionDetail?.memberName}} · 只读查看<span v-if="sessionSearch.trim()"> · 已高亮「{{sessionSearch.trim()}}」</span></p><a-empty v-if="!sessionMessages.length" description="当前记录没有聊天正文"/><article v-for="message in sessionMessages" :key="message.seq" class="session-message"><strong>{{message.role==='user'?'用户':'助手'}}</strong><small class="muted"> · {{new Date(message.time).toLocaleString()}}</small><pre class="session-body" v-html="highlightMessageText(message.content)"></pre></article><a-button v-if="sessionMore" @click="viewSession(sessionDetail,true)">加载更多</a-button></a-drawer>
</template>
