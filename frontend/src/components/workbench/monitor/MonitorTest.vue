<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { askQuestion, getMissReport } from '@/api/aiReply'
import type { AskOutcome, MissReport } from '@/api/aiReplyTypes'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const emit = defineEmits<{ 'open-capture': [question: string] }>()

const question = ref('')
const asker = ref('')
const result = ref<AskOutcome | null>(null)
const loading = ref(false)
const error = ref('')
const report = ref<MissReport | null>(null)
const history = ref<Array<{ question: string; label: string; confidence: string; time: string }>>([])

const resultLabel = computed(() => {
  const value = result.value
  if (!value) return ''
  if (value.matched) return `命中 · ${value.confidence}`
  if (value.mode === 'llm_error') return '模型异常'
  if (value.intent === 'irrelevant') return '沉默 · 闲聊'
  if (value.intent === 'transactional_message') return '转人工 · 事务性'
  if (value.reply) return '未命中 · 已友好回复'
  return '未命中 · 静默'
})

function nowTime(): string {
  return new Date().toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit' })
}

async function loadMisses(): Promise<void> {
  try {
    report.value = await getMissReport()
  } catch {
    error.value = '未命中数据读取失败。'
  }
}

async function submit(): Promise<void> {
  const text = question.value.trim()
  if (!text || loading.value) {
    if (!text) error.value = '先输入一个客户可能会问的问题。'
    return
  }
  loading.value = true
  error.value = ''
  try {
    result.value = await askQuestion(text, asker.value.trim())
    history.value.unshift({
      question: text,
      label: result.value.matched
        ? `命中 · ${result.value.confidence}`
        : result.value.mode === 'llm_error'
          ? '模型异常'
          : result.value.reply
            ? '未命中 · 已回复'
            : '未命中',
      confidence: result.value.confidence,
      time: nowTime(),
    })
    history.value = history.value.slice(0, 3)
  } catch (failure) {
    error.value = describeAskFailure(failure)
  } finally {
    loading.value = false
  }
}

function describeAskFailure(failure: unknown): string {
  const detail = failure as {
    code?: string
    message?: string
    response?: { status?: number; data?: { error?: string } }
  }
  const backendError = detail.response?.data?.error
  if (backendError) return `后端返回：${backendError}`
  if (detail.code === 'ECONNABORTED') return '后端响应超时，请稍后重试。'
  return '连不上后端 /api/ask，请确认后端服务已启动（127.0.0.1:8080）。'
}

function useSuggestion(value: string): void {
  question.value = value
  error.value = ''
}

onMounted(loadMisses)
</script>

