<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElNotification } from 'element-plus'
import { getMonitorSummary } from '@/api/aiReply'
import type { MonitorSummary, MonitorTab } from '@/api/aiReplyTypes'
import ExpandText from '../ExpandText.vue'
import MonitorSettings from './MonitorSettings.vue'

const emit = defineEmits<{ navigate: [tab: MonitorTab]; changed: [] }>()

const summary = ref<MonitorSummary | null>(null)
const messageTab = ref<'answered' | 'pending'>('answered')
const messagePanel = ref<HTMLElement | null>(null)
const messagePulse = ref(false)
const loading = ref(true)
const error = ref('')
let timer: number | undefined
let messagePulseTimer: number | undefined
let previousPending: number | null = null
let polling = false

const metrics = computed(() => {
  const value = summary.value
  return {
    pending: value?.pending ?? 0,
    answered: value?.answered24h ?? 0,
    rate: value?.matchRate ?? 0,
    errors: value?.modelErrors ?? 0,
    total: value?.totalQuestions30d ?? 0,
    latency: value?.avgLatencySeconds ?? 0,
  }
})

const answeredRows = computed(() => summary.value?.answered ?? [])
const pendingRows = computed(() => summary.value?.pendingRows ?? [])
const autoReplyRate = computed(() => summary.value?.autoReplyRate ?? 0)
const pendingTeaser = computed(() =>
  pendingRows.value
    .slice(0, 3)
    .map((ticket) => `#${ticket.id} ${ticket.question}`)
    .join(' · '),
)

async function load(notifyNew = false): Promise<void> {
  if (polling) return
  polling = true
  if (!notifyNew) loading.value = true
  error.value = ''
  try {
    const next = await getMonitorSummary()
    const was = previousPending
    previousPending = next.pending
    summary.value = next
    if (notifyNew && was != null && next.pending > was) {
      const latest = next.pendingRows[0]
      ElNotification({
        title: `新的待处理工单 · ${next.pending - was} 条`,
        message: latest ? `#${latest.id} ${latest.question}` : '打开待处理查看详情',
        type: 'warning',
        duration: 6000,
      })
    }
  } catch {
    error.value = '监测数据读取失败，请检查接口状态。'
  } finally {
    polling = false
    if (!notifyNew) loading.value = false
  }
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => {
    if (!loading.value) void load(true)
  }, 15000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
  if (messagePulseTimer) window.clearTimeout(messagePulseTimer)
})

async function focusMessages(kind: 'received' | 'answered'): Promise<void> {
  if (kind === 'answered') messageTab.value = 'answered'
  await nextTick()
  messagePanel.value?.scrollIntoView({
    behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
    block: 'nearest',
  })
  messagePulse.value = true
  if (messagePulseTimer) window.clearTimeout(messagePulseTimer)
  messagePulseTimer = window.setTimeout(() => {
    messagePulse.value = false
  }, 1800)
}

defineExpose({ focusMessages })
</script>

