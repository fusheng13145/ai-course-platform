<template>
  <Modal
    :open="open"
    title="上传课程资源"
    width="560px"
    :close-on-backdrop="!submitting"
    @update:open="onRequestOpen"
  >
    <label v-if="!courseId && courseOptions.length" class="field">
      <span>归属课程</span>
      <select v-model.number="selectedCourseId" class="input" :disabled="submitting">
        <option :value="0" disabled>选择课程</option>
        <option v-for="option in courseOptions" :key="option.id" :value="option.id">
          {{ option.name }}
        </option>
      </select>
    </label>
    <label v-if="targetCourseId" class="field">
      <span>班级范围</span>
      <select v-model.number="teachingClassId" class="input" :disabled="submitting">
        <option :value="0">全班学生可见</option>
        <option v-for="item in activeTeachingClasses" :key="item.id" :value="item.id">
          {{ item.name }}
        </option>
      </select>
    </label>
    <p v-if="teachingClassError" class="upload-hint">{{ teachingClassError }}</p>
    <FilePicker
      ref="pickerRef"
      :items="pickerItems"
      :multiple="false"
      :accept="ACCEPT"
      :max-size-mb="2048"
      hint="PDF / Word / Excel / 图片 / 视频 / 音频，50MB 内直传，更大文件自动分片（上限 2GB）"
      :disabled="submitting"
      @change="onPick"
      @remove="clearPicked"
    />
    <label class="field">
      <span>资源描述</span>
      <textarea
        v-model="description"
        class="textarea"
        rows="3"
        placeholder="选填，简要说明资源内容"
        :disabled="submitting"
      ></textarea>
    </label>
    <p v-if="chapterTitle" class="upload-hint">归属章节：{{ chapterTitle }}</p>
    <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
    <template #footer>
      <button class="btn btn-ghost" :disabled="submitting" @click="requestClose">取消</button>
      <button class="btn btn-primary" :disabled="submitting || !pickedFile" @click="submit">
        {{
          submitting
            ? isChunked
              ? `上传中 ${uploadPercent}%`
              : '上传中…'
            : failed
              ? '重试上传'
              : '上传'
        }}
      </button>
    </template>
  </Modal>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Modal from '../../../design/components/Modal.vue'
import FilePicker from '../../../design/components/FilePicker.vue'
import type { PickedFile } from '../../../design/components/FilePicker.vue'
import { useUi } from '../../../design/composables/ui'
import { useChunkedUpload } from '@/shared/composables/useChunkedUpload'
import { createResourceFromUploadSession, uploadResource } from '@/features/resource/api/resource'
import { getTeachingClasses } from '@/features/course/api/teachingClass'
import { unwrap } from '@/shared/utils/response'
import logger from '@/shared/utils/logger'

const props = withDefaults(
  defineProps<{
    open: boolean
    /** 0 / 缺省表示未锁定课程，由用户在弹窗内选择 */
    courseId?: number
    /** 可选：上传后直接归入该章节；缺省为课程级资料 */
    chapterId?: number | null
    chapterTitle?: string
    /** 未锁定课程时供选择的课程清单 */
    courseOptions?: { id: number; name: string }[]
  }>(),
  { courseId: 0, chapterId: null, chapterTitle: '', courseOptions: () => [] },
)
const emit = defineEmits<{
  (event: 'update:open', value: boolean): void
  (event: 'success'): void
}>()

/** 与后端 ResourceController.MAX_FILE_SIZE 对齐；超过后改走分片会话 */
const MAX_BYTES = 50 * 1024 * 1024
/** 分片链路的产品上限；后端 4096 片 × 5MB 足够，前端先做 2GB 防误选 */
const MAX_CHUNKED_BYTES = 2 * 1024 * 1024 * 1024
/** 与后端 ALLOWED_MIME_TYPES 覆盖的扩展名对齐（后端同时做 MIME 与魔数校验） */
const ALLOWED_EXT = ['pdf', 'doc', 'docx', 'xls', 'xlsx', 'jpg', 'jpeg', 'png', 'gif', 'mp4', 'mp3']
const ACCEPT = ALLOWED_EXT.map((ext) => `.${ext}`).join(',')

const { toast } = useUi()
const chunked = useChunkedUpload()
const uploadPercent = chunked.percentage

const pickerRef = ref<InstanceType<typeof FilePicker> | null>(null)
const pickedFile = ref<File | null>(null)
const description = ref('')
const submitting = ref(false)
const failed = ref(false)
const formError = ref('')
/** 未锁定课程时的选择结果；打开时回填为 props.courseId */
const selectedCourseId = ref(0)
/** 0 表示全班学生可见；非 0 为教学班 id */
const teachingClassId = ref(0)
const teachingClasses = ref<{ id: number; name: string; status: string }[]>([])
const teachingClassError = ref('')
let classRequestSeq = 0
const targetCourseId = computed(() => props.courseId || selectedCourseId.value)
const activeTeachingClasses = computed(() =>
  teachingClasses.value.filter((item) => item.status === 'ACTIVE'),
)

