<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import http from '@/api/http'
import type { StatsPayload } from '@/types'

const settings = ref<Record<string, any> | null>(null)
const stats = ref<StatsPayload | null>(null)
const message = ref('')
const saving = ref(false)
const form = ref({
  webhook: '',
  key: '',
  publicUrl: '',
  model: '',
  notify: 'true',
  timeout: 20,
})
const callbackState = ref('')
const callbackText = ref('')

const faq = computed(() => stats.value?.faq ?? {})
const ask = computed(() => stats.value?.ask)
const tickets = computed(() => stats.value?.tickets ?? {})
const matchRate = computed(() => Math.round((ask.value?.match_rate ?? 0) * 100))
const modelActive = computed(() => Boolean(settings.value?.llm?.active))
const webhookState = computed(() => (settings.value?.wecom?.configured ? '已配置' : '未配置'))
const keyState = computed(() => (settings.value?.llm?.has_key ? '已配置' : '未配置'))
const webhookPlaceholder = computed(() => {
  const wecom = settings.value?.wecom
  if (!wecom?.configured) return '未配置，请输入企业微信机器人 Webhook 地址'
  return wecom.webhook_hint
    ? `已配置（key ${wecom.webhook_hint}），留空保持不变`
    : '已配置（出于安全不回显），留空保持不变'
})
const apiKeyPlaceholder = computed(() =>
  settings.value?.llm?.has_key ? '已配置（出于安全不回显），留空保持不变' : '未配置，请输入大模型 API Key',
)
const warningLines = computed(() => {
  const lines: Array<{ tone: string; text: string }> = []
  if (!settings.value?.wecom?.callback_configured) {
    lines.push({ tone: 'warn', text: '未配置回调密钥：机器人可主动推送，暂不能接收群消息回调。' })
  }
  lines.push({ tone: ask.value?.errors ? 'warn' : 'ok', text: `模型异常 ${ask.value?.errors ?? 0} 条；超时阈值 ${settings.value?.llm?.timeout_seconds ?? 20} 秒。` })
  return lines
})

async function load() {
  const [settingsResponse, statsResponse] = await Promise.all([http.get('/settings'), http.get('/stats')])
  settings.value = settingsResponse.data
  stats.value = statsResponse.data
  const llm = settings.value?.llm || {}
  const wecom = settings.value?.wecom || {}
  form.value.webhook = ''
  form.value.key = ''
  form.value.publicUrl = wecom.public_url || ''
  form.value.model = llm.model || 'deepseek-chat'
  form.value.notify = wecom.notify_on_fallback ? 'true' : 'false'
  form.value.timeout = llm.timeout_seconds || 20
  callbackState.value = wecom.callback_configured ? '已配置' : '未配置'
  callbackText.value = wecom.callback_configured ? '已配置（token + AESKey）' : '未配置（接收群消息需要）'
}

async function save() {
  saving.value = true
  message.value = '保存中…'
  try {
    const body: Record<string, any> = {
      wecom: {
        webhook_url: form.value.webhook.trim(),
        public_url: form.value.publicUrl.trim(),
        notify_on_fallback: form.value.notify === 'true',
      },
      llm: {
        api_key: form.value.key.trim(),
        model: form.value.model.trim(),
        enabled: Boolean(settings.value?.llm?.enabled),
        timeout_seconds: Number(form.value.timeout) || 20,
      },
    }
    const { data } = await http.post('/settings', body)
    message.value = data.ok ? '已保存，已生效' : data.error || '保存失败'
    await load()
  } catch (e: any) {
    message.value = e?.response?.data?.error || e?.message || '保存失败'
  } finally {
    saving.value = false
  }
}

async function testWebhook() {
  message.value = '推送测试中…'
  const { data } = await http.post('/test-webhook')
  if (data.ok) {
    message.value = '推送成功，去群里看一眼'
    return
  }
  const detail = [data.errmsg, data.errcode ? `errcode ${data.errcode}` : '', data.hint].filter(Boolean).join(' ｜ ')
  message.value = '推送失败：' + (detail || '未知原因')
}

async function rebuild() {
  message.value = '重建中…'
  const { data } = await http.post('/reload')
  message.value = data.ok ? `问题索引已更新：${data.index?.faq ?? 0} 条问题` : '重建失败'
  await load()
}

onMounted(load)
</script>

