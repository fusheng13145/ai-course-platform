<template>
  <section class="admin-ai-body">
    <div class="tabs page-tabs" role="tablist" aria-label="AI 供应商与知识库">
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'provider' }"
        role="tab"
        :aria-selected="activeTab === 'provider'"
        @click="activeTab = 'provider'"
      >
        AI 供应商
      </button>
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'assistant' }"
        role="tab"
        :aria-selected="activeTab === 'assistant'"
        data-testid="admin-assistant-tab"
        @click="activeTab = 'assistant'"
      >
        默认助教
      </button>
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'rag' }"
        role="tab"
        :aria-selected="activeTab === 'rag'"
        data-testid="admin-rag-tab"
        @click="activeTab = 'rag'"
      >
        RAG 知识库
      </button>
    </div>

    <template v-if="activeTab === 'provider'">
      <div v-if="loadError" class="callout" role="alert">
        <span>当前供应商</span>
        <p>{{ loadError }}</p>
        <button class="btn btn-sm" :disabled="loading" @click="load()">
          {{ loading ? '重试中…' : '重试' }}
        </button>
      </div>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>当前供应商</h2>
          </div>
          <div class="filter-row">
            <button class="btn btn-sm btn-ghost" :disabled="loading" @click="load()">
              {{ loading ? '刷新中…' : '刷新' }}
            </button>
          </div>
        </header>
        <div class="current-grid">
          <div class="current-item">
            <span class="current-label">配置供应商</span>
            <b class="current-value">{{ current.provider || '—' }}</b>
            <small class="cell-sub">{{ current.llmName || '' }}</small>
          </div>
          <div class="current-item">
            <span class="current-label">实际路由</span>
            <b class="current-value">{{ current.effectiveProvider || current.provider || '—' }}</b>
            <small class="cell-sub">{{ current.fallbackActive ? 'Ollama 兜底' : '主链路' }}</small>
          </div>
          <div class="current-item">
            <span class="current-label">主供应商</span>
            <span class="chip" :class="current.primaryConfigured ? 'chip-ok' : 'chip-warn'">
              {{ current.primaryConfigured ? '就绪' : '未就绪' }}
            </span>
            <small class="cell-sub">{{ current.configured ? '可调用' : '不可用' }}</small>
          </div>
          <div class="current-item">
            <span class="current-label">调用状态</span>
            <span class="chip" :class="current.configured ? 'chip-ok' : 'chip-warn'">
              {{ current.configured ? '可用' : '503' }}
            </span>
          </div>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>切换供应商</h2>
          </div>
        </header>
        <div class="provider-grid" role="group" aria-label="选择 LLM 供应商">
          <button
            v-for="option in PROVIDER_OPTIONS"
            :key="option.id"
            class="provider-btn"
            :class="{ active: current.provider === option.id }"
            :disabled="switching || loading"
            :aria-pressed="current.provider === option.id"
            @click="switchTo(option.id)"
          >
            <b>{{ option.label }}</b>
            <small>{{ option.desc }}</small>
          </button>
        </div>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h2>连通性探测</h2>
          </div>
          <div class="filter-row">
            <button
              class="btn btn-sm btn-primary"
              :disabled="testing || loading"
              @click="runTest()"
            >
              {{ testing ? '探测中…' : '发送测试补全' }}
            </button>
          </div>
        </header>
        <div
          v-if="testResult"
          class="test-result"
          :class="testResult.ok ? 'ok' : 'bad'"
          role="status"
        >
          <b>{{ testResult.ok ? '探测成功' : '探测失败' }}</b>
          <p>
            {{
              testResult.message || (testResult.ok ? '当前供应商返回了有效补全。' : '无详细信息。')
            }}
          </p>
          <small>供应商：{{ testResult.provider || current.provider || '—' }}</small>
        </div>
        <p v-else class="hint">未探测</p>
      </section>
    </template>

    <template v-else-if="activeTab === 'assistant'">
      <div v-if="assistantError" class="callout" role="alert">
        <span>默认助教</span>
        <p>{{ assistantError }}</p>
        <button class="btn btn-sm" :disabled="assistantLoading" @click="loadAssistant()">
          {{ assistantLoading ? '重试中…' : '重试' }}
        </button>
      </div>
      <section class="card assistant-admin-card">
        <header class="card-head">
          <div>
            <h2>默认助教</h2>
            <p class="assistant-admin-note">
              所有课程助手与通用助手共用这一份配置；头像固定为平台 Logo，避免课程间身份漂移。
            </p>
          </div>
          <div class="filter-row">
            <button
              class="btn btn-sm btn-ghost"
              :disabled="assistantLoading"
              @click="loadAssistant()"
            >
              {{ assistantLoading ? '刷新中…' : '刷新' }}
            </button>
          </div>
        </header>
        <AiAssistantForm
          v-model="assistantDraft"
          is-default
          :saving="assistantSaving"
          @submit="saveDefaultAssistant"
          @cancel="loadAssistant()"
        />
      </section>
    </template>

    <RagKnowledgePanel v-else />
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import RagKnowledgePanel from '../../knowledge/views/RagKnowledgePanel.vue'
import AiAssistantForm from '../../ai/components/AiAssistantForm.vue'
import {
  getAdminAiCurrent,
  getAdminDefaultAssistant,
  switchAiProvider,
  testAiProvider,
  updateAdminDefaultAssistant,
} from '@/features/admin/api/admin'
import type { AiAssistantPayload } from '@/features/ai/api/ai'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../design/composables/ui'

