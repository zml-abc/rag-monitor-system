<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import http from '@/api/http'

interface EntryPreview {
  question: string
  answer: string
  category: string
  scope: string
  valid_from: string
  source_ref: string
  status: string
  conclusion: string
  issues: string[]
  duplicates: Array<{ id: number; question: string }>
  similar_answers: Array<{ id: number; question: string; answer: string; answer_score: number }>
  conflicts: Array<{ id: number; question: string; answer: string }>
}

const question = ref('')
const answer = ref('')
const scope = ref('')
const valid = ref('')
const category = ref('')
const source = ref('')
const preview = ref<EntryPreview | null>(null)
const message = ref('预览和入库前都会先做查重、冲突检查。')
const busy = ref(false)
const categories = ref<Array<[string, number]>>([])

const similarRows = computed(() => {
  const entry = preview.value
  if (!entry) return []
  return [
    ...(entry.duplicates || []).map((row) => ({ ...row, kind: '重复', confidence: 'high' })),
    ...(entry.similar_answers || []).map((row) => ({ ...row, kind: '答案相近', confidence: 'medium' })),
    ...(entry.conflicts || []).map((row) => ({ ...row, kind: '可能冲突', confidence: 'low' })),
  ]
})

const checks = computed(() => {
  const entry = preview.value
  if (!entry) return []
  return [
    { ok: (entry.duplicates || []).length === 0, text: `重复问题 ${(entry.duplicates || []).length} 条` },
    { ok: (entry.conflicts || []).length === 0, text: `问答冲突 ${(entry.conflicts || []).length} 条` },
    { ok: Boolean(entry.question && entry.answer), text: '必填项完整' },
  ]
})

function buildText() {
  const lines: string[] = []
  if (question.value.trim()) lines.push('客户可能怎么问：' + question.value.trim())
  if (answer.value.trim()) lines.push('标准回答：' + answer.value.trim())
  if (scope.value) lines.push('适用范围：' + scope.value)
  if (valid.value) lines.push('有效期：' + valid.value)
  if (category.value.trim()) lines.push('分类：' + category.value.trim())
  if (source.value.trim()) lines.push('依据/出处：' + source.value.trim())
  return lines.join('\n')
}

async function loadCategories() {
  const { data } = await http.get<Array<[string, number]>>('/categories')
  categories.value = data || []
}

async function doPreview() {
  if (!question.value.trim() || !answer.value.trim()) {
    message.value = '请先填写「客户可能怎么问」和「标准回答」。'
    return
  }
  busy.value = true
  try {
    const { data } = await http.post<EntryPreview>('/entry/preview', { text: buildText() })
    preview.value = data
    message.value = data.issues?.length ? data.issues.join('；') : `结论：${data.conclusion || '可入库'}`
  } finally {
    busy.value = false
  }
}

async function save() {
  if (!question.value.trim() || !answer.value.trim()) {
    message.value = '请先填写「客户可能怎么问」和「标准回答」。'
    return
  }
  busy.value = true
  try {
    const { data } = await http.post('/entry', { text: buildText() })
    if (!data.ok) {
      preview.value = data.entry
      message.value = data.reason || '未入库'
      return
    }
    message.value = `已入库 #${data.id}，问题索引已刷新。`
    await loadCategories()
  } finally {
    busy.value = false
  }
}

onMounted(loadCategories)
</script>

