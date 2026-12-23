<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getSettingsBundle, rebuildKnowledgeIndex, saveSettings, testWebhook } from '@/api/aiReply'
import type { RuntimeSettings, SettingsStats } from '@/api/aiReplyTypes'

const emit = defineEmits<{ changed: [] }>()

const bundle = ref<{ settings: RuntimeSettings; stats: SettingsStats } | null>(null)
const form = ref({
  webhook: '',
  apiKey: '',
  publicUrl: '',
  model: '',
  notify: true,
  timeoutSeconds: 15,
})
const loading = ref(true)
const busy = ref(false)
const message = ref('')
const error = ref('')

const settings = computed(() => bundle.value?.settings)
const stats = computed(() => bundle.value?.stats)
const webhookPlaceholder = computed(() => {
  const value = settings.value
  if (!value?.webhookConfigured) return '未配置，请输入企业微信机器人 Webhook 地址'
  return value.webhookHint
    ? `已配置（key ${value.webhookHint}），留空保持不变`
    : '已配置（出于安全不回显），留空保持不变'
})
const apiKeyPlaceholder = computed(() =>
  settings.value?.apiKeyConfigured ? '已配置（出于安全不回显），留空保持不变' : '未配置，请输入大模型 API Key',
)

const warningLines = computed(() => {
  const lines: Array<{ tone: 'warn' | 'ok'; text: string }> = []
  if (!settings.value?.callbackConfigured) {
    lines.push({ tone: 'warn', text: '未配置回调密钥：机器人可主动推送，暂不能接收群消息回调。' })
  }
  lines.push({
    tone: stats.value?.errors ? 'warn' : 'ok',
    text: `模型异常 ${stats.value?.errors ?? 0} 条；超时阈值 ${settings.value?.timeoutSeconds ?? 20} 秒。`,
  })
  return lines
})

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    bundle.value = await getSettingsBundle()
    const value = bundle.value.settings
    form.value = {
      webhook: '',
      apiKey: '',
      publicUrl: value.publicUrl,
      model: value.model,
      notify: value.notifyOnFallback,
      timeoutSeconds: value.timeoutSeconds,
    }
  } catch {
    error.value = '运行设置读取失败，请检查接口状态。'
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  busy.value = true
  message.value = '保存中…'
  try {
    const result = await saveSettings({
      webhook: form.value.webhook,
      apiKey: form.value.apiKey,
      publicUrl: form.value.publicUrl,
      model: form.value.model,
      notify: form.value.notify,
      timeoutSeconds: form.value.timeoutSeconds,
    })
    message.value = result.message
    if (result.ok) {
      await load()
      emit('changed')
    }
  } catch {
    message.value = '保存失败，请稍后重试。'
  } finally {
    busy.value = false
  }
}

async function doTestWebhook(): Promise<void> {
  busy.value = true
  message.value = '推送测试中…'
  try {
    message.value = (await testWebhook()).message
  } finally {
    busy.value = false
  }
}

