<script setup>
import {computed,onActivated,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {IconDown} from '@arco-design/web-vue/es/icon'
import {api,download} from '../api'
import {useConsole} from '../console'
import {rowKey,useAssignments} from '../tooling'
import ToolingAssignments from '../components/ToolingAssignments.vue'
import ToolingTabs from '../components/ToolingTabs.vue'
const {run}=useConsole()
const saving=ref(false),pluginTab=ref('catalog'),pluginQuery=ref('')
const pluginCatalog=reactive({revision:0,plugins:[]})
const collapsedPlugins=reactive({})
const uploadInput=ref(null),replaceId=ref('')
const assignments=useAssignments('plugin',run,saving)
function isPluginCollapsed(plugin){return !!collapsedPlugins[rowKey(plugin)]}
function togglePlugin(plugin){collapsedPlugins[rowKey(plugin)]=!collapsedPlugins[rowKey(plugin)]}
function removePlugin(plugin){const index=pluginCatalog.plugins.indexOf(plugin);if(index>=0)pluginCatalog.plugins.splice(index,1);delete collapsedPlugins[rowKey(plugin)]}
function pluginAccountLinks(plugin){return assignments.all.filter(row=>row.scopeType==='MEMBER'&&plugin.id in (row.plugin||{})).length}
function sourceLabel(plugin){return plugin.source==='uploaded'?'上传包':'内置'}
function pluginSummary(plugin){
  const parts=[plugin.packageName||plugin.id||'未填写包名']
  if(plugin.version)parts.push(plugin.version)
  if(plugin.description)parts.push(plugin.description)
  return parts.join(' · ')
}
function normalizePluginCatalog(data){
  Object.assign(pluginCatalog,data)
  pluginCatalog.plugins=(pluginCatalog.plugins||[]).map(plugin=>({...plugin,description:plugin.description||''}))
  pluginCatalog.plugins.forEach(plugin=>{if(!(rowKey(plugin) in collapsedPlugins))collapsedPlugins[rowKey(plugin)]=true})
}
const visiblePlugins=computed(()=>{
  const q=pluginQuery.value.trim().toLowerCase()
  if(!q)return pluginCatalog.plugins
  return pluginCatalog.plugins.filter(plugin=>[plugin.displayName,plugin.id,plugin.packageName,plugin.description,plugin.version].some(v=>String(v||'').toLowerCase().includes(q)))
})
async function loadTooling(){
  try{
    normalizePluginCatalog(await run(()=>api('/admin/tooling/plugins')))
    await assignments.loadAll()
  }catch{}
}
function pluginPayload(plugin){
  const payload={id:plugin.id,displayName:plugin.displayName,description:plugin.description||'',source:plugin.source,packageName:plugin.packageName,version:plugin.version,enabled:!!plugin.enabled}
  if(plugin.source==='uploaded'&&plugin.sha256)payload.sha256=plugin.sha256
  return payload
}
async function savePluginCatalog(){
  saving.value=true
  try{
    normalizePluginCatalog(await run(()=>api('/admin/tooling/plugins',{method:'PUT',body:JSON.stringify({expectedRevision:pluginCatalog.revision,plugins:pluginCatalog.plugins.map(pluginPayload)})})))
    Message.success('插件目录已保存')
  }catch{}finally{saving.value=false}
}
function pickUpload(id=''){replaceId.value=id;uploadInput.value?.click()}
async function uploadPlugin(event){
  const file=event.target.files?.[0]
  event.target.value=''
  const pluginId=replaceId.value
  replaceId.value=''
  if(!file)return
  if(!/\.tgz$/i.test(file.name)){Message.error('请选择 .tgz 插件包');return}
  const body=new FormData()
  body.append('file',file)
  if(pluginId)body.append('id',pluginId)
  saving.value=true
  try{
    const result=await run(()=>api('/admin/tooling/plugins/upload',{method:'POST',body}))
    if(result&&Array.isArray(result.plugins))normalizePluginCatalog(result)
    else await loadTooling()
    Message.success(pluginId?'插件包已替换':'插件包已上传')
  }catch{}finally{saving.value=false}
}
async function downloadPlugin(plugin){
  try{
    await run(()=>download('/admin/tooling/plugins/'+encodeURIComponent(plugin.id)+'/archive',(plugin.packageName||plugin.id)+'.tgz'))
  }catch{}
}
function openPluginTab(tab){
  pluginTab.value=tab
  if(tab==='catalog')return
  assignments.reset()
  assignments.form.scopeType=tab==='departments'?'DEPARTMENT':'MEMBER'
}
function enter(){pluginTab.value='catalog';assignments.reset();loadTooling()}
onActivated(enter)
defineExpose({enter,reload:loadTooling})
</script>

<template>
<section class="content-panel model-panel">
<p class="muted tooling-lead">维护组织插件目录，再按账号或部门决定谁能在桌面拿到这些插件。</p>
<ToolingTabs :model-value="pluginTab" @update:model-value="openPluginTab"/>
<template v-if="pluginTab==='catalog'">
<form class="model-form catalog-form" @submit.prevent="savePluginCatalog">
<div class="catalog-toolbar">
  <div><h3>插件目录</h3><p class="muted">{{pluginCatalog.plugins.length}} 项，默认折叠。内置插件可改显示名、说明和默认启用；上传包可替换或移除。</p></div>
  <div class="catalog-toolbar-actions">
    <a-input-search v-model="pluginQuery" allow-clear placeholder="搜索名称、包名或说明" class="catalog-search"/>
    <a-button @click="pickUpload()">上传插件包</a-button>
    <input ref="uploadInput" class="plugin-upload-input" type="file" accept=".tgz,application/gzip" hidden @change="uploadPlugin"/>
  </div>
</div>
<a-empty v-if="!pluginCatalog.plugins.length" description="尚未配置插件"/>
<a-empty v-else-if="!visiblePlugins.length" description="没有匹配的插件"/>
<article v-for="plugin in visiblePlugins" :key="rowKey(plugin)" class="provider-card" :class="{collapsed:isPluginCollapsed(plugin)}">
<div class="provider-heading catalog-card-head" @click="togglePlugin(plugin)">
  <div class="provider-title">
    <h3>{{plugin.displayName||plugin.packageName||'新插件'}}</h3>
    <span class="provider-status" :class="plugin.enabled?'on':'off'">{{plugin.enabled?'已启用':'未启用'}}</span>
    <span class="provider-status">{{sourceLabel(plugin)}}</span>
  </div>
  <div class="provider-actions" @click.stop>
    <a-switch v-model="plugin.enabled" size="small" aria-label="启用此插件"/>
    <a-button size="mini" @click="togglePlugin(plugin)">{{isPluginCollapsed(plugin)?'展开':'折叠'}}<icon-down class="provider-toggle-icon" :class="{open:!isPluginCollapsed(plugin)}"/></a-button>
    <a-button v-if="plugin.source==='uploaded'" size="mini" status="danger" @click="removePlugin(plugin)">移除</a-button>
  </div>
</div>
<div v-if="isPluginCollapsed(plugin)" class="catalog-summary" @click="togglePlugin(plugin)">
  <code>{{plugin.id||'未填写 ID'}}</code>
  <span>{{pluginSummary(plugin)}}</span>
  <span v-if="pluginAccountLinks(plugin)">{{pluginAccountLinks(plugin)}} 个账号单独指定</span>
</div>
<template v-else>
<div class="provider-grid">
  <div class="model-field"><span class="field-label">包名</span><a-input :model-value="plugin.packageName||plugin.id" disabled/></div>
  <div class="model-field"><span class="field-label">显示名称</span><a-input v-model="plugin.displayName" placeholder="插件名称"/></div>
</div>
<small class="muted catalog-hint">包名与桌面插件对应，保存后保持不变。</small>
<div class="model-field"><span class="field-label">说明</span><a-textarea v-model="plugin.description" :auto-size="{minRows:3,maxRows:8}" placeholder="说明这个插件做什么"/></div>
<div class="provider-grid">
  <div class="model-field"><span class="field-label">版本</span><a-input :model-value="plugin.version||'—'" disabled/></div>
  <div v-if="plugin.source==='uploaded'" class="model-field"><span class="field-label">SHA-256</span><a-input :model-value="plugin.sha256||'—'" disabled/></div>
</div>
<div v-if="plugin.source==='uploaded'" class="catalog-plugin-actions">
  <a-button size="mini" @click="pickUpload(plugin.id)">替换包</a-button>
  <a-button size="mini" @click="downloadPlugin(plugin)">下载包</a-button>
</div>
</template>
</article>
<div class="model-actions catalog-save"><a-button type="primary" html-type="submit" :loading="saving">保存插件</a-button></div>
</form>
</template>
<ToolingAssignments v-else :assignments="assignments" :items="pluginCatalog.plugins" :saving="saving"/>
</section>
</template>
