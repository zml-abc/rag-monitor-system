<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElNotification } from 'element-plus'
import { generateTicketDraft, listTickets, resolveTicket } from '@/api/aiReply'
import type { ReplyTicket, TicketHit } from '@/api/aiReplyTypes'
import { listArchiveFiles, type ArchiveFileTaskView } from '@/api/archive'

const emit = defineEmits<{ back: []; changed: []; openFiles: [] }>()

const tickets = ref<ReplyTicket[]>([])
const selectedId = ref<number | null>(null)
const filter = ref<'all' | 'miss' | 'transactional'>('all')
const answer = ref('')
const createFaq = ref(false)
const draft = ref('')
const draftNote = ref('')
const draftBusy = ref(false)
const resolveBusy = ref(false)
const message = ref('')
const loading = ref(true)
const error = ref('')
const pendingFiles = ref<ArchiveFileTaskView[]>([])
const filesLoading = ref(true)
const filesError = ref('')
let timer: number | undefined
let fileTimer: number | undefined
let knownIds = new Set<number>()
let knownPendingFileIds = new Set<number>()
let polling = false
let filePolling = false

const filtered = computed(() => {
  if (filter.value === 'miss') return tickets.value.filter((ticket) => ticket.intent === 'knowledge_question')
  if (filter.value === 'transactional') return tickets.value.filter((ticket) => ticket.intent === 'transactional_message')
  return tickets.value
})
const selected = computed(() => tickets.value.find((ticket) => ticket.id === selectedId.value) || null)
const counts = computed(() => ({
  all: tickets.value.length,
  miss: tickets.value.filter((ticket) => ticket.intent === 'knowledge_question').length,
  transactional: tickets.value.filter((ticket) => ticket.intent === 'transactional_message').length,
}))

function timeOf(value: string): string {
  return value ? value.slice(11, 16) : ''
}

async function load(notifyNew = false): Promise<void> {
  if (polling) return
  polling = true
  if (!notifyNew) loading.value = true
  error.value = ''
  try {
    const rows = await listTickets()
    const fresh = rows.filter((ticket) => !knownIds.has(ticket.id))
    knownIds = new Set(rows.map((ticket) => ticket.id))
    tickets.value = rows
    if (notifyNew && fresh.length) {
      ElNotification({
        title: `新的待处理工单 · ${fresh.length} 条`,
        message: `#${fresh[0].id} ${fresh[0].question}`,
        type: 'warning',
        duration: 6000,
      })
    }
    if (!selectedId.value || !tickets.value.some((ticket) => ticket.id === selectedId.value)) {
      selectedId.value = filtered.value[0]?.id ?? tickets.value[0]?.id ?? null
      if (selected.value) await generateDraft()
    }
  } catch {
    error.value = '工单读取失败，请检查接口状态。'
  } finally {
    polling = false
    if (!notifyNew) loading.value = false
  }
}

async function loadPendingFiles(notifyNew = false): Promise<void> {
  if (filePolling) return
  filePolling = true
  try {
    const data = await listArchiveFiles(100, true)
    const rows = data.files || []
    const fresh = rows.filter((task) => !knownPendingFileIds.has(task.id))
    knownPendingFileIds = new Set(rows.map((task) => task.id))
    pendingFiles.value = rows
    filesError.value = ''
    if (notifyNew && fresh.length) {
      ElNotification({
        title: `新的群文件待补全 · ${fresh.length} 条`,
        message: `${fresh[0].groupName}内 ${fresh[0].senderName} 发的《${fresh[0].fileName}》信息缺失待补全`,
        type: 'warning',
        duration: 6000,
      })
    }
  } catch {
    filesError.value = '群文件待补全读取失败，请检查接口状态。'
  } finally {
    filePolling = false
    filesLoading.value = false
  }
}

async function selectTicket(ticket: ReplyTicket): Promise<void> {
  selectedId.value = ticket.id
  answer.value = ''
  createFaq.value = false
  draft.value = ''
  draftNote.value = ''
  message.value = ''
  await generateDraft()
}

async function generateDraft(): Promise<void> {
  if (!selected.value || draftBusy.value) return
  draftBusy.value = true
  message.value = ''
  try {
    const result = await generateTicketDraft(selected.value)
    draft.value = result.draft
    draftNote.value = result.note
  } catch {
    draft.value = '建议生成失败，请稍后重试或人工回复。'
    draftNote.value = '接口异常'
  } finally {
    draftBusy.value = false
  }
}

function useHit(hit: TicketHit): void {
  if (!hit.answer) return
  answer.value = answer.value.trim()
    ? `${answer.value.trim()}\n${hit.answer}`
    : hit.answer
}

