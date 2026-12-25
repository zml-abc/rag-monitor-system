<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import WbIcon from './WbIcon.vue'
import { useBotStatusStore } from '@/stores/botStatus'
import { useBotTaskStore } from '@/stores/botTasks'
import type { BotTone } from '@/utils/botHealth'

interface StatusCheck {
  key: string
  tone: BotTone
  label: string
  tail: string
}

const store = useBotStatusStore()
const taskStore = useBotTaskStore()

function timePart(value: string): string {
  return value && value.length >= 19 ? value.slice(11, 19) : value || '—'
}

const checks = computed<StatusCheck[]>(() => {
  const settings = store.settings
  const conn = store.connection
  if (!settings || !conn) {
    return [
      store.error
        ? { key: 'api', tone: 'danger', label: '状态接口', tail: '读取失败' }
        : { key: 'api', tone: 'muted', label: '状态接口', tail: '检测中' },
    ]
  }

  const items: StatusCheck[] = []
  if (!settings.enabled) {
    items.push({ key: 'enabled', tone: 'muted', label: '机器人启用', tail: '已停用' })
  } else if (!settings.configured) {
    items.push({ key: 'credentials', tone: 'danger', label: '凭证配置', tail: '需处理' })
  } else {
    items.push({ key: 'credentials', tone: 'ok', label: '凭证配置', tail: '通过' })
  }

  if (store.error) {
    items.push({ key: 'link', tone: 'danger', label: '长连接', tail: '待确认' })
  } else if (conn.connected && conn.state === 'ready') {
    items.push({ key: 'link', tone: 'ok', label: '长连接', tail: '在线' })
  } else if (conn.state === 'connecting' || conn.state === 'subscribing') {
    items.push({ key: 'link', tone: 'warn', label: '长连接', tail: '连接中' })
  } else if (conn.state === 'reconnect_wait') {
    items.push({ key: 'link', tone: 'danger', label: '长连接', tail: '掉线' })
  } else if (conn.state === 'stopped') {
    items.push({ key: 'link', tone: 'danger', label: '长连接', tail: '已停止' })
  } else {
    items.push({ key: 'link', tone: 'danger', label: '长连接', tail: '异常' })
  }

  if (!store.error) {
    if (conn.last_inbound_at && conn.connected && conn.state === 'ready') {
      items.push({ key: 'platform', tone: 'ok', label: '平台通信', tail: '正常' })
    } else if (conn.last_inbound_at) {
      items.push({ key: 'platform', tone: 'warn', label: '平台通信', tail: '已中断' })
    } else {
      items.push({ key: 'platform', tone: 'muted', label: '平台通信', tail: '待确认' })
    }
  }

  if (conn.messages.failed > 0) {
    items.push({ key: 'messages', tone: 'warn', label: '消息处理', tail: '需关注' })
  } else {
    items.push({ key: 'messages', tone: 'ok', label: '消息处理', tail: '正常' })
  }

  if (store.error) {
    items.push({ key: 'api', tone: 'danger', label: '状态接口', tail: '读取失败' })
  } else if (conn.reconnects > 0) {
    items.push({ key: 'reconnects', tone: 'warn', label: '自动重连', tail: `${conn.reconnects} 次` })
  } else {
    items.push({ key: 'reconnects', tone: 'ok', label: '自动重连', tail: '正常' })
  }
  return items
})

const primaryTask = computed(() => taskStore.active[0] ?? null)
const taskHeadline = computed(() => {
  const task = primaryTask.value
  if (task) return task.parseStage || task.fileName
  if (taskStore.error) return '任务进度读取失败'
  if (taskStore.loading && !taskStore.stats) return '正在读取任务进度…'
  const latest = taskStore.recent[0]
  if (latest) return `最近：${latest.fileName}`
  return '当前没有进行中的任务'
})
const taskSubline = computed(() => {
  const task = primaryTask.value
  if (task) return `《${task.fileName}》${task.groupName ? ` · ${task.groupName}` : ''}`
  const latest = taskStore.recent[0]
  if (latest) return `${latest.parseStatus === 'error' ? '最近失败' : '最近完成'} · ${timePart(latest.updatedAt)}`
  return '收到群文件后会自动开始解析'
})
const taskPercent = computed(() => {
  const task = primaryTask.value
  if (!task || task.parseStatus !== 'parsing') return null
  const percent = Math.max(0, Math.min(100, Math.round(Number(task.parsePercent) || 0)))
  return percent > 0 ? percent : null
})

onMounted(() => {
  taskStore.start()
})

onBeforeUnmount(() => {
  taskStore.stop()
})
</script>

