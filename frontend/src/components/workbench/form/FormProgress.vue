<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{ active: boolean; label?: string; percent?: number | null; stage?: string }>(),
  { label: '处理中', percent: null, stage: '' },
)

const value = computed(() => {
  if (props.percent === null || props.percent === undefined) return null
  return Math.max(0, Math.min(100, Math.round(props.percent)))
})
const text = computed(() => (value.value === null ? props.label : `${props.label} ${value.value}%`))
const barWidth = computed(() => (value.value === null ? 32 : Math.max(2, value.value)))
</script>

<template>
  <span v-if="active" class="form-inline-progress" role="status" aria-live="polite" :title="stage || text">
    <i class="form-inline-spinner" aria-hidden="true"></i>
    <span class="form-inline-text">{{ text }}</span>
    <span v-if="stage" class="form-inline-stage">{{ stage }}</span>
    <span class="form-inline-track" :class="{ 'is-indeterminate': value === null }" aria-hidden="true">
      <i :style="{ width: `${barWidth}%` }"></i>
    </span>
  </span>
</template>
