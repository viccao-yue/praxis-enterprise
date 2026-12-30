// Console smoke tests against a fake backend: what each page shows and which requests it makes.
// They drive the rendered page only, so they hold however the console is split into components.
import { afterEach, describe, expect, it, vi } from 'vitest'
import { DOMWrapper, flushPromises, mount } from '@vue/test-utils'
import ArcoVue from '@arco-design/web-vue'
import App from './App.vue'

// jsdom has no media queries; Arco's responsive components ask for them.
window.matchMedia ??= query => ({ matches: false, media: query, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} })

const owner = { id: 'm-1', email: 'owner@example.test', displayName: '赵所有', role: 'OWNER', mustChangePassword: false }
const members = [
  { id: 'm-1', email: 'owner@example.test', displayName: '赵所有', role: 'OWNER', active: true, revision: 1 },
  { id: 'm-2', email: 'wang@example.test', displayName: '王小明', role: 'MEMBER', active: true, revision: 1 },
  { id: 'm-3', email: 'li@example.test', displayName: '李停用', role: 'MEMBER', active: false, revision: 2 },
]
const organization = {
  name: '示例企业',
  departments: [{ id: 'd-1', name: '研发部', parentId: null, revision: 1 }],
  profiles: [{ memberId: 'm-2', departmentId: 'd-1', username: 'wangxm', employeeNumber: 'E002', jobTitle: '工程师' }],
  policy: { directoryScope: 'ORGANIZATION', sharingEnabled: true, revision: 4 },
}
const audits = [
  { id: 'a-1', actorId: 'm-1', action: 'member.created', targetId: 'm-2', occurredAt: '2026-12-01T08:00:00Z' },
  { id: 'a-2', actorId: 'gone', action: 'department.deleted', targetId: 'd-9', occurredAt: '2026-12-02T08:00:00Z' },
]
const mcpCatalog = {
  revision: 2,
  mcps: [{ id: 'filesystem', displayName: '文件系统', transport: 'stdio', command: 'npx', args: ['-y', 'fs'], url: '', headers: [], env: [{ name: 'TOKEN', hasValue: true }], enabled: true }],
}
const skillCatalog = { revision: 5, skills: [{ id: 'code-review', displayName: '代码审查', kind: 'markdown', body: '检查改动', enabled: true }] }
const pluginCatalog = {
  revision: 3,
  plugins: [
    { id: 'dsh-better-sidebar', displayName: '增强右侧栏', description: '工作区文件树与预览侧栏', source: 'bundled', packageName: 'dsh-better-sidebar', version: '0.28.0', enabled: true },
    { id: 'acme-notes', displayName: '笔记插件', description: '会议笔记', source: 'uploaded', packageName: 'acme-notes', version: '0.2.0', sha256: 'abc123', enabled: false },
  ],
}
const providers = {
  revision: 3,
  providers: [{ id: 'company-deepseek', displayName: '公司 DeepSeek', baseUrl: 'https://api.example.test', protocol: 'openai-completions', enabled: true, hasKey: true, models: [{ id: 'deepseek-flash', displayName: 'DeepSeek Flash', contextWindow: null, maxOutputTokens: null, images: false }] }],
}

const refuse = status => ({ refused: status })

