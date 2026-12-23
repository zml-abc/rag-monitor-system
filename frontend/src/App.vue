<script setup lang="ts">
import { onMounted } from 'vue'

onMounted(() => {
  document.body.dataset.page = 'monitor'
})
</script>

<template>
  <router-view />
</template>