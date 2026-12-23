<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '@/api/http'
import type { AskResult, TicketItem } from '@/types'

const router = useRouter()
const tickets = ref<TicketItem[]>([])
const selectedId = ref<number | null>(null)
const filter = ref<'all' | 'miss' | 'transactional'>('all')
const answer = ref('')
const createFaq = ref(false)
const draft = ref('')
const draftBusy = ref(false)
const message = ref('')

const filtered = computed(() => {
  if (filter.value === 'miss') return tickets.value.filter((t) => t.intent === 'knowledge_question')
  if (filter.value === 'transactional') return tickets.value.filter((t) => t.intent === 'transactional_message')
  return tickets.value
})

const selected = computed(() => tickets.value.find((t) => t.id === selectedId.value) || null)

const counts = computed(() => ({
  all: tickets.value.length,
  miss: tickets.value.filter((t) => t.intent === 'knowledge_question').length,
  transactional: tickets.value.filter((t) => t.intent === 'transactional_message').length,
}))

function timeOf(value: string) {
  return value ? value.slice(11, 16) : ''
}

async function load() {
  const { data } = await http.get('/tickets', { params: { status: 'open', limit: 100 } })
  tickets.value = data.items || []
  if (!selectedId.value || !tickets.value.some((t) => t.id === selectedId.value)) {
    selectedId.value = tickets.value[0]?.id ?? null
  }
}

async function selectTicket(ticket: TicketItem) {
  selectedId.value = ticket.id
  answer.value = ''
  createFaq.value = false
  draft.value = ''
  message.value = ''
}

async function generateDraft() {
  if (!selected.value) return
  draftBusy.value = true
  try {
    const { data } = await http.post<AskResult>('/ask', {
      question: selected.value.question,
      channel: 'web-test',
      dry_run: true,
    })
    draft.value = data.matched
      ? data.reply
      : data.mode === 'llm_error'
        ? '模型异常，暂时无法生成建议。'
        : '知识库没有匹配条目，建议人工回复。'
    if (!data.dry_run) draft.value += '（当前服务端未加载 dry-run）'
  } finally {
    draftBusy.value = false
  }
}

async function resolve(asFaq: boolean) {
  if (!selected.value) return
  if (asFaq && !answer.value.trim()) {
    message.value = '沉淀为知识条目必须先填写正式答复'
    return
  }
  try {
    const { data } = await http.post(`/tickets/${selected.value.id}/resolve`, {
      answer: answer.value.trim(),
      create_faq: asFaq,
      category: '通用',
      scope: '未明确',
    })
    if (!data.ok) {
      message.value = data.error || '处理失败'
      return
    }
    selectedId.value = null
    answer.value = ''
    createFaq.value = false
    draft.value = ''
    message.value = ''
    await load()
  } catch (e: any) {
    message.value = e?.response?.data?.error || e?.message || '处理失败'
  }
}

onMounted(load)
</script>

