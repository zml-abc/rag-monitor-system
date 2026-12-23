<script setup lang="ts">
import { computed, ref } from 'vue'
import WbIcon from '../WbIcon.vue'
import { FORM_FILL_MODE, imageOcr, pdfOcr, pdfToImages, toolDownloadUrl } from '@/api/formFill'
import FormProgress from './FormProgress.vue'

const pdfFile = ref<File | null>(null)
const pdfInput = ref<HTMLInputElement | null>(null)
const pages = ref('')
const dpi = ref(150)
const converting = ref(false)
const recognizingPdf = ref(false)
const pdfMessage = ref('')
const pdfDownload = ref('')
const pdfPercent = ref<number | null>(null)
const pdfStage = ref('')

const images = ref<File[]>([])
const imageInput = ref<HTMLInputElement | null>(null)
const recognizingImages = ref(false)
const imageMessage = ref('')
const imagePercent = ref<number | null>(null)
const imageStage = ref('')

const ocrText = ref('')
const notice = ref('')

const pdfName = computed(() => pdfFile.value?.name || '把 PDF 拖到这里')
const imageLabel = computed(() => {
  if (!images.value.length) return '把图片拖到这里（可多选）'
  if (images.value.length === 1) return images.value[0].name
  return `已选择 ${images.value.length} 张图片`
})
const hasOcrText = computed(() => Boolean(ocrText.value.trim()))

function formatSize(size: number): string {
  if (size >= 1024 * 1024) return `${(size / 1024 / 1024).toFixed(1)} MB`
  return `${Math.max(1, Math.round(size / 1024))} KB`
}

function showNotice(text: string): void {
  notice.value = text
  window.setTimeout(() => {
    if (notice.value === text) notice.value = ''
  }, 3000)
}

function openPdf(): void {
  pdfInput.value?.click()
}

function pickPdf(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) setPdf(file)
}

function setPdf(file: File): void {
  if (!file.name.toLowerCase().endsWith('.pdf')) {
    pdfMessage.value = '请选择 PDF 文件'
    return
  }
  pdfFile.value = file
  pdfMessage.value = ''
  pdfDownload.value = ''
}

function onPdfDrop(event: DragEvent): void {
  const file = event.dataTransfer?.files?.[0]
  if (file) setPdf(file)
}

function openImages(): void {
  imageInput.value?.click()
}

function pickImages(event: Event): void {
  const input = event.target as HTMLInputElement
  const selected = Array.from(input.files || [])
  input.value = ''
  if (selected.length) setImages(selected)
}

function setImages(selected: File[]): void {
  const valid = selected.filter((file) =>
    ['.png', '.jpg', '.jpeg', '.bmp', '.webp', '.tif', '.tiff'].some((ext) => file.name.toLowerCase().endsWith(ext)),
  )
  if (!valid.length) {
    imageMessage.value = '请选择 png / jpg / bmp / webp / tif 图片'
    return
  }
  images.value = valid
  imageMessage.value = valid.length < selected.length ? `已忽略 ${selected.length - valid.length} 个非图片文件` : ''
}

function onImageDrop(event: DragEvent): void {
  const selected = Array.from(event.dataTransfer?.files || [])
  if (selected.length) setImages(selected)
}

async function convertPdf(): Promise<void> {
  if (!pdfFile.value) {
    pdfMessage.value = '请先选择 PDF 文件'
    return
  }
  converting.value = true
  pdfMessage.value = '正在转换 PDF 页面…'
  pdfDownload.value = ''
  try {
    const result = await pdfToImages(pdfFile.value, dpi.value, pages.value)
    pdfDownload.value = toolDownloadUrl(result.download)
    pdfMessage.value = FORM_FILL_MODE === 'mock'
      ? `演示模式：模拟转换 ${result.count || 0} 页（${dpi.value}dpi），不会写真实 zip。`
      : `已转换 ${result.count || 0} 页，共 ${result.total_pages || 0} 页。`
  } catch (error) {
    pdfMessage.value = (error as Error).message
  } finally {
    converting.value = false
  }
}