/** 已选文件投影为文件卡：上传中显示进度，失败显示原因。 */
const pickerItems = computed<PickedFile[]>(() => {
  const file = pickedFile.value
  if (!file) return []
  const status = failed.value ? 'error' : submitting.value ? 'uploading' : 'ready'
  return [
    {
      id: `${file.name}-${file.size}`,
      name: file.name,
      size: file.size,
      status,
      progress: uploadPercent.value,
      message: failed.value ? formError.value || '上传失败，可重试' : undefined,
    },
  ]
})

/** 超过单文件直传上限才切片；小文件继续走原有 /resources/upload，行为不变 */
const isChunked = computed(() => !!pickedFile.value && pickedFile.value.size > MAX_BYTES)

// 每次打开都从干净状态开始；上传失败时 open 仍为 true，不触发重置，保留文件便于重试
watch(
  () => props.open,
  (open) => {
    if (open) {
      reset()
      void loadTeachingClasses()
    }
  },
)

watch(targetCourseId, () => {
  teachingClassId.value = 0
  if (props.open) void loadTeachingClasses()
})

function reset() {
  pickedFile.value = null
  description.value = ''
  submitting.value = false
  failed.value = false
  formError.value = ''
  selectedCourseId.value = props.courseId || 0
  teachingClassId.value = 0
  teachingClasses.value = []
  teachingClassError.value = ''
  chunked.reset()
  pickerRef.value?.reset()
}

/** 只列当前课程的教学班；失败不阻断上传，退回“全班可见”并明确提示。 */
async function loadTeachingClasses() {
  const courseId = targetCourseId.value
  const seq = ++classRequestSeq
  teachingClasses.value = []
  teachingClassError.value = ''
  if (!courseId || courseId <= 0) return
  try {
    const body = unwrap(await getTeachingClasses(courseId))
    if (seq !== classRequestSeq) return
    const list = (Array.isArray(body) ? body : []) as Array<Record<string, unknown>>
    teachingClasses.value = list
      .map((item) => ({
        id: Number(item?.id ?? 0),
        name: String(item?.name ?? '').trim(),
        status: String(item?.status ?? ''),
      }))
      .filter((item) => item.id > 0 && item.name)
  } catch (err) {
    if (seq !== classRequestSeq) return
    teachingClassError.value = '教学班加载失败，当前只能按全班可见上传'
    logger.warn('加载课程教学班失败', err)
  }
}

function clearPicked() {
  pickedFile.value = null
  failed.value = false
  formError.value = ''
  pickerRef.value?.reset()
}

function onPick(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  formError.value = ''
  failed.value = false
  const ext = file.name.includes('.') ? file.name.split('.').pop()?.toLowerCase() || '' : ''
  if (!ALLOWED_EXT.includes(ext)) {
    pickedFile.value = null
    formError.value = '不支持该文件格式：仅支持 PDF / Word / Excel / 图片 / 视频 / 音频'
    return
  }
  if (file.size > MAX_CHUNKED_BYTES) {
    pickedFile.value = null
    formError.value = '文件超过 2GB 上限，请压缩或拆分后再上传'
    return
  }
  if (file.size === 0) {
    pickedFile.value = null
    formError.value = '文件为空，无法上传'
    return
  }
  pickedFile.value = file
}

function requestClose() {
  if (submitting.value) return
  emit('update:open', false)
}

/** Modal 的关闭出口统一走这里：上传中不允许关闭，避免请求与状态脱节 */
function onRequestOpen(next: boolean) {
  if (next) return
  requestClose()
}

/** 业务错误经 api 层以 Error(message) reject；HTTP 错误从 response.data.message 取可读文案 */
function reasonOf(error: unknown): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  const raw = err?.response?.data?.message || err?.message || ''
  if (!raw || /^Request failed/i.test(raw)) return '服务端拒绝了本次上传，请稍后重试'
  return raw
}

async function submit() {
  if (!pickedFile.value) {
    formError.value = '请选择要上传的文件'
    return
  }
  if (!targetCourseId.value || targetCourseId.value <= 0) {
    formError.value = '请选择要上传到的课程'
    return
  }
  submitting.value = true
  formError.value = ''
  try {
    if (isChunked.value) {
      const result = await chunked.upload(pickedFile.value, { chunkThreshold: MAX_BYTES })
      await createResourceFromUploadSession(result.sessionId, {
        courseId: targetCourseId.value,
        ...(props.chapterId ? { chapterId: props.chapterId } : {}),
        ...(teachingClassId.value > 0 ? { teachingClassId: teachingClassId.value } : {}),
        description: description.value,
      })
    } else {
      // 单文件直传 /resources/upload：小文件沿用旧路径，避免为分片而分片。
      await uploadResource({
        file: pickedFile.value,
        courseId: targetCourseId.value,
        ...(props.chapterId ? { chapterId: props.chapterId } : {}),
        ...(teachingClassId.value > 0 ? { teachingClassId: teachingClassId.value } : {}),
        description: description.value,
      })
    }
    emit('success')
    emit('update:open', false)
    reset()
  } catch (error) {
    failed.value = true
    formError.value = `上传失败：${reasonOf(error)}。对话框不会关闭，可修改后点「重试上传」。`
    toast('资源上传失败', 'danger')
    logger.error('上传课程资源失败', error)
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.upload-hint {
  margin: 0 0 14px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-3);
}
</style>
