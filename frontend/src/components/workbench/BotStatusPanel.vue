<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import WbIcon from './WbIcon.vue'
import type { ArchiveFileTaskView } from '@/api/archive'
import { useBotStatusStore } from '@/stores/botStatus'
import { useBotTaskStore } from '@/stores/botTasks'
import type { BotTone } from '@/utils/botHealth'

interface StatusCheck {
  key: string
  tone: BotTone
  label: string
  detail: string
  tail: string
  mark: string
}

const store = useBotStatusStore()
const taskStore = useBotTaskStore()
const emit = defineEmits<{
  'open-messages': [kind: 'received' | 'answered']
}>()
const now = ref(Date.now())
const taskDialogOpen = ref(false)
const taskCardRef = ref<HTMLButtonElement | null>(null)
const taskCloseButton = ref<HTMLButtonElement | null>(null)
let clockTimer: number | undefined

function stateLabel(state: string): string {
  switch (state) {
    case 'ready':
      return '在线'
    case 'connecting':
      return '连接中'
    case 'subscribing':
      return '身份验证中'
    case 'reconnect_wait':
      return '掉线重连中'
    case 'stopped':
      return '已停止'
    default:
      return state || '未知'
  }
}

function timePart(value: string): string {
  return value && value.length >= 19 ? value.slice(11, 19) : value || '—'
}

function parseServerDate(value: string): number | null {
  if (!value) return null
  const normalized = value.includes('T') ? value : value.replace(' ', 'T')
  const stamp = new Date(normalized).getTime()
  return Number.isFinite(stamp) ? stamp : null
}

