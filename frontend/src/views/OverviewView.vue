<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import http from '@/api/http'
import type { StatsPayload, TicketItem } from '@/types'

const stats = ref<StatsPayload | null>(null)
const tickets = ref<TicketItem[]>([])
const messageTab = ref<'answered' | 'pending'>('answered')
const loading = ref(true)

const ask = computed(() => stats.value?.ask)
const today = computed(() => stats.value?.ask_today ?? stats.value?.ask)
const week = computed(() => stats.value?.ask_7d ?? stats.value?.ask)
const faq = computed(() => stats.value?.faq ?? {})
const answered = computed(() => Number(today.value?.matched ?? 0))
const pending = computed(() => tickets.value.length)
const rate = computed(() => Math.round((ask.value?.match_rate ?? 0) * 100))
const errors = computed(() => Number(ask.value?.errors ?? 0))
const timeout = ref(20)
const answeredRows = computed(() =>
  (today.value?.recent ?? []).filter((row: any) => row.matched && String(row.answer || '').trim()).slice(0, 7),
)
const missCount = computed(() => (week.value?.top_miss ?? []).reduce((sum, row) => sum + Number(row.n || 0), 0))
const pendingTeaser = computed(() => tickets.value.slice(0, 3).map((t) => `#${t.id} ${t.question}`).join(' · '))

function timeOf(value: string) {
  if (!value) return ''
  const text = String(value)
  return text.includes('T') ? text.slice(11, 16) : text.slice(11, 16)
}