/** Installs a fake `fetch`; a route returns the JSON payload, or `refuse(status)`. */
function backend(overrides = {}) {
  const routes = {
    'GET /api/auth/me': () => owner,
    'GET /api/admin/members': () => members,
    'GET /api/admin/organization': () => organization,
    'GET /api/admin/audit': () => audits,
    'GET /api/admin/sessions': () => [{ memberId: 'm-2', memberName: '王小明', sessionId: 's-1', createdAt: '2026-12-03T08:00:00Z' }],
    'GET /api/admin/sessions/m-2/s-1': () => ({ messages: [{ seq: 0, role: 'user', time: '2026-12-03T08:00:00Z', content: '帮我看一下合同' }], nextOffset: 1, hasMore: false }),
    'GET /api/admin/model-providers': () => providers,
    'PUT /api/admin/model-providers': () => providers,
    'GET /api/admin/model-gateway': () => ({ hasAccessKey: true }),
    'GET /api/admin/tooling/mcp': () => mcpCatalog,
    'PUT /api/admin/tooling/mcp': () => mcpCatalog,
    'GET /api/admin/tooling/skills': () => skillCatalog,
    'PUT /api/admin/tooling/skills': () => skillCatalog,
    'GET /api/admin/tooling/plugins': () => pluginCatalog,
    'PUT /api/admin/tooling/plugins': () => pluginCatalog,
    'POST /api/admin/tooling/plugins/upload': () => ({
      revision: 4,
      plugins: [...pluginCatalog.plugins, { id: 'demo-plugin', displayName: '演示插件', description: '', source: 'uploaded', packageName: 'demo-plugin', version: '0.1.0', sha256: 'def456', enabled: true }],
    }),
    'GET /api/admin/tooling/assignments': () => [{ scopeType: 'DEPARTMENT', scopeId: 'd-1', revision: 1, mcp: { filesystem: false }, skill: {}, plugin: { 'dsh-better-sidebar': false } }],
    'GET /api/admin/license': () => ({ installationId: 'install-0001', status: 'active', notAfter: '2030-01-01T00:00:00Z', customer: '示例客户', seats: 50, seatsUsed: 3, features: { sharing: true, modelGateway: false, sessionView: true } }),
    'PUT /api/admin/organization/policy': (body) => body,
    'POST /api/admin/members': (body) => ({ member: { id: 'm-9', ...body, active: true, revision: 1 }, temporaryPassword: 'Temp-Password-0001' }),
    'PUT /api/admin/organization/profiles/m-9': (body) => body,
    'POST /api/admin/organization/departments': (body) => ({ id: 'd-2', ...body }),
    'PATCH /api/admin/organization': (body) => body,
    'POST /api/admin/tooling/mcp/filesystem/env/TOKEN/reveal': () => ({ value: 'stored-token-value' }),
    'POST /api/admin/model-providers/company-deepseek/reveal-key': () => ({ key: 'stored-provider-key' }),
    'GET /api/admin/tooling/assignments/DEPARTMENT/d-1': () => ({ scopeType: 'DEPARTMENT', scopeId: 'd-1', revision: 1, mcp: { filesystem: false }, skill: { 'code-review': true }, plugin: { 'dsh-better-sidebar': false } }),
    'PUT /api/admin/tooling/assignments/DEPARTMENT/d-1': (body) => ({ scopeType: 'DEPARTMENT', scopeId: 'd-1', revision: 2, mcp: body.mcp || {}, skill: body.skill || {}, plugin: body.plugin || {} }),
    'GET /api/admin/tooling/assignments/MEMBER/m-2': () => ({ scopeType: 'MEMBER', scopeId: 'm-2', revision: 0, mcp: {}, skill: {}, plugin: {} }),
    'PUT /api/admin/tooling/assignments/MEMBER/m-2': (body) => ({ scopeType: 'MEMBER', scopeId: 'm-2', revision: 1, mcp: body.mcp || {}, skill: body.skill || {}, plugin: body.plugin || {} }),
    'POST /api/auth/logout': () => null,
    'POST /api/auth/browser-login': () => owner,
    ...overrides,
  }
  const calls = []
  globalThis.fetch = vi.fn(async (url, init = {}) => {
    const method = init.method || 'GET'
    const body = init.body instanceof FormData ? init.body : init.body ? JSON.parse(init.body) : undefined
    calls.push({ method, url, body })
    const route = routes[`${method} ${url.split('?')[0]}`]
    const result = route ? await route(body) : refuse(404)
    return result?.refused
      ? new Response(JSON.stringify({ detail: `No fixture answer (${result.refused})` }), { status: result.refused })
      : new Response(JSON.stringify(result))
  })
  calls.to = (method, url) => calls.filter(call => call.method === method && call.url === url)
  return calls
}