function durationText(totalSeconds: number): string {
  const seconds = Math.max(0, Math.floor(totalSeconds))
  if (seconds < 60) return `${seconds} 秒`
  if (seconds < 3600) return `${Math.floor(seconds / 60)} 分 ${seconds % 60} 秒`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} 小时 ${Math.floor((seconds % 3600) / 60)} 分`
  return `${Math.floor(seconds / 86400)} 天 ${Math.floor((seconds % 86400) / 3600)} 小时`
}

function clampPercent(value: number): number {
  const number = Number(value)
  if (!Number.isFinite(number)) return 0
  return Math.max(0, Math.min(100, Math.round(number)))
}

function taskStatusLabel(status: string): string {
  switch (status) {
    case 'pending':
      return '排队等待'
    case 'downloading':
      return '正在下载'
    case 'uploading':
      return '正在上传'
    case 'parsing':
      return '正在解析'
    case 'parsed':
      return '解析完成'
    case 'error':
      return '解析失败'
    default:
      return status || '未知状态'
  }
}

function taskStageText(task: ArchiveFileTaskView): string {
  const stage = (task.parseStage || '').trim()
  switch (task.parseStatus) {
    case 'pending':
      return '排队等待下载群文件'
    case 'downloading':
      return '正在从企业微信下载文件'
    case 'uploading':
      return '正在上传文件并提交解析'
    case 'parsing':
      if (!stage) return '正在解析文件内容…'
      if (stage.startsWith('正在') || stage.startsWith('解析')) return stage
      return `正在解析 · ${stage}`
    case 'parsed':
      return stage || '解析完成'
    case 'error':
      return task.parseError || '解析失败'
    default:
      return stage || taskStatusLabel(task.parseStatus)
  }
}

function taskOutcomeLabel(task: ArchiveFileTaskView): string {
  if (task.parseStatus === 'error') return '解析失败'
  if (task.parseStatus === 'parsed') return task.itemCount > 0 ? '解析完成' : '未识别到物品'
  return taskStatusLabel(task.parseStatus)
}

function taskOutcomeTone(task: ArchiveFileTaskView): BotTone {
  if (task.parseStatus === 'error') return 'danger'
  if (task.parseStatus === 'parsed') return task.itemCount > 0 ? 'ok' : 'warn'
  return 'warn'
}

function taskIsIndeterminate(task: ArchiveFileTaskView): boolean {
  return task.parseStatus !== 'parsing' || clampPercent(task.parsePercent) <= 0
}

const connectedDuration = computed(() => {
  const conn = store.connection
  if (!conn?.connected) return '—'
  const started = parseServerDate(conn.connected_at)
  if (started === null) return '—'
  return durationText((now.value - started) / 1000)
})

const connectedSinceShort = computed(() => {
  const conn = store.connection
  if (!conn?.connected) return '当前未连接'
  const started = parseServerDate(conn.connected_at)
  if (started === null) return conn.connected_at ? `自 ${conn.connected_at}` : '已建立连接'
  return `自 ${timePart(conn.connected_at)} 起`
})

const lastInboundShort = computed(() => timePart(store.connection?.last_inbound_at || ''))
const lastInboundFull = computed(() => store.connection?.last_inbound_at || '—')
const connectedAtText = computed(() => store.connection?.connected_at || '—')
const lastErrorText = computed(() => store.connection?.last_error?.trim() || '无')
const botIdText = computed(() => store.settings?.bot_id || '未配置')
const credentialsText = computed(() => {
  const settings = store.settings
  if (!settings) return '—'
  return settings.has_secret && settings.bot_id ? '已配置' : '不完整'
})
const enabledText = computed(() => {
  const settings = store.settings
  if (!settings) return '—'
  return settings.enabled ? '已启用' : '已停用'
})
const stateText = computed(() => (store.connection ? stateLabel(store.connection.state) : '—'))
const wsUrlText = computed(() => store.settings?.ws_url || '—')
const concurrencyText = computed(() => (store.settings ? `${store.settings.max_concurrent} 路` : '—'))
const timeoutText = computed(() => (store.settings ? `${store.settings.timeout_seconds} 秒` : '—'))
const framesText = computed(() => {
  const conn = store.connection
  return conn ? `${conn.sent_frames} 发 / ${conn.received_frames} 收` : '—'
})
const messageCells = computed(() => {
  const messages = store.connection?.messages
  return [
    { label: '收到', value: messages?.received ?? '—', danger: false, action: 'received' as const },
    { label: '已回答', value: messages?.answered ?? '—', danger: false, action: 'answered' as const },
    { label: '未命中', value: messages?.no_match ?? '—', danger: false },
    { label: '静默', value: messages?.silent ?? '—', danger: false },
    { label: '重复', value: messages?.duplicated ?? '—', danger: false },
    { label: '失败', value: messages?.failed ?? '—', danger: (messages?.failed ?? 0) > 0 },
  ]
})
const reconnectLabel = computed(() => {
  if (store.reconnecting) return '重连中…'
  return store.connection?.state === 'reconnect_wait' ? '立即重连' : '重新连接'
})
const reconnectFailed = computed(() => store.reconnectMessage.startsWith('重新连接失败'))

const checks = computed<StatusCheck[]>(() => {
  const settings = store.settings
  const conn = store.connection
  const items: StatusCheck[] = []

  if (!settings || !conn) {
    items.push(
      store.error
        ? { key: 'api', tone: 'danger', label: '状态接口', detail: store.error, tail: '读取失败', mark: '!' }
        : { key: 'api', tone: 'muted', label: '状态接口', detail: '正在读取实时状态…', tail: '检测中', mark: '…' },
    )
    return items
  }

  if (!settings.enabled) {
    items.push({
      key: 'enabled',
      tone: 'muted',
      label: '机器人启用',
      detail: '智能机器人未启用，当前不会接收群消息。',
      tail: '已停用',
      mark: '—',
    })
  } else if (!settings.configured) {
    items.push({
      key: 'credentials',
      tone: 'danger',
      label: '凭证配置',
      detail: '缺少机器人凭证或连接地址，无法建立长连接。',
      tail: '需处理',
      mark: '!',
    })
  } else {
    items.push({
      key: 'credentials',
      tone: 'ok',
      label: '凭证配置',
      detail: '机器人凭证与连接地址已配置。',
      tail: '通过',
      mark: '✓',
    })
  }

  if (store.error) {
    items.push({
      key: 'link',
      tone: 'danger',
      label: '长连接',
      detail: '状态接口读取失败，连接状态待确认。',
      tail: '待确认',
      mark: '!',
    })
  } else if (conn.connected && conn.state === 'ready') {
    items.push({
      key: 'link',
      tone: 'ok',
      label: '长连接',
      detail: '企业微信长连接在线，心跳检测正常。',
      tail: '在线',
      mark: '✓',
    })
  } else if (conn.state === 'connecting' || conn.state === 'subscribing') {
    items.push({
      key: 'link',
      tone: 'warn',
      label: '长连接',
      detail: conn.state === 'subscribing' ? '正在完成机器人身份验证…' : '正在建立企业微信长连接…',
      tail: '连接中',
      mark: '…',
    })
  } else if (conn.state === 'reconnect_wait') {
    items.push({
      key: 'link',
      tone: 'danger',
      label: '长连接',
      detail: conn.last_error || '连接已断开，系统正在自动重连。',
      tail: '掉线',
      mark: '!',
    })
  } else if (conn.state === 'stopped') {
    items.push({
      key: 'link',
      tone: 'danger',
      label: '长连接',
      detail: conn.last_error || '长连接已停止，需要重新连接后才能接收群消息。',
      tail: '已停止',
      mark: '!',
    })
  } else {
    items.push({
      key: 'link',
      tone: 'danger',
      label: '长连接',
      detail: `收到未知连接状态：${conn.state || '未知'}`,
      tail: '异常',
      mark: '!',
    })
  }

  if (!store.error) {
    if (conn.last_inbound_at) {
      if (conn.connected && conn.state === 'ready') {
        items.push({
          key: 'platform',
          tone: 'ok',
          label: '平台通信',
          detail: `最近收到平台帧 ${timePart(conn.last_inbound_at)}，心跳检测正常。`,
          tail: '正常',
          mark: '✓',
        })
      } else if (conn.state === 'connecting' || conn.state === 'subscribing') {
        items.push({
          key: 'platform',
          tone: 'warn',
          label: '平台通信',
          detail: `最近一次收到平台帧：${timePart(conn.last_inbound_at)}。`,
          tail: '等待中',
          mark: '…',
        })
      } else {
        items.push({
          key: 'platform',
          tone: 'warn',
          label: '平台通信',
          detail: `最近一次收到平台帧：${timePart(conn.last_inbound_at)}。`,
          tail: '已中断',
          mark: '!',
        })
      }
    } else {
      items.push({
        key: 'platform',
        tone: conn.state === 'ready' ? 'warn' : 'muted',
        label: '平台通信',
        detail: '尚未记录到平台下发帧。',
        tail: '待确认',
        mark: '—',
      })
    }
  }

  if (conn.messages.failed > 0) {
    items.push({
      key: 'messages',
      tone: 'warn',
      label: '消息处理',
      detail: `累计 ${conn.messages.failed} 条消息处理失败，建议查看后端日志。`,
      tail: '需关注',
      mark: '!',
    })
  } else {
    items.push({
      key: 'messages',
      tone: 'ok',
      label: '消息处理',
      detail: `已回复 ${conn.messages.answered} 条，未命中 ${conn.messages.no_match} 条，无失败记录。`,
      tail: '正常',
      mark: '✓',
    })
  }

  if (store.error) {
    items.push({
      key: 'api',
      tone: 'danger',
      label: '状态接口',
      detail: store.error,
      tail: '读取失败',
      mark: '!',
    })
  } else if (conn.reconnects > 0) {
    items.push({
      key: 'reconnects',
      tone: 'warn',
      label: '自动重连',
      detail: `累计触发 ${conn.reconnects} 次断线重连。`,
      tail: '曾重连',
      mark: '!',
    })
  } else {
    items.push({
      key: 'reconnects',
      tone: 'ok',
      label: '自动重连',
      detail: '未发生断线重连。',
      tail: '正常',
      mark: '✓',
    })
  }

  return items
})

const primaryTask = computed<ArchiveFileTaskView | null>(() => taskStore.active[0] ?? null)
const activeTaskCount = computed(() => taskStore.active.length)
const latestFinished = computed<ArchiveFileTaskView | null>(() => taskStore.recent[0] ?? null)
const messageActiveCount = computed(() => Number(store.connection?.messages.active || 0))
const hasTaskActivity = computed(() => Boolean(primaryTask.value) || messageActiveCount.value > 0)
const taskPercent = computed<number | null>(() => {
  const task = primaryTask.value
  if (!task || task.parseStatus !== 'parsing') return null
  const percent = clampPercent(task.parsePercent)
  return percent > 0 ? percent : null
})
const taskIndeterminate = computed(() => hasTaskActivity.value && taskPercent.value === null)
const taskBarStyle = computed(() => (taskPercent.value === null ? {} : { width: `${taskPercent.value}%` }))
const taskVisualState = computed<'active' | 'message' | 'error' | 'idle'>(() => {
  if (primaryTask.value) return 'active'
  if (messageActiveCount.value > 0) return 'message'
  if (taskStore.error) return 'error'
  return 'idle'
})
const heroTaskHeadline = computed(() => {
  const task = primaryTask.value
  if (task) return taskStageText(task)
  if (messageActiveCount.value > 0) return `正在处理群消息 · ${messageActiveCount.value} 条`
  if (taskStore.error) return taskStore.stats ? '任务进度更新失败' : '任务进度读取失败'
  if (taskStore.loading && !taskStore.stats) return '正在读取任务进度…'
  return '当前没有进行中的任务'
})
const heroTaskSubline = computed(() => {
  const task = primaryTask.value
  if (task) {
    const group = task.groupName ? ` · ${task.groupName}` : ''
    return `《${task.fileName}》${group}`
  }
  if (messageActiveCount.value > 0) return '正在生成回复，请稍候…'
  if (taskStore.error) {
    return taskStore.stats ? '当前为上次成功状态，系统会自动重试' : '点击查看详情，系统会自动重试'
  }
  const latest = latestFinished.value
  if (latest) {
    const failed = latest.parseStatus === 'error' || (latest.parseStatus === 'parsed' && latest.itemCount <= 0)
    const label = failed ? '最近任务失败' : '最近完成'
    return `${label}：${latest.fileName} · ${timePart(latest.updatedAt)}`
  }
  return '收到群文件后会自动开始解析'
})
const taskCardLabel = computed(() => {
  const percent = taskPercent.value === null ? '' : `，进度 ${taskPercent.value}%`
  const stale = taskStore.error ? '任务进度更新失败，展示上次状态。' : ''
  return `${stale}${heroTaskHeadline.value}，${heroTaskSubline.value}${percent}。点击查看任务进度详情`
})

function openTaskDialog(): void {
  taskDialogOpen.value = true
  void nextTick(() => taskCloseButton.value?.focus())
}

function closeTaskDialog(): void {
  taskDialogOpen.value = false
  void nextTick(() => taskCardRef.value?.focus())
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && taskDialogOpen.value) closeTaskDialog()
}

onMounted(() => {
  now.value = Date.now()
  taskStore.start()
  window.addEventListener('keydown', onKeydown)
  clockTimer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
})

onBeforeUnmount(() => {
  if (clockTimer !== undefined) window.clearInterval(clockTimer)
  taskStore.stop()
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div class="bot-status" :class="{ 'has-alert': store.error }">
    <section class="bot-hero glass" :class="`tone-${store.health.tone}`">
      <div class="hero-main">
        <div class="hero-left">
          <div class="hero-orb" :class="{ pulsing: store.health.pulsing }">
            <span class="orb-ring" aria-hidden="true"></span>
            <WbIcon name="bot" :size="27" />
          </div>
          <div class="hero-copy" aria-live="polite">
            <div class="hero-kicker">
              BOT STATUS · LIVE
              <span class="hero-badge" :class="store.health.tone">
                <i aria-hidden="true"></i>{{ store.health.badge }}
              </span>
            </div>
            <h2>{{ store.health.title }}</h2>
            <p>{{ store.health.detail }}</p>
          </div>
        </div>

        <button
          ref="taskCardRef"
          type="button"
          class="hero-task"
          :class="[`state-${taskVisualState}`, { 'is-stale': Boolean(taskStore.error) }]"
          :title="taskCardLabel"
          :aria-label="taskCardLabel"
          @click="openTaskDialog"
        >
          <div class="task-head">
            <span class="task-kicker">
              <span v-if="hasTaskActivity" class="task-spinner" aria-hidden="true"></span>
              <span v-else class="task-idle-dot" aria-hidden="true"></span>
              {{ taskStore.error ? (hasTaskActivity ? '任务更新失败' : '任务异常') : hasTaskActivity ? '当前任务' : '任务进度' }}
            </span>
            <span v-if="activeTaskCount > 1" class="task-more">+{{ activeTaskCount - 1 }} 项</span>
            <span v-if="taskPercent !== null" class="task-percent">{{ taskPercent }}%</span>
            <span v-else-if="hasTaskActivity" class="task-percent subtle">进行中</span>
            <span v-else-if="taskVisualState === 'error'" class="task-percent subtle danger">异常</span>
            <span v-else class="task-idle-tag">{{ taskStore.loading && !taskStore.stats ? '读取中' : '待命中' }}</span>
          </div>
          <div class="task-stage">{{ heroTaskHeadline }}</div>
          <div class="task-file">{{ heroTaskSubline }}</div>
          <div
            v-if="hasTaskActivity"
            class="task-track"
            :class="{ indeterminate: taskIndeterminate }"
            role="progressbar"
            :aria-label="heroTaskHeadline"
            :aria-valuemin="taskPercent !== null ? 0 : undefined"
            :aria-valuemax="taskPercent !== null ? 100 : undefined"
            :aria-valuenow="taskPercent !== null ? taskPercent : undefined"
          >
            <span :style="taskBarStyle"></span>
          </div>
          <div v-else class="task-track task-track-idle" aria-hidden="true"></div>
        </button>
      </div>

      <div class="hero-right">
        <div class="live-line">
          <span class="live-dot" :class="{ pulsing: store.health.pulsing }" aria-hidden="true"></span>
          <span>{{ store.manualRefreshing ? '正在刷新…' : store.loading ? '正在检测…' : '实时检测中' }}</span>
          <em>每 3 秒自动刷新</em>
        </div>
        <div class="hero-meta">
          <span>{{ store.error ? '最后成功' : '最后检测' }} {{ store.lastSuccessText }}</span>
          <span>机器人 {{ botIdText }}</span>
        </div>
        <div class="hero-actions">
          <button
            type="button"
            class="bot-btn ghost"
            :disabled="store.manualRefreshing || store.loading"
            @click="store.refresh(true)"
          >
            <WbIcon name="refresh" :size="12" />
            {{ store.manualRefreshing ? '刷新中…' : '立即刷新' }}
          </button>
          <button
            v-if="store.canReconnect"
            type="button"
            class="bot-btn primary"
            :disabled="store.reconnecting"
            @click="store.reconnect()"
          >
            {{ reconnectLabel }}
          </button>
        </div>
      </div>
    </section>

    <div v-if="store.error" class="bot-alert" role="alert">
      <span class="alert-mark" aria-hidden="true">!</span>
      <div class="alert-copy">
        <strong>实时状态检测异常</strong>
        <span>{{ store.error }}</span>
      </div>
      <span class="alert-tail">
        {{ store.lastSuccessAt ? `最后成功 ${store.lastSuccessText}` : '尚未成功读取' }}
      </span>
    </div>
    <div v-else-if="store.reconnectMessage" class="bot-notice" :class="{ error: reconnectFailed }" role="status">
      <span class="notice-dot" aria-hidden="true"></span>
      {{ store.reconnectMessage }}
    </div>

    <div class="bot-metrics">
      <div class="bot-metric glass">
        <div class="bm-top"><span>已连接时长</span><span class="bm-dot" :class="store.health.tone"></span></div>
        <div class="bm-value" :class="{ muted: connectedDuration === '—' }">{{ connectedDuration }}</div>
        <div class="bm-sub">{{ connectedSinceShort }}</div>
      </div>
      <div class="bot-metric glass">
        <div class="bm-top"><span>最近通信</span><span class="bm-dot" :class="store.health.tone"></span></div>
        <div class="bm-value" :class="{ muted: lastInboundShort === '—' }">{{ lastInboundShort }}</div>
        <div class="bm-sub">平台最近一次下发帧</div>
      </div>
      <div class="bot-metric glass">
        <div class="bm-top"><span>自动重连</span><span class="bm-dot" :class="store.connection?.reconnects ? 'warn' : 'ok'"></span></div>
        <div class="bm-value">
          {{ store.connection?.reconnects ?? '—' }}<span v-if="store.connection" class="bm-unit">次</span>
        </div>
        <div class="bm-sub">断线后自动恢复次数</div>
      </div>
      <div class="bot-metric glass">
        <div class="bm-top"><span>异常消息</span><span class="bm-dot" :class="store.connection?.messages.failed ? 'danger' : 'ok'"></span></div>
        <div class="bm-value">
          {{ store.connection?.messages.failed ?? '—' }}<span v-if="store.connection" class="bm-unit">条</span>
        </div>
        <div class="bm-sub">
          <template v-if="store.connection">
            收到 {{ store.connection.messages.received }} · 已回复 {{ store.connection.messages.answered }}
          </template>
          <template v-else>等待状态数据</template>
        </div>
      </div>
    </div>

    <div class="bot-grid">
      <section class="panel glass bot-panel">
        <div class="panel-head">
          <div>
            <div class="panel-title">连接详情</div>
            <div class="panel-sub">connection details</div>
          </div>
          <span class="bot-state-badge" :class="store.health.tone">
            <i aria-hidden="true"></i>{{ store.health.badge }}
          </span>
        </div>

        <div class="info-grid">
          <div class="info-item"><span>机器人 ID</span><strong>{{ botIdText }}</strong></div>
          <div class="info-item"><span>启用状态</span><strong>{{ enabledText }}</strong></div>
          <div class="info-item"><span>凭证状态</span><strong>{{ credentialsText }}</strong></div>
          <div class="info-item"><span>长连接状态</span><strong>{{ stateText }}</strong></div>
          <div class="info-item"><span>已连接于</span><strong class="mono">{{ connectedAtText }}</strong></div>
          <div class="info-item"><span>最近收帧</span><strong class="mono" :title="lastInboundFull">{{ lastInboundFull }}</strong></div>
          <div class="info-item"><span>收发帧计数</span><strong>{{ framesText }}</strong></div>
          <div class="info-item"><span>最近异常</span><strong :class="{ danger: lastErrorText !== '无' }" :title="lastErrorText">{{ lastErrorText }}</strong></div>
          <div class="info-item"><span>并发上限</span><strong>{{ concurrencyText }}</strong></div>
          <div class="info-item"><span>处理超时</span><strong>{{ timeoutText }}</strong></div>
          <div class="info-item wide"><span>连接地址</span><strong class="mono" :title="wsUrlText">{{ wsUrlText }}</strong></div>
        </div>

        <div class="msg-strip">
          <div class="msg-strip-head">
            <span>消息处理</span>
            <span>当前处理中 {{ store.connection?.messages.active ?? '—' }}</span>
          </div>
          <div class="msg-grid">
            <template v-for="cell in messageCells" :key="cell.label">
              <button
                v-if="cell.action"
                type="button"
                class="msg-cell msg-cell-link"
                :class="{ danger: cell.danger }"
                :title="`打开 AI 自动回复监测 · 消息监控（${cell.label}）`"
                :aria-label="`打开消息监控：${cell.label} ${cell.value}`"
                @click="emit('open-messages', cell.action)"
              >
                <strong>{{ cell.value }}</strong>
                <span>{{ cell.label }}</span>
              </button>
              <div v-else class="msg-cell" :class="{ danger: cell.danger }">
                <strong>{{ cell.value }}</strong>
                <span>{{ cell.label }}</span>
              </div>
            </template>
          </div>
        </div>

        <div class="panel-foot">
          <span>企业微信智能机器人 · 长连接</span>
          <span>{{ stateText }}</span>
        </div>
      </section>

      <section class="panel glass bot-panel">
        <div class="panel-head">
          <div>
            <div class="panel-title">异常检测</div>
            <div class="panel-sub">health checks</div>
          </div>
          <span class="panel-count">{{ checks.length }} 项检查</span>
        </div>

        <div class="check-list">
          <div v-for="check in checks" :key="check.key" class="check-item" :class="check.tone">
            <span class="check-mark" aria-hidden="true">{{ check.mark }}</span>
            <div class="check-copy">
              <div class="check-label">{{ check.label }}</div>
              <div class="check-detail" :title="check.detail">{{ check.detail }}</div>
            </div>
            <span class="check-tail">{{ check.tail }}</span>
          </div>
        </div>

        <div class="health-note">
          <span class="health-note-mark" aria-hidden="true"><WbIcon name="spark" :size="12" /></span>
          <p>每 3 秒读取一次连接快照；掉线由后端心跳检测触发自动重连，重连次数与最近异常会同步显示在这里。</p>
        </div>

        <div class="panel-foot">
          <span>自动检测断线、凭证、消息失败等异常</span>
          <span>{{ store.error ? 'DETECT ERROR' : 'ALL CHECKS LIVE' }}</span>
        </div>
      </section>
    </div>

    <div v-if="taskDialogOpen" class="task-modal-scrim" @click.self="closeTaskDialog">
        <section
          class="task-modal glass"
          role="dialog"
          aria-modal="true"
          aria-labelledby="task-progress-title"
        >
          <header class="task-modal-head">
            <div>
              <div id="task-progress-title" class="panel-title">任务进度详情</div>
              <div class="panel-sub">task progress · live</div>
            </div>
            <div class="task-modal-actions">
              <span class="task-modal-updated">更新于 {{ taskStore.lastSuccessText }}</span>
              <button
                type="button"
                class="task-modal-refresh"
                :disabled="taskStore.refreshing"
                @click="taskStore.refresh()"
              >
                {{ taskStore.refreshing ? '刷新中…' : '刷新' }}
              </button>
              <button
                ref="taskCloseButton"
                type="button"
                class="task-modal-close"
                aria-label="关闭任务进度详情"
                @click="closeTaskDialog"
              >
                ×
              </button>
            </div>
          </header>

          <div v-if="taskStore.error" class="task-modal-alert" role="alert">
            <strong>任务进度读取失败</strong>
            <span>
              {{ taskStore.error }}{{ taskStore.stats ? '，当前展示的是上次成功状态。' : '。' }}
            </span>
          </div>

          <div class="task-modal-body">
            <section class="task-modal-section">
              <div class="task-section-head">
                <span>进行中</span>
                <strong>{{ activeTaskCount }}</strong>
              </div>

              <div v-if="taskStore.active.length" class="task-active-list">
                <article v-for="task in taskStore.active" :key="task.id" class="task-active-card">
                  <div class="task-active-top">
                    <div class="task-active-name">{{ task.fileName }}</div>
                    <span class="task-active-badge" :class="{ parsing: task.parseStatus === 'parsing' }">
                      {{ taskStatusLabel(task.parseStatus) }}
                    </span>
                  </div>
                  <div class="task-active-meta">
                    {{ task.groupName || '未知群聊' }} · {{ task.senderName || '未知成员' }} · 更新于
                    {{ task.updatedAt || '—' }}
                  </div>
                  <div class="task-active-stage">
                    <span>{{ taskStageText(task) }}</span>
                    <strong v-if="!taskIsIndeterminate(task)">{{ clampPercent(task.parsePercent) }}%</strong>
                    <strong v-else>进行中</strong>
                  </div>
                  <div class="task-detail-track" :class="{ indeterminate: taskIsIndeterminate(task) }">
                    <span
                      v-if="!taskIsIndeterminate(task)"
                      :style="{ width: `${clampPercent(task.parsePercent)}%` }"
                    ></span>
                  </div>
                </article>
              </div>
              <div v-else-if="messageActiveCount > 0" class="task-modal-empty">
                当前有 {{ messageActiveCount }} 条群消息正在处理中，机器人正在生成回复。
              </div>
              <div v-else-if="taskStore.loading && !taskStore.stats" class="task-modal-empty">
                正在读取任务进度…
              </div>
              <div v-else class="task-modal-empty">当前没有进行中的任务。</div>
            </section>

            <section class="task-modal-section">
              <div class="task-section-head">
                <span>最近任务</span>
                <strong>{{ taskStore.recent.length }}</strong>
              </div>

              <div v-if="taskStore.recent.length" class="task-recent-list">
                <div v-for="task in taskStore.recent" :key="task.id" class="task-recent-row">
                  <span
                    class="task-recent-dot"
                    :class="`tone-${taskOutcomeTone(task)}`"
                    aria-hidden="true"
                  ></span>
                  <div class="task-recent-copy">
                    <div class="task-recent-name">{{ task.fileName }}</div>
                    <div class="task-recent-meta">
                      {{ task.groupName || '未知群聊' }} · {{ task.updatedAt || '—' }}
                      <template v-if="task.parseStatus === 'parsed' && task.itemCount > 0">
                        · 识别 {{ task.itemCount }} 项
                      </template>
                    </div>
                    <div v-if="task.parseStatus === 'error' && task.parseError" class="task-recent-error">
                      {{ task.parseError }}
                    </div>
                    <div
                      v-else-if="task.parseStatus === 'parsed' && task.itemCount <= 0"
                      class="task-recent-error"
                    >
                      未识别到可入库物品
                    </div>
                  </div>
                  <span class="task-recent-tail" :class="`tone-${taskOutcomeTone(task)}`">
                    {{ taskOutcomeLabel(task) }}
                  </span>
                </div>
              </div>
              <div v-else class="task-modal-empty">还没有解析记录。</div>
            </section>
          </div>

          <footer class="task-modal-foot">
            <span>任务进度每 2 秒自动刷新，解析阶段与百分比由解析服务实时回传。</span>
            <span>已解析 {{ taskStore.stats?.parsed ?? 0 }} · 失败 {{ taskStore.stats?.error ?? 0 }}</span>
          </footer>
        </section>
    </div>
  </div>
</template>

<style scoped>
.bot-status {
  flex: 1;
  min-height: 560px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.bot-hero {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 18px 22px;
  border-radius: 24px;
  overflow: hidden;
}

.bot-hero.glass.tone-ok {
  border-color: rgba(var(--aqua-rgb), 0.32);
  background: linear-gradient(120deg, rgba(var(--aqua-rgb), 0.14), rgba(var(--ink-rgb), 0.035) 56%, rgba(var(--ink-rgb), 0.03));
}

.bot-hero.glass.tone-warn {
  border-color: rgba(var(--warm-rgb), 0.34);
  background: linear-gradient(120deg, rgba(var(--warm-rgb), 0.15), rgba(var(--ink-rgb), 0.035) 56%, rgba(var(--ink-rgb), 0.03));
}

.bot-hero.glass.tone-danger {
  border-color: rgba(var(--danger-rgb), 0.4);
  background: linear-gradient(120deg, rgba(var(--danger-rgb), 0.17), rgba(var(--ink-rgb), 0.035) 56%, rgba(var(--ink-rgb), 0.03));
}

.bot-hero.glass.tone-muted {
  border-color: rgba(var(--ink-rgb), 0.16);
}

.hero-main {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 20px;
}

.hero-left {
  flex: 0 1 auto;
  display: flex;
  align-items: center;
  gap: 16px;
  min-width: 0;
}

.hero-task {
  flex: 1 1 260px;
  min-width: 220px;
  max-width: 380px;
  min-height: 68px;
  padding: 8px 12px 9px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 2px;
  border-radius: 14px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.035);
  color: inherit;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: background 0.16s ease, border-color 0.16s ease;
}

.hero-task:hover {
  background: rgba(var(--ink-rgb), 0.07);
  border-color: rgba(var(--ink-rgb), 0.2);
}

.hero-task:focus-visible {
  outline: 1px solid rgba(var(--warm-rgb), 0.7);
  outline-offset: 2px;
}

.hero-task.state-active {
  border-color: rgba(var(--aqua-rgb), 0.3);
  background: rgba(var(--aqua-rgb), 0.075);
}

.hero-task.state-message {
  border-color: rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--warm-rgb), 0.075);
}

.hero-task.state-error {
  border-color: rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.075);
}

.hero-task.is-stale {
  border-color: rgba(var(--danger-rgb), 0.34);
}

.hero-task.is-stale .task-spinner {
  border-color: rgba(var(--danger-rgb), 0.25);
  border-top-color: rgba(var(--danger-rgb), 0.95);
}

.hero-task.is-stale .task-percent {
  color: rgba(var(--danger-rgb), 0.95);
}

.hero-task.is-stale .task-track > span {
  opacity: 0.55;
}

.task-head {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.5);
}

.task-kicker {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  white-space: nowrap;
}

.task-spinner {
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 1.5px solid rgba(var(--aqua-rgb), 0.22);
  border-top-color: rgba(var(--aqua-rgb), 0.95);
  animation: task-spin 0.85s linear infinite;
}

.state-message .task-spinner {
  border-color: rgba(var(--warm-rgb), 0.22);
  border-top-color: rgba(var(--warm-rgb), 0.95);
}

.task-idle-dot {
  flex: 0 0 auto;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.35);
}

.state-error .task-idle-dot {
  background: rgba(var(--danger-rgb), 0.9);
}

.task-more {
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.4);
  white-space: nowrap;
}

.task-percent {
  margin-left: auto;
  font-family: var(--font-display);
  font-size: max(calc(13px * var(--fs, 1)), var(--fs-floor, 13px));
  line-height: 1;
  color: rgba(var(--aqua-rgb), 0.96);
  white-space: nowrap;
}

.task-percent.subtle {
  font-family: var(--font-ui);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.46);
}

.task-percent.danger {
  color: rgba(var(--danger-rgb), 0.95);
}

.task-idle-tag {
  margin-left: auto;
  padding: 1px 6px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.04);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.46);
  white-space: nowrap;
}

.state-error .task-idle-tag {
  border-color: rgba(var(--danger-rgb), 0.28);
  color: rgba(var(--danger-rgb), 0.95);
}

.task-stage {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  line-height: 1.45;
  color: rgba(var(--ink-rgb), 0.86);
}

.task-file {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.45;
  color: rgba(var(--ink-rgb), 0.4);
}

.task-track {
  position: relative;
  height: 4px;
  margin-top: 3px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.09);
}

.task-track > span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, rgba(var(--aqua-rgb), 0.55), rgba(var(--aqua-rgb), 0.98));
  transition: width 0.45s ease;
}

.task-track.indeterminate > span {
  width: 36%;
  animation: task-slide 1.25s ease-in-out infinite;
}

.state-message .task-track > span {
  background: rgba(var(--warm-rgb), 0.82);
}

.task-track-idle {
  background: linear-gradient(90deg, rgba(var(--ink-rgb), 0.08), rgba(var(--ink-rgb), 0.03));
  opacity: 0.65;
}

.hero-orb {
  position: relative;
  flex: 0 0 auto;
  width: 58px;
  height: 58px;
  display: grid;
  place-items: center;
  border-radius: 19px;
  border: 1px solid rgba(var(--ink-rgb), 0.18);
  background: rgba(var(--ink-rgb), 0.06);
  color: rgba(var(--ink-rgb), 0.6);
}

.tone-ok .hero-orb {
  color: rgba(var(--aqua-rgb), 0.98);
  border-color: rgba(var(--aqua-rgb), 0.3);
  background: rgba(var(--aqua-rgb), 0.1);
  box-shadow: 0 0 28px rgba(var(--aqua-rgb), 0.14);
}

.tone-warn .hero-orb {
  color: rgba(var(--warm-rgb), 0.98);
  border-color: rgba(var(--warm-rgb), 0.32);
  background: rgba(var(--warm-rgb), 0.11);
}

.tone-danger .hero-orb {
  color: rgba(var(--danger-rgb), 0.98);
  border-color: rgba(var(--danger-rgb), 0.34);
  background: rgba(var(--danger-rgb), 0.11);
}

.orb-ring {
  position: absolute;
  inset: -6px;
  border-radius: 24px;
  border: 1px solid currentColor;
  opacity: 0.16;
  pointer-events: none;
}

.hero-orb.pulsing .orb-ring {
  animation: bot-halo 2.6s ease-out infinite;
}

.hero-copy {
  min-width: 0;
}

.hero-kicker {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.16em;
  color: rgba(var(--ink-rgb), 0.38);
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 6px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.03em;
  color: rgba(var(--ink-rgb), 0.6);
  background: rgba(var(--ink-rgb), 0.04);
}

.hero-badge i {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: currentColor;
}

.hero-badge.ok {
  color: rgba(var(--aqua-rgb), 0.95);
  border-color: rgba(var(--aqua-rgb), 0.28);
  background: rgba(var(--aqua-rgb), 0.09);
}

.hero-badge.warn {
  color: rgba(var(--warm-rgb), 0.95);
  border-color: rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--warm-rgb), 0.1);
}

.hero-badge.danger {
  color: rgba(var(--danger-rgb), 0.96);
  border-color: rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.1);
}

.hero-copy h2 {
  margin: 5px 0 2px;
  font-size: max(calc(22px * var(--fs, 1)), var(--fs-floor, 22px));
  font-weight: 500;
  line-height: 1.25;
  letter-spacing: 0.025em;
  color: rgba(var(--ink-rgb), 0.94);
}

.hero-copy p {
  margin: 0;
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
  line-height: 1.55;
  letter-spacing: 0.025em;
  color: rgba(var(--ink-rgb), 0.54);
}

.hero-right {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
}

.live-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.66);
  white-space: nowrap;
}

.live-line em {
  font-style: normal;
  color: rgba(var(--ink-rgb), 0.36);
}

.live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.4);
}

.tone-ok .live-dot {
  background: rgba(var(--aqua-rgb), 0.95);
  box-shadow: 0 0 9px rgba(var(--aqua-rgb), 0.65);
}

.tone-warn .live-dot {
  background: rgba(var(--warm-rgb), 0.95);
  box-shadow: 0 0 9px rgba(var(--warm-rgb), 0.55);
}

.tone-danger .live-dot {
  background: rgba(var(--danger-rgb), 0.95);
  box-shadow: 0 0 9px rgba(var(--danger-rgb), 0.55);
}

.live-dot.pulsing {
  animation: bot-pulse 1.8s ease-in-out infinite;
}

.hero-meta {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 4px 12px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.36);
  white-space: nowrap;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 7px;
}

.bot-btn {
  height: 30px;
  padding: 0 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  border-radius: 9px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  background: rgba(var(--ink-rgb), 0.045);
  color: rgba(var(--ink-rgb), 0.68);
  font-family: inherit;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  letter-spacing: 0.04em;
  white-space: nowrap;
  cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease, border-color 0.16s ease;
}

.bot-btn:hover:not(:disabled) {
  background: rgba(var(--ink-rgb), 0.085);
  color: rgba(var(--ink-rgb), 0.92);
}

.bot-btn.primary {
  border-color: rgba(var(--warm-rgb), 0.34);
  background: rgba(var(--warm-rgb), 0.14);
  color: rgba(var(--warm-rgb), 0.95);
}

.bot-btn.primary:hover:not(:disabled) {
  background: rgba(var(--warm-rgb), 0.22);
  color: rgba(var(--warm-rgb), 1);
}

.bot-btn:disabled {
  opacity: 0.55;
  cursor: default;
}

.bot-btn:focus-visible {
  outline: 1px solid rgba(var(--warm-rgb), 0.7);
  outline-offset: 2px;
}

.bot-alert,
.bot-notice {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border-radius: 13px;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  line-height: 1.5;
}

.bot-alert {
  border: 1px solid rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.09);
  color: rgba(var(--danger-rgb), 0.95);
}

.alert-mark {
  flex: 0 0 auto;
  width: 18px;
  height: 18px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: rgba(var(--danger-rgb), 0.18);
  font-weight: 600;
}

.alert-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.alert-copy strong {
  font-weight: 500;
  color: rgba(var(--ink-rgb), 0.88);
}

.alert-tail {
  flex: 0 0 auto;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.48);
  white-space: nowrap;
}

.bot-notice {
  border: 1px solid rgba(var(--aqua-rgb), 0.24);
  background: rgba(var(--aqua-rgb), 0.07);
  color: rgba(var(--ink-rgb), 0.68);
}

.bot-notice.error {
  border-color: rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.09);
  color: rgba(var(--danger-rgb), 0.95);
}

.notice-dot {
  width: 5px;
  height: 5px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}

.bot-metrics {
  flex: 0 0 auto;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.bot-metric {
  min-height: 88px;
  min-width: 0;
  padding: 11px 16px;
  display: flex;
  flex-direction: column;
  border-radius: 18px;
}

.bm-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.06em;
  color: rgba(var(--ink-rgb), 0.42);
}

.bm-dot {
  flex: 0 0 auto;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.24);
}

.bm-dot.ok {
  background: rgba(var(--aqua-rgb), 0.9);
  box-shadow: 0 0 8px rgba(var(--aqua-rgb), 0.45);
}

.bm-dot.warn {
  background: rgba(var(--warm-rgb), 0.9);
  box-shadow: 0 0 8px rgba(var(--warm-rgb), 0.45);
}

.bm-dot.danger {
  background: rgba(var(--danger-rgb), 0.9);
  box-shadow: 0 0 8px rgba(var(--danger-rgb), 0.45);
}

.bm-value {
  margin-top: 5px;
  font-family: var(--font-display);
  font-size: max(calc(23px * var(--fs, 1)), var(--fs-floor, 23px));
  line-height: 1.08;
  color: rgba(var(--ink-rgb), 0.92);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.bm-value.muted {
  color: rgba(var(--ink-rgb), 0.34);
}

.bm-unit {
  margin-left: 4px;
  font-family: var(--font-ui);
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
  color: rgba(var(--ink-rgb), 0.4);
}

.bm-sub {
  margin-top: 5px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.025em;
  color: rgba(var(--ink-rgb), 0.32);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.bot-grid {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1.06fr) minmax(0, 1fr);
  gap: 14px;
}

.bot-panel {
  min-width: 0;
  padding: 16px 20px;
  overflow: hidden;
}

.bot-panel .panel-head {
  flex: 0 0 auto;
  align-items: center;
  padding-bottom: 10px;
}

.bot-state-badge {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 9px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.62);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
  white-space: nowrap;
}

.bot-state-badge i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
  box-shadow: 0 0 8px currentColor;
}

.bot-state-badge.ok {
  color: rgba(var(--aqua-rgb), 0.95);
  border-color: rgba(var(--aqua-rgb), 0.28);
  background: rgba(var(--aqua-rgb), 0.08);
}

.bot-state-badge.warn {
  color: rgba(var(--warm-rgb), 0.95);
  border-color: rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--warm-rgb), 0.1);
}

.bot-state-badge.danger {
  color: rgba(var(--danger-rgb), 0.96);
  border-color: rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.1);
}

.panel-count {
  flex: 0 0 auto;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.05em;
  color: rgba(var(--ink-rgb), 0.4);
}

.info-grid {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-content: start;
  gap: 0 22px;
  padding-top: 3px;
  overflow-y: auto;
}

.info-item {
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 7px 0;
  border-bottom: 1px solid rgba(var(--ink-rgb), 0.06);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
}

.info-item.wide {
  grid-column: 1 / -1;
}

.info-item > span {
  flex: 0 0 auto;
  color: rgba(var(--ink-rgb), 0.4);
  letter-spacing: 0.025em;
  white-space: nowrap;
}

.info-item > strong {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: right;
  font-weight: 400;
  color: rgba(var(--ink-rgb), 0.8);
}

.info-item > strong.mono {
  font-family: var(--font-mono);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0;
}

.info-item > strong.danger {
  color: rgba(var(--danger-rgb), 0.96);
}

.msg-strip {
  flex: 0 0 auto;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid rgba(var(--ink-rgb), 0.07);
}

.msg-strip-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.36);
}

.msg-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 6px;
  margin-top: 6px;
}

.msg-cell {
  min-width: 0;
  display: flex;
  align-items: baseline;
  justify-content: center;
  gap: 5px;
  padding: 6px 5px;
  border-radius: 9px;
  border: 1px solid rgba(var(--ink-rgb), 0.07);
  background: rgba(var(--ink-rgb), 0.028);
}

button.msg-cell {
  appearance: none;
  font: inherit;
  color: inherit;
  cursor: pointer;
  transition:
    border-color 0.18s ease,
    background 0.18s ease;
}

button.msg-cell:hover {
  border-color: rgba(var(--warm-rgb), 0.34);
  background: rgba(var(--warm-rgb), 0.09);
}

button.msg-cell:hover strong,
button.msg-cell:hover span {
  color: rgba(var(--warm-rgb), 0.95);
}

button.msg-cell:focus-visible {
  outline: 2px solid rgba(var(--warm-rgb), 0.65);
  outline-offset: 2px;
}

.msg-cell strong {
  font-family: var(--font-display);
  font-size: max(calc(15px * var(--fs, 1)), var(--fs-floor, 15px));
  font-weight: 400;
  line-height: 1;
  color: rgba(var(--ink-rgb), 0.84);
}

.msg-cell span {
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.02em;
  color: rgba(var(--ink-rgb), 0.4);
  white-space: nowrap;
}

.msg-cell.danger {
  border-color: rgba(var(--danger-rgb), 0.26);
  background: rgba(var(--danger-rgb), 0.07);
}

.msg-cell.danger strong,
.msg-cell.danger span {
  color: rgba(var(--danger-rgb), 0.95);
}

.bot-panel .panel-foot {
  flex: 0 0 auto;
  margin-top: auto;
  padding-top: 10px;
}

.check-list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding-top: 2px;
  overflow-y: auto;
}

.check-item {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
  border-bottom: 1px solid rgba(var(--ink-rgb), 0.06);
}

.check-item:last-child {
  border-bottom: 0;
}

.check-mark {
  flex: 0 0 auto;
  width: 22px;
  height: 22px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid rgba(var(--ink-rgb), 0.13);
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.5);
  font-family: var(--font-mono);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  font-weight: 600;
  line-height: 1;
}

.check-item.ok .check-mark {
  color: rgba(var(--aqua-rgb), 0.95);
  border-color: rgba(var(--aqua-rgb), 0.28);
  background: rgba(var(--aqua-rgb), 0.1);
}

.check-item.warn .check-mark {
  color: rgba(var(--warm-rgb), 0.95);
  border-color: rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--warm-rgb), 0.1);
}

.check-item.danger .check-mark {
  color: rgba(var(--danger-rgb), 0.96);
  border-color: rgba(var(--danger-rgb), 0.32);
  background: rgba(var(--danger-rgb), 0.1);
}

.check-copy {
  flex: 1;
  min-width: 0;
}

.check-label {
  font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px));
  line-height: 1.4;
  letter-spacing: 0.02em;
  color: rgba(var(--ink-rgb), 0.84);
}

.check-detail {
  margin-top: 1px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.5;
  color: rgba(var(--ink-rgb), 0.38);
}

.check-tail {
  flex: 0 0 auto;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.46);
  white-space: nowrap;
}

.check-item.ok .check-tail {
  color: rgba(var(--aqua-rgb), 0.82);
}

.check-item.warn .check-tail {
  color: rgba(var(--warm-rgb), 0.88);
}

.check-item.danger .check-tail {
  color: rgba(var(--danger-rgb), 0.92);
}

.health-note {
  flex: 0 0 auto;
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 11px;
  border: 1px solid rgba(var(--ink-rgb), 0.07);
  background: rgba(var(--ink-rgb), 0.025);
}

.health-note-mark {
  flex: 0 0 auto;
  width: 20px;
  height: 20px;
  display: grid;
  place-items: center;
  border-radius: 7px;
  background: rgba(var(--aqua-rgb), 0.09);
  color: rgba(var(--aqua-rgb), 0.86);
}

.health-note p {
  margin: 0;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.65;
  letter-spacing: 0.02em;
  color: rgba(var(--ink-rgb), 0.4);
}

.task-modal-scrim {
  position: fixed;
  inset: 0;
  z-index: 65;
  display: grid;
  place-items: center;
  padding: 24px;
  background: rgba(3, 12, 20, 0.56);
  backdrop-filter: blur(7px);
  -webkit-backdrop-filter: blur(7px);
}

.task-modal {
  width: min(760px, 100%);
  max-height: min(84vh, 720px);
  display: flex;
  flex-direction: column;
  gap: 12px;
  overflow: hidden;
  padding: 18px 22px;
  border-radius: 22px;
}

.task-modal-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 10px;
  border-bottom: 1px solid rgba(var(--ink-rgb), 0.08);
}

.task-modal-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 8px;
}

.task-modal-updated {
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.03em;
  color: rgba(var(--ink-rgb), 0.4);
  white-space: nowrap;
}

.task-modal-refresh,
.task-modal-close {
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.66);
  font-family: inherit;
  cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease;
}

.task-modal-refresh {
  height: 28px;
  padding: 0 10px;
  border-radius: 8px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.task-modal-close {
  width: 28px;
  height: 28px;
  padding: 0;
  display: grid;
  place-items: center;
  border-radius: 8px;
  font-size: 18px;
  line-height: 1;
}

.task-modal-refresh:hover:not(:disabled),
.task-modal-close:hover {
  background: rgba(var(--ink-rgb), 0.085);
  color: rgba(var(--ink-rgb), 0.92);
}

.task-modal-refresh:disabled {
  opacity: 0.55;
  cursor: default;
}

.task-modal-refresh:focus-visible,
.task-modal-close:focus-visible {
  outline: 1px solid rgba(var(--warm-rgb), 0.7);
  outline-offset: 2px;
}

.task-modal-alert {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid rgba(var(--danger-rgb), 0.3);
  background: rgba(var(--danger-rgb), 0.08);
  color: rgba(var(--danger-rgb), 0.95);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.55;
}

.task-modal-alert strong {
  font-weight: 500;
  color: rgba(var(--ink-rgb), 0.86);
}

.task-modal-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
  padding-right: 4px;
  scrollbar-width: thin;
  scrollbar-color: rgba(var(--ink-rgb), 0.18) transparent;
}

.task-modal-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.task-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.06em;
  color: rgba(var(--ink-rgb), 0.46);
}

.task-section-head strong {
  font-family: var(--font-display);
  font-size: max(calc(16px * var(--fs, 1)), var(--fs-floor, 16px));
  font-weight: 400;
  color: rgba(var(--ink-rgb), 0.78);
}

.task-active-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.task-active-card {
  padding: 10px 12px 11px;
  border-radius: 12px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: rgba(var(--ink-rgb), 0.03);
}

.task-active-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.task-active-name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px));
  color: rgba(var(--ink-rgb), 0.9);
}

.task-active-badge {
  flex: 0 0 auto;
  padding: 2px 7px;
  border-radius: 999px;
  border: 1px solid rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--warm-rgb), 0.1);
  color: rgba(var(--warm-rgb), 0.92);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  white-space: nowrap;
}

.task-active-badge.parsing {
  border-color: rgba(var(--aqua-rgb), 0.3);
  background: rgba(var(--aqua-rgb), 0.1);
  color: rgba(var(--aqua-rgb), 0.95);
}

.task-active-meta {
  margin-top: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.38);
}

.task-active-stage {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 8px;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  color: rgba(var(--ink-rgb), 0.74);
}

.task-active-stage span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-active-stage strong {
  flex: 0 0 auto;
  font-family: var(--font-display);
  font-size: max(calc(15px * var(--fs, 1)), var(--fs-floor, 15px));
  font-weight: 400;
  color: rgba(var(--aqua-rgb), 0.95);
}

.task-detail-track {
  position: relative;
  height: 5px;
  margin-top: 6px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.09);
}

.task-detail-track > span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, rgba(var(--aqua-rgb), 0.55), rgba(var(--aqua-rgb), 0.98));
  transition: width 0.45s ease;
}

.task-detail-track.indeterminate > span {
  width: 36%;
  animation: task-slide 1.25s ease-in-out infinite;
  background: rgba(var(--warm-rgb), 0.82);
}

.task-modal-empty {
  padding: 14px 2px;
  text-align: center;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  color: rgba(var(--ink-rgb), 0.4);
}

.task-recent-list {
  display: flex;
  flex-direction: column;
}

.task-recent-row {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  padding: 8px 0;
  border-bottom: 1px solid rgba(var(--ink-rgb), 0.06);
}

.task-recent-row:last-child {
  border-bottom: 0;
}

.task-recent-dot {
  flex: 0 0 auto;
  width: 5px;
  height: 5px;
  margin-top: 7px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.35);
}

.task-recent-dot.tone-ok {
  background: rgba(var(--aqua-rgb), 0.9);
}

.task-recent-dot.tone-warn {
  background: rgba(var(--warm-rgb), 0.9);
}

.task-recent-dot.tone-danger {
  background: rgba(var(--danger-rgb), 0.9);
}

.task-recent-copy {
  flex: 1;
  min-width: 0;
}

.task-recent-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  color: rgba(var(--ink-rgb), 0.82);
}

.task-recent-meta {
  margin-top: 2px;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.36);
}

.task-recent-error {
  margin-top: 3px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.55;
  color: rgba(var(--danger-rgb), 0.92);
}

.task-recent-tail {
  flex: 0 0 auto;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  white-space: nowrap;
  color: rgba(var(--ink-rgb), 0.46);
}

.task-recent-tail.tone-ok {
  color: rgba(var(--aqua-rgb), 0.86);
}

.task-recent-tail.tone-warn {
  color: rgba(var(--warm-rgb), 0.9);
}

.task-recent-tail.tone-danger {
  color: rgba(var(--danger-rgb), 0.92);
}

.task-modal-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 12px;
  padding-top: 10px;
  border-top: 1px solid rgba(var(--ink-rgb), 0.08);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  color: rgba(var(--ink-rgb), 0.36);
}

@keyframes bot-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.45;
    transform: scale(0.72);
  }
}

@keyframes bot-halo {
  0% {
    opacity: 0.34;
    transform: scale(0.92);
  }
  70% {
    opacity: 0;
    transform: scale(1.14);
  }
  100% {
    opacity: 0;
    transform: scale(1.14);
  }
}

@keyframes task-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes task-slide {
  0% {
    transform: translateX(-110%);
  }
  100% {
    transform: translateX(290%);
  }
}

@media (max-width: 1120px) {
  .bot-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .bot-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 1080px) {
  .bot-hero {
    flex-wrap: wrap;
    align-items: flex-start;
  }

  .hero-main {
    flex-basis: 520px;
  }

  .hero-right {
    width: 100%;
    flex-direction: row;
    flex-wrap: wrap;
    align-items: center;
    justify-content: flex-start;
    gap: 8px 16px;
  }

  .hero-actions {
    margin-left: auto;
  }
}

@media (max-width: 700px) {
  .hero-task {
    flex-basis: 100%;
    max-width: none;
  }

  .task-modal-scrim {
    padding: 14px;
  }

  .task-modal {
    padding: 16px;
  }

  .task-modal-head {
    flex-wrap: wrap;
  }

  .task-modal-actions {
    width: 100%;
    justify-content: flex-start;
  }
}

@media (max-height: 760px) {
  .health-note,
  .msg-strip {
    display: none;
  }

  .info-item {
    padding: 5px 0;
  }

  .check-item {
    padding: 4px 0;
  }
}

@media (max-height: 850px) {
  .bot-status.has-alert .health-note,
  .bot-status.has-alert .msg-strip {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .live-dot.pulsing,
  .hero-orb.pulsing .orb-ring,
  .task-spinner,
  .task-track.indeterminate > span,
  .task-detail-track.indeterminate > span {
    animation: none;
  }

  .task-track.indeterminate > span,
  .task-detail-track.indeterminate > span {
    width: 100%;
    opacity: 0.45;
  }
}
</style>
