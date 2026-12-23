<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '@/api/http'
import type { AskResult, StatsPayload } from '@/types'

const router = useRouter()
const question = ref('')
const asker = ref('')
const result = ref<AskResult | null>(null)
const loading = ref(false)
const elapsed = ref(0)
const error = ref('')
const misses = ref<Array<{ question: string; n: number }>>([])
const missTotal = ref(0)
const history = ref<Array<{ question: string; label: string; confidence: string; time: string }>>([])

const matched = computed(() => Boolean(result.value?.matched))
const resultLabel = computed(() => {
  const value = result.value
  if (!value) return ''
  if (value.matched) return `命中 · ${value.confidence || 'low'}`
  if (value.intent === 'irrelevant') return '沉默 · 闲聊'
  if (value.intent === 'transactional_message') return '转人工 · 事务性'
  if (value.mode === 'llm_error') return '模型异常'
  if (value.reply) return '未命中 · 已友好回复'
  return '未命中 · 静默'
})
const dryRunSupported = ref(true)

function nowTime() {
  return new Date().toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit' })
}

async function loadMisses() {
  const { data } = await http.get<StatsPayload>('/stats')
  const rows = (data.ask_7d ?? data.ask)?.top_miss ?? []
  misses.value = rows
  missTotal.value = rows.reduce((sum, row) => sum + Number(row.n || 0), 0)
}

async function submit() {
  const text = question.value.trim()
  if (!text || loading.value) return
  loading.value = true
  error.value = ''
  const started = performance.now()
  try {
    const { data } = await http.post<AskResult>('/ask', {
      question: text,
      asker: asker.value.trim(),
      channel: 'web-test',
      dry_run: true,
    })
    elapsed.value = Math.round((performance.now() - started) / 100) / 10
    result.value = data
    dryRunSupported.value = data.dry_run !== false
    history.value.unshift({
      question: text,
      label: data.matched
        ? `命中 · ${data.confidence}`
        : data.mode === 'llm_error'
          ? '模型异常'
          : data.reply
            ? '未命中 · 已回复'
            : '未命中',
      confidence: data.confidence || 'low',
      time: nowTime(),
    })
    history.value = history.value.slice(0, 3)
  } catch (e: any) {
    error.value = e?.response?.data?.error || e?.message || '请求失败'
  } finally {
    loading.value = false
  }
}

function useSuggestion(value: string) {
  question.value = value
}

onMounted(loadMisses)
</script>

<template>
  <div class="mon-panel mon-panel-test">
    <div class="test-grid">
      <section class="panel glass test-panel">
        <div class="panel-head">
          <div>
            <div class="panel-title">问答测试</div>
            <div class="panel-sub">query test</div>
          </div>
          <span class="chip plain"><i></i>试运行 · 不写真实记录</span>
        </div>

        <form class="test-form" @submit.prevent="submit">
          <input v-model="question" class="test-input" placeholder="例如：低于 1000 元的需要入固定资产吗？" autocomplete="off" />
          <input v-model="asker" class="test-asker" placeholder="提问人（可选）" autocomplete="off" />
          <button type="submit" class="primary-btn" :disabled="loading">{{ loading ? '判断中…' : '提问' }}</button>
        </form>
        <div class="test-hint">
          {{ dryRunSupported ? '测试不会写入真实问答记录，也不会触发工单。' : '服务端尚未加载 dry-run，本次测试可能写入记录。' }}
        </div>
        <div v-if="error" class="test-hint" style="color:rgba(251,113,133,.8)">{{ error }}</div>

        <div v-if="result" class="test-result">
          <div class="result-head">
            <span class="chip" :class="{ plain: !matched }"><i></i>{{ resultLabel }}</span>
            <span class="result-time">{{ elapsed }}s</span>
          </div>
          <div class="result-q">{{ result.question }}</div>
          <div class="result-a">{{ result.reply || '机器人保持静默，没有回复客户。' }}</div>

          <div v-if="result.sources?.length" class="match-sources">
            <div v-for="(source, index) in result.sources" :key="index" class="ms-source">
              <span>{{ source.question || source.code || '知识条目' }}</span>
              <span>{{ source.review_after || '' }}</span>
              <span class="k-conf" :class="result.confidence">{{ result.confidence }}</span>
            </div>
          </div>

          <div class="wecom-preview">
            <div class="wp-label">企业微信回复预览</div>
            <div class="wp-bubble">{{ result.reply || '（静默，不发消息）' }}</div>
            <div class="wp-meta">发送对象 web · 文本 · {{ matched ? '知识库原文' : result.reply ? '友好告知（已转人工）' : '无对外回复' }}</div>
          </div>

          <div class="test-history">
            <div class="th-head">最近测试</div>
            <div v-for="(row, index) in history" :key="index" class="th-row">
              <span>{{ row.question }}</span>
              <span class="k-conf" :class="row.confidence">{{ row.label }}</span>
              <span class="th-time">{{ row.time }}</span>
            </div>
            <div v-if="!history.length" class="empty-state">还没有测试记录。</div>
          </div>
          <div class="result-source">
            {{ matched ? `命中 · 置信度 ${result.confidence}` : result.reply ? `已友好回复 · ${result.transfer_reason || '已转人工'}` : result.transfer_reason || '没有对外回复' }}
          </div>
        </div>

        <div class="test-suggest">
          <span>继续测试</span>
          <button type="button" class="suggest-chip" @click="useSuggestion('什么情况下需要入固定资产？')">什么情况下需要入固定资产？</button>
          <button type="button" class="suggest-chip" @click="useSuggestion('二级项目代码在哪里查？')">二级项目代码在哪里查？</button>
          <button type="button" class="suggest-chip" @click="useSuggestion('入库需要提供什么资料？')">入库需要提供什么资料？</button>
        </div>
      </section>

      <section class="panel glass test-missed">
        <div class="panel-head">
          <div>
            <div class="panel-title">近 7 天未命中</div>
            <div class="panel-sub">missed questions</div>
          </div>
          <button type="button" class="link" style="background:none;border:0;cursor:pointer" @click="router.push('/capture')">去补充 →</button>
        </div>
        <div class="missed-list">
          <div v-for="(row, index) in misses" :key="index" class="missed-row">
            <span>{{ row.question }}</span>
            <span class="missed-count">×{{ row.n }}</span>
          </div>
          <div v-if="!misses.length" class="empty-state">近 7 天没有未命中记录。</div>
        </div>
        <div class="missed-summary">
          <div class="ms-row"><span>高频未命中</span><strong>{{ misses.length }}</strong><span class="ms-muted">类</span></div>
          <div class="ms-bar"><i :style="{ width: Math.min(100, misses.length * 10) + '%' }"></i></div>
        </div>
        <div class="panel-foot">
          <span>共 {{ missTotal }} 次未命中</span>
          <span>7 DAYS</span>
        </div>
      </section>
    </div>
  </div>
</template>
