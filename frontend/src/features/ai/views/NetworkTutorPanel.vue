<template>
  <Modal
    :open="open"
    title="计算机网络 · 学科助手"
    width="860px"
    mobile-full
    @update:open="emit('update:open', $event)"
  >
    <div class="nt">
      <div class="nt-tabs" role="tablist" aria-label="学科助手功能">
        <button
          v-for="item in tabs"
          :key="item.id"
          type="button"
          role="tab"
          class="nt-tab"
          :class="{ 'is-active': tab === item.id }"
          :aria-selected="tab === item.id"
          @click="switchTab(item.id)"
        >
          {{ item.label }}
        </button>
      </div>

      <!-- 分层提示 -->
      <section v-if="tab === 'hint'" class="nt-pane">
        <label class="nt-field">
          <span>遇到的问题</span>
          <textarea
            v-model="hintQuestion"
            class="input"
            rows="3"
            maxlength="500"
            placeholder="例如：为什么 TCP 建立连接需要三次握手？"
          ></textarea>
        </label>
        <div class="nt-levels" role="group" aria-label="提示层级">
          <button
            v-for="lv in levels"
            :key="lv.value"
            type="button"
            class="nt-level"
            :class="{ 'is-active': hintLevel === lv.value }"
            @click="hintLevel = lv.value"
          >
            <strong>L{{ lv.value }} {{ lv.label }}</strong>
            <small>{{ lv.desc }}</small>
          </button>
        </div>
        <p v-if="!courseId" class="nt-note">
          未选择课程时按通用计算机网络知识回答；回到助教页选择课程后会自动带上课程资料依据。
        </p>
        <button
          type="button"
          class="btn btn-sm"
          :disabled="hintLoading || !hintQuestion.trim()"
          @click="requestHint"
        >
          {{ hintLoading ? '正在生成提示…' : '获取这一层提示' }}
        </button>
        <p v-if="hintError" class="nt-error">{{ hintError }}</p>
        <article v-if="hintResult" class="nt-result">
          <header>
            <strong>{{ hintResult.levelLabel }}</strong>
            <span>L{{ hintResult.level }}</span>
          </header>
          <p class="nt-text">{{ hintResult.hint }}</p>
          <ul v-if="hintResult.sources?.length" class="nt-sources">
            <li v-for="(source, idx) in hintResult.sources" :key="idx">
              {{ source.documentName || '课程资料' }}
            </li>
          </ul>
        </article>
      </section>

      <!-- 高频误解库 -->
      <section v-else-if="tab === 'misconception'" class="nt-pane">
        <form class="nt-search" @submit.prevent="loadMisconceptions">
          <input
            v-model="misconceptionQuery"
            class="input"
            maxlength="40"
            placeholder="搜索概念，如 子网 / TCP / DNS"
            aria-label="搜索高频误解"
          />
          <button type="submit" class="btn btn-sm">搜索</button>
          <button type="button" class="btn btn-ghost btn-sm" @click="resetMisconception">
            全部
          </button>
        </form>
        <p v-if="misconceptionLoading" class="nt-note">加载中…</p>
        <p v-else-if="!misconceptions.length" class="nt-note">没有匹配的误解条目。</p>
        <div v-else class="nt-list">
          <details v-for="item in misconceptions" :key="item.id" class="nt-item">
            <summary>
              <strong>{{ item.title }}</strong>
              <small>{{ item.concept }} · {{ item.knowledgePoint }}</small>
            </summary>
            <dl class="nt-dl">
              <dt>错误表现</dt>
              <dd>{{ item.symptom }}</dd>
              <dt>纠正要点</dt>
              <dd>{{ item.correction }}</dd>
              <dt>验证题</dt>
              <dd>{{ item.verificationQuestion }}</dd>
            </dl>
          </details>
        </div>
      </section>

      <!-- 计算题步骤练习 -->
      <section v-else-if="tab === 'calc'" class="nt-pane">
        <div class="nt-search">
          <select v-model="calcType" class="input" aria-label="计算题类型">
            <option value="SUBNET">子网划分</option>
            <option value="SLIDING_WINDOW">滑动窗口</option>
          </select>
          <button type="button" class="btn btn-sm" :disabled="calcLoading" @click="generateCalc">
            换一题
          </button>
        </div>
        <p v-if="calcLoading" class="nt-note">生成题目中…</p>
        <template v-else-if="calcProblem">
          <p class="nt-text">{{ calcProblem.question }}</p>
          <form class="nt-calc" @submit.prevent="submitCalc">
            <label v-for="step in calcProblem.steps" :key="step.key" class="nt-field">
              <span>{{ step.label }}（{{ step.points }} 分）</span>
              <input
                v-model="calcAnswers[step.key]"
                class="input"
                :disabled="Boolean(calcGrade)"
                :placeholder="placeholderFor(step.key)"
              />
            </label>
            <div class="nt-actions">
              <button
                type="submit"
                class="btn btn-sm"
                :disabled="
                  calcSubmitting || calcProblem.steps.some((s) => !calcAnswers[s.key]?.trim())
                "
              >
                {{ calcSubmitting ? '评分中…' : '提交评分' }}
              </button>
              <button
                v-if="calcGrade"
                type="button"
                class="btn btn-ghost btn-sm"
                @click="generateCalc"
              >
                再做一题
              </button>
            </div>
          </form>
          <p v-if="calcError" class="nt-error">{{ calcError }}</p>
          <article v-if="calcGrade" class="nt-result">
            <header>
              <strong
                >{{ calcGrade.passed ? '步骤掌握' : '需要订正' }} · {{ calcGrade.score }}/{{
                  calcGrade.maxScore
                }}</strong
              >
              <span>{{ calcGrade.errorCauses.length }} 个错因</span>
            </header>
            <p class="nt-text">{{ calcGrade.summary }}</p>
            <ul class="nt-steps">
              <li
                v-for="step in calcGrade.steps"
                :key="step.key"
                :class="{ 'is-wrong': !step.correct }"
              >
                <strong>{{ step.label }}</strong>
                <span>你的答案：{{ step.submitted || '未填' }}</span>
                <span v-if="!step.correct"
                  >参考答案：{{ step.expected }}（{{ errorLabel(step.errorCause) }}）</span
                >
              </li>
            </ul>
          </article>
        </template>
      </section>

      <!-- 协议排错案例 -->
      <section v-else class="nt-pane">
        <form class="nt-search" @submit.prevent="loadTroubleshooting">
          <input
            v-model="troubleQuery"
            class="input"
            maxlength="40"
            placeholder="搜索场景，如 DNS / VLAN / 握手"
            aria-label="搜索排错案例"
          />
          <button type="submit" class="btn btn-sm">搜索</button>
          <button type="button" class="btn btn-ghost btn-sm" @click="resetTrouble">全部</button>
        </form>
        <p v-if="troubleLoading" class="nt-note">加载中…</p>
        <p v-else-if="!troubles.length" class="nt-note">没有匹配的排错案例。</p>
        <div v-else class="nt-list">
          <details v-for="item in troubles" :key="item.id" class="nt-item">
            <summary>
              <strong>{{ item.title }}</strong>
              <small>{{ item.relatedConcepts.join(' / ') }}</small>
            </summary>
            <dl class="nt-dl">
              <dt>场景</dt>
              <dd>{{ item.scenario }}</dd>
              <dt>现象</dt>
              <dd>{{ item.symptom }}</dd>
              <dt>排查步骤</dt>
              <dd>
                <ol class="nt-ol">
                  <li v-for="(step, idx) in item.steps" :key="idx">
                    {{ step.action }} <em>预期：{{ step.expected }}</em>
                  </li>
                </ol>
              </dd>
              <dt>结论</dt>
              <dd>{{ item.conclusion }}</dd>
            </dl>
          </details>
        </div>
      </section>
    </div>
  </Modal>