async function recognizePdf(): Promise<void> {
  if (!pdfFile.value) {
    pdfMessage.value = '请先选择 PDF 文件'
    return
  }
  recognizingPdf.value = true
  pdfPercent.value = 0
  pdfStage.value = ''
  pdfMessage.value = '正在识别 PDF 文字（文字层优先，扫描页才调用模型）…'
  try {
    const result = await pdfOcr(pdfFile.value, dpi.value, pages.value, (percent, stage) => {
      pdfPercent.value = percent
      pdfStage.value = stage
    })
    ocrText.value = result.text || '未识别到文字'
    if (FORM_FILL_MODE === 'mock') {
      pdfMessage.value = '演示识别完成（未调用真实模型）'
    } else {
      const total = result.count ?? 0
      const sources = result.sources
      let note = 'PDF 识别完成'
      if (typeof result.recognized === 'number' && total > 0) {
        note = `已识别 ${result.recognized}/${total} 页`
        if (sources) note += `（文字层 ${sources.text_layer ?? 0} · 模型 ${sources.model ?? 0}）`
        if (result.failed) {
          const pages = (result.failed_pages || []).map((page) => `第 ${page} 页`).join('、')
          note += `；${pages || '部分页'}识别失败，可重试`
        }
      }
      pdfMessage.value = note
    }
  } catch (error) {
    pdfMessage.value = (error as Error).message
  } finally {
    recognizingPdf.value = false
    pdfPercent.value = null
  }
}

async function recognizeImages(): Promise<void> {
  if (!images.value.length) {
    imageMessage.value = '请先选择图片'
    return
  }
  recognizingImages.value = true
  imagePercent.value = 0
  imageStage.value = ''
  imageMessage.value = '正在识别图片文字…'
  try {
    const result = await imageOcr(images.value, (percent, stage) => {
      imagePercent.value = percent
      imageStage.value = stage
    })
    ocrText.value = result.text || '未识别到文字'
    imageMessage.value = FORM_FILL_MODE === 'mock' ? '演示识别完成（未调用真实模型）' : `已识别 ${images.value.length} 张图片`
  } catch (error) {
    imageMessage.value = (error as Error).message
  } finally {
    recognizingImages.value = false
    imagePercent.value = null
  }
}

async function copyOcr(): Promise<void> {
  if (!hasOcrText.value) return
  try {
    await navigator.clipboard.writeText(ocrText.value)
  } catch {
    const area = document.createElement('textarea')
    area.value = ocrText.value
    document.body.appendChild(area)
    area.select()
    try {
      document.execCommand('copy')
    } catch {
      // 忽略浏览器剪贴板限制
    }
    area.remove()
  }
  showNotice('识别文字已复制')
}

function downloadOcr(): void {
  if (!hasOcrText.value) return
  const date = new Date()
  const stamp = `${date.getFullYear()}${String(date.getMonth() + 1).padStart(2, '0')}${String(date.getDate()).padStart(2, '0')}`
  const blob = new Blob([ocrText.value], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = `识别文字_${stamp}.txt`
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 3000)
}
</script>