function adoptDraft(): void {
  if (!draft.value) return
  answer.value = draft.value
  createFaq.value = true
}

async function resolve(asKnowledge: boolean): Promise<void> {
  if (!selected.value || resolveBusy.value) return
  if (asKnowledge && !answer.value.trim()) {
    message.value = '沉淀为知识条目必须先填写正式答复。'
    return
  }
  resolveBusy.value = true
  try {
    const result = await resolveTicket(selected.value.id, {
      answer: answer.value.trim(),
      createFaq: asKnowledge,
      category: selected.value.subtype || '通用',
      scope: '未明确',
    })
    if (!result.ok) {
      message.value = result.message
      return
    }
    selectedId.value = null
    answer.value = ''
    createFaq.value = false
    draft.value = ''
    draftNote.value = ''
    message.value = result.message
    emit('changed')
    await load()
  } catch {
    message.value = '处理失败，请稍后重试。'
  } finally {
    resolveBusy.value = false
  }
}

watch(filter, () => {
  if (!filtered.value.some((ticket) => ticket.id === selectedId.value)) {
    const next = filtered.value[0]
    if (next) {
      void selectTicket(next)
    } else {
      selectedId.value = null
      answer.value = ''
      draft.value = ''
      draftNote.value = ''
      createFaq.value = false
    }
  }
})