</template>

<script setup lang="ts">
import { nextTick, reactive, ref, watch } from 'vue'
import Modal from '@/design/components/Modal.vue'
import aiApi, {
  type NetworkCalcGrade,
  type NetworkCalcProblem,
  type NetworkHintResult,
  type NetworkMisconception,
  type NetworkTroubleshootingCase,
} from '@/features/ai/api/ai'
import { pickList, unwrap } from '@/shared/utils/response'

const props = defineProps<{ open: boolean; courseId?: number }>()
const emit = defineEmits<{ (event: 'update:open', value: boolean): void }>()

type TabId = 'hint' | 'misconception' | 'calc' | 'troubleshooting'
const tabs: Array<{ id: TabId; label: string }> = [
  { id: 'hint', label: '分层提示' },
  { id: 'misconception', label: '高频误解' },
  { id: 'calc', label: '计算练习' },
  { id: 'troubleshooting', label: '协议排错' },
]
const tab = ref<TabId>('hint')

const levels = [
  { value: 1, label: '思路', desc: '只给方向与引导问题' },
  { value: 2, label: '关键步骤', desc: '给步骤与公式，不泄结果' },
  { value: 3, label: '完整解析', desc: '逐步讲解并给依据' },
]

const hintQuestion = ref('')
const hintLevel = ref(1)
const hintLoading = ref(false)
const hintError = ref('')
const hintResult = ref<NetworkHintResult | null>(null)