let mounted
async function open(overrides) {
  const calls = backend(overrides)
  const wrapper = mounted = mount(App, { global: { plugins: [ArcoVue] }, attachTo: document.body })
  await flushPromises()
  return { calls, wrapper }
}

async function goTo(wrapper, label) {
  await wrapper.findAll('.arco-menu-item').find(item => item.text() === label).trigger('click')
  await flushPromises()
}

const button = (wrapper, label) => wrapper.findAll('button').find(item => item.text() === label)
const tab = (wrapper, label) => wrapper.findAll('.tooling-tab').find(item => item.text() === label)

// Drawers, dialogs and dropdowns are rendered outside the console element.
const inBody = selector => [...document.body.querySelectorAll(selector)].map(element => new DOMWrapper(element))
const bodyButton = label => inBody('button').find(item => item.text() === label)
const dialogButton = (title, label) => inBody('.arco-modal').find(item => item.text().includes(title)).findAll('button').find(item => item.text() === label)
const field = (container, label) => inBody(`${container} .arco-form-item`).find(item => item.text().startsWith(label)).find('input')
async function choose(wrapper, placeholder, label) {
  // Every select keeps its option list in the page; the list this click opens is the one it changes.
  const lists = () => inBody('.arco-trigger-popup')
  const before = new Map(lists().map(list => [list.element, list.attributes('style')]))
  await wrapper.findAll('.arco-select-view-single').find(item => item.html().includes(placeholder)).trigger('click')
  await flushPromises()
  const opened = lists().filter(list => before.get(list.element) !== list.attributes('style'))
  expect(opened).toHaveLength(1)
  await opened[0].findAll('.arco-select-option').find(item => item.text() === label).trigger('click')
  await flushPromises()
}
const heading = wrapper => wrapper.find('.page-heading h1').text()
const drawerShown = () => inBody('.arco-drawer').some(item => item.element.style.display !== 'none')

afterEach(() => {
  mounted?.unmount()
  mounted = null
  document.body.innerHTML = ''
})

describe('signing in', () => {
  it('asks for credentials without a session and opens the console after login', async () => {
    const { calls, wrapper } = await open({ 'GET /api/auth/me': () => refuse(401) })
    expect(wrapper.text()).toContain('使用企业管理员账号进入控制台')
    expect(calls.some(call => call.url.startsWith('/api/admin/'))).toBe(false)

    await wrapper.find('#login-account').setValue('owner@example.test')
    await wrapper.find('#login-password').setValue('OwnerPassword123!')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(calls.to('POST', '/api/auth/browser-login')[0].body).toEqual({ email: 'owner@example.test', password: 'OwnerPassword123!' })
    expect(heading(wrapper)).toBe('成员与部门')
    expect(wrapper.text()).toContain('王小明')
  })

  it('shows the reason when the login is refused', async () => {
    const { wrapper } = await open({ 'GET /api/auth/me': () => refuse(401), 'POST /api/auth/browser-login': () => refuse(401) })
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('.login-alert').text()).toBe('No fixture answer (401)')
  })

  it('makes a member with a temporary password set a new one first', async () => {
    const { calls, wrapper } = await open({ 'GET /api/auth/me': () => ({ ...owner, mustChangePassword: true }) })
    expect(wrapper.text()).toContain('设置登录密码')
    expect(calls.some(call => call.url.startsWith('/api/admin/'))).toBe(false)
  })

  it('gives an ordinary member no administration', async () => {
    const { calls, wrapper } = await open({ 'GET /api/auth/me': () => ({ ...owner, role: 'MEMBER' }) })
    expect(wrapper.text()).toContain('你是普通成员，无权访问组织管理')
    expect(wrapper.findAll('.arco-menu-item').map(item => item.text())).toEqual(['总览'])
    expect(calls.some(call => call.url.startsWith('/api/admin/'))).toBe(false)
  })
})

