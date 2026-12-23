<script setup>
import {computed,onActivated,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {api,patch} from '../api'
import {useConsole} from '../console'
const {me,organization,owner,roleLabel,run}=useConsole()
const orgNameModal=ref(false),orgNameForm=reactive({name:''})
const license = ref(null)
const licenseStatusText = computed(() => {
  const item = license.value
  if (!item) return '—'
  const until = item.notAfter ? new Date(item.notAfter).toLocaleDateString() : ''
  if (item.status === 'pending') {
    const start = item.notBefore ? new Date(item.notBefore).toLocaleDateString() : ''
    return start ? `将于${start}生效` : '尚未生效'
  }
  if (item.status === 'expiring') return `将于${until}到期`
  if (item.status === 'active') return `有效至${until}`
  return { none: '未授权', invalid: '授权无效', expired: '已过期' }[item.status] || item.status
})
function featureText(name) {
  return license.value?.features?.[name] ? '开' : '关'
}
async function loadLicense() {
  license.value = await run(() => api('/admin/license'))
}
async function copyInstallation() {
  if (!license.value?.installationId) return
  await navigator.clipboard.writeText(license.value.installationId)
  Message.success('已复制安装标识')
}
async function uploadLicense(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  let body
  try {
    body = JSON.parse(await file.text())
  } catch {
    Message.error('许可证格式无效')
    return
  }
  try {
    license.value = await run(() => api('/admin/license', { method: 'PUT', body: JSON.stringify(body) }))
    Message.success('企业授权已更新')
  } catch {}
}
function openOrgName(){orgNameForm.name=organization.value.name||'';orgNameModal.value=true}
async function saveOrgName(){const name=orgNameForm.name.trim();if(!name){Message.warning('请填写企业名称');return false}try{await run(async()=>{const result=await patch('/admin/organization',{name});organization.value={...organization.value,name:result.name};orgNameModal.value=false;Message.success('企业名称已更新')});return true}catch{return false}}
// run() has already shown why the license could not be read.
function enter(){loadLicense().catch(()=>{})}
onActivated(enter)
defineExpose({enter})
</script>

<template>
<section class="content-panel org-profile"><div class="org-profile-head"><div><p class="org-kicker">企业名称</p><div class="org-name-row"><h2>{{organization.name}}</h2><a-button v-if="owner" type="text" size="small" @click="openOrgName">修改</a-button></div></div><span class="org-role">{{roleLabel(me.role)}}</span></div><dl class="org-facts"><div><dt>当前账号</dt><dd>{{me.email}}</dd></div><div><dt>登录方式</dt><dd>邮箱 / 管理员设置的登录用户名</dd></div><div><dt>运行端</dt><dd>通过外置企业身份与协作插件接入 DSH</dd></div><div><dt>安装标识</dt><dd><code>{{ license?.installationId || '—' }}</code><a-button type="text" size="small" @click="copyInstallation">复制</a-button></dd></div>
<div><dt>授权状态</dt><dd>{{ licenseStatusText }}</dd></div>
<div><dt>授权客户</dt><dd>{{ license?.customer || '—' }}</dd></div>
<div><dt>席位</dt><dd>{{ license ? license.seatsUsed + ' / ' + (license.seats ?? '—') : '—' }}</dd></div>
<div><dt>同事分享</dt><dd>{{ featureText('sharing') }}</dd></div>
<div><dt>模型转发</dt><dd>{{ featureText('modelGateway') }}</dd></div>
<div><dt>会话查阅</dt><dd>{{ featureText('sessionView') }}</dd></div>
</dl>
<div v-if="owner" class="license-upload">
  <label>上传许可证<input type="file" accept="application/json,.json" @change="uploadLicense"/></label>
</div>
</section>
<a-modal v-model:visible="orgNameModal" title="修改企业名称" @before-ok="saveOrgName"><a-form :model="orgNameForm" layout="vertical"><a-form-item label="企业名称" required><a-input v-model="orgNameForm.name" :max-length="160" placeholder="输入企业名称" allow-clear/></a-form-item></a-form></a-modal>
</template>
