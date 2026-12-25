<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps<{ text: string }>()

const root = ref<HTMLElement | null>(null)
const body = ref<HTMLElement | null>(null)
const expanded = ref(false)
const overflowing = ref(false)
let observer: ResizeObserver | undefined

function measure(): void {
  const node = body.value
  if (!node || expanded.value) return
  overflowing.value = node.scrollWidth > node.clientWidth + 1
}

async function refresh(): Promise<void> {
  await nextTick()
  measure()
}

function toggle(): void {
  expanded.value = !expanded.value
  if (!expanded.value) void refresh()
}

onMounted(() => {
  void refresh()
  if (root.value && typeof ResizeObserver !== 'undefined') {
    observer = new ResizeObserver(() => measure())
    observer.observe(root.value)
  }
})

onBeforeUnmount(() => {
  observer?.disconnect()
})

watch(() => props.text, () => {
  expanded.value = false
  void refresh()
})
</script>

<template>
  <div ref="root" class="expand-text" :class="{ open: expanded }">
    <div ref="body" class="expand-text-body">{{ text }}</div>
    <button
      v-if="overflowing || expanded"
      type="button"
      class="expand-text-toggle"
      @click.stop="toggle"
    >
      {{ expanded ? '收起' : '展开' }}
    </button>
  </div>
</template>

<style scoped>
.expand-text {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  min-width: 0;
}

.expand-text-body {
  min-width: 0;
  flex: 1;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.expand-text.open .expand-text-body {
  white-space: normal;
  overflow: visible;
  text-overflow: unset;
  word-break: break-word;
}

.expand-text-toggle {
  flex: 0 0 auto;
  border: 0;
  background: none;
  padding: 0;
  color: rgba(var(--warm-rgb), 0.82);
  font-family: var(--font-ui);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  cursor: pointer;
  line-height: 1.4;
}
</style>
