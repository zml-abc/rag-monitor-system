<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { checkCapture, listCategories, saveCapture } from '@/api/aiReply'
import type { CaptureCheck, CaptureInput, CapturePreview } from '@/api/aiReplyTypes'

const props = withDefaults(defineProps<{ seed?: string }>(), { seed: '' })
const emit = defineEmits<{ 'open-knowledge': []; changed: [] }>()

const questionsText = ref('')
const answer = ref('')
const scope = ref('')
const validUntil = ref('')
const category = ref('')
const sourceRef = ref('')
const categories = ref<Array<[string, number]>>([])
const check = ref<CaptureCheck | null>(null)
const message = ref('预览和入库前都会先做查重、冲突检查。')
const busy = ref(false)
const savedId = ref<number | null>(null)

const questions = computed(() =>
  questionsText.value
    .split(/[\n；;]+/)
    .map((value) => value.trim())
    .filter(Boolean),
)

const livePreview = computed<CapturePreview>(() => ({
  question: questions.value[0] || '填写左侧后点「预览」',
  answer: answer.value.trim() || '这里会显示规范化后的标准问题和回答。',
  category: category.value.trim() || '未分类',
  scope: scope.value || '未明确',
  validUntil: validUntil.value || '未填写',
  status: 'needs_review',
}))

const preview = computed(() => check.value?.preview ?? livePreview.value)
const similar = computed(() => check.value?.similar ?? [])
const checks = computed(() => check.value?.checks ?? [
  { ok: false, text: '相似知识 0 条', tail: '待检查' },
  { ok: false, text: '问答冲突 0 条', tail: '待检查' },
  { ok: Boolean(questions.value.length && answer.value.trim()), text: '必填项完整', tail: answer.value.trim() ? '通过' : '待填写' },
])

const input = computed<CaptureInput>(() => ({
  questions: questions.value,
  answer: answer.value,
  scope: scope.value,
  validUntil: validUntil.value,
  category: category.value,
  sourceRef: sourceRef.value,
}))

function applySeed(value: string): void {
  if (!value) return
  questionsText.value = value
  message.value = '已带入一条未命中问题，补充标准回答后即可入库。'
}

async function loadCategories(): Promise<void> {
  categories.value = await listCategories()
}

async function doPreview(): Promise<void> {
  if (!questions.value.length || !answer.value.trim()) {
    message.value = '请先填写「客户可能怎么问」和「标准回答」。'
    return
  }
  busy.value = true
  savedId.value = null
  try {
    check.value = await checkCapture(input.value)
    message.value = check.value.similar.length
      ? `发现 ${check.value.similar.length} 条相似知识，确认后可继续入库。`
      : '查重完成：没有重复问题，可以入库。'
  } catch {
    message.value = '预览失败，请检查接口状态。'
  } finally {
    busy.value = false
  }
}

async function submit(): Promise<void> {
  if (!questions.value.length || !answer.value.trim()) {
    message.value = '请先填写「客户可能怎么问」和「标准回答」。'
    return
  }
  busy.value = true
  savedId.value = null
  try {
    if (!check.value) check.value = await checkCapture(input.value)
    const result = await saveCapture(input.value)
    message.value = result.message
    if (result.ok) {
      savedId.value = result.id ?? null
      emit('changed')
    }
  } catch {
    message.value = '入库失败，请检查接口状态。'
  } finally {
    busy.value = false
  }
}

watch(
  () => props.seed,
  (value) => applySeed(value),
  { immediate: true },
)

watch([questionsText, answer, scope, validUntil, category, sourceRef], () => {
  if (check.value) check.value = null
  savedId.value = null
})

onMounted(loadCategories)
</script>

