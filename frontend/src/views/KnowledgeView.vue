<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import http from '@/api/http'
import type { FaqItem } from '@/types'

const rows = ref<FaqItem[]>([])
const total = ref(0)
const page = ref(0)
const pageSize = 8
const pages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const categories = ref<Array<[string, number]>>([])
const category = ref('')
const status = ref('')
const keyword = ref('')
const loading = ref(false)
const countSub = ref('')

const modalOpen = ref(false)
const modalTitle = ref('新增知识条目')
const modalMsg = ref('')
const editingId = ref<number | null>(null)
const form = ref({
  question: '',
  aliasesText: '',
  answer: '',
  category: '',
  scope: '未明确',
  confidence: 'high',
  status: 'active',
  source_ref: '',
  review_after: '',
  conflict_note: '',
})

function isStale(date: string) {
  return Boolean(date && date <= new Date().toISOString().slice(0, 10))
}

async function loadCategories() {
  const { data } = await http.get<Array<[string, number]>>('/categories')
  categories.value = data || []
}

async function loadFaq(targetPage = page.value) {
  loading.value = true
  try {
    const { data } = await http.get('/faq', {
      params: {
        limit: pageSize,
        offset: Math.max(0, targetPage) * pageSize,
        status: status.value || undefined,
        category: category.value || undefined,
        q: keyword.value || undefined,
      },
    })
    total.value = Number(data.total || 0)
    const nextPages = Math.max(1, Math.ceil(total.value / pageSize))
    page.value = Math.min(Math.max(0, targetPage), nextPages - 1)
    rows.value = data.items || []
    if (!rows.value.length && total.value > 0 && targetPage > 0) {
      await loadFaq(page.value - 1)
      return
    }
  } finally {
    loading.value = false
  }
  const stats = (await http.get('/stats')).data
  countSub.value = `${stats.faq?.active ?? 0} online · ${stats.faq?.needs_review ?? 0} to review`
}

function chooseCategory(value: string) {
  category.value = value
  loadFaq(0)
}

function search() {
  loadFaq(0)
}

function openCreate() {
  editingId.value = null
  modalTitle.value = '新增知识条目'
  modalMsg.value = ''
  form.value = {
    question: '',
    aliasesText: '',
    answer: '',
    category: '',
    scope: '未明确',
    confidence: 'high',
    status: 'active',
    source_ref: '',
    review_after: '',
    conflict_note: '',
  }
  modalOpen.value = true
}

function openEdit(row: FaqItem) {
  editingId.value = row.id
  modalTitle.value = `编辑知识条目 #${row.id}`
  modalMsg.value = ''
  form.value = {
    question: row.question,
    aliasesText: (row.aliases || []).join('\n'),
    answer: row.answer,
    category: row.category,
    scope: row.scope || '未明确',
    confidence: row.confidence || 'high',
    status: row.status,
    source_ref: row.source_ref || '',
    review_after: row.review_after || '',
    conflict_note: row.conflict_note || '',
  }
  modalOpen.value = true
}

async function save() {
  if (!form.value.question.trim() || !form.value.answer.trim()) {
    modalMsg.value = '问题和答案不能为空'
    return
  }
  const body = {
    question: form.value.question.trim(),
    answer: form.value.answer.trim(),
    similar_questions: form.value.aliasesText.split('\n').map((line) => line.trim()).filter(Boolean),
    category: form.value.category.trim() || '通用',
    scope: form.value.scope || '未明确',
    confidence: form.value.confidence,
    status: form.value.status,
    source_ref: form.value.source_ref.trim(),
    review_after: form.value.review_after,
    conflict_note: form.value.conflict_note.trim(),
  }
  try {
    if (editingId.value) await http.put(`/faq/${editingId.value}`, body)
    else await http.post('/faq', body)
    modalOpen.value = false
    await loadCategories()
    await loadFaq(editingId.value ? page.value : 0)
  } catch (e: any) {
    modalMsg.value = e?.response?.data?.error || e?.message || '保存失败'
  }
}

async function remove(row: FaqItem) {
  if (!window.confirm(`确认删除这条知识？\n${row.question}`)) return
  await http.delete(`/faq/${row.id}`)
  await loadCategories()
  await loadFaq(page.value)
}

async function exportData(format: 'csv' | 'json') {
  const response = await http.get('/faq/export', { params: { format }, responseType: 'blob' })
  const disposition = String(response.headers['content-disposition'] || '')
  const match = disposition.match(/filename="?([^";]+)"?/)
  const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '')
  const filename = match?.[1] || `faq-export-${stamp}.${format}`
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1500)
}

onMounted(async () => {
  await loadCategories()
  await loadFaq(0)
})
</script>

