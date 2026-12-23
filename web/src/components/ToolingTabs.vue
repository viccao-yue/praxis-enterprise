<script setup>
defineProps({modelValue:{type:String,required:true}})
defineEmits(['update:modelValue'])
</script>

<template>
<nav class="tooling-tabs" aria-label="工具下发分页">
  <button type="button" class="tooling-tab" :class="{active:modelValue==='catalog'}" @click="$emit('update:modelValue','catalog')">目录</button>
  <button type="button" class="tooling-tab" :class="{active:modelValue==='accounts'}" @click="$emit('update:modelValue','accounts')">按账号</button>
  <button type="button" class="tooling-tab" :class="{active:modelValue==='departments'}" @click="$emit('update:modelValue','departments')">按部门</button>
</nav>
</template>
