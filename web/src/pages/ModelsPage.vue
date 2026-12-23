<script setup>
import {onActivated,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {IconDown} from '@arco-design/web-vue/es/icon'
import {api} from '../api'
import {useConsole} from '../console'
import {rowKey} from '../tooling'
const {run}=useConsole()
const saving=ref(false)
const providerConfig=reactive({revision:0,providers:[]});
const gateway=reactive({hasAccessKey:false}),gatewayKey=ref('');
const collapsedProviders=reactive({});
function isProviderCollapsed(provider){return !!collapsedProviders[rowKey(provider)]}
function toggleProvider(provider){collapsedProviders[rowKey(provider)]=!collapsedProviders[rowKey(provider)]}
function removeProvider(index){const provider=providerConfig.providers[index];providerConfig.providers.splice(index,1);if(provider)delete collapsedProviders[rowKey(provider)]}
function addProvider(){const provider={id:'provider-'+Date.now(),displayName:'',baseUrl:'',protocol:'openai-completions',enabled:false,hasKey:false,apiKey:'',models:[]};providerConfig.providers.push(provider);collapsedProviders[rowKey(provider)]=false}
function addModel(provider){provider.models.push({id:'',displayName:'',contextWindow:null,maxOutputTokens:null,images:false})}
async function loadModels(){Object.keys(revealedKeys).forEach(k=>delete revealedKeys[k]);try{Object.assign(providerConfig,await run(()=>api('/admin/model-providers')));providerConfig.providers.forEach(p=>{p.apiKey='';if(!(rowKey(p) in collapsedProviders))collapsedProviders[rowKey(p)]=true});Object.assign(gateway,await api('/admin/model-gateway'));gatewayKey.value=''}catch{}}
async function saveModels(){Object.keys(revealedKeys).forEach(k=>delete revealedKeys[k]);saving.value=true;try{if(!gateway.hasAccessKey&&!gatewayKey.value){Message.error('请设置至少 32 位的内部访问 Key');return;}Object.assign(providerConfig,await run(()=>api('/admin/model-providers',{method:'PUT',body:JSON.stringify({expectedRevision:providerConfig.revision,providers:providerConfig.providers,accessKey:gatewayKey.value})})));providerConfig.providers.forEach(p=>p.apiKey='');gatewayKey.value='';Object.assign(gateway,await api('/admin/model-gateway'));Message.success('接口和成员访问配置已保存')}catch{}finally{saving.value=false}}
const revealedKeys=reactive({});
async function revealKey(provider){const id=provider?.id||'__internal';if(revealedKeys[id]){delete revealedKeys[id];return;}try{const result=await run(()=>api(provider?'/admin/model-providers/'+encodeURIComponent(provider.id)+'/reveal-key':'/admin/model-gateway/reveal-key',{method:'POST'}));revealedKeys[id]=result.key}catch{}}
onActivated(loadModels)
defineExpose({enter:loadModels,reload:loadModels})
</script>

<template>
<section class="content-panel model-panel">
<div class="provider-heading"><div><h2>模型服务</h2><p class="muted">管理公司模型接口。成员通过 DSH 官方「自定义模型 API」连接内部接口。</p></div><a-button @click="addProvider">添加接口</a-button></div>
<form class="model-form" @submit.prevent="saveModels">
<a-empty v-if="!providerConfig.providers.length" description="尚未配置模型接口，点击添加接口开始"/>
<article v-for="(provider,index) in providerConfig.providers" :key="rowKey(provider)" class="provider-card" :class="{collapsed:isProviderCollapsed(provider)}">
<div class="provider-heading">
  <div class="provider-title">
    <h3>{{provider.displayName||'新模型接口'}}</h3>
    <span class="provider-status" :class="provider.enabled?'on':'off'">{{provider.enabled?'已启用':'未启用'}}</span>
  </div>
  <div class="provider-actions">
    <a-switch v-model="provider.enabled" size="small" aria-label="启用此接口"/>
    <a-button size="mini" @click="toggleProvider(provider)">{{isProviderCollapsed(provider)?'展开':'折叠'}}<icon-down class="provider-toggle-icon" :class="{open:!isProviderCollapsed(provider)}"/></a-button>
    <a-button size="mini" status="danger" @click="removeProvider(index)">移除</a-button>
  </div>
</div>
<template v-if="isProviderCollapsed(provider)">
<div class="provider-summary">
  <div class="model-field"><span class="field-label">显示名称</span><a-input v-model="provider.displayName" aria-label="显示名称" placeholder="公司 DeepSeek"/></div>
  <div class="model-field"><span class="field-label">上游 API 地址</span><a-input v-model="provider.baseUrl" aria-label="上游 API 地址" placeholder="http://10.0.0.1:6005/v1 或 https://api.deepseek.com"/></div>
</div>
</template>
<template v-else>
<div class="provider-grid"><div class="model-field"><span class="field-label">接口 ID</span><a-input v-model="provider.id" :disabled="provider.hasKey" aria-label="接口 ID" placeholder="company-deepseek"/><small class="muted">小写字母开头，支持数字、短横线和下划线。</small></div><div class="model-field"><span class="field-label">显示名称</span><a-input v-model="provider.displayName" aria-label="显示名称" placeholder="公司 DeepSeek"/></div></div>
<div class="model-field"><span class="field-label">上游 API 地址</span><a-input v-model="provider.baseUrl" aria-label="上游 API 地址" placeholder="http://10.0.0.1:6005/v1 或 https://api.deepseek.com"/><small class="muted">允许 http/https；内网现场可用 http。</small></div>
<div class="model-field"><span class="field-label">供应商 API Key</span><a-input-password v-model="provider.apiKey" aria-label="供应商 API Key" :placeholder="provider.hasKey?'已配置，留空保留原密钥':'输入供应商 API Key'" autocomplete="new-password"/><div v-if="provider.hasKey"><a-button size="small" @click="revealKey(provider)">{{revealedKeys[provider.id]?'隐藏已保存 Key':'查看已保存 Key'}}</a-button><code v-if="revealedKeys[provider.id]" class="revealed-key">{{revealedKeys[provider.id]}}</code></div></div>
<div class="model-field"><span class="field-label">API 协议</span><a-radio-group v-model="provider.protocol" type="button" aria-label="API 协议"><a-radio value="openai-completions">OpenAI Chat Completions</a-radio><a-radio value="anthropic-messages">Anthropic Messages</a-radio></a-radio-group><small class="muted">选择上游支持的协议；成员配置该模型时选择同一协议。</small></div>
<div class="provider-heading"><h4>模型目录</h4><a-button size="small" @click="addModel(provider)">添加模型</a-button></div>
<p v-if="!provider.models.length" class="muted">启用接口前，请添加至少一个模型。</p>
<div v-for="(model,modelIndex) in provider.models" :key="modelIndex" class="model-catalog-row">
<div class="provider-grid"><div class="model-field"><span class="field-label">模型 ID</span><a-input v-model="model.id" aria-label="模型 ID" placeholder="deepseek-flash"/></div><div class="model-field"><span class="field-label">模型名称</span><a-input v-model="model.displayName" aria-label="模型名称" placeholder="DeepSeek Flash"/></div><div class="model-field"><span class="field-label">上下文窗口（可选）</span><a-input-number v-model="model.contextWindow" :min="1" :max="100000000" aria-label="上下文窗口" placeholder="例如 256000"/></div><div class="model-field"><span class="field-label">最大输出 token（可选）</span><a-input-number v-model="model.maxOutputTokens" :min="1" :max="100000000" aria-label="最大输出 token" placeholder="例如 32000"/></div></div>
<div class="provider-heading"><a-checkbox v-model="model.images">支持图片输入</a-checkbox><a-button type="text" status="danger" @click="provider.models.splice(modelIndex,1)">移除模型</a-button></div></div>
<small class="muted">已启用接口的模型 ID 不可重复；目录参数用于描述模型能力。</small>
</template>
</article>
<div class="model-section"><h3>成员访问</h3><p class="muted">供应商密钥只在服务器使用。内部 Key 供成员调用，不能登录管理后台。</p><div class="model-field"><span class="field-label">内部访问 Key</span><a-input-password v-model="gatewayKey" aria-label="内部访问 Key" :placeholder="gateway.hasAccessKey?'已配置，留空保留内部 Key':'设置至少 32 位的内部访问 Key'" autocomplete="new-password"/><div v-if="gateway.hasAccessKey"><a-button size="small" @click="revealKey()">{{revealedKeys.__internal?'隐藏已保存 Key':'查看已保存 Key'}}</a-button><code v-if="revealedKeys.__internal" class="revealed-key">{{revealedKeys.__internal}}</code></div><small class="muted">更换后旧 Key 立即失效。</small></div><div class="model-endpoint"><span>内部 API 路径</span><code>/api/model-gateway/v1</code></div><small class="muted">在此路径前加服务器对成员开放的地址。成员可获取模型目录，再选择相应接口协议。</small></div>
<div class="model-actions"><a-button type="primary" html-type="submit" :loading="saving">保存配置</a-button></div>
</form></section>
</template>