async function doRebuild(): Promise<void> {
  busy.value = true
  message.value = '重建中…'
  try {
    message.value = (await rebuildKnowledgeIndex()).message
    await load()
    emit('changed')
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="mon-panel mon-panel-settings wb-monitor-panel">
    <div class="stats-strip glass">
      <div><strong>{{ stats?.online ?? 0 }}</strong><span>已上线知识</span></div>
      <div><strong>{{ stats?.review ?? 0 }}</strong><span>待复核</span></div>
      <div><strong>{{ stats?.errors ?? 0 }}</strong><span>模型异常</span></div>
      <div><strong>{{ stats?.pending ?? 0 }}</strong><span>待回复工单</span></div>
      <div><strong>{{ stats?.matchRate ?? 0 }}%</strong><span>近 30 天命中率</span></div>
      <div><strong>{{ stats?.total ?? 0 }}</strong><span>近 30 天提问</span></div>
    </div>

    <div v-if="error" class="settings-error" role="alert">{{ error }}</div>

    <div class="settings-grid">
      <section class="panel glass settings-form">
        <div class="panel-head">
          <div>
            <div class="panel-title">运行设置</div>
            <div class="panel-sub">runtime settings</div>
          </div>
          <span class="status-chip"><i></i>{{ settings?.modelActive ? '已配置 · 运行中' : '模型未启用' }}</span>
        </div>

        <div v-if="loading" class="empty-state">正在读取运行设置…</div>
        <div v-else class="settings-fields">
          <div class="settings-row">
            <label>企业微信 webhook</label>
            <div class="settings-input">
              <input
                v-model="form.webhook"
                :placeholder="webhookPlaceholder"
              />
            </div>
            <span :class="settings?.webhookConfigured ? 'rt-ok' : 'rt-warn'">{{ settings?.webhookConfigured ? '已配置' : '未配置' }}</span>
          </div>

          <div class="settings-row">
            <label>大模型 API Key</label>
            <div class="settings-input">
              <input v-model="form.apiKey" type="password" :placeholder="apiKeyPlaceholder" />
            </div>
            <span :class="settings?.apiKeyConfigured ? 'rt-ok' : 'rt-warn'">{{ settings?.apiKeyConfigured ? '已配置' : '未配置' }}</span>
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
              <select v-model="form.notify">
                <option :value="true">推送给项目组</option>
                <option :value="false">不推送</option>
              </select>
            </div>
            <span></span>
          </div>

          <div class="settings-row">
            <label>模型超时</label>
            <div class="settings-input"><input v-model.number="form.timeoutSeconds" type="number" min="3" max="120" /></div>
            <span class="rt-ok">秒</span>
          </div>

          <div class="settings-row">
            <label>回调密钥</label>
            <div class="settings-input"><input :value="settings?.callbackText || ''" disabled /></div>
            <span :class="settings?.callbackConfigured ? 'rt-ok' : 'rt-warn'">
              {{ settings?.callbackConfigured ? '已配置' : '未配置' }}
            </span>
          </div>
        </div>

        <div class="form-actions">
          <button type="button" class="primary-btn" :disabled="busy || loading" @click="save">保存设置</button>
          <button type="button" class="ghost-btn" :disabled="busy || loading" @click="doTestWebhook">测试 webhook</button>
          <button type="button" class="ghost-btn" :disabled="busy || loading" @click="doRebuild">重建索引</button>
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
            <span class="status-chip"><i></i>{{ stats?.errors ? '需关注' : '正常' }}</span>
          </div>
          <div class="runtime-list">
            <div class="runtime-row"><span>已上线知识</span><span>{{ stats?.online ?? 0 }} 条</span></div>
            <div class="runtime-row"><span>待复核</span><span>{{ stats?.review ?? 0 }} 条</span></div>
            <div class="runtime-row"><span>近 30 天命中率</span><span>{{ stats?.matchRate ?? 0 }}%</span></div>
            <div class="runtime-row"><span>上次重建</span><span>{{ settings?.lastRebuild || '—' }}</span></div>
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

<style scoped>
.mon-panel.wb-monitor-panel {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.stats-strip {
  flex: 0 0 68px;
  min-height: 68px;
}

.settings-error {
  padding: 7px 11px;
  border-radius: 9px;
  border: 1px solid rgba(251, 113, 133, 0.18);
  background: rgba(251, 113, 133, 0.05);
  color: rgba(251, 179, 190, 0.78);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.settings-form {
  overflow: hidden;
}

.settings-fields {
  overflow-y: auto;
  padding-right: 3px;
}

.settings-input input,
.settings-input select {
  color-scheme: dark;
}

.settings-input input:disabled {
  color: rgba(var(--ink-rgb), 0.32);
}

.form-note {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 1120px) {
  .settings-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }

  .stats-strip {
    flex: 0 0 auto;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    row-gap: 12px;
    padding: 12px 0;
  }

  .settings-side {
    min-height: 360px;
  }
}
</style>
