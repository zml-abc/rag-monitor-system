<script setup lang="ts">
import WbIcon from './WbIcon.vue'
import { useBotStatusStore } from '@/stores/botStatus'

const emit = defineEmits<{ open: [] }>()
const store = useBotStatusStore()
</script>

<template>
  <button
    type="button"
    class="bot-status-chip"
    :class="store.health.tone"
    :title="`${store.health.title}。点击查看任务/状态管理`"
    :aria-label="`机器人${store.health.badge}，点击查看任务/状态管理`"
    @click="emit('open')"
  >
    <WbIcon name="bot" :size="15" />
    <i :class="{ pulsing: store.health.pulsing }" aria-hidden="true"></i>
    <span>{{ store.health.badge }}</span>
  </button>
</template>

<style scoped>
.bot-status-chip {
  height: 30px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 10px 0 8px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: rgba(var(--ink-rgb), 0.035);
  color: rgba(var(--ink-rgb), 0.7);
  font: inherit;
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  font-weight: 650;
  cursor: pointer;
}

.bot-status-chip i {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
  box-shadow: 0 0 0 3px rgba(31, 157, 106, 0.14);
}

.bot-status-chip.ok {
  color: #1f9d6a;
  border-color: rgba(31, 157, 106, 0.28);
  background: rgba(31, 157, 106, 0.1);
}

.bot-status-chip.warn {
  color: #c4891a;
  border-color: rgba(196, 137, 26, 0.28);
  background: rgba(196, 137, 26, 0.1);
}

.bot-status-chip.warn i {
  box-shadow: 0 0 0 3px rgba(212, 160, 23, 0.14);
}

.bot-status-chip.danger {
  color: #d14b4b;
  border-color: rgba(209, 75, 75, 0.28);
  background: rgba(209, 75, 75, 0.1);
}

.bot-status-chip.danger i {
  box-shadow: 0 0 0 3px rgba(209, 75, 75, 0.14);
}

.bot-status-chip i.pulsing {
  animation: bot-chip-pulse 1.8s ease-in-out infinite;
}

@keyframes bot-chip-pulse {
  0%,
  100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.45; transform: scale(0.78); }
}

@media (prefers-reduced-motion: reduce) {
  .bot-status-chip i.pulsing {
    animation: none;
  }
}
</style>
