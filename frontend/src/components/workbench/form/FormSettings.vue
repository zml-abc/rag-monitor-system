<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import WbIcon from '../WbIcon.vue'
import {
  FORM_FILL_BASE,
  FORM_FILL_MODE,
  activateModel,
  addModel,
  getAppSettings,
  getModels,
  listTemplates,
  saveAppSettings,
  saveModel,
  testModel,
  uploadTemplate,
} from '@/api/formFill'
import type { FormAppSettings, FormModels, FormTemplateInfo } from '@/api/formFillTypes'
import FormProgress from './FormProgress.vue'
import FormToast from './FormToast.vue'
import { useFormToast } from './formFeedback'

const templates = ref<FormTemplateInfo[]>([])
const models = ref<FormModels | null>(null)
const settings = ref<FormAppSettings>({ previewRows: 200 })
const loading = ref(true)
const selectedTemplateId = ref('')
const templateFile = ref<File | null>(null)
const templateInput = ref<HTMLInputElement | null>(null)
const uploadingTemplate = ref(false)
const templateMessage = ref('')
const templateSelect = ref<HTMLSelectElement | null>(null)
const templateSelectInvalid = ref(false)
let invalidTimer: number | undefined
const templatePercent = ref<number | null>(null)
const templateStage = ref('')
const { toastText, toastKind, show: showToast } = useFormToast()

const selectedProfileId = ref('')
const modelForm = reactive({
  name: '',
  base_url: '',
  model: '',
  api_key: '',
  allow_cloud: false,
  parse_fallback: false,
})
const modelMessage = ref('')
const savingModel = ref(false)
const testingModel = ref(false)
const newModelName = ref('')
const addingModel = ref(false)

const previewRows = ref(200)
const settingsMessage = ref('')
const savingSettings = ref(false)

const availableCount = computed(() => templates.value.filter((template) => template.available).length)
const missingCount = computed(() => templates.value.filter((template) => !template.available).length)
const activeProfile = computed(() => models.value?.active_profile || null)

function statusClass(available: boolean): string {
  return available ? 'ok' : 'err'
}

function statusText(available: boolean): string {
  return available ? '可读取' : '需补充'
}

function selectProfile(id: string): void {
  selectedProfileId.value = id
  const profile = models.value?.profiles.find((item) => item.id === id)
  if (!profile) return
  modelForm.name = profile.name
  modelForm.base_url = profile.base_url
  modelForm.model = profile.model
  modelForm.api_key = ''
  modelForm.allow_cloud = profile.allow_cloud
  modelForm.parse_fallback = profile.parse_fallback
  modelMessage.value = profile.is_local ? '本地接口不需要 API Key。' : profile.has_key ? '已保存 Key；留空表示不修改。' : '云端模型需要填写 API Key。'
}

function onProfileChange(event: Event): void {
  selectProfile((event.target as HTMLSelectElement).value)
}

function applyModels(next: FormModels): void {
  models.value = next
  const target = next.active_profile?.id || next.active || next.profiles[0]?.id || ''
  selectedProfileId.value = target
  selectProfile(target)
}

async function loadAll(): Promise<void> {
  loading.value = true
  try {
    const [templateList, modelConfig, appSettings] = await Promise.all([
      listTemplates().catch(() => []),
      getModels().catch(() => null),
      getAppSettings().catch(() => ({ previewRows: 200 })),
    ])
    templates.value = templateList
    if (modelConfig) applyModels(modelConfig)
    settings.value = appSettings
    previewRows.value = Number(appSettings.previewRows) || 200
  } finally {
    loading.value = false
  }
}

function pickTemplateFile(event: Event): void {
  const input = event.target as HTMLInputElement
  templateFile.value = input.files?.[0] || null
}

function openTemplateFile(): void {
  templateInput.value?.click()
}

async function uploadTemplateNow(): Promise<void> {
  if (!selectedTemplateId.value) {
    templateMessage.value = '请选择要替换的模板'
    showToast('请先选择要替换的模板', 'warn')
    flagTemplateSelect()
    return
  }
  if (!templateFile.value) {
    templateMessage.value = '请选择 xlsx 模板文件'
    showToast('请先选择要替换的 xlsx 模板文件', 'warn')
    return
  }
  uploadingTemplate.value = true
  templatePercent.value = 0
  templateStage.value = ''
  templateMessage.value = '正在上传并校验模板…'
  try {
    await uploadTemplate(selectedTemplateId.value, templateFile.value, (percent, stage) => {
      templatePercent.value = percent
      templateStage.value = stage
    })
    templates.value = await listTemplates()
    templateMessage.value = '模板已替换并立即生效'
    templateFile.value = null
    if (templateInput.value) templateInput.value.value = ''
  } catch (error) {
    templateMessage.value = (error as Error).message
  } finally {
    uploadingTemplate.value = false
    templatePercent.value = null
  }
}

function flagTemplateSelect(): void {
  templateSelectInvalid.value = true
  templateSelect.value?.focus()
  if (invalidTimer) window.clearTimeout(invalidTimer)
  invalidTimer = window.setTimeout(() => {
    templateSelectInvalid.value = false
    invalidTimer = undefined
  }, 1600)
}

