<script setup>
import {useConsole} from '../console'
const {audits,members}=useConsole()
const auditLabel=x=>({'session.content.viewed':'查看会话正文','member.created':'添加成员','member.updated':'更新成员权限','member.disabled':'停用成员','member.profile.updated':'更新成员资料','department.created':'创建部门','department.updated':'编辑部门','department.deleted':'删除部门','organization.renamed':'修改企业名称','organization.policy.updated':'更新组织策略','organization.tooling.mcp.updated':'更新 MCP 目录','organization.tooling.skill.updated':'更新 Skill 目录','organization.tooling.plugin.updated':'更新插件目录','organization.tooling.plugin.uploaded':'上传插件包','organization.tooling.plugin.downloaded':'下载插件包','organization.tooling.assignment.updated':'更新工具覆盖','organization.tooling.assignment.cleared':'清除工具覆盖','organization.tooling.mcp.env.viewed':'查看 MCP 环境变量','organization.tooling.mcp.header.viewed':'查看 MCP Header','runtime.credential.revoked':'撤销实例凭据','license.uploaded':'更新企业授权'})[x]||x
</script>

<template>
<section class="content-panel"><h2>操作记录</h2><p class="muted">记录组织管理与协作操作，不展示成员私有会话正文。最近 100 条。</p><a-table :data="audits" row-key="id" :bordered="false"><template #columns><a-table-column title="操作时间" :width="170"><template #cell="{record}">{{new Date(record.occurredAt).toLocaleString()}}</template></a-table-column><a-table-column title="操作人" :width="130"><template #cell="{record}">{{members.find(m=>m.id===record.actorId)?.displayName||'已移除成员'}}</template></a-table-column><a-table-column title="操作"><template #cell="{record}">{{auditLabel(record.action)}}</template></a-table-column><a-table-column title="对象 ID" data-index="targetId" ellipsis/></template></a-table></section>
</template>