<template>
  <div class="mon-panel mon-panel-test wb-monitor-panel" :class="{ 'is-embedded': props.embedded }">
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
          <input
            v-model="question"
            class="test-input"
            placeholder="例如：低于 1000 元的需要入固定资产吗？"
            autocomplete="off"
            aria-label="测试问题"
          />
          <input v-model="asker" class="test-asker" placeholder="提问人（可选）" autocomplete="off" aria-label="提问人" />
          <button type="submit" class="primary-btn" :disabled="loading">{{ loading ? '判断中…' : '提问' }}</button>
        </form>
        <div class="test-hint">测试不会写入真实问答记录，也不会触发工单。</div>
        <div v-if="error" class="test-hint test-error" role="alert">{{ error }}</div>

        <div v-if="result" class="test-result">
          <div class="result-head">
            <span class="chip" :class="{ plain: !result.matched }"><i></i>{{ resultLabel }}</span>
            <span class="result-time">{{ result.elapsedSeconds }}s</span>
          </div>
          <div class="result-q">{{ result.question }}</div>
          <div class="result-a">{{ result.reply || '机器人保持静默，没有回复客户。' }}</div>

          <div v-if="result.sources.length" class="match-sources">
            <div v-for="(source, index) in result.sources" :key="index" class="ms-source">
              <span>{{ source.title }}</span>
              <span>{{ source.reviewAfter ? `复核 ${source.reviewAfter}` : '' }}</span>
              <span class="k-conf" :class="source.confidence">{{ source.confidence }}</span>
            </div>
          </div>

          <div class="wecom-preview">
            <div class="wp-label">企业微信回复预览</div>
            <div class="wp-bubble">{{ result.reply || '（静默，不发消息）' }}</div>
            <div class="wp-meta">
              发送对象 web · 文本 · {{ result.matched ? '知识库原文' : result.reply ? '友好告知（已转人工）' : '无对外回复' }}
            </div>
          </div>

          <div class="test-history">
            <div class="th-head">最近测试</div>
            <div v-for="(row, index) in history" :key="index" class="th-row">
              <span>{{ row.question }}</span>
              <span class="k-conf" :class="row.confidence">{{ row.label }}</span>
              <span class="th-time">{{ row.time }}</span>
            </div>
          </div>
          <div class="result-source">
            {{ result.matched ? `命中 ${result.sources.length} 条知识 · 置信度 ${result.confidence}` : result.reply ? `已友好回复 · ${result.transferReason || '已转人工'}` : result.transferReason || '没有对外回复' }}
          </div>
        </div>

        <div v-else class="test-result test-blank">
          <div class="blank-mark" aria-hidden="true">⌁</div>
          <div class="blank-title">问一句，看看知识库会怎么答。</div>
          <div class="blank-copy">
            命中后会显示标准回答、来源、置信度和企业微信回复预览；未命中会先回一句友好告知，再转人工。
          </div>
          <div class="blank-rule"></div>
          <div class="blank-point">TRY · 单条试运行</div>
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
          <button type="button" class="link bare-link" @click="emit('open-capture', report?.items[0]?.question || '')">
            去补充 →
          </button>
        </div>

        <div class="missed-list">
          <div v-for="(row, index) in report?.items || []" :key="index" class="missed-row">
            <span>{{ row.question }}</span>
            <span class="missed-count">×{{ row.count }}</span>
          </div>
          <div v-if="!report?.items?.length" class="empty-state">近 7 天没有未命中记录。</div>
        </div>

        <div class="gap-bars">
          <div v-for="row in report?.breakdown || []" :key="row.label" class="gap-row">
            <span>{{ row.label }}</span>
            <i :style="{ width: `${row.percent}%` }"></i>
            <strong>{{ row.count }}</strong>
          </div>
        </div>

        <div class="missed-summary">
          <div class="ms-row">
            <span>本周已补充</span>
            <strong>{{ report?.capturedThisWeek ?? 0 }}</strong>
            <span class="ms-muted">/ 待补充 {{ report?.pendingCapture ?? 0 }}</span>
          </div>
          <div class="ms-bar"><i :style="{ width: `${report?.total ? Math.min(100, (report.capturedThisWeek / (report.capturedThisWeek + report.pendingCapture || 1)) * 100) : 0}%` }"></i></div>
        </div>

        <div class="panel-foot">
          <span>共 {{ report?.total ?? 0 }} 条未命中</span>
          <span>7 DAYS</span>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.mon-panel.wb-monitor-panel {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.mon-panel-test.is-embedded {
  min-width: 0;
  height: 100%;
  overflow: hidden;
}

.mon-panel-test.is-embedded .test-grid {
  grid-template-columns: 1fr;
  grid-template-rows: minmax(0, 1fr) auto;
  overflow: hidden;
}

.mon-panel-test.is-embedded .test-form {
  flex-wrap: wrap;
}

.mon-panel-test.is-embedded .test-asker {
  width: min(140px, 100%);
}

.mon-panel-test.is-embedded .test-missed {
  min-height: 0;
  max-height: 148px;
  padding: 10px 12px 8px;
  overflow: hidden;
}

.mon-panel-test.is-embedded .test-missed .panel-sub,
.mon-panel-test.is-embedded .gap-bars,
.mon-panel-test.is-embedded .missed-summary,
.mon-panel-test.is-embedded .test-missed .panel-foot {
  display: none;
}

.mon-panel-test.is-embedded .test-missed .missed-list {
  max-height: 84px;
  overflow-y: auto;
}

.mon-panel-test.is-embedded .test-missed .missed-row {
  padding: 4px 0;
}

.test-error {
  color: rgba(251, 113, 133, 0.8);
}

.test-result {
  overflow-y: auto;
}

.test-blank {
  justify-content: center;
  align-items: flex-start;
  gap: 7px;
  padding: 26px;
}

.blank-mark {
  color: rgba(var(--warm-rgb), 0.55);
  font-family: var(--font-display);
  font-size: max(calc(32px * var(--fs, 1)), var(--fs-floor, 32px));
  line-height: 1;
}

.blank-title {
  margin-top: 5px;
  font-family: var(--font-display);
  font-size: max(calc(21px * var(--fs, 1)), var(--fs-floor, 21px));
  color: rgba(var(--ink-rgb), 0.72);
}

.blank-copy {
  max-width: 48ch;
  margin-top: 5px;
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  line-height: 1.8;
  color: rgba(var(--ink-rgb), 0.34);
}

.blank-rule {
  width: 52px;
  height: 1px;
  margin-top: 12px;
  background: rgba(var(--warm-rgb), 0.28);
}

.blank-point {
  font-size: max(calc(6.5px * var(--fs, 1)), var(--fs-floor, 6.5px));
  letter-spacing: 0.18em;
  color: rgba(var(--ink-rgb), 0.22);
}

.bare-link,
.suggest-chip {
  font-family: var(--font-ui);
  cursor: pointer;
}

.bare-link {
  border: 0;
  background: none;
  padding: 0;
}

.link.bare-link {
  color: rgba(var(--ink-rgb), 0.56);
}

.full-center {
  flex: 1;
  justify-content: center;
  align-items: center;
}

@media (max-width: 1120px) {
  .test-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }

  .test-missed {
    min-height: 320px;
  }
}
</style>