interface AdminAiCurrent {
  provider?: string | null
  llmName?: string | null
  configured?: boolean | null
  effectiveProvider?: string | null
  primaryConfigured?: boolean | null
  fallbackActive?: boolean | null
}

interface AdminAiTest {
  ok?: boolean | null
  provider?: string | null
  configured?: boolean | null
  message?: string | null
}

const PROVIDER_OPTIONS = [
  { id: 'deepseek', label: 'DeepSeek', desc: 'api.deepseek.com · deepseek-chat' },
  { id: 'openai', label: 'OpenAI', desc: 'api.openai.com · gpt-4o-mini' },
  { id: 'qwen', label: '通义千问', desc: 'dashscope · qwen-plus' },
  { id: 'ollama', label: 'Ollama', desc: '本地推理 · 无需 API Key' },
] as const

const { toast } = useUi()
const activeTab = ref<'provider' | 'assistant' | 'rag'>('provider')

const emptyAssistant = (): AiAssistantPayload => ({
  name: 'AI 助教',
  avatarUrl: null,
  persona: '耐心、严谨的课程学习助手',
  systemPrompt:
    '你是课程 AI 助教。回答必须准确、简洁，优先依据课程资料与知识图谱；资料不足时明确说明，不编造事实。',
  apiProvider: 'inherit',
  apiBaseUrl: null,
  apiModel: null,
  apiKey: null,
  temperature: 0.7,
  maxTokens: 2048,
  historyLimit: 20,
  isDefault: true,
  scope: 'DEFAULT',
  editable: true,
  apiKeyConfigured: false,
})

const assistantDraft = ref<AiAssistantPayload>(emptyAssistant())
const assistantLoading = ref(false)
const assistantSaving = ref(false)
const assistantError = ref('')

const current = ref<AdminAiCurrent>({})
const loading = ref(false)
const loadError = ref('')
const switching = ref(false)
const testing = ref(false)
const testResult = ref<AdminAiTest | null>(null)

