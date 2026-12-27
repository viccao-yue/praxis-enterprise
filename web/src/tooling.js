import {computed,reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {api} from './api'

// Catalog rows are keyed by object, not by their editable id: keying by id re-creates the row
// on every keystroke in the ID field and the input loses focus.
const rowKeys=new WeakMap();let rowKeySeq=0
export function rowKey(row){if(!rowKeys.has(row))rowKeys.set(row,++rowKeySeq);return rowKeys.get(row)}

export function departmentChain(departments,departmentId){
  const byId=Object.fromEntries((departments||[]).map(d=>[d.id,d]))
  const chain=[],seen=new Set()
  let cursor=departmentId
  while(cursor&&byId[cursor]&&seen.add(cursor)){
    chain.unshift(cursor)
    cursor=byId[cursor].parentId
  }
  return chain
}

export function assignmentMap(assignments,scopeType,scopeId,kind){
  return assignments.find(row=>row.scopeType===scopeType&&row.scopeId===scopeId)?.[kind]||{}
}

export function inheritedEnabled(item,kind,departmentId,departments,assignments){
  let enabled=!!item.enabled
  for(const id of departmentChain(departments,departmentId)){
    const map=assignmentMap(assignments,'DEPARTMENT',id,kind)
    if(item.id in map)enabled=!!map[item.id]
  }
  return enabled
}

export function effectiveEnabled(item,kind,memberId,departmentId,departments,assignments,memberMap){
  const map=memberMap||assignmentMap(assignments,'MEMBER',memberId,kind)
  if(item.id in map)return !!map[item.id]
  return inheritedEnabled(item,kind,departmentId,departments,assignments)
}

/**
 * Department and member overrides of one catalog, `kind` being 'mcp', 'skill' or 'plugin'. An override is
 * stored per department or member for every kind; each page reads and writes only its own.
 */
export function useAssignments(kind,run,saving){
  const label=kind==='mcp'?'MCP':kind==='plugin'?'插件':'Skill'
  const all=ref([])
  const loading=ref(false)
  const form=reactive({scopeType:'MEMBER',scopeId:'',revision:0,map:{}})
  const path=()=>'/admin/tooling/assignments/'+encodeURIComponent(form.scopeType)+'/'+encodeURIComponent(form.scopeId)
  let loadSeq=0
  function show(row){form.revision=row.revision;form.map={...(row[kind]||{})}}
  function reset(){loadSeq++;loading.value=false;Object.assign(form,{scopeType:'MEMBER',scopeId:'',revision:0,map:{}})}
  async function loadAll(){all.value=await api('/admin/tooling/assignments')}
  async function loadScope(){
    const seq=++loadSeq
    const scopeType=form.scopeType,scopeId=form.scopeId
    if(!scopeId){loading.value=false;Object.assign(form,{revision:0,map:{}});return}
    loading.value=true
    try{
      const row=await run(()=>api('/admin/tooling/assignments/'+encodeURIComponent(scopeType)+'/'+encodeURIComponent(scopeId)))
      if(seq!==loadSeq||form.scopeType!==scopeType||form.scopeId!==scopeId)return
      show(row)
    }catch{}
    finally{if(seq===loadSeq)loading.value=false}
  }
  function state(id){
    if(!(id in form.map))return 'inherit'
    return form.map[id]?'on':'off'
  }
  function setState(id,value){
    if(value==='inherit')delete form.map[id]
    else form.map[id]=value==='on'
  }
  async function save(){
    if(!form.scopeId){Message.error(form.scopeType==='MEMBER'?'请选择账号':'请选择部门');return}
    if(loading.value){Message.error('关联规则还在加载，请稍后再保存');return}
    saving.value=true
    try{
      // null leaves the other kinds' part of the override as it is.
      const body={expectedRevision:form.revision,mcp:kind==='mcp'?form.map:null,skill:kind==='skill'?form.map:null,plugin:kind==='plugin'?form.map:null}
      show(await run(()=>api(path(),{method:'PUT',body:JSON.stringify(body)})))
      await loadAll()
      Message.success((kind==='plugin'?label:label+' ')+(form.scopeType==='MEMBER'?'账号关联已保存':'部门规则已保存'))
    }catch{}finally{saving.value=false}
  }
  return reactive({label,kind,all,form,loading,count:computed(()=>all.value.length),reset,loadAll,loadScope,state,setState,save})
}