<template>
  <div class="mon-panel mon-panel-overview wb-monitor-panel">
    <div v-if="error" class="mon-error" role="alert">{{ error }}</div>

    <div class="hub-grid">
      <section ref="messagePanel" class="panel glass message-panel" :class="{ 'is-focus-target': messagePulse }">
        <div class="panel-head message-head">
          <div class="message-head-title">消息监控</div>
          <button type="button" class="link bare-link" @click="emit('navigate', 'reply')">
            查看待处理 {{ metrics.pending }} →
          </button>
        </div>

        <div class="seg-row">
          <button
            type="button"
            class="seg"
            :class="{ active: messageTab === 'answered' }"
            @click="messageTab = 'answered'"
          >
            已回答 <span>{{ metrics.answered }}</span>
          </button>
          <button
            type="button"
            class="seg"
            :class="{ active: messageTab === 'pending' }"
            @click="messageTab = 'pending'"
          >
            待处理 <span class="warm">{{ metrics.pending }}</span>
          </button>
          <span class="seg-note">近 24 小时 · 自动回复 {{ autoReplyRate }}%</span>
        </div>

        <div v-if="metrics.pending" class="pending-teaser">
          <span class="pt-count">{{ metrics.pending }}</span>
          <div class="pt-copy">
            <div class="pt-title">待处理 · 最近 3 条</div>
            <ExpandText class="pt-desc" :text="pendingTeaser" />
          </div>
          <button type="button" class="pt-link" @click="emit('navigate', 'reply')">去处理 →</button>
        </div>

        <div v-if="messageTab === 'answered'" class="answered-list">
          <div v-for="row in answeredRows" :key="row.id" class="answered-row">
            <div class="aq-main">
              <ExpandText class="aq-title" :text="row.question" />
              <div v-if="row.conversationName || row.askerName" class="aq-meta">
                <span v-if="row.conversationName" class="aq-group">{{ row.conversationName }}</span>
                <span v-if="row.conversationName && row.askerName" class="aq-meta-sep">·</span>
                <span v-if="row.askerName" class="aq-asker">{{ row.askerName }}</span>
              </div>
              <ExpandText class="aq-answer" :text="row.answer" />
            </div>
            <div class="a-side">
              <div class="a-time">{{ row.time }}</div>
              <div class="a-tag">已自动回复</div>
            </div>
            <div class="a-arrow">→</div>
          </div>
          <div v-if="loading" class="empty-state">正在读取消息…</div>
          <div v-else-if="!answeredRows.length" class="empty-state">
            还没有已回答记录。可以到「知识补充」右侧的问答测试里试一条。
          </div>
        </div>

        <div v-else class="answered-list">
          <button
            v-for="ticket in pendingRows"
            :key="ticket.id"
            type="button"
            class="answered-row pending-row"
            @click="emit('navigate', 'reply')"
          >
            <div class="aq-main">
              <ExpandText class="aq-title" :text="ticket.question" />
              <ExpandText class="aq-answer" :text="`${ticket.conversationName ? ticket.conversationName + ' · ' : ''}${ticket.askerName || ticket.asker} · ${ticket.subtype}`" />
            </div>
            <div class="a-side">
              <div class="a-time">{{ ticket.time }}</div>
              <div class="a-tag warm-text">待处理</div>
            </div>
            <div class="a-arrow">→</div>
          </button>
          <div v-if="loading" class="empty-state">正在读取工单…</div>
          <div v-else-if="!pendingRows.length" class="empty-state">没有待处理工单。</div>
        </div>

        <div class="panel-foot">
          <span>自动回复 {{ autoReplyRate }}% · 转人工 {{ summary?.handoffRate ?? 0 }}%</span>
          <span>{{ metrics.answered }} ANSWERED</span>
        </div>
      </section>

      <MonitorSettings embedded @changed="emit('changed')" />
    </div>
  </div>
</template>

<style scoped>
.mon-panel.wb-monitor-panel {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.message-head {
  align-items: center;
  padding-bottom: 8px;
}

.message-head-title {
  color: rgba(var(--ink-rgb), 0.9);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  letter-spacing: 0.04em;
}

.message-panel.is-focus-target {
  outline: 2px solid transparent;
  outline-offset: 2px;
  animation: message-panel-focus 1.8s ease-out;
}

@keyframes message-panel-focus {
  0% {
    outline-color: rgba(var(--warm-rgb), 0.88);
    outline-offset: 2px;
  }

  55% {
    outline-color: rgba(var(--warm-rgb), 0.55);
    outline-offset: 4px;
  }

  100% {
    outline-color: rgba(var(--warm-rgb), 0);
    outline-offset: 8px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .message-panel.is-focus-target {
    outline-color: rgba(var(--warm-rgb), 0.65);
    animation: none;
  }
}

.mon-error {
  padding: 7px 11px;
  border-radius: 9px;
  border: 1px solid rgba(251, 113, 133, 0.18);
  background: rgba(251, 113, 133, 0.05);
  color: rgba(251, 179, 190, 0.78);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.bare-link,
.pt-link,
.seg,
.pending-row,
.module-card {
  font-family: var(--font-ui);
  cursor: pointer;
}

.bare-link,
.pt-link {
  border: 0;
  background: none;
  padding: 0;
}

.link.bare-link {
  color: rgba(var(--ink-rgb), 0.56);
}

.seg {
  border: 1px solid rgba(var(--ink-rgb), 0.09);
}

.pending-row {
  width: 100%;
  border: 0;
  background: none;
  text-align: left;
  color: inherit;
}

.pending-row:hover {
  background: rgba(var(--ink-rgb), 0.025);
}

.warm-text {
  color: rgba(var(--warm-rgb), 0.72);
}

.module-card {
  width: 100%;
  border: 1px solid var(--line-strong);
  border-top-color: rgba(255, 246, 232, 0.28);
  border-left-color: rgba(236, 248, 248, 0.24);
  color: inherit;
  text-align: left;
  font-family: var(--font-ui);
  cursor: pointer;
}

.module-card:hover {
  background: linear-gradient(135deg, rgba(var(--ink-rgb), 0.075), rgba(var(--ink-rgb), 0.03));
}

.answered-list {
  overflow-y: auto;
}

.hub-grid > :deep(.mon-panel-settings) {
  min-height: 0;
  height: 100%;
}
</style>