<template>
  <div class="form-tools">
    <div class="form-tools-grid">
      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="file" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">PDF 工具</div>
            <div class="panel-sub">pdf → images · pdf text</div>
          </div>
          <span class="ftag" :class="FORM_FILL_MODE === 'mock' ? 'warn' : 'ok'">
            <i></i>{{ FORM_FILL_MODE === 'mock' ? '演示' : '模型识别' }}
          </span>
        </div>

        <div class="form-drop compact" role="button" tabindex="0" @click="openPdf" @keydown.enter.prevent="openPdf" @dragover.prevent @drop.prevent="onPdfDrop">
          <div class="form-drop-icon"><WbIcon name="file" :size="16" /></div>
          <div class="form-drop-copy">
            <div class="form-drop-title">{{ pdfName }}</div>
            <div class="form-drop-hint">{{ pdfFile ? formatSize(pdfFile.size) : '支持扫描件 / 电子发票 PDF，单次一个文件' }}</div>
          </div>
          <span class="form-drop-action">选择 PDF</span>
        </div>
        <input ref="pdfInput" class="form-file-input" type="file" accept=".pdf" @change="pickPdf" />

        <div class="form-fields form-fields-2">
          <label class="form-field">
            <span>页码</span>
            <input v-model="pages" type="text" placeholder="留空=全部，如 1-3,5" />
          </label>
          <label class="form-field">
            <span>清晰度</span>
            <select v-model.number="dpi" class="form-select">
              <option :value="100">100 dpi</option>
              <option :value="150">150 dpi</option>
              <option :value="200">200 dpi</option>
              <option :value="300">300 dpi</option>
            </select>
          </label>
        </div>

        <div class="form-action-row">
          <button type="button" class="primary-btn" :disabled="converting" @click="convertPdf">
            {{ converting ? '转换中…' : '转成 PNG 压缩包' }}
          </button>
          <FormProgress :active="converting" label="转换中" />
          <button type="button" class="tool-btn" :disabled="recognizingPdf" @click="recognizePdf">
            {{ recognizingPdf ? '识别中…' : '识别 PDF 文字' }}
          </button>
          <FormProgress :active="recognizingPdf" label="已识别" :percent="pdfPercent" :stage="pdfStage" />
          <a v-if="pdfDownload" class="form-hint-link" :href="pdfDownload" target="_blank" rel="noreferrer">下载 zip</a>
        </div>
        <div class="form-hint">{{ pdfMessage || '转换与识别都依赖 backend-python 的 PDF 工具接口；页码范围 72–300dpi。' }}</div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step"><WbIcon name="image" :size="12" /></div>
          <div class="form-card-copy">
            <div class="panel-title">图片识别文字</div>
            <div class="panel-sub">image ocr · vision model</div>
          </div>
        </div>

        <div class="form-drop compact" role="button" tabindex="0" @click="openImages" @keydown.enter.prevent="openImages" @dragover.prevent @drop.prevent="onImageDrop">
          <div class="form-drop-icon"><WbIcon name="image" :size="16" /></div>
          <div class="form-drop-copy">
            <div class="form-drop-title">{{ imageLabel }}</div>
            <div class="form-drop-hint">
              {{ images.length ? images.map((file) => file.name).slice(0, 2).join('、') + (images.length > 2 ? ' 等' : '') : 'png / jpg / bmp / webp / tif，可多选' }}
            </div>
          </div>
          <span class="form-drop-action">选择图片</span>
        </div>
        <input ref="imageInput" class="form-file-input" type="file" accept=".png,.jpg,.jpeg,.bmp,.webp,.tif,.tiff" multiple @change="pickImages" />

        <div class="form-action-row">
          <button type="button" class="primary-btn" :disabled="recognizingImages" @click="recognizeImages">
            {{ recognizingImages ? '识别中…' : '识别图片文字' }}
          </button>
          <FormProgress :active="recognizingImages" label="已识别" :percent="imagePercent" :stage="imageStage" />
          <span class="form-hint">{{ imageMessage || '逐张上传并调用视觉模型；结果会写入下方文本框。' }}</span>
        </div>

        <div class="form-tool-note">
          <WbIcon name="spark" :size="11" />
          <span>识别结果仅供核对，金额、日期与资产分类仍需人工确认。</span>
        </div>
      </section>
    </div>

    <section class="panel glass form-card form-ocr-card">
      <div class="form-card-head">
        <div class="form-step"><WbIcon name="copy" :size="12" /></div>
        <div class="form-card-copy">
          <div class="panel-title">识别文字</div>
          <div class="panel-sub">ocr result · copy / export</div>
        </div>
        <span class="ftag muted">{{ hasOcrText ? `${ocrText.length} 字` : '等待识别' }}</span>
      </div>

      <textarea v-model="ocrText" class="form-ocr-text" placeholder="识别结果会显示在这里…" aria-label="识别文字结果"></textarea>

      <div class="form-action-row">
        <button type="button" class="tool-btn" :disabled="!hasOcrText" @click="copyOcr">
          <WbIcon name="copy" :size="10" />一键复制
        </button>
        <button type="button" class="tool-btn" :disabled="!hasOcrText" @click="downloadOcr">
          <WbIcon name="download" :size="10" />导出 TXT
        </button>
        <span class="form-hint">识别结果只保存在当前页面；关闭或刷新后清空。</span>
      </div>
    </section>

    <div v-if="notice" class="form-toast" role="status">{{ notice }}</div>
  </div>
</template>
