<script setup>
import {IconFolder,IconSafe,IconUserGroup} from '@arco-design/web-vue/es/icon'
import {useConsole} from '../console'
const {members,organization,page}=useConsole()
</script>

<template>
<div class="stats"><section class="stat"><icon-user-group/><span>组织成员</span><strong>{{members.length}}</strong><small>{{members.filter(m=>m.active).length}} 人已启用</small></section><section class="stat"><icon-folder/><span>组织部门</span><strong>{{organization.departments.length}}</strong><small>按部门管理人员归属</small></section><section class="stat"><icon-safe/><span>管理员</span><strong>{{members.filter(m=>m.role!=='MEMBER').length}}</strong><small>含组织所有者</small></section></div><section class="content-panel"><h2>组织管理</h2><p class="muted">成员身份由企业服务统一管理，DSH 通过企业身份插件接入。</p><div class="quick-actions"><a-button @click="page='members'">成员与部门</a-button><a-button @click="page='roles'">角色权限</a-button><a-button @click="page='visibility'">通讯录范围</a-button></div></section>
</template>
