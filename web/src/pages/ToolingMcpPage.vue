<script setup>
import {computed,onActivated,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {IconDown} from '@arco-design/web-vue/es/icon'
import {api} from '../api'
import {useConsole} from '../console'
import {rowKey,useAssignments} from '../tooling'
import ToolingAssignments from '../components/ToolingAssignments.vue'
import ToolingTabs from '../components/ToolingTabs.vue'
const {run}=useConsole()
const saving=ref(false),mcpTab=ref('catalog'),mcpQuery=ref('')
const mcpCatalog=reactive({revision:0,mcps:[]})
const revealedSecrets=reactive({})
const collapsedMcps=reactive({})
const assignments=useAssignments('mcp',run,saving)
function blankMcp(){return {id:'mcp-'+Date.now(),displayName:'',transport:'stdio',command:'',args:[],url:'',headers:[],env:[],enabled:true}}
function isMcpCollapsed(mcp){return !!collapsedMcps[rowKey(mcp)]}
function toggleMcp(mcp){collapsedMcps[rowKey(mcp)]=!collapsedMcps[rowKey(mcp)]}
function addMcp(){const mcp=blankMcp();mcpCatalog.mcps.push(mcp);collapsedMcps[rowKey(mcp)]=false;mcpQuery.value=''}
function removeMcp(mcp){const index=mcpCatalog.mcps.indexOf(mcp);if(index>=0)mcpCatalog.mcps.splice(index,1);delete collapsedMcps[rowKey(mcp)]}
function addMcpArg(mcp){mcp.args.push('')}
function addMcpEnv(mcp){mcp.env.push({name:'',hasValue:false,value:''})}
function addMcpHeader(mcp){mcp.headers.push({name:'',hasValue:false,value:''})}
function mcpEndpoint(mcp){return mcp.transport==='stdio'?(mcp.command||'未填写命令'):(mcp.url||'未填写 URL')}
function mcpAccountLinks(mcp){return assignments.all.filter(row=>row.scopeType==='MEMBER'&&mcp.id in (row.mcp||{})).length}
function normalizeMcpCatalog(data){
  Object.assign(mcpCatalog,data)
  mcpCatalog.mcps.forEach(m=>{
    m.args=m.args||[]
    m.headers=(m.headers||[]).map(h=>({name:h.name,hasValue:!!h.hasValue,value:''}))
    m.env=(m.env||[]).map(e=>({name:e.name,hasValue:!!e.hasValue,value:''}))
    if(!(rowKey(m) in collapsedMcps))collapsedMcps[rowKey(m)]=true
  })
}
const visibleMcps=computed(()=>{
  const q=mcpQuery.value.trim().toLowerCase()
  if(!q)return mcpCatalog.mcps
  return mcpCatalog.mcps.filter(m=>[m.displayName,m.id,m.transport,m.command,m.url].some(v=>String(v||'').toLowerCase().includes(q)))
})
async function loadTooling(){
  Object.keys(revealedSecrets).forEach(k=>delete revealedSecrets[k])
  try{
    normalizeMcpCatalog(await run(()=>api('/admin/tooling/mcp')))
    await assignments.loadAll()
  }catch{}
}
// The form keeps the fields of the other transport while the admin switches back and forth;
// the server rejects them, so only the fields of the chosen transport are sent.
function mcpPayload(mcp){
  return mcp.transport==='stdio'
    ? {...mcp,url:'',headers:[]}
    : {...mcp,command:'',args:[]}
}
async function saveMcpCatalog(){
  saving.value=true
  try{
    normalizeMcpCatalog(await run(()=>api('/admin/tooling/mcp',{method:'PUT',body:JSON.stringify({expectedRevision:mcpCatalog.revision,mcps:mcpCatalog.mcps.map(mcpPayload)})})))
    Object.keys(revealedSecrets).forEach(k=>delete revealedSecrets[k])
    Message.success('MCP 目录已保存')
  }catch{}finally{saving.value=false}
}
async function revealToolingSecret(mcp,field,kind){
  const key=kind+':'+mcp.id+'/'+field.name
  if(revealedSecrets[key]){delete revealedSecrets[key];return}
  try{
    const path=kind==='env'
      ? '/admin/tooling/mcp/'+encodeURIComponent(mcp.id)+'/env/'+encodeURIComponent(field.name)+'/reveal'
      : '/admin/tooling/mcp/'+encodeURIComponent(mcp.id)+'/headers/'+encodeURIComponent(field.name)+'/reveal'
    const result=await run(()=>api(path,{method:'POST'}))
    revealedSecrets[key]=result.value
  }catch{}
}
function openMcpTab(tab){
  mcpTab.value=tab
  if(tab==='catalog')return
  assignments.reset()
  assignments.form.scopeType=tab==='departments'?'DEPARTMENT':'MEMBER'
}
function enter(){mcpTab.value='catalog';assignments.reset();loadTooling()}
onActivated(enter)
defineExpose({enter,reload:loadTooling})
</script>

<template>
<section class="content-panel model-panel">
<p class="muted tooling-lead">维护组织 MCP 目录，再按账号或部门决定谁能在桌面拿到这些工具。</p>
<ToolingTabs :model-value="mcpTab" @update:model-value="openMcpTab"/>
<template v-if="mcpTab==='catalog'">
<form class="model-form catalog-form" @submit.prevent="saveMcpCatalog">
<div class="catalog-toolbar">
  <div><h3>MCP 目录</h3><p class="muted">{{mcpCatalog.mcps.length}} 项，默认折叠。点开后再改连接参数和密钥。</p></div>
  <div class="catalog-toolbar-actions">
    <a-input-search v-model="mcpQuery" allow-clear placeholder="搜索名称、ID、命令或 URL" class="catalog-search"/>
    <a-button @click="addMcp">添加 MCP</a-button>
  </div>
</div>
<a-empty v-if="!mcpCatalog.mcps.length" description="尚未配置 MCP"/>
<a-empty v-else-if="!visibleMcps.length" description="没有匹配的 MCP"/>
<article v-for="mcp in visibleMcps" :key="rowKey(mcp)" class="provider-card" :class="{collapsed:isMcpCollapsed(mcp)}">
<div class="provider-heading catalog-card-head" @click="toggleMcp(mcp)">
  <div class="provider-title">
    <h3>{{mcp.displayName||'新 MCP'}}</h3>
    <span class="provider-status" :class="mcp.enabled?'on':'off'">{{mcp.enabled?'已启用':'未启用'}}</span>
    <span class="provider-status">{{mcp.transport}}</span>
  </div>
  <div class="provider-actions" @click.stop>
    <a-switch v-model="mcp.enabled" size="small" aria-label="启用此 MCP"/>
    <a-button size="mini" @click="toggleMcp(mcp)">{{isMcpCollapsed(mcp)?'展开':'折叠'}}<icon-down class="provider-toggle-icon" :class="{open:!isMcpCollapsed(mcp)}"/></a-button>
    <a-button size="mini" status="danger" @click="removeMcp(mcp)">移除</a-button>
  </div>
</div>
<div v-if="isMcpCollapsed(mcp)" class="catalog-summary" @click="toggleMcp(mcp)">
  <code>{{mcp.id||'未填写 ID'}}</code>
  <span>{{mcpEndpoint(mcp)}}</span>
  <span v-if="mcpAccountLinks(mcp)">{{mcpAccountLinks(mcp)}} 个账号单独指定</span>
</div>
<template v-else>
<div class="provider-grid">
  <div class="model-field"><span class="field-label">ID</span><a-input v-model="mcp.id" :max-length="64" placeholder="filesystem"/></div>
  <div class="model-field"><span class="field-label">显示名称</span><a-input v-model="mcp.displayName" placeholder="文件系统"/></div>
</div>
<small class="muted catalog-hint">小写字母开头，最多 64 位。修改 ID 后需重新填写已保存的 Header 和环境变量值。</small>
<div class="model-field"><span class="field-label">传输方式</span><a-radio-group v-model="mcp.transport" type="button"><a-radio value="stdio">stdio</a-radio><a-radio value="sse">sse</a-radio><a-radio value="http">http</a-radio></a-radio-group></div>
<template v-if="mcp.transport==='stdio'">
  <div class="model-field"><span class="field-label">命令</span><a-input v-model="mcp.command" placeholder="npx"/></div>
  <div class="model-field"><span class="field-label">参数</span><div v-for="(arg,argIndex) in mcp.args" :key="argIndex" class="catalog-inline-row"><a-input v-model="mcp.args[argIndex]" :placeholder="'参数 '+(argIndex+1)"/><a-button size="mini" status="danger" @click="mcp.args.splice(argIndex,1)">移除</a-button></div><a-button size="mini" @click="addMcpArg(mcp)">添加参数</a-button></div>
</template>
<template v-else>
  <div class="model-field"><span class="field-label">URL</span><a-input v-model="mcp.url" placeholder="https://mcp.example.com/sse"/></div>
  <div class="model-field"><span class="field-label">Headers</span>
    <div v-for="(header,headerIndex) in mcp.headers" :key="headerIndex" class="secret-block">
      <div class="secret-row"><a-input v-model="header.name" placeholder="Authorization"/><a-input-password v-model="header.value" :placeholder="header.hasValue?'已配置，留空保留':'Bearer …'"/><a-button v-if="header.hasValue" size="mini" @click="revealToolingSecret(mcp,header,'header')">{{revealedSecrets['header:'+mcp.id+'/'+header.name]?'隐藏':'查看'}}</a-button><a-button size="mini" status="danger" @click="mcp.headers.splice(headerIndex,1)">移除</a-button></div>
      <code v-if="revealedSecrets['header:'+mcp.id+'/'+header.name]" class="revealed-key">{{revealedSecrets['header:'+mcp.id+'/'+header.name]}}</code>
    </div>
    <a-button size="mini" @click="addMcpHeader(mcp)">添加 Header</a-button>
  </div>
</template>
<div class="model-field"><span class="field-label">环境变量</span>
  <div v-for="(env,envIndex) in mcp.env" :key="envIndex" class="secret-block">
    <div class="secret-row"><a-input v-model="env.name" placeholder="TOKEN"/><a-input-password v-model="env.value" :placeholder="env.hasValue?'已配置，留空保留':'输入值'"/><a-button v-if="env.hasValue" size="mini" @click="revealToolingSecret(mcp,env,'env')">{{revealedSecrets['env:'+mcp.id+'/'+env.name]?'隐藏':'查看'}}</a-button><a-button size="mini" status="danger" @click="mcp.env.splice(envIndex,1)">移除</a-button></div>
    <code v-if="revealedSecrets['env:'+mcp.id+'/'+env.name]" class="revealed-key">{{revealedSecrets['env:'+mcp.id+'/'+env.name]}}</code>
  </div>
  <a-button size="mini" @click="addMcpEnv(mcp)">添加环境变量</a-button>
</div>
</template>
</article>
<div class="model-actions catalog-save"><a-button type="primary" html-type="submit" :loading="saving">保存 MCP</a-button></div>
</form>
</template>
<ToolingAssignments v-else :assignments="assignments" :items="mcpCatalog.mcps" :saving="saving"/>
</section>
</template>
