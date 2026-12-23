<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import WbIcon from '../WbIcon.vue'
import FormProgress from './FormProgress.vue'
import { aiProfileLabel, chatWithTask, clearTaskChat, getModels } from '@/api/formFill'
import type { FormChatMessage, FormModels, FormParams } from '@/api/formFillTypes'

const props = withDefaults(
  defineProps<{
    taskId?: string
    taskName?: string
    chat?: FormChatMessage[]
    missing?: string[]
    templateName?: string
    itemCount?: number
  }>(),
  {
    taskId: '',
    taskName: '',
    chat: () => [],
    missing: () => [],
    templateName: '',
    itemCount: 0,
  },
)

const emit = defineEmits<{
  params: [FormParams]
  changed: []
  'open-resources': []
  'open-tools': []
}>()

const models = ref<FormModels | null>(null)
const messages = ref<FormChatMessage[]>([])
const input = ref('')
const includeContext = ref(true)
const sending = ref(false)
const status = ref('')
const logEl = ref<HTMLElement | null>(null)
const textareaEl = ref<HTMLTextAreaElement | null>(null)

const modelLabel = computed(() => aiProfileLabel(models.value))
const modelMeta = computed(() => {
  const profile = models.value?.active_profile
  if (!profile) return '未配置'
  if (profile.is_local) return '本地接口'
  return profile.has_key ? 'Key 已保存' : '未配置 Key'
})
const canSend = computed(() => Boolean(props.taskId) && !sending.value && input.value.trim().length > 0)

function clock(): string {
  const date = new Date()
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

async function loadModels(): Promise<void> {
  try {
    models.value = await getModels()
  } catch {
    models.value = null
  }
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  if (logEl.value) logEl.value.scrollTop = logEl.value.scrollHeight
}

async function sendText(text: string): Promise<void> {
  const content = text.trim()
  if (!content) return
  if (!props.taskId) {
    status.value = '先新建或选择一个对话'
    return
  }
  messages.value.push({ role: 'user', text: content, time: clock() })
  input.value = ''
  sending.value = true
  status.value = '正在请求模型…'
  await scrollToBottom()
  try {
    const result = await chatWithTask(props.taskId, content, includeContext.value)
    messages.value.push({
      role: 'assistant',
      text: result.reply,
      time: clock(),
      model: result.model,
      profile: result.profile,
    })
    if (result.params && Object.keys(result.params).length) emit('params', result.params)
    status.value = ''
  } catch (error) {
    messages.value.push({ role: 'error', text: (error as Error).message, time: clock() })
    status.value = '请求失败'
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}

function send(): void {
  void sendText(input.value)
}

function quickAnalyze(): void {
  void sendText('请分析当前任务：资料识别是否正常、缺什么信息、有哪些风险点，并给出下一步建议。')
}

function quickMissing(): void {
  const missing = props.missing.length ? props.missing.join('、') : '当前没有缺项'
  void sendText(
    `请根据以下缺项，起草一段发给学校老师的缺项通知，语气简洁、可直接复制到群里。` +
      `当前模板：${props.templateName || '未确定'}；已识别 ${props.itemCount} 项；缺项：${missing}。`,
  )
}

async function clearChat(): Promise<void> {
  if (!props.taskId) return
  try {
    await clearTaskChat(props.taskId)
    messages.value = []
    status.value = '本对话聊天已清空'
    emit('changed')
  } catch (error) {
    status.value = (error as Error).message
  }
}

function focusParamsTemplate(): void {
  input.value =
    '请提取以下项目参数：\n项目代码：\n日期（YYYY-MM-DD）：\n管理部门：\n使用部门：\n管理人：\n使用人：公用\n存放地点：\n单位：'
  textareaEl.value?.focus()
}

async function refreshModels(): Promise<void> {
  await loadModels()
}

watch(
  () => props.chat,
  (chat) => {
    messages.value = (chat || []).map((message) => ({ ...message }))
    void scrollToBottom()
  },
  { immediate: true, deep: true },
)

watch(messages, () => {
  void scrollToBottom()
})

onMounted(loadModels)

defineExpose({ focusParamsTemplate, refreshModels })
</script>

<template>
  <aside class="panel glass form-assistant" aria-label="AI 助手">
    <div class="form-card-head assistant-head">
      <div class="form-step assistant-step"><WbIcon name="spark" :size="12" /></div>
      <div class="form-card-copy">
        <div class="panel-title">AI 助手 · 模型</div>
        <div class="panel-sub">assistant</div>
      </div>
      <span class="status-chip"><i></i>{{ modelMeta }}</span>
    </div>

    <div class="assistant-current">
      <div class="assistant-task">
        <span>当前对话</span>
        <strong>{{ taskName || '未选择' }}</strong>
      </div>
      <div class="assistant-model">{{ modelLabel }}</div>
    </div>

    <div class="assistant-btn-row">
      <button type="button" class="tool-btn" @click="emit('open-resources')">模型设置</button>
      <button type="button" class="tool-btn" @click="emit('open-resources')">通用设置</button>
    </div>

    <div class="assistant-btn-row wrap">
      <button type="button" class="tool-btn" :disabled="!taskId || sending" @click="quickAnalyze">分析当前任务</button>
      <button type="button" class="tool-btn" :disabled="!taskId || sending" @click="quickMissing">起草缺项通知</button>
      <button type="button" class="tool-btn" :disabled="!taskId || !messages.length || sending" @click="clearChat">
        清空聊天
      </button>
    </div>

    <label class="assistant-context">
      <input v-model="includeContext" type="checkbox" />
      附带当前任务上下文
    </label>

    <div ref="logEl" class="assistant-log">
      <div v-for="(message, index) in messages" :key="index" class="assistant-msg" :class="message.role">
        <div class="assistant-bubble">{{ message.text }}</div>
        <div class="assistant-meta">
          <span>{{ message.time || '' }}</span>
          <span v-if="message.model">{{ message.model }}</span>
        </div>
      </div>
      <div v-if="!messages.length" class="assistant-empty">
        <span class="empty-dot" aria-hidden="true"></span>
        <span>暂无聊天记录。可以问字段怎么填，或让助手分析缺项。</span>
      </div>
    </div>

    <div class="assistant-input">
      <textarea
        ref="textareaEl"
        v-model="input"
        rows="3"
        :disabled="!taskId || sending"
        placeholder="输入问题，或直接告诉它需要补的项目参数…"
        aria-label="给 AI 助手发消息"
        @keydown.ctrl.enter.prevent="send"
      ></textarea>
      <div class="assistant-send-row">
        <button type="button" class="primary-btn" :disabled="!canSend" @click="send">
          {{ sending ? '发送中…' : '发送' }}
        </button>
        <FormProgress :active="sending" label="模型生成中" />
        <span class="form-hint">{{ status || (taskId ? 'Ctrl + Enter 发送' : '先新建或选择对话') }}</span>
      </div>
    </div>

    <button type="button" class="assistant-tools" @click="emit('open-tools')">
      <WbIcon name="tools" :size="12" />
      <span>PDF / 图片工具</span>
      <em>转换 · 识别 →</em>
    </button>
  </aside>
</template>
