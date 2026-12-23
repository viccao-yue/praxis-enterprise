import {computed,inject,provide,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {api} from './api'

const KEY=Symbol('console')

/**
 * What every console page shares: the signed-in account, the page being shown, and the
 * organization's members, departments, policy and operation record. App creates it once;
 * pages read it with useConsole() and keep everything else to themselves.
 */
export function provideConsole(){
  const me=ref(null),page=ref('members'),error=ref(''),members=ref([]),audits=ref([])
  const organization=ref({name:'开物Praxis',departments:[],profiles:[],policy:{directoryScope:'ORGANIZATION',sharingEnabled:true,revision:0}})
  const policy=reactive({directoryScope:'ORGANIZATION',sharingEnabled:true,revision:0})
  const owner=computed(()=>me.value?.role==='OWNER'),admin=computed(()=>['OWNER','ADMIN'].includes(me.value?.role))
  const profile=id=>organization.value.profiles.find(p=>p.memberId===id)||{}
  const roleLabel=r=>({OWNER:'所有者',ADMIN:'管理员',MEMBER:'成员'})[r]||r
  const departmentName=id=>organization.value.departments.find(d=>d.id===id)?.name||'未分配部门'
  const deptOptions=computed(()=>organization.value.departments.map(d=>({value:d.id,label:d.name})))
  const memberOptions=computed(()=>members.value.map(m=>({value:m.id,label:m.displayName+' ('+(profile(m.id).username||m.email)+')'})))
  // Shows a failed request to the admin and still rejects, so the caller can stop.
  async function run(fn){error.value='';try{return await fn()}catch(e){error.value=e.message;Message.error(e.message);throw e}}
  async function load(){if(!me.value||me.value.mustChangePassword)return;if(!admin.value)return;const [m,o,a]=await Promise.all([api('/admin/members'),api('/admin/organization'),api('/admin/audit')]);members.value=m;organization.value=o;audits.value=a;Object.assign(policy,o.policy)}
  const state={me,page,error,members,audits,organization,policy,owner,admin,profile,roleLabel,departmentName,deptOptions,memberOptions,run,load}
  provide(KEY,state)
  return state
}

export const useConsole=()=>inject(KEY)