<template>
  <div class="mon-panel mon-panel-capture">
    <div class="capture-grid">
      <section class="panel glass capture-form">
        <div class="panel-head">
          <div>
            <div class="panel-title">知识补充</div>
            <div class="panel-sub">structured capture</div>
          </div>
          <span class="chip plain"><i></i>入库前自动查重</span>
        </div>

        <div class="capture-fields">
          <div class="field">
            <div class="field-head"><span class="field-num">01</span><span class="field-label">客户可能怎么问 *</span></div>
            <textarea v-model="question" placeholder="低于1000的需要入固定资产吗？；1000块以下要不要入固"></textarea>
            <div class="field-hint">一行一个问法，或用分号隔开。</div>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">02</span><span class="field-label">标准回答 *</span></div>
            <textarea v-model="answer" placeholder="单价不到1000元的建议不入固；固投项目开办费除外。"></textarea>
            <div class="field-hint">直接复制项目组原话，口语一点没关系。</div>
          </div>

          <div class="field-row">
            <div class="field">
              <div class="field-head"><span class="field-num">03</span><span class="field-label">适用范围</span></div>
              <select v-model="scope">
                <option value="">不明确（默认未明确）</option>
                <option value="全部">全部</option>
                <option value="本地学校">本地学校</option>
                <option value="新开办幼儿园">新开办幼儿园</option>
                <option value="2026年资产专项整治填报">2026年资产专项整治填报</option>
                <option value="未明确">未明确</option>
              </select>
            </div>
            <div class="field">
              <div class="field-head"><span class="field-num">04</span><span class="field-label">有效期</span></div>
              <input v-model="valid" type="date" />
            </div>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">05</span><span class="field-label">分类</span></div>
            <input v-model="category" list="category-options" placeholder="例如：入库 / 入固标准 / 折旧" />
            <datalist id="category-options">
              <option v-for="[name] in categories" :key="name" :value="name" />
            </datalist>
          </div>

          <div class="field">
            <div class="field-head"><span class="field-num">06</span><span class="field-label">依据 / 出处</span></div>
            <input v-model="source" placeholder="谁、什么时候、在哪个群答复的" />
            <div class="field-hint">谁、什么时候、在哪个群答复的；不填也能入库。</div>
          </div>
        </div>

        <div class="form-actions">
          <button type="button" class="ghost-btn" :disabled="busy" @click="doPreview">预览</button>
          <button type="button" class="primary-btn" :disabled="busy" @click="save">预览并入库</button>
          <span class="form-note">{{ message }}</span>
        </div>
      </section>

      <div class="side-stack capture-side">
        <section class="panel glass preview-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">入库预览</div>
              <div class="panel-sub">preview</div>
            </div>
            <span class="status-chip"><i></i>{{ preview?.status === 'active' ? '可入库' : preview ? '需确认' : '等待填写' }}</span>
          </div>
          <div class="preview-q">{{ preview?.question || '填写左侧后点「预览」' }}</div>
          <div class="preview-a">{{ preview?.answer || '这里会显示规范化后的标准问题和回答。' }}</div>
          <div class="preview-meta">
            {{ preview ? `分类：${preview.category || '未分类'} · 范围：${preview.scope || '未明确'} · 有效期：${preview.valid_from || '未填写'}` : '—' }}
          </div>
        </section>

        <section class="panel glass similar-card">
          <div class="panel-head">
            <div>
              <div class="panel-title">相似知识</div>
              <div class="panel-sub">similar entries</div>
            </div>
            <span class="spec-note">{{ similarRows.length }} 条</span>
          </div>
          <div class="similar-list">
            <div v-for="(row, index) in similarRows.slice(0, 4)" :key="index" class="similar-row">
              <span class="sim-q">{{ row.question }}</span>
              <span class="k-conf" :class="row.confidence">{{ row.kind }}</span>
              <span class="sim-action">查看</span>
            </div>
            <div v-if="!similarRows.length" class="empty-state">没有相似条目。</div>
          </div>
          <div class="panel-foot"><span>建议合并或保留差异</span><span>SIMILAR</span></div>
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
            <div v-for="(check, index) in checks" :key="index" class="check-row">
              <i :class="check.ok ? 'ok' : ''"></i>
              <span>{{ check.text }}</span>
              <span class="tail">{{ check.ok ? '通过' : '需确认' }}</span>
            </div>
            <div v-if="!checks.length" class="empty-state">预览后运行查重和冲突检查。</div>
          </div>
          <div class="panel-foot"><span>相似条目不阻塞入库</span><span>1 / 1</span></div>
        </section>
      </div>
    </div>
  </div>
</template>