function errMsg(error: unknown, fallback: string): string {
  const resp = (error as { response?: { data?: { message?: string } } })?.response
  return resp?.data?.message || fallback
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const data = unwrap<AdminAiCurrent>(await getAdminAiCurrent())
    if (!data || typeof data !== 'object') throw new Error('响应格式无效')
    current.value = data
  } catch (error) {
    loadError.value = errMsg(error, '当前供应商读取失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function switchTo(provider: string) {
  if (switching.value) return
  switching.value = true
  try {
    const data = unwrap<AdminAiCurrent>(await switchAiProvider(provider))
    if (data && typeof data === 'object') current.value = { ...current.value, ...data }
    testResult.value = null
    toast(`已切换到 ${data?.provider || provider}`, 'ok')
  } catch (error) {
    toast(errMsg(error, '切换失败，请稍后重试'), 'danger')
  } finally {
    switching.value = false
  }
}

async function runTest() {
  if (testing.value) return
  testing.value = true
  try {
    const data = unwrap<AdminAiTest>(await testAiProvider())
    if (!data || typeof data !== 'object') throw new Error('响应格式无效')
    testResult.value = data
  } catch (error) {
    testResult.value = { ok: false, message: errMsg(error, '探测请求失败，请稍后重试') }
  } finally {
    testing.value = false
  }
}

async function loadAssistant() {
  assistantLoading.value = true
  assistantError.value = ''
  try {
    const data = unwrap<AiAssistantPayload>(await getAdminDefaultAssistant())
    assistantDraft.value = data
      ? {
          ...emptyAssistant(),
          ...data,
          apiKey: null,
          clearApiKey: false,
          temperature: Number(data.temperature ?? 0.7),
          maxTokens: Number(data.maxTokens ?? 2048),
          historyLimit: Number(data.historyLimit ?? 20),
        }
      : emptyAssistant()
  } catch (error) {
    assistantError.value = errMsg(error, '默认助教读取失败，请稍后重试')
  } finally {
    assistantLoading.value = false
  }
}

async function saveDefaultAssistant() {
  if (assistantSaving.value) return
  assistantSaving.value = true
  try {
    await updateAdminDefaultAssistant({ ...assistantDraft.value })
    await loadAssistant()
    toast('默认助教配置已保存', 'ok')
  } catch (error) {
    toast(errMsg(error, '默认助教保存失败，请检查配置'), 'danger')
  } finally {
    assistantSaving.value = false
  }
}

onMounted(() => {
  void load()
  void loadAssistant()
})
</script>

<style scoped>
.admin-ai-body {
  display: grid;
  gap: 14px;
}
.assistant-admin-card {
  display: grid;
  gap: 12px;
}
.assistant-admin-note {
  margin: 4px 0 0;
  color: var(--ink-3);
  font-size: 11.5px;
  line-height: 1.6;
}
.caveat-card {
  display: grid;
  gap: 6px;
}
.current-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
  padding: 4px 0 8px;
}
.current-item {
  display: grid;
  grid-auto-rows: min-content;
  gap: 4px;
  min-width: 0;
}
.current-item > .chip {
  align-self: start;
  justify-self: start;
  width: auto;
}
.current-label {
  font-size: 12px;
  line-height: 20px;
  color: var(--ink-3);
}
.current-value {
  font-family: var(--font-mono);
  font-size: 20px;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
}
.provider-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 10px;
  padding: 4px 0 8px;
}
.provider-btn {
  display: grid;
  gap: 4px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: var(--r-md);
  background: var(--surface);
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.15s,
    box-shadow 0.15s;
}
.provider-btn small {
  color: var(--ink-3);
  font-size: 12px;
}
.provider-btn:hover:not(:disabled) {
  border-color: var(--accent);
}
.provider-btn.active {
  border-color: var(--accent);
  box-shadow: 0 0 0 1px var(--accent);
}
.test-result {
  display: grid;
  gap: 4px;
  padding: 12px 14px;
  border-radius: var(--r-md);
  border: 1px solid var(--line);
}
.test-result.ok {
  border-color: color-mix(in srgb, var(--ok, var(--ok)) 45%, var(--line));
}
.test-result.bad {
  border-color: color-mix(in srgb, var(--danger, var(--danger)) 45%, var(--line));
}
.test-result p {
  margin: 0;
  color: var(--ink-2);
}
.test-result small {
  color: var(--ink-3);
}
</style>