<template>
  <div class="mon-panel mon-panel-reply">
    <div class="reply-layout">
      <section class="panel glass ticket-list">
        <div class="panel-head">
          <div>
            <div class="panel-title">待回复</div>
            <div class="panel-sub">{{ tickets.length }} tickets</div>
          </div>
          <button type="button" class="link" style="background:none;border:0;cursor:pointer" @click="router.push('/overview')">← 消息监控</button>
        </div>

        <div class="filter-row">
          <button type="button" class="filter-pill" :class="{ active: filter === 'all' }" @click="filter = 'all'">全部 {{ counts.all }}</button>
          <button type="button" class="filter-pill" :class="{ active: filter === 'miss' }" @click="filter = 'miss'">知识未命中 {{ counts.miss }}</button>
          <button type="button" class="filter-pill" :class="{ active: filter === 'transactional' }" @click="filter = 'transactional'">事务消息 {{ counts.transactional }}</button>
        </div>

        <div class="ticket-cards">
          <button
            v-for="ticket in filtered"
            :key="ticket.id"
            type="button"
            class="ticket-card"
            :class="{ active: ticket.id === selectedId }"
            @click="selectTicket(ticket)"
          >
            <div class="tc-top"><span>#{{ ticket.id }}</span><span>{{ timeOf(ticket.created_at) }}</span></div>
            <div class="tc-title">{{ ticket.question }}</div>
            <div class="tc-meta">{{ ticket.conversation_name ? ticket.conversation_name + ' · ' : '' }}{{ ticket.asker_name || ticket.asker || '未知' }} · {{ ticket.subtype || '待人工' }}</div>
            <div class="tc-tags">
              <span>{{ ticket.intent === 'knowledge_question' ? '知识未命中' : '机器人静默' }}</span>
              <span>{{ ticket.notify_state === 'sent' ? '已推送' : ticket.notify_state === 'failed' ? '推送失败' : '未推送' }}</span>
            </div>
          </button>
          <div v-if="!filtered.length" class="empty-state">当前筛选下没有待处理工单。</div>
        </div>

        <div class="panel-foot"><span>只显示需要人工处理</span><span>{{ tickets.length }} 条</span></div>
      </section>

      <section class="panel glass ticket-detail">
        <template v-if="selected">
          <div class="detail-head">
            <div>
              <div class="detail-id">#{{ selected.id }} · {{ selected.channel }} · {{ selected.created_at }}</div>
              <div class="detail-question">{{ selected.question }}</div>
            </div>
            <span class="chip"><i></i>{{ selected.intent === 'knowledge_question' ? '知识未命中' : '机器人静默' }}</span>
          </div>
          <div class="detail-meta">{{ selected.conversation_name ? selected.conversation_name + ' · ' : '' }}{{ selected.asker_name || selected.asker || '未知' }} · {{ selected.subtype || '待人工' }} · {{ selected.notify_state === 'sent' ? '已推送项目组' : '未推送项目组' }}</div>
          <div class="detail-quote">“{{ selected.question }}”</div>
          <div class="detail-note">
            {{ selected.intent === 'knowledge_question' ? '知识库没有匹配到这一条，机器人保持静默，已转人工。' : '这是一条需要人处理的消息，机器人保持静默。' }}
          </div>

          <div class="suggest">
            <div class="suggest-head">历史相近知识 <span>{{ selected.hits?.length || 0 }} 条</span></div>
            <div v-for="(hit, index) in selected.hits" :key="index" class="ks-row">
              <span class="ks-q">{{ hit.question }}</span>
              <span class="ks-cat">历史命中</span>
              <span class="ks-conf high">{{ hit.confidence }}</span>
            </div>
            <div v-if="!selected.hits?.length" class="empty-state">这条工单没有保存相近知识。</div>
          </div>

          <div class="ai-draft">
            <div class="ai-draft-head"><span>知识库建议</span><span>试运行 · 不写记录</span></div>
            <div class="ai-draft-text">{{ draft || '还没有生成建议。' }}</div>
            <div class="ai-draft-actions">
              <button type="button" :disabled="draftBusy" @click="generateDraft">{{ draftBusy ? '生成中…' : '生成建议' }}</button>
              <button type="button" :disabled="!draft" @click="answer = draft">采用到回复</button>
            </div>
          </div>

          <div class="reply-box">
            <div class="reply-label">项目组正式答复</div>
            <textarea v-model="answer" placeholder="输入可对外发送的答复…"></textarea>
            <div class="reply-hint">发送后关闭工单；也可以同时沉淀为知识。</div>
          </div>

          <div class="reply-actions">
            <label class="check"><input v-model="createFaq" type="checkbox" /> 同时创建知识条目</label>
            <button type="button" class="ghost-btn" @click="resolve(false)">仅关闭</button>
            <button type="button" class="primary-btn" @click="resolve(true)">沉淀为知识并关闭</button>
          </div>
          <div v-if="message" class="reply-hint" style="color:rgba(251,113,133,.8)">{{ message }}</div>
        </template>
        <div v-else class="empty-state">左侧选择一条工单查看详情。</div>
      </section>
    </div>
  </div>
</template>
