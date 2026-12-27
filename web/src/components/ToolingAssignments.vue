<script setup>
import {computed,ref} from 'vue'
import {useConsole} from '../console'
import {departmentChain,effectiveEnabled,inheritedEnabled} from '../tooling'
// assignments comes from useAssignments(); items are the catalog rows it can override.
const props=defineProps({assignments:{type:Object,required:true},items:{type:Array,required:true},saving:Boolean})
const {members,organization,profile,departmentName,deptOptions}=useConsole()
const memberQuery=ref('')
const kind=computed(()=>props.assignments.kind)
const selectedMember=computed(()=>members.value.find(m=>m.id===props.assignments.form.scopeId))
const visibleMembers=computed(()=>{
  const q=memberQuery.value.trim().toLowerCase()
  return members.value.filter(m=>{
    const p=profile(m.id)
    return !q||[m.displayName,m.email,p.username,departmentName(p.departmentId)].some(v=>String(v||'').toLowerCase().includes(q))
  })
})
function memberAccount(member){return profile(member.id).username||member.email}
function memberDepartment(member){return departmentName(profile(member.id).departmentId)}
function selectMember(id){
  props.assignments.form.scopeType='MEMBER'
  props.assignments.form.scopeId=id
  props.assignments.loadScope()
}
function inherited(item){
  const member=selectedMember.value
  return inheritedEnabled(item,kind.value,profile(member?.id).departmentId,organization.value.departments,props.assignments.all)
}
function effective(item){
  const member=selectedMember.value
  return effectiveEnabled(item,kind.value,member?.id,profile(member?.id).departmentId,organization.value.departments,props.assignments.all,props.assignments.form.map)
}
function sourceText(item){
  if(item.id in props.assignments.form.map)return props.assignments.form.map[item.id]?'账号指定下发':'账号指定不下发'
  const member=selectedMember.value
  let source='组织默认'+(item.enabled?'启用':'停用')
  const departments=organization.value.departments
  const byId=Object.fromEntries(departments.map(d=>[d.id,d]))
  for(const id of departmentChain(departments,profile(member?.id).departmentId)){
    const map=props.assignments.all.find(row=>row.scopeType==='DEPARTMENT'&&row.scopeId===id)?.[kind.value]||{}
    if(item.id in map)source='部门「'+byId[id].name+'」'+(map[item.id]?'启用':'停用')
  }
  return source+'，当前'+(inherited(item)?'会下发':'不下发')
}
function setEffective(item,on){
  if(on===inherited(item))delete props.assignments.form.map[item.id]
  else props.assignments.form.map[item.id]=!!on
}
function linkedCount(memberId){
  const row=props.assignments.all.find(item=>item.scopeType==='MEMBER'&&item.scopeId===memberId)
  return row?Object.keys(row[kind.value]||{}).length:0
}
</script>

<template>
<template v-if="assignments.form.scopeType==='MEMBER'">
<p class="muted">选择登录账号，打开开关即把{{assignments.kind==='plugin'?'':' '}}{{assignments.label}}{{assignments.kind==='plugin'?'':' '}}下发给该账号。未单独指定时，按组织默认和所在部门规则生效。</p>
<div class="assign-layout">
  <aside class="assign-members">
    <a-input-search v-model="memberQuery" allow-clear placeholder="搜索姓名、登录账号或部门"/>
    <a-empty v-if="!visibleMembers.length" description="没有匹配的账号"/>
    <button v-for="member in visibleMembers" :key="member.id" type="button" class="assign-member" :class="{active:assignments.form.scopeId===member.id}" @click="selectMember(member.id)">
      <strong>{{member.displayName}}</strong>
      <small>{{memberAccount(member)}} · {{memberDepartment(member)}}{{member.active?'':' · 已停用'}}</small>
      <span v-if="linkedCount(member.id)" class="assign-member-count">已指定 {{linkedCount(member.id)}} 项</span>
    </button>
  </aside>
  <div class="assign-tools">
    <a-empty v-if="!assignments.form.scopeId" description="选择左侧账号，配置要关联的工具"/>
    <a-empty v-else-if="!items.length" :description="'请先在目录中配置 '+assignments.label"/>
    <template v-else>
      <div class="assign-tools-head">
        <div><h3>{{selectedMember?.displayName}}</h3><p class="muted">{{memberAccount(selectedMember)}} · {{memberDepartment(selectedMember)}}。打开开关即下发给该账号，关闭则该账号桌面不会拿到。</p></div>
      </div>
      <div v-for="item in items" :key="item.id" class="policy-row">
        <div><strong>{{item.displayName||item.id}}</strong><p class="muted">{{sourceText(item)}}</p></div>
        <a-switch :model-value="effective(item)" :disabled="assignments.loading" :aria-label="'下发 '+ (item.displayName||item.id)" @change="val=>setEffective(item,val)"/>
      </div>
      <div class="model-actions"><a-button type="primary" :loading="saving" :disabled="assignments.loading" @click="assignments.save()">保存账号关联</a-button></div>
    </template>
  </div>
</div>
</template>

<template v-else>
<p class="muted">部门规则对其下级部门同样生效，越近的部门优先；账号自己的指定优先于部门规则。</p>
<div class="model-field" style="max-width:360px;margin:16px 0 24px"><span class="field-label">部门</span><a-select v-model="assignments.form.scopeId" :options="deptOptions" allow-clear placeholder="选择部门" @change="assignments.loadScope()"/></div>
<template v-if="assignments.form.scopeId">
<a-empty v-if="!items.length" :description="'请先在目录中配置 '+assignments.label"/>
<div v-for="item in items" :key="item.id" class="policy-row"><div><strong>{{item.displayName||item.id}}</strong><p class="muted">组织默认：{{item.enabled?'启用':'停用'}}</p></div><a-radio-group :model-value="assignments.state(item.id)" @change="val=>assignments.setState(item.id,val)"><a-radio value="inherit">继承</a-radio><a-radio value="on">强制启用</a-radio><a-radio value="off">强制停用</a-radio></a-radio-group></div>
<div class="model-actions"><a-button type="primary" :loading="saving" :disabled="assignments.loading" @click="assignments.save()">保存部门规则</a-button></div>
</template>
</template>
<p v-if="assignments.count" class="muted" style="margin-top:24px">组织内已有 {{assignments.count}} 条关联或部门规则。</p>
</template>