onMounted(() => {
  void load()
  void loadPendingFiles()
  timer = window.setInterval(() => {
    if (!loading.value && !resolveBusy.value && !draftBusy.value) void load(true)
  }, 15000)
  fileTimer = window.setInterval(() => {
    void loadPendingFiles(true)
  }, 5000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
  if (fileTimer) window.clearInterval(fileTimer)
})
</script>

<template>
  <div class="mon-panel mon-panel-reply wb-monitor-panel">
    <div class="pending-columns">
      <div class="qa-column">
        <div v-if="error" class="reply-error" role="alert">{{ error }}</div>

        <div class="reply-layout">
          <section class="panel glass ticket-list">
        <div class="panel-head">
          <div>
            <div class="panel-title">问答待回复</div>
            <div class="panel-sub">{{ tickets.length }} tickets · 正常问答</div>
          </div>
          <button type="button" class="link bare-link" @click="emit('back')">← 消息监控</button>
        </div>

        <div class="filter-row">
          <button type="button" class="filter-pill" :class="{ active: filter === 'all' }" @click="filter = 'all'">
            全部 {{ counts.all }}
          </button>
          <button type="button" class="filter-pill" :class="{ active: filter === 'miss' }" @click="filter = 'miss'">
            知识未命中 {{ counts.miss }}
          </button>
          <button type="button" class="filter-pill" :class="{ active: filter === 'transactional' }" @click="filter = 'transactional'">
            事务消息 {{ counts.transactional }}
          </button>
        </div>

        <div class="ticket-cards">
          <div v-if="loading" class="empty-state">正在读取待回复工单…</div>
          <template v-else>
            <button
              v-for="ticket in filtered"
              :key="ticket.id"
              type="button"
              class="ticket-card"
              :class="{ active: ticket.id === selectedId }"
              @click="selectTicket(ticket)"
            >
              <div class="tc-top"><span>#{{ ticket.id }}</span><span>{{ timeOf(ticket.createdAt) }}</span></div>
              <div class="tc-title">{{ ticket.question }}</div>
              <div class="tc-meta">{{ ticket.conversationName ? ticket.conversationName + ' · ' : '' }}{{ ticket.askerName || ticket.asker }} · {{ ticket.subtype }}</div>
              <div class="tc-tags">
                <span>{{ ticket.intent === 'knowledge_question' ? '知识未命中' : '机器人静默' }}</span>
                <span>{{ ticket.notifyState === 'sent' ? '已推送' : '未推送' }}</span>
              </div>
            </button>
            <div v-if="!filtered.length" class="empty-state">当前筛选下没有待处理工单。</div>
          </template>
        </div>

        <div class="panel-foot">
          <span>只显示需要人工处理</span>
          <span>{{ filtered.length }} / {{ tickets.length }}</span>
        </div>
          </section>

          <section class="panel glass ticket-detail">
        <template v-if="selected">
          <div class="detail-head">
            <div>
              <div class="detail-id">#{{ selected.id }} · {{ selected.channel }} · {{ selected.createdAt }}</div>
              <div class="detail-question">{{ selected.question }}</div>
            </div>
            <span class="chip"><i></i>{{ selected.intent === 'knowledge_question' ? '知识未命中' : '业务未命中' }}</span>
          </div>

          <div class="detail-meta">
            {{ selected.conversationName ? selected.conversationName + ' · ' : '' }}{{ selected.askerName || selected.asker }} · {{ selected.aiReply ? '机器人已友好回复' : '机器人静默' }} · {{ selected.subtype }} · {{ selected.notifyState === 'sent' ? '已推送项目组' : '未推送项目组' }}
          </div>

          <div class="detail-quote">“{{ selected.question }}”</div>
          <div class="detail-note">
            {{ selected.intent === 'knowledge_question'
              ? selected.aiReply
                ? '机器人已用一句友好话术回复客户，并转人工跟进。下面几条知识可能相关。'
                : '机器人没有命中知识库，已静默转人工。下面几条知识可能相关。'
              : '这是一条需要人处理的消息，机器人保持静默。' }}
          </div>

          <div v-if="selected.aiReply" class="ai-reply-note">
            <div class="ai-reply-label">机器人已回复客户</div>
            <div class="ai-reply-text">{{ selected.aiReply }}</div>
          </div>

          <div class="suggest">
            <div class="suggest-head">可以关联的知识 <span>{{ selected.hits.length }} 条</span></div>
            <div v-for="(hit, index) in selected.hits" :key="index" class="ks-row">
              <span class="ks-q">{{ hit.question }}</span>
              <span class="ks-cat">{{ hit.category || '知识' }}</span>
              <span class="ks-conf" :class="hit.confidence">{{ hit.confidence }}</span>
              <button type="button" class="ks-use" @click="useHit(hit)">引用</button>
            </div>
            <div v-if="!selected.hits.length" class="empty-state">这条工单没有保存相近知识。</div>
          </div>

          <div class="ai-draft">
            <div class="ai-draft-head">
              <span>AI 建议草稿</span>
              <span>{{ draftBusy ? '生成中…' : draftNote || '试运行 · 仅供参考' }}</span>
            </div>
            <div class="ai-draft-text">{{ draft || '正在生成建议…' }}</div>
            <div class="ai-draft-actions">
              <button type="button" :disabled="draftBusy" @click="generateDraft">
                {{ draftBusy ? '生成中…' : '重新生成' }}
              </button>
              <button type="button" :disabled="!draft || draftBusy" @click="adoptDraft">采用到回复</button>
            </div>
          </div>

          <div class="reply-box">
            <div class="reply-label">项目组正式答复</div>
            <textarea v-model="answer" placeholder="输入可对外发送的答复…"></textarea>
            <div class="reply-hint">发送后关闭工单；也可以同时沉淀为知识。</div>
          </div>

          <div v-if="message" class="reply-hint reply-message" role="status">{{ message }}</div>

          <div class="reply-actions">
            <label class="check"><input v-model="createFaq" type="checkbox" /> 同时创建知识条目</label>
            <button type="button" class="ghost-btn" :disabled="resolveBusy" @click="resolve(false)">仅关闭</button>
            <button type="button" class="primary-btn" :disabled="resolveBusy" @click="resolve(true)">
              沉淀为知识并关闭
            </button>
          </div>
        </template>
        <div v-else class="empty-state">左侧选择一条工单查看详情。</div>
          </section>
        </div>
      </div>

      <aside class="panel glass file-pending-panel">
        <div class="panel-head">
          <div>
            <div class="panel-title">群文件待补全</div>
            <div class="panel-sub">{{ pendingFiles.length }} files · missing params</div>
          </div>
          <button type="button" class="link bare-link" @click="emit('openFiles')">自动表单生成 →</button>
        </div>

        <div v-if="filesError" class="file-pending-error" role="alert">{{ filesError }}</div>

        <div class="file-pending-list">
          <div v-if="filesLoading" class="empty-state">正在读取群文件缺项…</div>
          <template v-else>
            <article v-for="task in pendingFiles" :key="task.id" class="file-pending-card">
              <div class="fp-title">
                {{ task.groupName }}内 {{ task.senderName }} 发的《{{ task.fileName }}》信息缺失待补全
              </div>
              <div class="fp-time">{{ task.createdAt }} · 识别 {{ task.itemCount }} 项</div>
              <div class="fp-missing">
                <span class="fp-missing-label">待补全</span>
                <span v-for="field in task.projectMissing" :key="field" class="fp-chip">{{ field }}</span>
              </div>
            </article>
            <div v-if="!pendingFiles.length" class="empty-state">暂无群文件项目参数缺失。</div>
          </template>
        </div>

        <div class="panel-foot">
          <span>仅显示群文件的项目参数缺项</span>
          <span>{{ pendingFiles.length }} FILES</span>
        </div>
      </aside>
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

.reply-error {
  padding: 7px 11px;
  border-radius: 9px;
  border: 1px solid rgba(251, 113, 133, 0.18);
  background: rgba(251, 113, 133, 0.05);
  color: rgba(251, 179, 190, 0.78);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.pending-columns {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1.65fr) minmax(300px, 0.9fr);
  gap: 18px;
}

.qa-column {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.reply-layout {
  flex: 1;
  min-height: 0;
  height: auto;
  max-height: none;
  display: grid;
  grid-template-columns: 1fr;
  grid-template-rows: minmax(0, 0.72fr) minmax(0, 1.28fr);
  gap: 12px;
  overflow: hidden;
}

.ticket-list,
.ticket-detail {
  height: auto;
  min-height: 0;
}

.ticket-cards {
  overflow-y: auto;
}

.ticket-card {
  width: 100%;
  border: 1px solid rgba(var(--ink-rgb), 0.08);
  background: rgba(var(--ink-rgb), 0.018);
  color: inherit;
  text-align: left;
  font-family: var(--font-ui);
  cursor: pointer;
}

.ticket-card:hover,
.ticket-card.active {
  background: rgba(var(--ink-rgb), 0.055);
  border-color: rgba(var(--ink-rgb), 0.16);
}

.ticket-card.active {
  border-top-color: rgba(var(--warm-rgb), 0.24);
}

.bare-link,
.filter-pill,
.ks-use,
.ai-draft-actions button {
  font-family: var(--font-ui);
  cursor: pointer;
}

.bare-link {
  padding: 0;
  border: 0;
  background: none;
}

.link.bare-link {
  color: rgba(var(--ink-rgb), 0.56);
}

.filter-pill {
  border: 1px solid rgba(var(--ink-rgb), 0.09);
  background: none;
}

.filter-pill.active {
  color: rgba(var(--warm-rgb), 0.8);
  border-color: rgba(var(--warm-rgb), 0.2);
  background: rgba(var(--warm-rgb), 0.08);
}

.ticket-detail {
  overflow-y: auto;
}

.ks-use {
  padding: 1px 6px;
  border-radius: 5px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: none;
  color: rgba(var(--ink-rgb), 0.4);
  font-size: max(calc(6.5px * var(--fs, 1)), var(--fs-floor, 6.5px));
}

.ks-use:hover {
  color: rgba(var(--warm-rgb), 0.8);
  border-color: rgba(var(--warm-rgb), 0.2);
}

.ai-draft-text {
  white-space: pre-wrap;
}

.reply-message {
  color: rgba(var(--warm-rgb), 0.7);
}

.ai-reply-note {
  margin-top: 10px;
  padding: 8px 10px;
  border-radius: 9px;
  border: 1px solid rgba(var(--warm-rgb), 0.18);
  background: rgba(var(--warm-rgb), 0.05);
}

.ai-reply-label {
  color: rgba(var(--warm-rgb), 0.7);
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
  letter-spacing: 0.08em;
}

.ai-reply-text {
  margin-top: 4px;
  color: rgba(var(--ink-rgb), 0.62);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  line-height: 1.6;
}

.check {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.check input {
  accent-color: rgba(var(--warm-rgb), 0.8);
}

.file-pending-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  height: 100%;
  padding: 18px;
  overflow: hidden;
}

.file-pending-list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 8px;
  overflow-y: auto;
}

.file-pending-card {
  padding: 11px 12px;
  border-radius: 12px;
  border: 1px solid rgba(var(--warm-rgb), 0.2);
  background: rgba(var(--warm-rgb), 0.055);
}

.fp-title {
  color: rgba(var(--ink-rgb), 0.9);
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  line-height: 1.55;
  word-break: break-word;
}

.fp-time {
  margin-top: 5px;
  color: rgba(var(--ink-rgb), 0.35);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fp-missing {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 8px;
}

.fp-missing-label {
  color: rgba(var(--warm-rgb), 0.85);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fp-chip {
  padding: 2px 7px;
  border-radius: 6px;
  border: 1px solid rgba(var(--warm-rgb), 0.22);
  background: rgba(var(--warm-rgb), 0.1);
  color: rgba(var(--ink-rgb), 0.8);
  font-size: max(calc(8.5px * var(--fs, 1)), var(--fs-floor, 8.5px));
  line-height: 1.4;
}

.file-pending-error {
  margin: 8px 0;
  padding: 8px 10px;
  border-radius: 9px;
  border: 1px solid rgba(var(--danger-rgb), 0.28);
  background: rgba(var(--danger-rgb), 0.06);
  color: rgba(var(--danger-rgb), 0.9);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

@media (max-width: 1280px) {
  .pending-columns {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }

  .qa-column {
    min-height: 720px;
  }

  .file-pending-panel {
    min-height: 280px;
    max-height: 420px;
  }
}

@media (max-width: 1120px) {
  .ticket-list {
    max-height: 360px;
  }

  .ticket-detail {
    min-height: 480px;
  }
}
</style>
