<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import http from '@/api/http'
import type { StatsPayload } from '@/types'

const route = useRoute()
const stats = ref<StatsPayload | null>(null)
const settings = ref<Record<string, any> | null>(null)
const modelActive = computed(() => Boolean(settings.value?.llm?.active))
const matchRate = computed(() => Math.round((stats.value?.ask?.match_rate ?? 0) * 100))
const updatedAt = ref('')
let timer: number | undefined

const tabs = [
  { path: '/overview', label: '监测主页', tab: 'overview' },
  { path: '/test', label: '问答测试', tab: 'test' },
  { path: '/knowledge', label: '知识条目', tab: 'knowledge' },
  { path: '/capture', label: '知识补充', tab: 'capture' },
  { path: '/settings', label: '统计 / 设置', tab: 'settings' },
]

const currentTab = computed(() => String(route.meta.tab || 'overview'))

async function loadHeader() {
  try {
    const [statsResponse, settingsResponse] = await Promise.all([
      http.get('/stats'),
      http.get('/settings'),
    ])
    stats.value = statsResponse.data
    settings.value = settingsResponse.data
    updatedAt.value = new Date().toLocaleString('zh-CN', { hour12: false })
  } catch {
    // 登录失效由拦截器处理
  }
}

function applyBodyTab() {
  document.body.dataset.monitorTab = currentTab.value
}

watch(
  () => route.meta.tab,
  () => {
    applyBodyTab()
    loadHeader()
  },
  { immediate: true },
)

onMounted(() => {
  loadHeader()
  timer = window.setInterval(() => {
    if (currentTab.value === 'overview') loadHeader()
  }, 60000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="stage">
    <div class="bg" aria-hidden="true"></div>
    <div class="vignette" aria-hidden="true"></div>
    <div class="shell">
      <main class="main">
        <section class="page page-monitor">
          <div class="hero monitor-hero">
            <div class="hero-row">
              <div>
                <div class="eyebrow">Workbench / Core 02 · 本地 RAG</div>
                <h1>AI 自动回复监测</h1>
                <p>回复状态、待回复工单和知识缺口，都在这一页。</p>
              </div>
              <div class="monitor-hero-status">
                <span class="status-chip"><i></i>{{ modelActive ? '模型正常 · 运行中' : '模型未启用 · 转人工' }}</span>
                <span class="monitor-hero-meta">近 30 天命中率 {{ matchRate }}%</span>
              </div>
            </div>
          </div>

          <div class="mon-tabs glass">
            <RouterLink
              v-for="tab in tabs"
              :key="tab.path"
              :to="tab.path"
              class="mon-tab"
              :class="{ active: currentTab === tab.tab }"
            >
              {{ tab.label }}
              <span v-if="tab.tab === 'knowledge'" class="tab-count">
                {{ stats?.faq?.active ?? 0 }}
              </span>
            </RouterLink>
          </div>

          <RouterView :key="route.path" />

          <div class="footline">
            <span>数据来自本地 RAG 服务 · {{ updatedAt || '—' }}</span>
            <span>core 02 / monitoring</span>
          </div>
        </section>
      </main>
    </div>
  </div>
</template>
