<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { AI_REPLY_MODE, ASK_LIVE, getMonitorSummary } from '@/api/aiReply'
import type { MonitorSummary, MonitorTab } from '@/api/aiReplyTypes'
import MonitorOverview from './MonitorOverview.vue'
import MonitorTest from './MonitorTest.vue'
import MonitorKnowledge from './MonitorKnowledge.vue'
import MonitorCapture from './MonitorCapture.vue'
import MonitorReply from './MonitorReply.vue'
import MonitorFiles from './MonitorFiles.vue'
import MonitorSettings from './MonitorSettings.vue'

const props = withDefaults(defineProps<{ initialTab?: string }>(), { initialTab: 'overview' })

const TABS: Array<{ key: MonitorTab; label: string }> = [
  { key: 'overview', label: '监测主页' },
  { key: 'test', label: '问答测试' },
  { key: 'knowledge', label: '知识条目' },
  { key: 'capture', label: '知识补充' },
  { key: 'files', label: '群文件解析' },
  { key: 'settings', label: '统计 / 设置' },
]

function validTab(value: string): MonitorTab {
  return ['overview', 'test', 'knowledge', 'capture', 'reply', 'files', 'settings'].includes(value)
    ? (value as MonitorTab)
    : 'overview'
}

const tab = ref<MonitorTab>(validTab(props.initialTab))
const captureSeed = ref('')
const knowledgeSeed = ref('')
const knowledgeRef = ref<InstanceType<typeof MonitorKnowledge> | null>(null)
const overviewRef = ref<InstanceType<typeof MonitorOverview> | null>(null)
const summary = ref<MonitorSummary | null>(null)

const modelText = computed(() => {
  if (!summary.value) return '模型状态读取中'
  return summary.value.modelActive ? '模型正常 · 运行中' : '模型未启用 · 转人工'
})
const matchMeta = computed(() => {
  if (!summary.value) return '数据连接中…'
  return `近 30 天命中率 ${summary.value.matchRate}%`
})
const knowledgeCount = computed(() => summary.value?.knowledgeOnline ?? 0)
const footerLeft = computed(() =>
  AI_REPLY_MODE === 'mock'
    ? `示例数据 · 问答测试${ASK_LIVE ? '已直连后端' : '为演示'}，其余模块仍为示例数据。`
    : '数据来自 AI 自动回复服务 · 接口模式 live。',
)

async function loadHeader(): Promise<void> {
  try {
    summary.value = await getMonitorSummary()
  } catch {
    // 页面内部会显示各自的错误状态；顶部保持上一次可用的状态。
  }
}

function navigate(next: MonitorTab, seed = ''): void {
  if (next === 'capture') captureSeed.value = seed
  tab.value = next
}

function openTab(next: MonitorTab): void {
  if (next === 'knowledge') knowledgeSeed.value = ''
  navigate(next)
}

function applySearch(keyword: string): void {
  const value = keyword.trim()
  if (!value) {
    knowledgeRef.value?.applySearch('')
    return
  }
  if (tab.value === 'knowledge') {
    knowledgeRef.value?.applySearch(value)
    return
  }
  knowledgeSeed.value = value
  navigate('knowledge')
}

async function openMessages(kind: 'received' | 'answered'): Promise<void> {
  tab.value = 'overview'
  await nextTick()
  overviewRef.value?.focusMessages(kind)
}

defineExpose({ applySearch, openMessages })

watch(tab, (value) => {
  if (value === 'overview' || value === 'reply') void loadHeader()
})

onMounted(loadHeader)
</script>

<template>
  <section class="wb-monitor">
    <div class="monitor-statusbar">
      <div class="monitor-hero-status">
        <span class="status-chip"><i></i>{{ modelText }}</span>
        <span class="monitor-hero-meta">{{ matchMeta }}</span>
      </div>
    </div>

    <div v-if="tab !== 'reply'" class="mon-tabs glass" role="tablist" aria-label="AI 自动回复子导航">
      <button
        v-for="item in TABS"
        :key="item.key"
        type="button"
        class="mon-tab"
        :class="{ active: tab === item.key }"
        role="tab"
        :aria-selected="tab === item.key"
        @click="openTab(item.key)"
      >
        {{ item.label }}
        <span v-if="item.key === 'knowledge'" class="tab-count">{{ knowledgeCount }}</span>
      </button>
    </div>

    <MonitorOverview v-if="tab === 'overview'" ref="overviewRef" @navigate="navigate" />
    <MonitorTest v-else-if="tab === 'test'" @open-capture="navigate('capture', $event)" />
    <MonitorKnowledge
      v-else-if="tab === 'knowledge'"
      ref="knowledgeRef"
      :initial-keyword="knowledgeSeed"
      @open-capture="navigate('capture', $event)"
    />
    <MonitorCapture
      v-else-if="tab === 'capture'"
      :seed="captureSeed"
      @open-knowledge="navigate('knowledge')"
      @changed="loadHeader"
    />
    <MonitorReply
      v-else-if="tab === 'reply'"
      @back="navigate('overview')"
      @changed="loadHeader"
      @open-files="navigate('files')"
    />
    <MonitorFiles v-else-if="tab === 'files'" />
    <MonitorSettings v-else-if="tab === 'settings'" @changed="loadHeader" />

    <div class="mon-foot">
      <span>{{ footerLeft }}</span>
      <span>CORE 02 / MONITORING</span>
    </div>
  </section>
</template>

<style scoped>
.wb-monitor {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.monitor-statusbar {
  flex: 0 0 auto;
  display: flex;
  justify-content: flex-end;
}

.monitor-statusbar .monitor-hero-status {
  flex-direction: row;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px 14px;
  padding-bottom: 0;
}

.mon-tabs {
  flex: 0 0 44px;
  min-height: 44px;
  overflow-x: auto;
}

.mon-tab {
  cursor: pointer;
  font-family: var(--font-ui);
}

.mon-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  min-height: 18px;
  color: rgba(var(--ink-rgb), 0.22);
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
  letter-spacing: 0.09em;
  text-transform: uppercase;
}

@media (max-height: 900px) {
  .wb-monitor {
    gap: 12px;
  }

  .mon-foot {
    display: none;
  }
}

</style>
