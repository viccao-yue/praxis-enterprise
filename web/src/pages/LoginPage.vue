<script setup>
import {reactive,ref} from 'vue'
import {Message} from '@arco-design/web-vue'
import {post} from '../api'
import {useConsole} from '../console'
const {me,error,run,load}=useConsole()
const busy=ref(false),showPassword=ref(false)
const loginForm=reactive({email:'',password:''}),passwordForm=reactive({currentPassword:'',newPassword:''})
async function login(){busy.value=true;try{await run(async()=>{me.value=await post('/auth/browser-login',loginForm);loginForm.password='';await load()})}catch{}finally{busy.value=false}}
async function changePassword(){try{await run(()=>post('/auth/change-password',passwordForm));me.value=null;Object.assign(passwordForm,{currentPassword:'',newPassword:''});Message.success('密码已设置，请重新登录')}catch{}}
</script>

<template>
<main class="login-shell">
  <section class="login-brand">
    <div class="login-ring login-ring-1"></div>
    <div class="login-ring login-ring-2"></div>
    <div class="login-lockup animate">
      <img class="login-logo" src="/kaiwu-wordmark.png?v=2" alt="开物 Praxis"/>
    </div>
    <div class="login-copy">
      <div class="login-eyebrow animate d1"><i></i>企业控制台</div>
      <h1 class="animate d1">开物成务</h1>
      <p class="login-slogan animate d2">洞察事物之理，成就企业之务。</p>
      <ul class="login-feat animate d3">
        <li>成员与部门统一治理</li>
        <li>角色权限与操作审计</li>
        <li>企业模型服务配置</li>
      </ul>
    </div>
    <div class="login-brand-foot">
      <span>KAIWU PRAXIS</span>
      <span><span class="login-dot"></span>服务正常</span>
    </div>
  </section>
  <section class="login-form-side">
    <div class="login-form-wrap">
      <div class="login-form-head animate">
        <h2>{{me?'设置登录密码':'登录'}}</h2>
        <p>{{me?'请设置至少 12 位的新密码后继续':'使用企业管理员账号进入控制台'}}</p>
      </div>
      <form autocomplete="on" novalidate @submit.prevent="me?changePassword():login()">
        <template v-if="!me">
          <div class="login-field animate d1" :class="{'is-invalid':!!error}">
            <label for="login-account">账号</label>
            <div class="login-control">
              <input id="login-account" v-model="loginForm.email" type="text" autocomplete="username" spellcheck="false" placeholder="邮箱或登录用户名" @input="error=''"/>
            </div>
          </div>
          <div class="login-field animate d2" :class="{'is-invalid':!!error}">
            <label for="login-password">密码</label>
            <div class="login-control has-action">
              <input id="login-password" v-model="loginForm.password" :type="showPassword?'text':'password'" autocomplete="current-password" placeholder="请输入登录密码" @input="error=''"/>
              <button class="login-reveal" type="button" :aria-label="showPassword?'隐藏密码':'显示密码'" :aria-pressed="showPassword" @click="showPassword=!showPassword">
                <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
                  <path d="M2 10s2.9-5 8-5 8 5 8 5-2.9 5-8 5-8-5-8-5Z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"/>
                  <circle cx="10" cy="10" r="2.3" stroke="currentColor" stroke-width="1.4"/>
                  <path v-if="showPassword" d="M4 16 16 4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>
                </svg>
              </button>
            </div>
          </div>
        </template>
        <template v-else>
          <div class="login-field animate d1" :class="{'is-invalid':!!error}">
            <label for="login-temp">临时密码</label>
            <div class="login-control">
              <input id="login-temp" v-model="passwordForm.currentPassword" type="password" autocomplete="current-password"/>
            </div>
          </div>
          <div class="login-field animate d2" :class="{'is-invalid':!!error}">
            <label for="login-new">新密码（至少 12 位）</label>
            <div class="login-control">
              <input id="login-new" v-model="passwordForm.newPassword" type="password" autocomplete="new-password"/>
            </div>
          </div>
        </template>
        <div v-if="error" class="login-alert is-on" role="alert">
          <svg width="15" height="15" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <circle cx="8" cy="8" r="7" stroke="currentColor" stroke-width="1.4"/>
            <path d="M8 4.6v4.2M8 11.4v.2" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>
          </svg>
          <span>{{error}}</span>
        </div>
        <button class="login-submit animate d3" type="submit" :disabled="busy">{{busy?(me?'保存中…':'登录中…'):(me?'设置密码':'登 录')}}</button>
      </form>
    </div>
  </section>
</main>
</template>
