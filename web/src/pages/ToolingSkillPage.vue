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
const saving=ref(false),skillTab=ref('catalog'),skillQuery=ref('')
const skillCatalog=reactive({revision:0,skills:[]})
const collapsedSkills=reactive({})
const assignments=useAssignments('skill',run,saving)
function blankSkill(){return {id:'skill-'+Date.now(),displayName:'',kind:'markdown',body:'',enabled:true}}
function isSkillCollapsed(skill){return !!collapsedSkills[rowKey(skill)]}
function toggleSkill(skill){collapsedSkills[rowKey(skill)]=!collapsedSkills[rowKey(skill)]}
function addSkill(){const skill=blankSkill();skillCatalog.skills.push(skill);collapsedSkills[rowKey(skill)]=false;skillQuery.value=''}
function removeSkill(skill){const index=skillCatalog.skills.indexOf(skill);if(index>=0)skillCatalog.skills.splice(index,1);delete collapsedSkills[rowKey(skill)]}
function skillPreview(skill){const text=String(skill.body||'').replace(/\s+/g,' ').trim();return text?text.slice(0,80)+(text.length>80?'…':''):'尚未填写正文'}
function skillAccountLinks(skill){return assignments.all.filter(row=>row.scopeType==='MEMBER'&&skill.id in (row.skill||{})).length}
function normalizeSkillCatalog(data){
  Object.assign(skillCatalog,data)
  skillCatalog.skills.forEach(skill=>{if(!(rowKey(skill) in collapsedSkills))collapsedSkills[rowKey(skill)]=true})
}
const visibleSkills=computed(()=>{
  const q=skillQuery.value.trim().toLowerCase()
  if(!q)return skillCatalog.skills
  return skillCatalog.skills.filter(skill=>[skill.displayName,skill.id,skill.body].some(v=>String(v||'').toLowerCase().includes(q)))
})
async function loadTooling(){
  try{
    normalizeSkillCatalog(await run(()=>api('/admin/tooling/skills')))
    await assignments.loadAll()
  }catch{}
}
async function saveSkillCatalog(){
  saving.value=true
  try{
    normalizeSkillCatalog(await run(()=>api('/admin/tooling/skills',{method:'PUT',body:JSON.stringify({expectedRevision:skillCatalog.revision,skills:skillCatalog.skills})})))
    Message.success('Skill 目录已保存')
  }catch{}finally{saving.value=false}
}
function openSkillTab(tab){
  skillTab.value=tab
  if(tab==='catalog')return
  assignments.reset()
  assignments.form.scopeType=tab==='departments'?'DEPARTMENT':'MEMBER'
}
function enter(){skillTab.value='catalog';assignments.reset();loadTooling()}
onActivated(enter)
defineExpose({enter,reload:loadTooling})
</script>

<template>
<section class="content-panel model-panel">
<p class="muted tooling-lead">维护组织 Skill 目录，再按账号或部门决定谁能在桌面拿到这些工具。</p>
<ToolingTabs :model-value="skillTab" @update:model-value="openSkillTab"/>
<template v-if="skillTab==='catalog'">
<form class="model-form catalog-form" @submit.prevent="saveSkillCatalog">
<div class="catalog-toolbar">
  <div><h3>Skill 目录</h3><p class="muted">{{skillCatalog.skills.length}} 项，默认折叠。点开后再改正文。</p></div>
  <div class="catalog-toolbar-actions">
    <a-input-search v-model="skillQuery" allow-clear placeholder="搜索名称、ID 或正文" class="catalog-search"/>
    <a-button @click="addSkill">添加 Skill</a-button>
  </div>
</div>
<a-empty v-if="!skillCatalog.skills.length" description="尚未配置 Skill"/>
<a-empty v-else-if="!visibleSkills.length" description="没有匹配的 Skill"/>
<article v-for="skill in visibleSkills" :key="rowKey(skill)" class="provider-card" :class="{collapsed:isSkillCollapsed(skill)}">
<div class="provider-heading catalog-card-head" @click="toggleSkill(skill)">
  <div class="provider-title">
    <h3>{{skill.displayName||'新 Skill'}}</h3>
    <span class="provider-status" :class="skill.enabled?'on':'off'">{{skill.enabled?'已启用':'未启用'}}</span>
  </div>
  <div class="provider-actions" @click.stop>
    <a-switch v-model="skill.enabled" size="small" aria-label="启用此 Skill"/>
    <a-button size="mini" @click="toggleSkill(skill)">{{isSkillCollapsed(skill)?'展开':'折叠'}}<icon-down class="provider-toggle-icon" :class="{open:!isSkillCollapsed(skill)}"/></a-button>
    <a-button size="mini" status="danger" @click="removeSkill(skill)">移除</a-button>
  </div>
</div>
<div v-if="isSkillCollapsed(skill)" class="catalog-summary" @click="toggleSkill(skill)">
  <code>{{skill.id||'未填写 ID'}}</code>
  <span>{{skillPreview(skill)}}</span>
  <span v-if="skillAccountLinks(skill)">{{skillAccountLinks(skill)}} 个账号单独指定</span>
</div>
<template v-else>
<div class="provider-grid"><div class="model-field"><span class="field-label">ID</span><a-input v-model="skill.id" placeholder="code-review"/></div><div class="model-field"><span class="field-label">显示名称</span><a-input v-model="skill.displayName" placeholder="代码审查"/></div></div>
<div class="model-field"><span class="field-label">正文（markdown）</span><a-textarea v-model="skill.body" :auto-size="{minRows:6,maxRows:18}" placeholder="写入发给桌面的 Skill 正文"/></div>
</template>
</article>
<div class="model-actions catalog-save"><a-button type="primary" html-type="submit" :loading="saving">保存 Skill</a-button></div>
</form>
</template>
<ToolingAssignments v-else :assignments="assignments" :items="skillCatalog.skills" :saving="saving"/>
</section>
</template>
