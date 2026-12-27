<script setup>
import {onMounted,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {IconApps,IconUserGroup,IconSafe,IconRobot,IconIdcard,IconDown,IconRefresh,IconTool} from '@arco-design/web-vue/es/icon'
import {api,post} from './api'
import {provideConsole} from './console'
import LoginPage from './pages/LoginPage.vue'
import OverviewPage from './pages/OverviewPage.vue'
import MembersPage from './pages/MembersPage.vue'
import RolesPage from './pages/RolesPage.vue'
import VisibilityPage from './pages/VisibilityPage.vue'
import AuditPage from './pages/AuditPage.vue'
import SessionsPage from './pages/SessionsPage.vue'
import ModelsPage from './pages/ModelsPage.vue'
import ToolingMcpPage from './pages/ToolingMcpPage.vue'
import ToolingSkillPage from './pages/ToolingSkillPage.vue'
import ToolingPluginPage from './pages/ToolingPluginPage.vue'
import SettingsPage from './pages/SettingsPage.vue'
const {me,page,members,admin,run,load}=provideConsole()
const pages={
  overview:{title:'总览',component:OverviewPage},
  members:{title:'成员与部门',component:MembersPage},
  roles:{title:'角色权限',component:RolesPage},
  visibility:{title:'通讯录范围',component:VisibilityPage},
  audit:{title:'操作记录',component:AuditPage},
  sessions:{title:'会话查阅',component:SessionsPage},
  models:{title:'模型服务',component:ModelsPage},
  'tooling-mcp':{title:'MCP',component:ToolingMcpPage},
  'tooling-skill':{title:'Skill',component:ToolingSkillPage},
  'tooling-plugin':{title:'插件库',component:ToolingPluginPage},
  settings:{title:'企业信息',component:SettingsPage},
}
// Pages are kept alive while the admin moves between them, so what a page does not reset on
// entry stays (the member filter, the session search). The model and tooling pages load again
// on entry, which drops unsaved edits there.
// A page may expose enter(), run each time it is opened (it also calls it itself when
// activated), and reload(), run when the admin asks for a refresh.
const current=ref(null)
function navigate(key){if(key===page.value)current.value?.enter?.();else page.value=key}
async function refresh(){try{await run(load);await current.value?.reload?.()}catch{}}
async function logout(){try{await post('/auth/logout',{});me.value=null;members.value=[]}catch(e){Message.error(e.message)}}
onMounted(()=>{
  api('/auth/me').then(async account=>{me.value=account;await load()}).catch(()=>{me.value=null})
})
</script>

<template>
<LoginPage v-if="!me||me.mustChangePassword"/>
<div v-else class="console">
<header class="header"><div class="brand"><img class="brand-mark" src="/kaiwu-wordmark.png?v=2" alt="开物"/><span class="brand-divider"></span><span>企业控制台</span></div><div class="header-right"><a-dropdown @select="logout"><button class="account-menu"><a-avatar :size="28">{{me.displayName.slice(0,1)}}</a-avatar>{{me.displayName}}<icon-down/></button><template #content><a-doption value="logout">退出登录</a-doption></template></a-dropdown></div></header>
<aside class="sidebar"><a-menu :selected-keys="[page]" :default-open-keys="['organization','security','tooling']" @menu-item-click="navigate"><a-menu-item key="overview"><template #icon><icon-apps/></template>总览</a-menu-item><a-sub-menu v-if="admin" key="organization"><template #icon><icon-user-group/></template><template #title>组织</template><a-menu-item key="members">成员与部门</a-menu-item><a-menu-item key="roles">角色权限</a-menu-item><a-menu-item key="visibility">通讯录范围</a-menu-item></a-sub-menu><a-sub-menu v-if="admin" key="security"><template #icon><icon-safe/></template><template #title>审计</template><a-menu-item key="audit">操作记录</a-menu-item><a-menu-item key="sessions">会话查阅</a-menu-item></a-sub-menu><a-menu-item v-if="admin" key="models"><template #icon><icon-robot/></template>模型服务</a-menu-item><a-sub-menu v-if="admin" key="tooling"><template #icon><icon-tool/></template><template #title>工具下发</template><a-menu-item key="tooling-mcp">MCP</a-menu-item><a-menu-item key="tooling-skill">Skill</a-menu-item><a-menu-item key="tooling-plugin">插件库</a-menu-item></a-sub-menu><a-menu-item v-if="admin" key="settings"><template #icon><icon-idcard/></template>企业信息</a-menu-item></a-menu></aside>
<main class="workspace"><div class="page-heading"><div><h1>{{pages[page].title}}</h1></div><a-button @click="refresh"><template #icon><icon-refresh/></template>刷新</a-button></div>
<a-alert v-if="!admin" type="info">你是普通成员，无权访问组织管理。请在 DSH 中使用企业协作。</a-alert>
<KeepAlive v-else><component :is="pages[page].component" ref="current"/></KeepAlive>
</main></div>
</template>