const misconceptionQuery = ref('')
const misconceptionLoading = ref(false)
const misconceptions = ref<NetworkMisconception[]>([])

const troubleQuery = ref('')
const troubleLoading = ref(false)
const troubles = ref<NetworkTroubleshootingCase[]>([])

const calcType = ref<'SUBNET' | 'SLIDING_WINDOW'>('SUBNET')
const calcLoading = ref(false)
const calcSubmitting = ref(false)
const calcError = ref('')
const calcProblem = ref<NetworkCalcProblem | null>(null)
const calcAnswers = reactive<Record<string, string>>({})
const calcGrade = ref<NetworkCalcGrade | null>(null)
let calcSeed = 0

function clearCalc() {
  calcProblem.value = null
  calcGrade.value = null
  calcError.value = ''
  Object.keys(calcAnswers).forEach((key) => delete calcAnswers[key])
}

function placeholderFor(key: string): string {
  if (key === 'mask') return '如 255.255.255.0'
  if (key === 'network') return '点分十进制'
  if (key === 'broadcast') return '点分十进制'
  if (key === 'usableRange') return '起始地址-结束地址'
  if (key === 'canSend') return '是 / 否'
  return ''
}

function errorLabel(code: string | null): string {
  const map: Record<string, string> = {
    MASK_CALC_ERROR: '掩码计算错误',
    NETWORK_ADDRESS_ERROR: '网络地址计算错误',
    BROADCAST_ERROR: '广播地址计算错误',
    USABLE_RANGE_ERROR: '可用主机范围错误',
    IN_FLIGHT_ERROR: '在途未确认数量错误',
    USABLE_WINDOW_ERROR: '窗口剩余量错误',
    SEND_DECISION_ERROR: '发送判断错误',
    NEXT_SEQ_ERROR: '下一序号错误',
  }
  return code ? map[code] || code : ''
}

async function requestHint() {
  const question = hintQuestion.value.trim()
  if (!question || hintLoading.value) return
  hintLoading.value = true
  hintError.value = ''
  hintResult.value = null
  try {
    const payload: Record<string, unknown> = { question, level: hintLevel.value }
    if (props.courseId) payload.courseId = props.courseId
    hintResult.value = (unwrap(await aiApi.networkHint(payload)) as NetworkHintResult) || null
  } catch (error) {
    hintError.value = (error as { message?: string })?.message || '提示生成失败，请稍后重试。'
  } finally {
    hintLoading.value = false
  }
}

async function loadMisconceptions() {
  misconceptionLoading.value = true
  try {
    misconceptions.value = pickList<NetworkMisconception>(
      unwrap(await aiApi.networkMisconceptions(misconceptionQuery.value)),
    )
  } catch {
    misconceptions.value = []
  } finally {
    misconceptionLoading.value = false
  }
}

function resetMisconception() {
  misconceptionQuery.value = ''
  void loadMisconceptions()
}

async function loadTroubleshooting() {
  troubleLoading.value = true
  try {
    troubles.value = pickList<NetworkTroubleshootingCase>(
      unwrap(await aiApi.networkTroubleshooting(troubleQuery.value)),
    )
  } catch {
    troubles.value = []
  } finally {
    troubleLoading.value = false
  }
}

function resetTrouble() {
  troubleQuery.value = ''
  void loadTroubleshooting()
}