async function saveModelNow(): Promise<void> {
  if (!selectedProfileId.value) return
  savingModel.value = true
  modelMessage.value = '正在保存…'
  try {
    const next = await saveModel({
      id: selectedProfileId.value,
      name: modelForm.name,
      base_url: modelForm.base_url,
      model: modelForm.model,
      api_key: modelForm.api_key || undefined,
      allow_cloud: modelForm.allow_cloud,
      parse_fallback: modelForm.parse_fallback,
    })
    applyModels(next)
    modelMessage.value = '模型方案已保存并设为当前'
  } catch (error) {
    modelMessage.value = (error as Error).message
  } finally {
    savingModel.value = false
  }
}

async function activateModelNow(): Promise<void> {
  if (!selectedProfileId.value) return
  try {
    const next = await activateModel(selectedProfileId.value)
    applyModels(next)
    modelMessage.value = '已切换当前模型方案'
  } catch (error) {
    modelMessage.value = (error as Error).message
  }
}

async function testModelNow(): Promise<void> {
  if (!selectedProfileId.value) return
  testingModel.value = true
  modelMessage.value = '正在测试连接…'
  try {
    const result = await testModel(selectedProfileId.value)
    modelMessage.value = result.ok
      ? `连接正常${result.model ? ` · ${result.model}` : ''}${result.latency_ms ? ` · ${result.latency_ms}ms` : ''}`
      : `连接失败：${result.error || '未知原因'}`
  } catch (error) {
    modelMessage.value = (error as Error).message
  } finally {
    testingModel.value = false
  }
}

async function addModelNow(): Promise<void> {
  const name = newModelName.value.trim()
  if (!name) {
    modelMessage.value = '请填写模型名称'
    return
  }
  addingModel.value = true
  try {
    const next = await addModel(name)
    applyModels(next)
    newModelName.value = ''
    modelMessage.value = '已新增模型方案，请填写 Base URL、模型名和 Key'
  } catch (error) {
    modelMessage.value = (error as Error).message
  } finally {
    addingModel.value = false
  }
}

async function saveSettingsNow(): Promise<void> {
  savingSettings.value = true
  settingsMessage.value = '正在保存…'
  try {
    settings.value = await saveAppSettings({
      ...settings.value,
      previewRows: Math.max(50, Math.min(2000, Number(previewRows.value) || 200)),
    })
    previewRows.value = Number(settings.value.previewRows) || 200
    settingsMessage.value = '通用设置已保存，下次预览生效'
  } catch (error) {
    settingsMessage.value = (error as Error).message
  } finally {
    savingSettings.value = false
  }
}

onMounted(loadAll)
</script>

