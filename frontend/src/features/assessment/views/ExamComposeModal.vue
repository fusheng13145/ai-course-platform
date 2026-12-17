<template>
  <Modal :open="open" title="智能组卷" @update:open="emit('update:open', $event)">
    <div class="form-grid">
      <label class="field">
        <span>组卷范围</span>
        <select v-model="form.scope" class="input">
          <option value="COURSE">整门课程</option>
          <option value="CHAPTER">按章节知识点</option>
        </select>
      </label>
      <label v-if="form.scope === 'CHAPTER'" class="field">
        <span>章节</span>
        <select v-model="form.chapterId" class="input">
          <option value="">请选择章节</option>
          <option v-for="chapter in chapters" :key="chapter.id" :value="String(chapter.id)">
            {{ chapter.title }}
          </option>
        </select>
      </label>
      <label class="field">
        <span>题量</span>
        <input v-model.number="form.count" class="input" />
      </label>
      <label class="field">
        <span>最低区分度</span>
        <input
          v-model.trim="form.minDiscrimination"
          class="input"
          inputmode="decimal"
          placeholder="可选，如 0.3"
        />
      </label>
    </div>
    <p v-if="error" class="form-error">{{ error }}</p>
    <template #footer>
      <button class="btn btn-ghost" @click="emit('update:open', false)">取消</button>
      <button class="btn btn-primary" :disabled="saving" @click="submit">
        {{ saving ? '组卷中…' : '生成试卷' }}
      </button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { autoComposeExamPaper } from '@/features/assessment/api/exam'
import { getChapters } from '@/features/course/api/chapter'
import { pickList, unwrap } from '@/shared/utils/response'
import Modal from '../../../design/components/Modal.vue'

interface ChapterRow {
  id: number
  title?: string
}

const props = defineProps<{ open: boolean; courseId: number }>()
const emit = defineEmits<{ 'update:open': [boolean]; created: [] }>()

const chapters = ref<ChapterRow[]>([])
const saving = ref(false)
const error = ref('')
const form = reactive({
  scope: 'COURSE' as 'COURSE' | 'CHAPTER',
  chapterId: '',
  count: 20,
  minDiscrimination: '',
})

function reset() {
  Object.assign(form, { scope: 'COURSE', chapterId: '', count: 20, minDiscrimination: '' })
  chapters.value = []
  error.value = ''
  void loadChapters()
}

async function loadChapters() {
  if (form.scope !== 'CHAPTER') return
  try {
    chapters.value = (pickList(unwrap(await getChapters(props.courseId))) || []) as ChapterRow[]
  } catch {
    chapters.value = []
  }
}

/** 综合卷默认分布：单选 50% / 多选 30% / 判断 20%。 */
async function submit() {
  if (form.scope === 'CHAPTER' && !Number(form.chapterId)) {
    error.value = '选章节'
    return
  }
  const count = Math.max(1, Math.floor(Number(form.count) || 0))
  const single = Math.ceil(count * 0.5)
  const multiple = Math.floor(count * 0.3)
  const threshold = form.minDiscrimination === '' ? null : Number(form.minDiscrimination)
  if (threshold !== null && (!Number.isFinite(threshold) || threshold < -1 || threshold > 1)) {
    error.value = '区分度阈值需在 -1 到 1 之间'
    return
  }
  saving.value = true
  error.value = ''
  try {
    await autoComposeExamPaper({
      courseId: props.courseId,
      scope: form.scope,
      chapterId: Number(form.chapterId) || undefined,
      duration: 45,
      ...(threshold === null ? {} : { minDiscrimination: threshold }),
      typeRules: {
        SINGLE_CHOICE: single,
        MULTIPLE_CHOICE: multiple,
        TRUE_FALSE: Math.max(0, count - single - multiple),
      },
    })
    emit('update:open', false)
    emit('created')
  } catch (err) {
    error.value =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message || '组卷失败'
  } finally {
    saving.value = false
  }
}

watch(
  () => props.open,
  (open) => {
    if (open) reset()
  },
  { immediate: true },
)
watch(
  () => form.scope,
  (scope) => {
    form.chapterId = ''
    if (scope === 'CHAPTER') void loadChapters()
  },
)
</script>