<template>
  <section class="bot-strip glass" :class="`tone-${store.health.tone}`" aria-label="机器人状态">
    <div class="strip-status">
      <div class="strip-orb" :class="{ pulsing: store.health.pulsing }">
        <WbIcon name="bot" :size="18" />
      </div>
      <div class="strip-copy">
        <div class="strip-title-row">
          <strong>{{ store.health.title }}</strong>
          <span class="strip-badge" :class="store.health.tone">
            <i :class="{ pulsing: store.health.pulsing }" aria-hidden="true"></i>
            {{ store.health.badge }}
          </span>
          <button
            type="button"
            class="strip-refresh"
            :disabled="store.manualRefreshing || store.loading"
            @click="store.refresh(true)"
          >
            {{ store.manualRefreshing ? '刷新中…' : '刷新' }}
          </button>
          <button
            v-if="store.canReconnect"
            type="button"
            class="strip-refresh"
            :disabled="store.reconnecting"
            @click="store.reconnect()"
          >
            {{ store.reconnecting ? '重连中…' : '重连' }}
          </button>
        </div>
        <span class="strip-detail">{{ store.health.detail }}</span>
      </div>
    </div>

    <div class="strip-task">
      <div class="strip-task-head">
        <span>{{ primaryTask ? '当前任务' : '任务进度' }}</span>
        <em v-if="taskPercent !== null">{{ taskPercent }}%</em>
        <em v-else>{{ primaryTask ? '进行中' : '待命中' }}</em>
      </div>
      <div class="strip-task-title">{{ taskHeadline }}</div>
      <div class="strip-task-sub">{{ taskSubline }}</div>
      <div class="strip-track" aria-hidden="true">
        <span :style="{ width: `${taskPercent ?? 0}%` }"></span>
      </div>
    </div>

    <div class="strip-checks">
      <div class="strip-checks-head">异常检测</div>
      <div class="strip-check-grid">
        <div v-for="check in checks" :key="check.key" class="strip-check" :class="check.tone">
          <i aria-hidden="true"></i>
          <span>{{ check.label }}</span>
          <em>{{ check.tail }}</em>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.bot-strip {
  flex: 0 0 auto;
  display: grid;
  grid-template-columns: minmax(250px, 0.95fr) minmax(168px, 0.52fr) minmax(0, 1.55fr);
  overflow: hidden;
  align-items: stretch;
  width: 100%;
  min-width: 0;
  padding: 14px 6px;
  border-radius: 18px;
  box-sizing: border-box;
}

.strip-status,
.strip-task,
.strip-checks {
  min-width: 0;
  padding: 2px 16px;
}

.strip-task,
.strip-checks {
  border-left: 1px solid rgba(var(--ink-rgb), 0.08);
}

.strip-status {
  display: flex;
  align-items: center;
  gap: 12px;
}

.strip-orb {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  display: grid;
  place-items: center;
  border-radius: 14px;
  border: 1px solid rgba(var(--aqua-rgb), 0.16);
  background: rgba(var(--aqua-rgb), 0.1);
  color: rgba(var(--aqua-rgb), 0.95);
}

.strip-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.strip-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.strip-title-row strong {
  color: rgba(var(--ink-rgb), 0.92);
  font-size: max(calc(14px * var(--fs, 1)), var(--fs-floor, 14px));
  font-weight: 650;
}

.strip-detail {
  overflow: hidden;
  color: rgba(var(--ink-rgb), 0.5);
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  text-overflow: ellipsis;
  white-space: nowrap;
}

.strip-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: rgba(var(--ink-rgb), 0.62);
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  font-weight: 650;
}

.strip-badge i,
.strip-check i {
  width: 8px;
  height: 8px;
  flex: 0 0 8px;
  border-radius: 50%;
  background: currentColor;
}

.strip-badge.ok { color: #1f9d6a; }
.strip-badge.warn { color: #c4891a; }
.strip-badge.danger { color: #d14b4b; }

.strip-badge.ok i,
.strip-check.ok i {
  background: #1f9d6a;
  box-shadow: 0 0 0 3px rgba(31, 157, 106, 0.16);
}

.strip-badge.warn i,
.strip-check.warn i {
  background: #d4a017;
  box-shadow: 0 0 0 3px rgba(212, 160, 23, 0.16);
}

.strip-badge.danger i,
.strip-check.danger i {
  background: #d14b4b;
  box-shadow: 0 0 0 3px rgba(209, 75, 75, 0.16);
}

.strip-badge.muted i,
.strip-check.muted i {
  background: rgba(var(--ink-rgb), 0.35);
}

.strip-badge i.pulsing {
  animation: strip-light-pulse 1.8s ease-in-out infinite;
}

@keyframes strip-light-pulse {
  0%,
  100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.45; transform: scale(0.78); }
}

.strip-refresh {
  height: 24px;
  padding: 0 9px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.68);
  font: inherit;
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  cursor: pointer;
}

.strip-refresh:hover:not(:disabled) {
  border-color: rgba(var(--ink-rgb), 0.22);
  color: rgba(var(--ink-rgb), 0.88);
}

.strip-refresh:disabled {
  opacity: 0.55;
  cursor: default;
}

.strip-task-head,
.strip-checks-head {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
}

.strip-task-title,
.strip-task-sub {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.strip-task-title {
  margin-top: 6px;
  color: rgba(var(--ink-rgb), 0.88);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
}

.strip-task-sub {
  margin-top: 2px;
  color: rgba(var(--ink-rgb), 0.46);
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
}

.strip-track {
  height: 3px;
  margin-top: 10px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.08);
}

.strip-track span {
  display: block;
  height: 100%;
  background: rgba(var(--aqua-rgb), 0.8);
}

.strip-checks {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 8px;
}

.strip-check-grid {
  display: flex;
  flex-wrap: nowrap;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.strip-check {
  display: inline-flex;
  align-items: center;
  flex: 0 0 auto;
  gap: 5px;
  min-width: 0;
  color: rgba(var(--ink-rgb), 0.62);
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  white-space: nowrap;
}

.strip-check em {
  font-style: normal;
  font-weight: 650;
  color: rgba(var(--ink-rgb), 0.5);
}

.strip-check.ok em { color: #1f9d6a; }
.strip-check.warn em { color: #c4891a; }
.strip-check.danger em { color: #d14b4b; }

@media (max-width: 1180px) {
  .bot-strip {
    grid-template-columns: 1fr;
    padding: 12px 4px;
  }

  .strip-task,
  .strip-checks {
    border-left: 0;
    border-top: 1px solid rgba(var(--ink-rgb), 0.08);
    padding-top: 10px;
    margin-top: 8px;
  }

  .strip-check-grid {
    flex-wrap: wrap;
    gap: 8px 12px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .strip-badge i.pulsing {
    animation: none;
  }
}
</style>