<template>
  <div class="mon-panel mon-panel-knowledge">
    <section class="panel glass knowledge-panel">
      <div class="knowledge-toolbar">
        <div class="k-title">
          <div class="panel-title">知识条目</div>
          <div class="panel-sub">{{ countSub || 'knowledge' }}</div>
        </div>
        <label class="k-search">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"><circle cx="10.8" cy="10.8" r="6.3"/><path d="m16 16 4.4 4.4"/></svg>
          <input v-model="keyword" placeholder="搜索问题或答案" @keydown.enter="search" />
        </label>
        <div class="k-categories">
          <button type="button" class="filter-pill" :class="{ active: !category }" @click="chooseCategory('')">全部</button>
          <button
            v-for="[name] in categories"
            :key="name"
            type="button"
            class="filter-pill"
            :class="{ active: category === name }"
            @click="chooseCategory(name)"
          >
            {{ name }}
          </button>
        </div>
        <select v-model="status" class="k-status-select" @change="loadFaq(0)">
          <option value="">全部状态</option>
          <option value="active">上线</option>
          <option value="needs_review">待复核</option>
        </select>
        <div class="k-actions">
          <button type="button" class="tool-btn" @click="exportData('csv')">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3.5v11"/><path d="m7.5 10 4.5 4.5 4.5-4.5"/><path d="M4.5 18.5h15"/></svg>
            <span>一键导出（Excel）</span>
          </button>
          <button type="button" class="tool-btn" @click="exportData('json')">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h14v15H5z"/><path d="M9 8h6M9 12h6M9 16h3"/></svg>
            <span>JSON 备份</span>
          </button>
          <button type="button" class="primary-btn small" @click="openCreate">＋ 新增知识</button>
        </div>
      </div>

      <div class="k-table">
        <div class="k-head">
          <span>状态</span><span>问题</span><span>回答</span><span>分类</span><span>置信度</span><span>复核</span><span>操作</span>
        </div>
        <div v-if="loading" class="empty-state">加载中…</div>
        <template v-else>
          <div v-for="row in rows" :key="row.id" class="k-row">
            <span class="k-status"><i></i>{{ row.status === 'active' ? '上线' : '待复核' }}</span>
            <span class="k-q" :title="row.question">
              {{ row.question }}
              <span v-if="row.aliases?.length" class="hint" style="display:block;color:rgba(255,255,255,.26);font-size:7px">
                {{ row.aliases.slice(0, 2).join(' / ') }}
              </span>
            </span>
            <span class="k-a" :title="row.answer">{{ row.answer }}</span>
            <span class="k-cat">{{ row.category || '通用' }}</span>
            <span class="k-conf" :class="row.confidence">{{ row.confidence }}</span>
            <span class="k-date" :style="isStale(row.review_after) ? 'color:rgba(230,214,178,.78)' : ''">{{ row.review_after || '—' }}</span>
            <span class="k-actions">
              <button type="button" @click="openEdit(row)">编辑</button> ·
              <button type="button" class="danger" @click="remove(row)">删除</button>
            </span>
          </div>
          <div v-if="!rows.length" class="empty-state">没有符合条件的知识条目。</div>
        </template>
      </div>

      <div class="panel-foot">
        <span>共 {{ total }} 条 · 第 {{ page + 1 }} / {{ pages }} 页</span>
        <span>
          <button type="button" class="link" :disabled="page <= 0" style="background:none;border:0;cursor:pointer" @click="loadFaq(page - 1)">上一页</button>
          <span class="mono">{{ page + 1 }} / {{ pages }}</span>
          <button type="button" class="link" :disabled="page >= pages - 1" style="background:none;border:0;cursor:pointer" @click="loadFaq(page + 1)">下一页</button>
        </span>
      </div>
    </section>

    <div v-if="modalOpen" class="modal-mask on" @click.self="modalOpen = false">
      <div class="modal-card">
        <div class="modal-head">
          <div>
            <h3>{{ modalTitle }}</h3>
            <p>QUESTION ENTRY</p>
          </div>
          <button type="button" class="modal-close" @click="modalOpen = false">×</button>
        </div>
        <div class="modal-grid">
          <div class="modal-field full"><label>标准问题</label><input v-model="form.question" /></div>
          <div class="modal-field full"><label>相似问法（每行一个）</label><textarea v-model="form.aliasesText"></textarea></div>
          <div class="modal-field full"><label>标准回答</label><textarea v-model="form.answer"></textarea></div>
          <div class="modal-field"><label>分类</label><input v-model="form.category" /></div>
          <div class="modal-field"><label>适用范围</label><input v-model="form.scope" /></div>
          <div class="modal-field">
            <label>置信度</label>
            <select v-model="form.confidence">
              <option value="high">high</option><option value="medium">medium</option><option value="low">low</option>
            </select>
          </div>
          <div class="modal-field">
            <label>状态</label>
            <select v-model="form.status"><option value="active">上线</option><option value="needs_review">待复核</option></select>
          </div>
          <div class="modal-field"><label>依据 / 出处</label><input v-model="form.source_ref" /></div>
          <div class="modal-field"><label>下次复核日期</label><input v-model="form.review_after" type="date" /></div>
          <div class="modal-field full"><label>冲突 / 备注</label><input v-model="form.conflict_note" /></div>
        </div>
        <div class="modal-actions">
          <span class="modal-msg bad">{{ modalMsg }}</span>
          <button type="button" class="ghost-btn" @click="modalOpen = false">取消</button>
          <button type="button" class="primary-btn" @click="save">保存</button>
        </div>
      </div>
    </div>
  </div>
</template>