<template>
  <div class="form-settings">
    <div class="form-settings-col">
      <section class="panel glass form-card form-template-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="grid" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">资产信息卡模板</div>
            <div class="panel-sub">templates · registry</div>
          </div>
          <span class="ftag ok"><i></i>{{ availableCount }} 可读取</span>
          <span class="ftag warn"><i></i>{{ missingCount }} 需补充</span>
        </div>

        <div v-if="loading" class="form-loading">正在读取模板与模型配置…</div>

        <div v-else class="ftable-wrap form-template-table">
          <table class="ftable">
            <thead>
              <tr>
                <th>模板</th>
                <th>状态</th>
                <th class="num">列 / 必填</th>
                <th>路由提示</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="template in templates" :key="template.id">
                <td class="strong" :title="template.file || template.display">{{ template.display }}</td>
                <td>
                  <span class="ftag" :class="statusClass(template.available)">
                    <i></i>{{ statusText(template.available) }}
                  </span>
                </td>
                <td class="num mono">{{ template.columns }} / {{ template.required }}</td>
                <td class="mono">{{ template.route || '-' }}</td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="panel-foot">
        <span>模板文件名、工作表名与分类路由由 backend-python 读取；缺失模板可上传替换。</span>
          <span>{{ templates.length }} / 17</span>
        </div>
      </section>

      <section class="panel glass form-card form-template-upload">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="upload" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">补充 / 替换模板</div>
            <div class="panel-sub">upload template · xlsx</div>
          </div>
        </div>

        <div class="form-fields form-fields-2">
          <label class="form-field">
            <span>要替换的模板</span>
            <select
              ref="templateSelect"
              v-model="selectedTemplateId"
              class="form-select"
              :class="{ 'is-invalid': templateSelectInvalid }"
            >
              <option value="" disabled>请选择要替换的模板</option>
              <option v-for="template in templates" :key="template.id" :value="template.id">
                {{ template.display }}{{ template.available ? '' : '（需补充）' }}
              </option>
            </select>
          </label>
          <label class="form-field">
            <span>模板文件（xlsx）</span>
            <div class="form-file-pick" @click="openTemplateFile">
              <span>{{ templateFile ? templateFile.name : '选择 xlsx 模板' }}</span>
              <WbIcon name="file" :size="12" />
            </div>
            <input ref="templateInput" class="form-file-input" type="file" accept=".xlsx" @change="pickTemplateFile" />
          </label>
        </div>

        <div class="form-action-row">
          <button type="button" class="primary-btn" :disabled="uploadingTemplate" @click="uploadTemplateNow">
            {{ uploadingTemplate ? '上传中…' : '上传并替换' }}
          </button>
          <FormProgress
            :active="uploadingTemplate"
            label="上传"
            :percent="templatePercent"
            :stage="templateStage"
          />
          <span class="form-hint">{{ templateMessage || '文件工作表名需与原模板一致；校验通过后立即生效。' }}</span>
        </div>
      </section>
    </div>

    <div class="form-settings-col">
      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="spark" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">模型方案</div>
            <div class="panel-sub">model · openai compatible</div>
          </div>
          <span v-if="activeProfile" class="ftag ok"><i></i>{{ activeProfile.name }}</span>
        </div>

        <div class="form-fields form-fields-2">
          <label class="form-field">
            <span>模型方案</span>
            <select :value="selectedProfileId" class="form-select" @change="onProfileChange">
              <option v-for="profile in models?.profiles || []" :key="profile.id" :value="profile.id">
                {{ profile.name }}{{ profile.id === models?.active ? '（当前）' : '' }}
              </option>
            </select>
          </label>
          <label class="form-field">
            <span>显示名称</span>
            <input v-model="modelForm.name" type="text" placeholder="例如：DeepSeek" />
          </label>
          <label class="form-field">
            <span>Base URL</span>
            <input v-model="modelForm.base_url" type="text" placeholder="https://api.deepseek.com" />
          </label>
          <label class="form-field">
            <span>模型名</span>
            <input v-model="modelForm.model" type="text" placeholder="deepseek-chat" />
          </label>
          <label class="form-field form-field-full">
            <span>API Key</span>
            <input v-model="modelForm.api_key" type="password" placeholder="留空表示保持已保存的 Key" autocomplete="new-password" />
          </label>
        </div>

        <div class="form-checks">
          <label class="form-check">
            <input v-model="modelForm.allow_cloud" type="checkbox" />
            允许把当前任务内容发送到该模型（云端）
          </label>
          <label class="form-check">
            <input v-model="modelForm.parse_fallback" type="checkbox" />
            规则解析失败时走模型兜底
          </label>
        </div>

        <div class="form-action-row">
          <button type="button" class="primary-btn" :disabled="savingModel" @click="saveModelNow">
            {{ savingModel ? '保存中…' : '保存' }}
          </button>
          <button type="button" class="tool-btn" :disabled="testingModel" @click="testModelNow">
            {{ testingModel ? '测试中…' : '测试连接' }}
          </button>
          <button type="button" class="tool-btn" :disabled="!selectedProfileId" @click="activateModelNow">设为当前</button>
          <FormProgress :active="savingModel" label="保存中" />
          <FormProgress :active="testingModel" label="测试连接中" />
          <span class="form-hint">{{ modelMessage || 'API Key 只保存在本机，不回传页面。' }}</span>
        </div>

        <div class="form-inline-add">
          <input v-model="newModelName" type="text" placeholder="新增模型方案名称" />
          <button type="button" class="tool-btn" :disabled="addingModel" @click="addModelNow">
            <WbIcon name="plus" :size="10" />
            新增
          </button>
          <FormProgress :active="addingModel" label="新增中" />
        </div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="text" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">通用设置</div>
            <div class="panel-sub">general · preview</div>
          </div>
        </div>

        <div class="form-fields form-fields-2">
          <label class="form-field">
            <span>信息卡预览每组最多显示</span>
            <input v-model.number="previewRows" type="number" min="50" max="2000" step="50" />
          </label>
        </div>
        <div class="form-action-row">
          <button type="button" class="primary-btn" :disabled="savingSettings" @click="saveSettingsNow">
            {{ savingSettings ? '保存中…' : '保存设置' }}
          </button>
          <FormProgress :active="savingSettings" label="保存中" />
          <span class="form-hint">{{ settingsMessage || '预览只生成表格，不写 Excel 文件。' }}</span>
        </div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="monitor" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">接口连接</div>
            <div class="panel-sub">api · base url</div>
          </div>
          <span class="ftag" :class="FORM_FILL_MODE === 'mock' ? 'warn' : 'ok'">
            <i></i>{{ FORM_FILL_MODE === 'mock' ? '演示数据' : '实时接口' }}
          </span>
        </div>
        <div class="form-kv">
          <span>模式</span>
          <strong>{{ FORM_FILL_MODE === 'mock' ? 'mock（内置演示）' : 'live（backend-python）' }}</strong>
        </div>
        <div class="form-kv">
          <span>Base URL</span>
          <strong class="mono">{{ FORM_FILL_BASE }}</strong>
        </div>
        <p class="form-hint form-connection-note">
          开发环境由 Vite 把 <code>/form-api</code> 代理到 <code>http://127.0.0.1:8000</code>（FastAPI）；生产环境需要同源反向代理。
          若直连跨域地址，后端需要开启 CORS。接口清单见 <code>src/api/formFill.ts</code> 顶部与 README。
        </p>
      </section>
    </div>
    <FormToast :text="toastText" :kind="toastKind" />
  </div>
</template>