async function generateCalc() {
  if (calcLoading.value) return
  calcLoading.value = true
  calcError.value = ''
  clearCalc()
  try {
    const problem = unwrap(
      await aiApi.networkCalcGenerate({ type: calcType.value, seed: calcSeed++ }),
    )
    calcProblem.value = (problem as unknown as NetworkCalcProblem) || null
    if (calcProblem.value) {
      await nextTick()
    }
  } catch (error) {
    calcError.value = (error as { message?: string })?.message || '题目生成失败。'
  } finally {
    calcLoading.value = false
  }
}

async function submitCalc() {
  if (!calcProblem.value || calcSubmitting.value) return
  calcSubmitting.value = true
  calcError.value = ''
  try {
    const grade = unwrap(
      await aiApi.networkCalcGrade({
        type: calcProblem.value.type,
        params: calcProblem.value.params,
        answers: { ...calcAnswers },
      }),
    )
    calcGrade.value = (grade as unknown as NetworkCalcGrade) || null
  } catch (error) {
    calcError.value = (error as { message?: string })?.message || '评分失败。'
  } finally {
    calcSubmitting.value = false
  }
}

function switchTab(id: TabId) {
  tab.value = id
  if (id === 'misconception' && !misconceptions.value.length) void loadMisconceptions()
  if (id === 'troubleshooting' && !troubles.value.length) void loadTroubleshooting()
  if (id === 'calc' && !calcProblem.value && !calcLoading.value) void generateCalc()
}

watch(
  () => calcType.value,
  () => clearCalc(),
)

watch(
  () => props.open,
  (open) => {
    if (open) switchTab(tab.value)
  },
)
</script>

<style scoped>
.nt {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}
.nt-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding-bottom: var(--space-2);
  border-bottom: 1px solid var(--line-soft, var(--line));
}
.nt-tab {
  padding: 7px 12px;
  border: 1px solid transparent;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink-2);
  font-size: 13px;
  cursor: pointer;
}
.nt-tab:hover {
  background: var(--surface-2);
}
.nt-tab.is-active {
  border-color: var(--line);
  background: var(--surface);
  color: var(--ink);
  font-weight: 600;
}
.nt-pane {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  max-height: min(62vh, 560px);
  overflow-y: auto;
  padding-right: 2px;
}
.nt-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: var(--ink-2);
}
.nt-levels {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}
.nt-level {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: transparent;
  color: var(--ink-2);
  text-align: left;
  cursor: pointer;
}
.nt-level small {
  color: var(--ink-3);
  font-size: 12px;
}
.nt-level.is-active {
  border-color: var(--accent);
  background: color-mix(in srgb, var(--accent) 8%, transparent);
  color: var(--ink);
}
.nt-note {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.6;
}
.nt-error {
  margin: 0;
  color: var(--danger);
  font-size: 12px;
}
.nt-result {
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface-2);
}
.nt-result header {
  display: flex;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: 8px;
  font-size: 13px;
}
.nt-result header span {
  color: var(--ink-3);
  font-size: 12px;
}
.nt-text {
  margin: 0;
  color: var(--ink);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
}
.nt-sources {
  margin: 8px 0 0;
  padding-left: 18px;
  color: var(--ink-3);
  font-size: 12px;
  line-height: 1.6;
}
.nt-search {
  display: flex;
  gap: 8px;
}
.nt-search .input {
  flex: 1;
  min-width: 0;
}
.nt-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.nt-item {
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface);
}
.nt-item summary {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 12px;
  cursor: pointer;
}
.nt-item summary strong {
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
}
.nt-item summary small {
  color: var(--ink-3);
  font-size: 12px;
}
.nt-dl {
  margin: 0;
  padding: 0 12px 12px;
  font-size: 12px;
  line-height: 1.7;
}
.nt-dl dt {
  margin-top: 6px;
  color: var(--ink-3);
  font-weight: 600;
}
.nt-dl dd {
  margin: 2px 0 0;
  color: var(--ink-2);
}
.nt-ol {
  margin: 2px 0 0;
  padding-left: 18px;
}
.nt-ol em {
  color: var(--ink-3);
  font-style: normal;
}
.nt-calc {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.nt-actions {
  display: flex;
  gap: 8px;
}
.nt-steps {
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.nt-steps li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-xs);
  font-size: 12px;
  line-height: 1.6;
}
.nt-steps li.is-wrong {
  border-color: var(--danger);
}
</style>
