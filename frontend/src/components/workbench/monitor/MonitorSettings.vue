<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getSettingsBundle, rebuildKnowledgeIndex, saveSettings } from '@/api/aiReply'
import type { RuntimeSettings, SettingsStats } from '@/api/aiReplyTypes'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const emit = defineEmits<{ changed: [] }>()

const bundle = ref<{ settings: RuntimeSettings; stats: SettingsStats } | null>(null)
const form = ref({
  apiKey: '',
  publicUrl: '',
  model: '',
  timeoutSeconds: 15,
  aibotEnabled: false,
  aibotBotId: '',
  aibotSecret: '',
  aibotChatIds: '',
  aibotWsUrl: '',
})
const loading = ref(true)
const busy = ref(false)
const message = ref('')
const error = ref('')

const settings = computed(() => bundle.value?.settings)
const aibotBotIdPlaceholder = computed(() => {
  const value = settings.value
  if (value?.aibotBotIdHint) return `已配置（${value.aibotBotIdHint}），留空保持不变`
  return '请输入企业微信智能机器人的 Bot ID'
})
const aibotSecretPlaceholder = computed(() =>
  settings.value?.aibotHasSecret ? '已配置（出于安全不回显），留空保持不变' : '请输入智能机器人长连接 Secret',
)
const apiKeyPlaceholder = computed(() =>
  settings.value?.apiKeyConfigured ? '已配置（出于安全不回显），留空保持不变' : '未配置，请输入大模型 API Key',
)

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    bundle.value = await getSettingsBundle()
    const value = bundle.value.settings
    form.value = {
      apiKey: '',
      publicUrl: value.publicUrl,
      model: value.model,
      timeoutSeconds: value.timeoutSeconds,
      aibotEnabled: value.aibotEnabled,
      aibotBotId: '',
      aibotSecret: '',
      aibotChatIds: (value.aibotChatIds || []).join(', '),
      aibotWsUrl: value.aibotWsUrl || 'wss://openws.work.weixin.qq.com',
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
    const current = settings.value
    const aibotChanged = Boolean(current) && (
      form.value.aibotEnabled !== current?.aibotEnabled
      || form.value.aibotBotId.trim() !== ''
      || form.value.aibotSecret.trim() !== ''
      || form.value.aibotChatIds.trim() !== (current?.aibotChatIds || []).join(', ')
      || form.value.aibotWsUrl.trim() !== (current?.aibotWsUrl || '')
    )
    const result = await saveSettings({
      apiKey: form.value.apiKey,
      publicUrl: form.value.publicUrl,
      model: form.value.model,
      timeoutSeconds: form.value.timeoutSeconds,
      ...(aibotChanged ? {
        aibotEnabled: form.value.aibotEnabled,
        aibotBotId: form.value.aibotBotId,
        aibotSecret: form.value.aibotSecret,
        aibotChatIds: form.value.aibotChatIds,
        aibotWsUrl: form.value.aibotWsUrl,
      } : {}),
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
  <div class="mon-panel mon-panel-settings wb-monitor-panel" :class="{ 'is-embedded': props.embedded }">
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
          <div class="aibot-head">智能机器人 · 企业微信 API 模式 / 长连接</div>

          <div class="settings-row">
            <label>启用智能机器人</label>
            <div class="settings-input">
              <select v-model="form.aibotEnabled">
                <option :value="true">启用</option>
                <option :value="false">停用</option>
              </select>
            </div>
            <span :class="settings?.aibotConfigured ? 'rt-ok' : 'rt-warn'">{{ settings?.aibotConfigured ? '已配置' : '未配置' }}</span>
          </div>

          <div class="settings-row">
            <label>机器人 Bot ID</label>
            <div class="settings-input">
              <input v-model="form.aibotBotId" :placeholder="aibotBotIdPlaceholder" autocomplete="off" />
            </div>
            <span :class="settings?.aibotBotIdHint ? 'rt-ok' : 'rt-warn'">{{ settings?.aibotBotIdHint ? '已配置' : '必填' }}</span>
          </div>

          <div class="settings-row">
            <label>机器人 Secret</label>
            <div class="settings-input">
              <input
                v-model="form.aibotSecret"
                type="password"
                :placeholder="aibotSecretPlaceholder"
                autocomplete="new-password"
              />
            </div>
            <span :class="settings?.aibotHasSecret ? 'rt-ok' : 'rt-warn'">{{ settings?.aibotHasSecret ? '已配置' : '必填' }}</span>
          </div>

          <div class="settings-row">
            <label>群白名单</label>
            <div class="settings-input">
              <input v-model="form.aibotChatIds" placeholder="留空=不限群；多个群 ID 用逗号分隔" />
            </div>
            <span></span>
          </div>

          <div class="settings-row">
            <label>长连接地址</label>
            <div class="settings-input">
              <input v-model="form.aibotWsUrl" placeholder="wss://openws.work.weixin.qq.com" />
            </div>
            <span></span>
          </div>

          <div class="aibot-help">
            在企业微信管理后台 → 应用管理 → 智能机器人，把接收消息方式设为「API 模式 / 长连接」，填好 Bot ID、Secret 后把「启用智能机器人」设为启用并保存。群机器人 webhook 只用于答不上来时的项目组提醒，不在群里 @机器人 提问的链路里。
          </div>

          <div class="settings-row">
            <label>大模型 API Key</label>
            <div class="settings-input">
              <input v-model="form.apiKey" type="password" :placeholder="apiKeyPlaceholder" />
            </div>
            <span :class="settings?.apiKeyConfigured ? 'rt-ok' : 'rt-warn'">{{ settings?.apiKeyConfigured ? '已配置' : '未配置' }}</span>
          </div>

          <div class="settings-row">
            <label>模型</label>
            <div class="settings-input"><input v-model="form.model" placeholder="deepseek-chat" /></div>
            <span></span>
          </div>

          <div class="settings-row">
            <label>模型超时</label>
            <div class="settings-input"><input v-model.number="form.timeoutSeconds" type="number" min="3" max="120" /></div>
            <span class="rt-ok">秒</span>
          </div>
        </div>

        <div class="form-actions">
          <button type="button" class="primary-btn" :disabled="busy || loading" @click="save">保存设置</button>
          <button type="button" class="ghost-btn" :disabled="busy || loading" @click="doRebuild">重建索引</button>
          <span class="form-note">{{ message }}</span>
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
  gap: 16px;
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

.aibot-head {
  padding: 2px 0 6px;
  color: rgba(var(--aqua-rgb), 0.72);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.03em;
}

.aibot-help {
  margin: 1px 0 7px;
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(var(--warm-rgb), 0.05);
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px));
  line-height: 1.55;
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

.is-embedded {
  min-width: 0;
  overflow: hidden;
  padding: 14px 14px 12px;
  border-radius: 22px;
  border: 1px solid rgba(var(--ink-rgb), 0.08);
  background: rgba(var(--ink-rgb), 0.02);
}

.is-embedded .settings-grid {
  grid-template-columns: 1fr;
  overflow-y: auto;
}

.is-embedded .settings-form {
  padding: 14px 12px;
}

.is-embedded .panel-head {
  flex-wrap: wrap;
  gap: 8px;
}

.is-embedded .panel-title,
.is-embedded .panel-sub,
.is-embedded .status-chip {
  white-space: nowrap;
}

.is-embedded .settings-row {
  grid-template-columns: 1fr;
  gap: 6px;
}

@media (max-width: 1120px) {
  .settings-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }
}
</style>