<template>
  <div class="mon-panel mon-panel-settings">
    <div class="stats-strip glass">
      <div><strong>{{ faq.active ?? 0 }}</strong><span>已上线知识</span></div>
      <div><strong>{{ faq.needs_review ?? 0 }}</strong><span>待复核</span></div>
      <div><strong>{{ ask?.errors ?? 0 }}</strong><span>模型异常</span></div>
      <div><strong>{{ tickets.open ?? 0 }}</strong><span>待回复工单</span></div>
      <div><strong>{{ matchRate }}%</strong><span>近 30 天命中率</span></div>
      <div><strong>{{ ask?.total ?? 0 }}</strong><span>近 30 天提问</span></div>
    </div>

    <div class="settings-grid">
      <section class="panel glass settings-form">
        <div class="panel-head">
          <div>
            <div class="panel-title">运行设置</div>
            <div class="panel-sub">runtime settings</div>
          </div>
          <span class="status-chip"><i></i>{{ modelActive ? '运行中' : '模型未启用' }}</span>
        </div>

        <div class="settings-fields">
          <div class="settings-row">
            <label>企业微信 webhook</label>
            <div class="settings-input"><input v-model="form.webhook" :placeholder="webhookPlaceholder" /></div>
            <span :class="webhookState === '已配置' ? 'rt-ok' : 'rt-warn'">{{ webhookState }}</span>
          </div>
          <div class="settings-row">
            <label>大模型 API Key</label>
            <div class="settings-input"><input v-model="form.key" type="password" :placeholder="apiKeyPlaceholder" /></div>
            <span :class="keyState === '已配置' ? 'rt-ok' : 'rt-warn'">{{ keyState }}</span>
          </div>
          <div class="settings-row">
            <label>对外访问地址</label>
            <div class="settings-input"><input v-model="form.publicUrl" placeholder="http://your-host:8765" /></div>
            <span></span>
          </div>
          <div class="settings-row">
            <label>模型</label>
            <div class="settings-input"><input v-model="form.model" placeholder="deepseek-chat" /></div>
            <span></span>
          </div>
          <div class="settings-row">
            <label>需要人工时</label>
            <div class="settings-input">
              <select v-model="form.notify"><option value="true">推送给项目组</option><option value="false">不推送</option></select>
            </div>
            <span></span>
          </div>
          <div class="settings-row">
            <label>模型超时</label>
            <div class="settings-input"><input v-model.number="form.timeout" type="number" min="3" max="120" /></div>
            <span class="rt-ok">秒</span>
          </div>
          <div class="settings-row">
            <label>回调密钥</label>
            <div class="settings-input"><input :value="callbackText" disabled /></div>
            <span :class="callbackState === '已配置' ? 'rt-ok' : 'rt-warn'">{{ callbackState }}</span>
          </div>
        </div>

        <div class="form-actions">
          <button type="button" class="primary-btn" :disabled="saving" @click="save">保存设置</button>
          <button type="button" class="ghost-btn" @click="testWebhook">测试 webhook</button>
          <button type="button" class="ghost-btn" @click="rebuild">重建索引</button>
          <span class="form-note">{{ message }}</span>
        </div>
      </section>

      <div class="side-stack settings-side">
        <section class="panel glass">
          <div class="panel-head">
            <div>
              <div class="panel-title">知识运行</div>
              <div class="panel-sub">index health</div>
            </div>
            <span class="status-chip"><i></i>正常</span>
          </div>
          <div class="runtime-list">
            <div class="runtime-row"><span>已上线知识</span><span>{{ faq.active ?? 0 }} 条</span></div>
            <div class="runtime-row"><span>待复核</span><span>{{ faq.needs_review ?? 0 }} 条</span></div>
            <div class="runtime-row"><span>近 30 天命中率</span><span>{{ matchRate }}%</span></div>
            <div class="runtime-row"><span>问题索引</span><span>实时生效</span></div>
          </div>
        </section>

        <section class="panel glass warning-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">运行提示</div>
              <div class="panel-sub">attention</div>
            </div>
          </div>
          <div v-for="(line, index) in warningLines" :key="index" class="warning-line" :class="{ muted: line.tone !== 'warn' }">
            <i :class="line.tone"></i><span>{{ line.text }}</span>
          </div>
        </section>
      </div>
    </div>
  </div>
</template>