<template>
  <div class="mon-panel mon-panel-capture wb-monitor-panel">
    <div class="capture-grid">
      <section class="panel glass capture-form">
        <div class="panel-head">
          <div>
            <div class="panel-title">知识补充</div>
            <div class="panel-sub">structured capture</div>
          </div>
          <span class="chip plain"><i></i>入库后进入待复核</span>
        </div>

        <div class="capture-fields">
          <div class="field">
            <div class="field-head"><span class="field-num">01</span><span class="field-label">客户可能怎么问 *</span></div>
            <textarea
              v-model="questionsText"
              placeholder="低于1000的需要入固定资产吗？；1000块以下要不要入固"
            ></textarea>
            <div class="field-hint">一行一个问法，或用分号隔开；同一件事的多种说法都放进来。</div>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">02</span><span class="field-label">标准回答 *</span></div>
            <textarea
              v-model="answer"
              placeholder="单价不到1000元的建议不入固；固投项目开办费除外。"
            ></textarea>
            <div class="field-hint">直接复制项目组原话，口语一点没关系。</div>
          </div>

          <div class="field-row">
            <div class="field">
              <div class="field-head"><span class="field-num">03</span><span class="field-label">适用范围</span></div>
              <select v-model="scope">
                <option value="">不明确就留空，默认按「未明确」处理</option>
                <option value="全部">全部</option>
                <option value="本地学校">本地学校</option>
                <option value="新开办幼儿园">新开办幼儿园</option>
                <option value="未明确">未明确</option>
              </select>
            </div>
            <div class="field">
              <div class="field-head"><span class="field-num">04</span><span class="field-label">有效期</span></div>
              <input v-model="validUntil" type="date" />
            </div>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">05</span><span class="field-label">分类</span></div>
            <input v-model="category" list="ai-reply-categories" placeholder="例如：入库 / 入固标准 / 折旧" />
            <datalist id="ai-reply-categories">
              <option v-for="[name] in categories" :key="name" :value="name" />
            </datalist>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">06</span><span class="field-label">依据 / 出处</span></div>
            <input v-model="sourceRef" placeholder="谁、什么时候、在哪个群答复的" />
            <div class="field-hint">谁、什么时候、在哪个群答复的；不填也能入库。</div>
          </div>
        </div>

        <div class="form-actions">
          <button type="button" class="ghost-btn" :disabled="busy" @click="doPreview">预览</button>
          <button type="button" class="primary-btn" :disabled="busy" @click="submit">预览并入库</button>
          <span class="form-note">{{ message }}</span>
          <button v-if="savedId" type="button" class="link bare-link form-link" @click="emit('open-knowledge')">
            查看知识条目 →
          </button>
        </div>
      </section>

      <div class="side-stack capture-side">
        <section class="panel glass preview-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">入库预览</div>
              <div class="panel-sub">preview</div>
            </div>
            <span class="status-chip warm-status"><i></i>待复核</span>
          </div>
          <div class="preview-q">{{ preview.question }}</div>
          <div class="preview-a">{{ preview.answer }}</div>
          <div class="preview-meta">
            分类：{{ preview.category }} · 范围：{{ preview.scope }} · 有效期：{{ preview.validUntil }}
          </div>
        </section>

        <section class="panel glass similar-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">相似知识</div>
              <div class="panel-sub">similar entries</div>
            </div>
            <span class="spec-note">{{ similar.length }} 条</span>
          </div>
          <div class="similar-list">
            <div v-for="row in similar" :key="row.id" class="similar-row">
              <span class="sim-q">{{ row.question }}</span>
              <span class="k-conf" :class="row.confidence">{{ row.kind }}</span>
              <span class="sim-action">查看</span>
            </div>
            <div v-if="!similar.length" class="empty-state">
              {{ check ? '没有发现相似条目。' : '点击「预览」后运行查重。' }}
            </div>
          </div>
          <div class="panel-foot">
            <span>建议合并或保留差异</span>
            <span>SIMILAR</span>
          </div>
        </section>

        <section class="panel glass check-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">冲突检查</div>
              <div class="panel-sub">checks</div>
            </div>
            <span class="spec-note">AUTO</span>
          </div>
          <div class="check-list">
            <div v-for="(item, index) in checks" :key="index" class="check-row">
              <i :class="{ ok: item.ok }"></i>
              <span>{{ item.text }}</span>
              <span class="tail">{{ item.tail }}</span>
            </div>
          </div>
          <div class="panel-foot">
            <span>相似条目不阻塞入库</span>
            <span>1 / 1</span>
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
}

.capture-grid {
  flex: 1;
  min-height: 0;
}

.capture-form {
  overflow: hidden;
}

.capture-fields {
  overflow-y: auto;
  padding-right: 2px;
}

.bare-link,
.form-link {
  font-family: var(--font-ui);
  cursor: pointer;
}

.bare-link {
  padding: 0;
  border: 0;
  background: none;
}

.form-link {
  margin-left: auto;
  color: rgba(var(--warm-rgb), 0.7);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.warm-status {
  color: rgba(var(--warm-rgb), 0.7);
}

.warm-status i {
  background: rgba(var(--warm-rgb), 0.7);
  box-shadow: 0 0 8px rgba(var(--warm-rgb), 0.4);
}

.preview-card,
.similar-card,
.check-card {
  min-height: 0;
}

/* 视口较矮时，右栏三张卡片总高度会超过面板。让右栏自己滚动，
   并给「相似知识」保底高度，避免它被 flex 压扁后把空状态文字截断。 */
.capture-side {
  overflow-y: auto;
  overscroll-behavior: contain;
  padding-right: 4px;
  scrollbar-width: thin;
  scrollbar-color: rgba(var(--ink-rgb), 0.2) transparent;
}

.capture-side::-webkit-scrollbar {
  width: 4px;
}

.capture-side::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.18);
}

.capture-side::-webkit-scrollbar-track {
  background: transparent;
}

.similar-card {
  flex: 1 0 auto;
  min-height: 180px;
}

.similar-list {
  overflow-y: auto;
}

@media (max-width: 1120px) {
  .capture-grid {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }

  .capture-side {
    min-height: 460px;
    overflow-y: visible;
    padding-right: 0;
  }
}
</style>