describe('console pages', () => {
  it('opens on members with their department, account and role', async () => {
    const { calls, wrapper } = await open()
    expect(heading(wrapper)).toBe('成员与部门')
    for (const url of ['/api/admin/members', '/api/admin/organization', '/api/admin/audit']) expect(calls.to('GET', url)).toHaveLength(1)
    const row = wrapper.findAll('tbody tr').find(item => item.text().includes('王小明'))
    expect(row.text()).toContain('工程师')
    expect(row.text()).toContain('研发部')
    expect(row.text()).toContain('wangxm')
    expect(wrapper.text()).toContain('成员 3 人')
  })

  it('keeps the member search while other pages are visited', async () => {
    const { wrapper } = await open()
    await wrapper.find('.department-pane input').setValue('wangxm')
    expect(wrapper.text()).toContain('成员 1 人')
    await goTo(wrapper, '角色权限')
    await goTo(wrapper, '成员与部门')
    expect(wrapper.find('.department-pane input').element.value).toBe('wangxm')
    expect(wrapper.text()).toContain('成员 1 人')
  })

  it('adds a member with a profile and shows the temporary password once', async () => {
    const { calls, wrapper } = await open()
    await button(wrapper, '添加成员').trigger('click')
    await flushPromises()
    await field('.arco-drawer', '姓名').setValue('孙新人')
    await field('.arco-drawer', '邮箱').setValue('sun@example.test')
    await field('.arco-drawer', '职位').setValue('设计师')
    await bodyButton('保存').trigger('click')
    await flushPromises()

    expect(calls.to('POST', '/api/admin/members')[0].body).toMatchObject({ email: 'sun@example.test', displayName: '孙新人', role: 'MEMBER', jobTitle: '设计师' })
    expect(calls.to('PUT', '/api/admin/organization/profiles/m-9')).toHaveLength(0)
    expect(calls.to('GET', '/api/admin/members')).toHaveLength(2)
    expect(document.body.textContent).toContain('Temp-Password-0001')
  })

  it('adds a department', async () => {
    const { calls, wrapper } = await open()
    await button(wrapper, '添加').trigger('click')
    await flushPromises()
    await field('.arco-modal', '部门名称').setValue('市场部')
    await dialogButton('添加部门', '确定').trigger('click')
    await flushPromises()
    expect(calls.to('POST', '/api/admin/organization/departments')[0].body).toEqual({ name: '市场部', parentId: '', expectedRevision: 0 })
    expect(calls.to('GET', '/api/admin/organization')).toHaveLength(2)
  })

  it('summarises the organization on the overview and links to its pages', async () => {
    const { wrapper } = await open()
    await goTo(wrapper, '总览')
    expect(wrapper.findAll('.stat').map(item => item.find('strong').text())).toEqual(['3', '1', '1'])
    expect(wrapper.text()).toContain('2 人已启用')
    await button(wrapper, '通讯录范围').trigger('click')
    expect(heading(wrapper)).toBe('通讯录范围')
  })

  it('lists the fixed role permissions', async () => {
    const { wrapper } = await open()
    await goTo(wrapper, '角色权限')
    expect(wrapper.text()).toContain('任命、变更管理员')
  })

  it('saves the directory policy with its revision', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '通讯录范围')
    await button(wrapper, '保存策略').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/organization/policy')[0].body).toEqual({ directoryScope: 'ORGANIZATION', sharingEnabled: true, revision: 4 })
  })

  it('names the action and the actor in the operation record', async () => {
    const { wrapper } = await open()
    await goTo(wrapper, '操作记录')
    const rows = wrapper.findAll('tbody tr').map(item => item.text())
    expect(rows[0]).toContain('赵所有')
    expect(rows[0]).toContain('添加成员')
    expect(rows[1]).toContain('已移除成员')
    expect(rows[1]).toContain('删除部门')
  })

  it('lists sessions from the first page and reads one', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '会话查阅')
    expect(calls.to('GET', '/api/admin/sessions?offset=0')).toHaveLength(1)
    await button(wrapper, '查看正文').trigger('click')
    await flushPromises()
    expect(calls.to('GET', '/api/admin/sessions/m-2/s-1?offset=0')).toHaveLength(1)
    expect(document.body.textContent).toContain('帮我看一下合同')
    expect(drawerShown()).toBe(true)

    // Leaving the page closes the drawer: it is rendered outside the page that owns it.
    await goTo(wrapper, '角色权限')
    expect(drawerShown()).toBe(false)
    await goTo(wrapper, '会话查阅')
    expect(drawerShown()).toBe(false)
    expect(calls.to('GET', '/api/admin/sessions?offset=0')).toHaveLength(2)
  })

  it('ignores a session body that arrives after leaving the page', async () => {
    let release
    const { wrapper } = await open({
      'GET /api/admin/sessions/m-2/s-1': () => new Promise(resolve => { release = resolve }),
    })
    await goTo(wrapper, '会话查阅')
    await button(wrapper, '查看正文').trigger('click')
    await goTo(wrapper, '角色权限')
    release({ messages: [{ seq: 0, role: 'user', time: '2026-12-03T08:00:00Z', content: '迟到的正文' }], nextOffset: 1, hasMore: false })
    await flushPromises()
    expect(drawerShown()).toBe(false)
    expect(document.body.textContent).not.toContain('迟到的正文')
  })

  it('searches sessions and keeps the search text between visits', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '会话查阅')
    await wrapper.find('.session-search input').setValue('合同')
    await wrapper.find('.session-search input').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(calls.to('GET', '/api/admin/sessions?offset=0&q=%E5%90%88%E5%90%8C')).toHaveLength(1)

    await goTo(wrapper, '角色权限')
    await goTo(wrapper, '会话查阅')
    expect(wrapper.find('.session-search input').element.value).toBe('合同')
  })

  it('loads the model providers and saves them against the loaded revision', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '模型服务')
    expect(calls.to('GET', '/api/admin/model-providers')).toHaveLength(1)
    expect(calls.to('GET', '/api/admin/model-gateway')).toHaveLength(1)
    expect(wrapper.find('.provider-card h3').text()).toBe('公司 DeepSeek')

    await wrapper.find('form.model-form').trigger('submit')
    await flushPromises()
    const saved = calls.to('PUT', '/api/admin/model-providers')[0].body
    expect(saved.expectedRevision).toBe(3)
    expect(saved.accessKey).toBe('')
    expect(saved.providers[0]).toMatchObject({ id: 'company-deepseek', apiKey: '' })
  })

  it('keeps focus while the provider id is edited', async () => {
    const { wrapper } = await open({
      'GET /api/admin/model-providers': () => ({ revision: 1, providers: [] }),
    })
    await goTo(wrapper, '模型服务')
    await button(wrapper, '添加接口').trigger('click')
    await flushPromises()
    const input = wrapper.find('input[placeholder="company-deepseek"]')
    input.element.focus()
    await input.setValue('a')
    expect(input.element.isConnected).toBe(true)
    expect(document.activeElement).toBe(wrapper.find('input[placeholder="company-deepseek"]').element)
  })

  it('shows a stored provider key only on request', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '模型服务')
    await button(wrapper, '展开').trigger('click')
    expect(wrapper.text()).not.toContain('stored-provider-key')
    await button(wrapper, '查看已保存 Key').trigger('click')
    await flushPromises()
    expect(calls.to('POST', '/api/admin/model-providers/company-deepseek/reveal-key')).toHaveLength(1)
    expect(wrapper.text()).toContain('stored-provider-key')
  })

  it('reloads the current page as well as the organization on refresh', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '模型服务')
    await button(wrapper, '刷新').trigger('click')
    await flushPromises()
    expect(calls.to('GET', '/api/admin/members')).toHaveLength(2)
    expect(calls.to('GET', '/api/admin/model-providers')).toHaveLength(2)
  })

  it('edits the MCP catalog, sending only the fields of the chosen transport', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'MCP')
    expect(calls.to('GET', '/api/admin/tooling/mcp')).toHaveLength(1)
    expect(calls.to('GET', '/api/admin/tooling/assignments')).toHaveLength(1)
    expect(wrapper.find('.provider-card h3').text()).toBe('文件系统')
    expect(wrapper.find('.provider-card').classes()).toContain('collapsed')
    expect(wrapper.text()).toContain('npx')

    await wrapper.find('form.model-form').trigger('submit')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/mcp')[0].body).toEqual({
      expectedRevision: 2,
      mcps: [{ ...mcpCatalog.mcps[0], env: [{ name: 'TOKEN', hasValue: true, value: '' }] }],
    })
  })

  it('shows a stored MCP secret only on request', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'MCP')
    expect(wrapper.text()).not.toContain('查看')
    await button(wrapper, '展开').trigger('click')
    await button(wrapper, '查看').trigger('click')
    await flushPromises()
    expect(calls.to('POST', '/api/admin/tooling/mcp/filesystem/env/TOKEN/reveal')).toHaveLength(1)
    expect(wrapper.text()).toContain('stored-token-value')
  })

  it('loads a department override and saves only the MCP part of it', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'MCP')
    await tab(wrapper, '按部门').trigger('click')
    await choose(wrapper, '选择部门', '研发部')
    expect(calls.to('GET', '/api/admin/tooling/assignments/DEPARTMENT/d-1')).toHaveLength(1)
    const row = wrapper.find('.policy-row')
    expect(row.text()).toContain('文件系统')
    expect(row.find('input[value="off"]').element.checked).toBe(true)

    await row.find('input[value="on"]').setValue(true)
    await button(wrapper, '保存部门规则').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/assignments/DEPARTMENT/d-1')[0].body).toEqual({ expectedRevision: 1, mcp: { filesystem: true }, skill: null, plugin: null })
    expect(calls.to('GET', '/api/admin/tooling/assignments')).toHaveLength(2)

    await goTo(wrapper, '角色权限')
    await goTo(wrapper, 'MCP')
    expect(wrapper.find('.policy-row').exists()).toBe(false)
  })

  it('associates an MCP with a login account', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'MCP')
    await tab(wrapper, '按账号').trigger('click')
    expect(wrapper.text()).toContain('选择左侧账号')
    await wrapper.findAll('.assign-member').find(item => item.text().includes('王小明')).trigger('click')
    await flushPromises()
    expect(calls.to('GET', '/api/admin/tooling/assignments/MEMBER/m-2')).toHaveLength(1)
    expect(wrapper.text()).toContain('wangxm')
    expect(wrapper.text()).toContain('部门「研发部」停用')
    const toggle = wrapper.find('.assign-tools .arco-switch')
    expect(toggle.classes()).not.toContain('arco-switch-checked')
    await toggle.trigger('click')
    await button(wrapper, '保存账号关联').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/assignments/MEMBER/m-2')[0].body).toEqual({ expectedRevision: 0, mcp: { filesystem: true }, skill: null, plugin: null })
  })

  it('keeps the later department when an earlier override response arrives late', async () => {
    const pending = {}
    const { calls, wrapper } = await open({
      'GET /api/admin/organization': () => ({
        ...organization,
        departments: [
          { id: 'd-1', name: '研发部', parentId: null, revision: 1 },
          { id: 'd-2', name: '市场部', parentId: null, revision: 1 },
        ],
      }),
      'GET /api/admin/tooling/assignments/DEPARTMENT/d-1': () => new Promise(resolve => { pending['d-1'] = resolve }),
      'GET /api/admin/tooling/assignments/DEPARTMENT/d-2': () => new Promise(resolve => { pending['d-2'] = resolve }),
      'PUT /api/admin/tooling/assignments/DEPARTMENT/d-2': (body) => ({ scopeType: 'DEPARTMENT', scopeId: 'd-2', revision: 2, mcp: body.mcp || {}, skill: body.skill || {}, plugin: body.plugin || {} }),
    })
    await goTo(wrapper, 'MCP')
    await tab(wrapper, '按部门').trigger('click')
    await flushPromises()
    await choose(wrapper, '选择部门', '研发部')
    const opened = inBody('.arco-trigger-popup').find(item => /z-index:\s*[1-9]/.test(item.attributes('style') || '') && item.text().includes('市场部'))
    expect(opened).toBeTruthy()
    await opened.findAll('.arco-select-option').find(item => item.text() === '市场部').trigger('click')
    await flushPromises()
    expect(button(wrapper, '保存部门规则').attributes('disabled')).toBeDefined()

    pending['d-2']({ scopeType: 'DEPARTMENT', scopeId: 'd-2', revision: 1, mcp: { filesystem: false }, skill: {}, plugin: {} })
    await flushPromises()
    pending['d-1']({ scopeType: 'DEPARTMENT', scopeId: 'd-1', revision: 1, mcp: { filesystem: true }, skill: {}, plugin: {} })
    await flushPromises()

    const row = wrapper.find('.policy-row')
    expect(row.find('input[value="off"]').element.checked).toBe(true)
    await button(wrapper, '保存部门规则').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/assignments/DEPARTMENT/d-2')[0].body).toEqual({ expectedRevision: 1, mcp: { filesystem: false }, skill: null, plugin: null })
    expect(calls.to('PUT', '/api/admin/tooling/assignments/DEPARTMENT/d-1')).toHaveLength(0)
  })

  it('saves only the Skill part of an override on the Skill page', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'Skill')
    await tab(wrapper, '按部门').trigger('click')
    await choose(wrapper, '选择部门', '研发部')
    expect(wrapper.find('.policy-row input[value="on"]').element.checked).toBe(true)
    await button(wrapper, '保存部门规则').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/assignments/DEPARTMENT/d-1')[0].body).toEqual({ expectedRevision: 1, mcp: null, skill: { 'code-review': true }, plugin: null })
  })

  it('counts the existing overrides on the MCP override tab', async () => {
    const { wrapper } = await open()
    await goTo(wrapper, 'MCP')
    await tab(wrapper, '按账号').trigger('click')
    expect(wrapper.text()).toContain('组织内已有 1 条关联或部门规则')
    expect(wrapper.findAll('.tooling-tab').map(item => item.text())).toEqual(['目录', '按账号', '按部门'])
    await tab(wrapper, '按部门').trigger('click')
    expect(wrapper.text()).toContain('越近的部门优先')
  })

  it('edits the plugin catalog and keeps the package name fixed', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '插件库')
    expect(heading(wrapper)).toBe('插件库')
    expect(calls.to('GET', '/api/admin/tooling/plugins')).toHaveLength(1)
    expect(calls.to('GET', '/api/admin/tooling/assignments')).toHaveLength(1)
    expect(wrapper.find('.provider-card h3').text()).toBe('增强右侧栏')
    expect(wrapper.find('.provider-card').classes()).toContain('collapsed')
    expect(wrapper.text()).toContain('dsh-better-sidebar')
    expect(wrapper.text()).toContain('上传插件包')
    expect(wrapper.find('.plugin-upload-input').exists()).toBe(true)

    await button(wrapper, '展开').trigger('click')
    const packageName = wrapper.findAll('input').find(item => item.element.value === 'dsh-better-sidebar')
    expect(packageName.attributes('disabled')).toBeDefined()
    await wrapper.findAll('input').find(item => item.element.value === '增强右侧栏').setValue('工作区侧栏')

    await wrapper.find('form.model-form').trigger('submit')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/plugins')[0].body).toEqual({
      expectedRevision: 3,
      plugins: [
        { id: 'dsh-better-sidebar', displayName: '工作区侧栏', description: '工作区文件树与预览侧栏', source: 'bundled', packageName: 'dsh-better-sidebar', version: '0.28.0', enabled: true },
        { id: 'acme-notes', displayName: '笔记插件', description: '会议笔记', source: 'uploaded', packageName: 'acme-notes', version: '0.2.0', enabled: false, sha256: 'abc123' },
      ],
    })
  })

  it('uploads a plugin package from the catalog', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '插件库')
    const input = wrapper.find('.plugin-upload-input')
    const file = new File(['plugin-bytes'], 'demo-plugin.tgz', { type: 'application/gzip' })
    Object.defineProperty(input.element, 'files', { configurable: true, value: [file] })
    await input.trigger('change')
    await flushPromises()
    const uploaded = calls.to('POST', '/api/admin/tooling/plugins/upload')[0]
    expect(uploaded.body).toBeInstanceOf(FormData)
    expect(uploaded.body.get('file').name).toBe('demo-plugin.tgz')
    expect(wrapper.text()).toContain('演示插件')
  })

  it('associates a plugin with a login account', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '插件库')
    await tab(wrapper, '按账号').trigger('click')
    expect(wrapper.text()).toContain('选择左侧账号')
    await wrapper.findAll('.assign-member').find(item => item.text().includes('王小明')).trigger('click')
    await flushPromises()
    expect(calls.to('GET', '/api/admin/tooling/assignments/MEMBER/m-2')).toHaveLength(1)
    expect(wrapper.text()).toContain('增强右侧栏')
    expect(wrapper.text()).toContain('部门「研发部」停用')
    const toggle = wrapper.find('.assign-tools .arco-switch')
    expect(toggle.classes()).not.toContain('arco-switch-checked')
    await toggle.trigger('click')
    await button(wrapper, '保存账号关联').trigger('click')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/assignments/MEMBER/m-2')[0].body).toEqual({ expectedRevision: 0, mcp: null, skill: null, plugin: { 'dsh-better-sidebar': true } })
  })

  it('edits the Skill catalog', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, 'Skill')
    expect(calls.to('GET', '/api/admin/tooling/skills')).toHaveLength(1)
    expect(wrapper.find('.provider-card h3').text()).toBe('代码审查')
    expect(wrapper.find('.provider-card').classes()).toContain('collapsed')
    await button(wrapper, '展开').trigger('click')
    expect(wrapper.find('textarea').element.value).toBe('检查改动')

    await wrapper.find('form.model-form').trigger('submit')
    await flushPromises()
    expect(calls.to('PUT', '/api/admin/tooling/skills')[0].body).toEqual({ expectedRevision: 5, skills: skillCatalog.skills })
  })

  it('shows the organization and its license', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '企业信息')
    expect(calls.to('GET', '/api/admin/license')).toHaveLength(1)
    const text = wrapper.find('.org-profile').text()
    expect(text).toContain('示例企业')
    expect(text).toContain('install-0001')
    expect(text).toContain('有效至')
    expect(text).toContain('3 / 50')
  })

  it('renames the organization', async () => {
    const { calls, wrapper } = await open()
    await goTo(wrapper, '企业信息')
    await button(wrapper, '修改').trigger('click')
    await flushPromises()
    await field('.arco-modal', '企业名称').setValue('新名称')
    await dialogButton('修改企业名称', '确定').trigger('click')
    await flushPromises()
    expect(calls.to('PATCH', '/api/admin/organization')[0].body).toEqual({ name: '新名称' })
    expect(wrapper.find('.org-name-row h2').text()).toBe('新名称')
  })

  it('signs out and asks for credentials again', async () => {
    const { calls, wrapper } = await open()
    await wrapper.find('.account-menu').trigger('click')
    await flushPromises()
    await inBody('.arco-dropdown-option').find(item => item.text() === '退出登录').trigger('click')
    await flushPromises()
    expect(calls.to('POST', '/api/auth/logout')).toHaveLength(1)
    expect(wrapper.text()).toContain('使用企业管理员账号进入控制台')
  })
})