async function load() {
  loading.value = true
  try {
    const [statsResponse, ticketsResponse, settingsResponse] = await Promise.all([
      http.get('/stats'),
      http.get('/tickets', { params: { status: 'open', limit: 100 } }),
      http.get('/settings'),
    ])
    stats.value = statsResponse.data
    tickets.value = ticketsResponse.data.items ?? []
    timeout.value = settingsResponse.data?.llm?.timeout_seconds ?? 20
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mon-panel mon-panel-overview">
    <div class="mon-metrics hub-metrics">
      <div class="mon-metric glass accent">
        <div class="mm-top"><span>待处理</span><span class="mm-dot warm"></span></div>
        <div class="mm-num">{{ pending }}</div>
        <div class="mm-sub">需要人工回复</div>
      </div>
      <div class="mon-metric glass">
        <div class="mm-top"><span>已回答</span><span class="mm-dot aqua"></span></div>
        <div class="mm-num">{{ answered }}</div>
        <div class="mm-sub">{{ stats?.ask_today ? '近 24 小时' : '近 30 天' }}</div>
      </div>
      <div class="mon-metric glass">
        <div class="mm-top"><span>近 30 天命中率</span><span class="mm-dot aqua"></span></div>
        <div class="mm-num">{{ rate }}<span class="mm-unit">%</span></div>
        <div class="mm-sub">共 {{ ask?.total ?? 0 }} 次提问</div>
      </div>
      <div class="mon-metric glass">
        <div class="mm-top"><span>模型异常</span><span class="mm-dot"></span></div>
        <div class="mm-num">{{ errors }}</div>
        <div class="mm-sub">运行正常 · 超时 {{ timeout }}s</div>
      </div>
    </div>

    <div class="hub-grid">
      <section class="panel glass message-panel">
        <div class="panel-head">
          <div>
            <div class="panel-title">消息监控</div>
            <div class="panel-sub">message monitoring</div>
          </div>
          <RouterLink class="link" to="/reply">查看待处理 {{ pending }} →</RouterLink>
        </div>

        <div class="seg-row">
          <button type="button" class="seg" :class="{ active: messageTab === 'answered' }" @click="messageTab = 'answered'">
            已回答 <span>{{ answered }}</span>
          </button>
          <button type="button" class="seg" :class="{ active: messageTab === 'pending' }" @click="messageTab = 'pending'">
            待处理 <span class="warm">{{ pending }}</span>
          </button>
          <span class="seg-note">{{ stats?.ask_today ? '近 24 小时' : '近 30 天' }} · 自动回复 {{ rate }}%</span>
        </div>

        <div class="answered-list" v-if="messageTab === 'answered'">
          <template v-if="answeredRows.length">
            <div v-for="(row, index) in answeredRows" :key="index" class="answered-row">
              <div class="aq-main">
                <div class="aq-title">{{ row.question }}</div>
                <div v-if="row.conversation_name || row.asker_name" class="aq-meta">
                  <span v-if="row.conversation_name" class="aq-group">{{ row.conversation_name }}</span>
                  <span v-if="row.conversation_name && row.asker_name" class="aq-meta-sep">·</span>
                  <span v-if="row.asker_name" class="aq-asker">{{ row.asker_name }}</span>
                </div>
                <div class="aq-answer">{{ String(row.answer || '').replace(/\n/g, ' ').slice(0, 120) }}</div>
              </div>
              <div class="a-side">
                <div class="a-time">{{ timeOf(String(row.created_at || '')) }}</div>
                <div class="a-tag">已自动回复</div>
              </div>
              <div class="a-arrow">→</div>
            </div>
          </template>
          <div v-else class="empty-state">还没有已回答记录。可以到「问答测试」里试一条。</div>
        </div>

        <div class="answered-list" v-else>
          <template v-if="tickets.length">
            <RouterLink v-for="ticket in tickets" :key="ticket.id" to="/reply" class="answered-row" style="text-decoration:none;color:inherit">
              <div class="aq-main">
                <div class="aq-title">{{ ticket.question }}</div>
                <div class="aq-answer">{{ ticket.conversation_name ? ticket.conversation_name + ' · ' : '' }}{{ ticket.asker_name || ticket.asker || '未知' }} · {{ ticket.subtype || '待人工' }}</div>
              </div>
              <div class="a-side">
                <div class="a-time">{{ timeOf(ticket.created_at) }}</div>
                <div class="a-tag">待处理</div>
              </div>
              <div class="a-arrow">→</div>
            </RouterLink>
          </template>
          <div v-else class="empty-state">没有待处理工单。</div>
        </div>

        <div class="pending-teaser" v-if="pending">
          <span class="pt-count">{{ pending }}</span>
          <div class="pt-copy">
            <div class="pt-title">待处理 · 最近 3 条</div>
            <div class="pt-desc">{{ pendingTeaser }}</div>
          </div>
          <RouterLink class="pt-link" to="/reply">去处理 →</RouterLink>
        </div>

        <div class="panel-foot">
          <span>已回答 {{ answered }} · 待处理 {{ pending }}</span>
          <span>{{ answered }} ANSWERED</span>
        </div>
      </section>

      <section class="hub-modules">
        <div class="module-head">
          <span>功能模块</span>
          <span>4 MODULES</span>
        </div>
        <div class="module-grid">
          <RouterLink class="module-card glass" to="/test">
            <div class="module-icon">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5.5h16v11H9l-4 3.2v-3.2H4z"/><path d="M9 9.2c0-1.2 1-2 2.6-2s2.6.8 2.6 2c0 1.8-2.6 1.6-2.6 3.4"/><circle cx="11.6" cy="14.6" r=".6" fill="currentColor" stroke="none"/></svg>
            </div>
            <div class="module-kicker">01 · TEST</div>
            <div class="module-title">问答测试</div>
            <div class="module-desc">输入一个问题，查看命中知识与回答</div>
            <div class="module-meta">{{ stats?.ask_7d ? '近 7 天' : '未命中' }} {{ missCount }} 条</div>
            <span class="module-arrow">→</span>
          </RouterLink>

          <RouterLink class="module-card glass" to="/knowledge">
            <div class="module-icon">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h14v15H5z"/><path d="M8.5 8h7M8.5 11.5h7M8.5 15h4"/></svg>
            </div>
            <div class="module-kicker">02 · KNOWLEDGE</div>
            <div class="module-title">知识条目</div>
            <div class="module-desc">检索、编辑和复核已上线的回答</div>
            <div class="module-meta">{{ faq.active ?? 0 }} 条上线 · {{ faq.needs_review ?? 0 }} 待复核</div>
            <span class="module-arrow">→</span>
          </RouterLink>

          <RouterLink class="module-card glass" to="/capture">
            <div class="module-icon">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="3.5" width="16" height="17" rx="2.5"/><path d="M12 8v8M8 12h8"/></svg>
            </div>
            <div class="module-kicker">03 · CAPTURE</div>
            <div class="module-title">知识补充</div>
            <div class="module-desc">从真实提问沉淀新的标准回答</div>
            <div class="module-meta">按需补录 · 入库后即时生效</div>
            <span class="module-arrow">→</span>
          </RouterLink>

          <RouterLink class="module-card glass" to="/settings">
            <div class="module-icon">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"><path d="M4 7.5h16M4 12h16M4 16.5h10"/><circle cx="18.2" cy="16.5" r="1.5"/></svg>
            </div>
            <div class="module-kicker">04 · OPS</div>
            <div class="module-title">统计 / 设置</div>
            <div class="module-desc">命中率、运行状态和模型配置</div>
            <div class="module-meta">命中率 {{ rate }}% · {{ errors ? '有异常' : '模型正常' }}</div>
            <span class="module-arrow">→</span>
          </RouterLink>
        </div>
      </section>
    </div>
  </div>
</template>
