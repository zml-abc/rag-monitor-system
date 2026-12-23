<script setup lang="ts">
import { computed } from 'vue'
import type { FormToastKind } from './formFeedback'

const props = withDefaults(defineProps<{ text: string; kind?: FormToastKind }>(), { kind: 'info' })

const kindClass = computed(() => `form-toast-${props.kind}`)
</script>

<template>
  <Transition name="toast">
    <div v-if="text" class="form-toast" :class="kindClass" role="status" aria-live="polite">
      {{ text }}
    </div>
  </Transition>
</template>