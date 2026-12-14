<template>
  <section class="module resources-hub">
    <header class="page-head">
      <div class="page-head-main">
        <div class="page-date">教师 · {{ todayLabel }}</div>
        <h1>资源中心</h1>
        <p class="page-summary">{{ summaryLine }}</p>
      </div>
      <div class="page-head-actions">
        <button class="icon-btn" :disabled="loading" title="刷新" aria-label="刷新" @click="load">
          <Icon name="refresh" />
        </button>
        <button class="btn btn-primary" :disabled="!courses.length" @click="openUpload(0)">
          上传资源
        </button>
      </div>
    </header>

    <dl class="kpi-grid" aria-label="资源概览">
      <div v-for="metric in metrics" :key="metric.label" class="kpi">
        <dt>
          <small>{{ metric.label }}</small>
        </dt>
        <dd class="v">
          {{ metric.value }}<u v-if="metric.unit">{{ metric.unit }}</u>
        </dd>
        <dd class="m">{{ metric.note }}</dd>
      </div>
    </dl>

    <div class="res-toolbar">
      <div class="res-filters" role="group" aria-label="按类型筛选">
        <button
          v-for="item in typeFilters"
          :key="item.id"
          class="res-filter"
          :class="{ 'is-active': typeFilter === item.id }"
          :aria-pressed="typeFilter === item.id"
          @click="typeFilter = item.id"
        >
          {{ item.label }} <b>{{ item.count }}</b>
        </button>
      </div>
      <div class="res-tools">
        <input
          v-model="keyword"
          class="res-search"
          type="search"
          placeholder="搜索资源名称或说明"
          aria-label="搜索资源名称或说明"
        />
      </div>
    </div>

    <div v-if="loading" class="card empty-state"><b>正在加载资源…</b></div>
    <div v-else-if="error" class="card empty-state" role="alert">
      <b>{{ error }}</b>
      <button class="btn btn-sm btn-ghost" @click="load">重试</button>
    </div>
    <div v-else-if="!groups.length" class="card empty-state"><b>还没有可管理的课程</b></div>
    <div v-else class="res-groups">
      <section v-for="group in groups" :key="group.courseId" class="card res-group">
        <header class="res-group-head">
          <div class="res-group-title">
            <span class="res-mark" aria-hidden="true"><Icon name="book" /></span>
            <div>
              <h2>{{ group.courseName }}</h2>
              <p>{{ group.courseMeta }}</p>
            </div>
          </div>
          <div class="res-group-actions">
            <span class="chip chip-mute">{{ group.rows.length }} 个资源</span>
            <span v-if="statsOf(group.courseId)" class="chip chip-mute">
              浏览 {{ statsOf(group.courseId)?.totalViewCount ?? 0 }} · 下载
              {{ statsOf(group.courseId)?.totalDownloadCount ?? 0 }}
            </span>
            <button
              class="btn btn-sm btn-ghost"
              :disabled="syncingCourseId === group.courseId"
              @click="syncCorpus(group.courseId)"
            >
              {{ syncingCourseId === group.courseId ? '同步中…' : '同步知识库' }}
            </button>
            <button class="btn btn-sm btn-ghost" @click="openUpload(group.courseId)">
              上传资源
            </button>
          </div>
        </header>

        <div v-if="group.loadFailed" class="res-note">该课程资源加载失败</div>
        <div v-else-if="!group.rows.length" class="res-empty"><b>该课程暂无资源</b></div>
        <div v-else class="table-wrap res-table">
          <table>
            <thead>
              <tr>
                <th>资源</th>
                <th class="w-140">类型</th>
                <th class="w-140">可见性</th>
                <th class="w-140">班级范围</th>
                <th class="w-120">语料状态</th>
                <th class="w-220">上传时间</th>
                <th class="w-240 th-actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in group.rows" :key="row.key">
                <td>
                  <b class="res-name">{{ row.fileName }}</b>
                  <small v-if="row.description" class="cell-sub">{{ row.description }}</small>
                </td>
                <td>
                  <span class="chip chip-mute">{{ row.ext }}</span>
                </td>
                <td>{{ row.visibleToAll ? '全平台可见' : '仅本课程' }}</td>
                <td>
                  <button class="text-btn scope-btn" @click="openScope(group.courseId, row)">
                    {{ scopeLabel(group.courseId, row.teachingClassId) }}
                  </button>
                </td>
                <td>
                  <span
                    class="chip"
                    :class="row.lifecycleStatus === 'PUBLISHED' ? 'chip-ok' : 'chip-mute'"
                  >
                    {{ lifecycleLabel(row.lifecycleStatus) }}
                  </span>
                </td>
                <td>{{ row.uploadTimeText }}</td>
                <td>
                  <div class="row-actions">
                    <button class="text-btn" @click="openPreview(row)">预览</button>
                    <button class="text-btn" @click="download(row)">下载</button>
                    <button class="text-btn" @click="openAccessStats(row)">访问</button>
                    <button
                      class="text-btn"
                      :disabled="!row.chapterId"
                      :title="row.chapterId ? '设为必读任务点' : '请先在章节编排中把该资料归入章节'"
                      @click="openRequired(row)"
                    >
                      必读
                    </button>
                    <button class="text-btn" @click="openPointBind(group.courseId, row)">
                      知识点
                    </button>
                    <button
                      v-if="row.lifecycleStatus === 'PUBLISHED'"
                      class="text-btn"
                      :disabled="acting === row.key"
                      @click="toggleLifecycle(row, 'OFFLINE')"
                    >
                      下线
                    </button>
                    <button
                      v-if="row.lifecycleStatus === 'PUBLISHED'"
                      class="text-btn"
                      :disabled="acting === row.key"
                      @click="toggleLifecycle(row, 'ARCHIVE')"
                    >
                      归档
                    </button>
                    <button
                      v-else
                      class="text-btn"
                      :disabled="acting === row.key"
                      @click="toggleLifecycle(row, 'PUBLISH')"
                    >
                      重新发布
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>

    <ResourcePreviewDialog v-model:open="previewOpen" :resource="previewRow" />
    <Modal v-model:open="pointBindOpen" title="资源知识点" width="620px">
      <p class="modal-text">{{ pointBindRow?.fileName || '' }}</p>
      <p v-if="pointBindLoading" class="academic-note">正在加载知识点…</p>
      <template v-else>
        <input
          v-model="pointBindKeyword"
          class="input"
          placeholder="筛选知识点名称"
          aria-label="筛选知识点名称"
        />
        <p class="academic-note">
          已选 {{ pointBindSelected.length }} 个 · 共 {{ pointBindOptions.length }} 个
        </p>
        <p v-if="!pointBindOptions.length" class="academic-note">
          该课程还没有知识点；可在「知识点管理」里创建后再回来挂接。
        </p>
        <p v-else-if="!pointBindFiltered.length" class="academic-note">没有匹配的知识点。</p>
        <div v-else class="kp-picker">
          <label v-for="kp in pointBindFiltered" :key="kp.id" class="kp-chip">
            <input v-model="pointBindSelected" type="checkbox" :value="kp.id" />
            <span>{{ kp.name }}</span>
          </label>
        </div>
      </template>
      <p v-if="pointBindError" class="form-error" role="alert">{{ pointBindError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="pointBindSaving" @click="pointBindOpen = false">
          取消
        </button>
        <button
          class="btn btn-primary"
          :disabled="pointBindSaving || pointBindLoading || !pointBindLoaded"
          @click="savePointBind"
        >
          {{ pointBindSaving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>
    <Modal v-model:open="accessOpen" title="资源访问" width="560px">
      <p class="modal-text">{{ accessRow?.fileName || '' }}</p>
      <template v-if="accessStats">
        <p class="access-summary">
          去重预览 <b>{{ accessStats.viewCount }}</b> · 去重下载
          <b>{{ accessStats.downloadCount }}</b
          ><br />
          预览 <b>{{ accessStats.viewerCount }}</b> 人 · 下载
          <b>{{ accessStats.downloaderCount }}</b> 人
        </p>
        <p class="academic-note">最近 30 天；同一人同一天重复预览或下载只计 1 次。</p>
      </template>
      <p v-if="accessError" class="form-error" role="alert">{{ accessError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="accessOpen = false">关闭</button>
      </template>
    </Modal>
    <Modal v-model:open="requiredOpen" title="设为必读" width="520px">
      <p class="modal-text">{{ requiredRow?.fileName || '' }}</p>
      <label class="form-row">
        <span>停留秒数</span>
        <input v-model.number="requiredDwell" class="input" type="number" min="10" max="3600" />
      </label>
      <p class="academic-note">
        归入该资料当前章节；学生停留满设定秒数后，任务点记为完成。同一资料已有任务点会保留进度。
      </p>
      <p v-if="requiredError" class="form-error" role="alert">{{ requiredError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="requiredSaving" @click="requiredOpen = false">
          取消
        </button>
        <button class="btn btn-primary" :disabled="requiredSaving" @click="saveRequired">
          {{ requiredSaving ? '保存中…' : '设为必读' }}
        </button>
      </template>
    </Modal>
    <Modal v-model:open="scopeOpen" title="班级范围" width="440px">
      <p class="modal-text">{{ scopeRow?.fileName || '' }}</p>
      <label class="field">
        <span>学生可见范围</span>
        <select v-model.number="scopeClassId" class="input" :disabled="scopeSaving">
          <option :value="0">全班学生可见</option>
          <option
            v-for="item in classesOf(scopeCourseId)"
            :key="item.id"
            :value="item.id"
            :disabled="item.status !== 'ACTIVE'"
          >
            {{ item.name }}{{ item.status === 'ACTIVE' ? '' : '（已停用）' }}
          </option>
        </select>
      </label>
      <p v-if="scopeClassError" class="form-error" role="alert">{{ scopeClassError }}</p>
      <template #footer>
        <button class="btn btn-ghost" :disabled="scopeSaving" @click="scopeOpen = false">
          取消
        </button>
        <button class="btn btn-primary" :disabled="scopeSaving" @click="saveScope">
          {{ scopeSaving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>
    <ResourceUploadDialog
      :open="uploadOpen"
      :course-id="uploadCourseId"
      :course-options="courseOptions"
      @update:open="uploadOpen = $event"
      @success="onUploaded"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import Icon from '../../../design/components/Icon.vue'
import Modal from '../../../design/components/Modal.vue'
import ResourcePreviewDialog from '../../course/views/ResourcePreviewDialog.vue'
import ResourceUploadDialog from '../../course/views/ResourceUploadDialog.vue'
import {
  bindResourceTeachingClass,
  changeLifecycle,
  getResourceAccessStats,
  getResourceList,
  getResourceStats,
  rebuildCourseCorpus,
} from '@/features/resource/api/resource'
import { getTeachingClasses } from '@/features/course/api/teachingClass'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import { createChapterItem } from '@/features/course/api/chapter'
import logger from '@/shared/utils/logger'
import { pickList, unwrap } from '@/shared/utils/response'
import { downloadResourceFile } from '@/features/resource/utils/resourceFiles'
import { useUi } from '../../../design/composables/ui'
import { getCourses, type CourseCard } from '../../course/api/index'

interface ResourceRow {
  key: string
  id: number
  fileName: string
  ext: string
  description: string
  visibleToAll: boolean
  teachingClassId: number | null
  lifecycleStatus: string
  chapterId: number | null
  uploadTimeText: string
  uploadedAt: number
}

interface CourseGroup {
  courseId: number
  courseName: string
  courseMeta: string
  rows: ResourceRow[]
  loadFailed: boolean
}

interface TeachingClassOption {
  id: number
  name: string
  status: string
}

/** GET /resources/stats/course/{id} 出参（V52 起含访问热度） */
interface CourseResourceStats {
  totalViewCount?: number
  totalDownloadCount?: number
  topResources?: {
    resourceId: number
    fileName: string
    viewCount: number
    downloadCount: number
  }[]
}

interface AccessStats {
  resourceId: number
  fileName: string
  from: string
  to: string
  viewCount: number
  downloadCount: number
  viewerCount: number
  downloaderCount: number
}

const TYPE_FILTERS = [
  { id: 'all', label: '全部' },
  { id: 'doc', label: '文档' },
  { id: 'slide', label: '课件' },
  { id: 'media', label: '音视频' },
  { id: 'other', label: '其他' },
] as const

const DOC_EXT = new Set(['pdf', 'doc', 'docx', 'txt', 'md', 'xls', 'xlsx', 'ppt', 'pptx'])
const MEDIA_EXT = new Set(['mp4', 'webm', 'mov', 'mp3', 'wav', 'ogg', 'png', 'jpg', 'jpeg', 'gif'])

const { toast } = useUi()
const acting = ref('')
const loading = ref(false)
const error = ref('')
const courses = ref<CourseCard[]>([])
const resourcesByCourse = ref(new Map<number, ResourceRow[]>())
const statsByCourse = ref(new Map<number, CourseResourceStats>())
const failedCourses = ref(new Set<number>())
const typeFilter = ref<(typeof TYPE_FILTERS)[number]['id']>('all')
const keyword = ref('')
const previewOpen = ref(false)
const previewRow = ref<{ id: number; fileName: string; fileType: string } | null>(null)
const uploadOpen = ref(false)
const uploadCourseId = ref(0)
const syncingCourseId = ref(0)
const classesByCourse = ref(new Map<number, TeachingClassOption[]>())

const scopeOpen = ref(false)
const scopeRow = ref<ResourceRow | null>(null)
const scopeCourseId = ref(0)
const scopeClassId = ref(0)
const scopeSaving = ref(false)
const scopeClassError = ref('')

const pointBindOpen = ref(false)
const pointBindRow = ref<ResourceRow | null>(null)
const pointBindOptions = ref<{ id: number | string; name: string }[]>([])
const pointBindSelected = ref<Array<number | string>>([])
const pointBindKeyword = ref('')
const pointBindLoading = ref(false)
const pointBindLoaded = ref(false)
const pointBindSaving = ref(false)
const pointBindError = ref('')
const pointBindFiltered = computed(() => {
  const keyword = pointBindKeyword.value.trim().toLowerCase()
  return keyword
    ? pointBindOptions.value.filter((item) => item.name.toLowerCase().includes(keyword))
    : pointBindOptions.value
})

const accessOpen = ref(false)
const accessRow = ref<ResourceRow | null>(null)
const accessError = ref('')
const accessStats = ref<AccessStats | null>(null)

const requiredOpen = ref(false)
const requiredRow = ref<ResourceRow | null>(null)
const requiredDwell = ref(60)
const requiredSaving = ref(false)
const requiredError = ref('')

const todayLabel = computed(() =>
  new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(
    new Date(),
  ),
)

function fmtTime(value: unknown): string {
  if (!value) return '—'
  const date = new Date(String(value))
  if (Number.isNaN(date.getTime())) return '—'
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date)
}

function extOf(fileName: string, fileType: string): string {
  const fromName = fileName.includes('.') ? fileName.split('.').pop() || '' : ''
  return (fromName || fileType || 'FILE').toUpperCase()
}

function categoryOf(ext: string): (typeof TYPE_FILTERS)[number]['id'] {
  const lower = ext.toLowerCase()
  if (['ppt', 'pptx', 'key'].includes(lower)) return 'slide'
  if (DOC_EXT.has(lower)) return 'doc'
  if (MEDIA_EXT.has(lower)) return 'media'
  return 'other'
}

const allRows = computed(() => {
  const list: (ResourceRow & { courseId: number })[] = []
  for (const [courseId, rows] of resourcesByCourse.value) {
    for (const row of rows) list.push({ ...row, courseId })
  }
  return list
})

const keywordMatched = computed(() => {
  const key = keyword.value.trim().toLowerCase()
  if (!key) return allRows.value
  return allRows.value.filter(
    (row) =>
      row.fileName.toLowerCase().includes(key) || row.description.toLowerCase().includes(key),
  )
})

const typeFilters = computed(() =>
  TYPE_FILTERS.map((item) => ({
    ...item,
    count:
      item.id === 'all'
        ? keywordMatched.value.length
        : keywordMatched.value.filter((row) => categoryOf(row.ext) === item.id).length,
  })),
)

const visibleRows = computed(() => {
  const list = keywordMatched.value
  if (typeFilter.value === 'all') return list
  return list.filter((row) => categoryOf(row.ext) === typeFilter.value)
})

const groups = computed<CourseGroup[]>(() => {
  return courses.value.map((course) => {
    const rows = visibleRows.value
      .filter((row) => row.courseId === course.id)
      .sort((a, b) => b.uploadedAt - a.uploadedAt)
    return {
      courseId: course.id,
      courseName: course.name,
      courseMeta: [course.code, course.semester].filter(Boolean).join(' · ') || '未设置编号',
      rows,
      loadFailed: failedCourses.value.has(course.id),
    }
  })
})

const metrics = computed(() => {
  const rows = allRows.value
  const recent = rows.filter((row) => Date.now() - row.uploadedAt < 7 * 24 * 3600 * 1000).length
  const covered = [...resourcesByCourse.value.values()].filter((rows) => rows.length > 0).length
  let views = 0
  let downloads = 0
  for (const stats of statsByCourse.value.values()) {
    views += stats.totalViewCount ?? 0
    downloads += stats.totalDownloadCount ?? 0
  }
  return [
    { label: '资源总数', value: rows.length, unit: '个', note: '全部在授课程' },
    { label: '覆盖课程', value: covered, unit: '门', note: `共 ${courses.value.length} 门在授` },
    { label: '站内浏览', value: views, unit: '次', note: '按人天去重' },
    { label: '资料下载', value: downloads, unit: '次', note: '按人天去重' },
    { label: '近 7 天上传', value: recent, unit: '个', note: '含课件与资料' },
  ]
})

function statsOf(courseId: number): CourseResourceStats | undefined {
  return statsByCourse.value.get(courseId)
}

const summaryLine = computed(() => {
  if (loading.value) return '正在汇总课程资源'
  if (error.value) return '资源数据暂不可用'
  return `${allRows.value.length} 个资源 · 覆盖 ${courses.value.length} 门课程`
})

/** 页头统一上传入口用：未锁定课程时在弹窗里选择归属课程 */
const courseOptions = computed(() =>
  courses.value.map((course) => ({ id: course.id, name: course.name })),
)

function openPreview(row: ResourceRow) {
  previewRow.value = { id: row.id, fileName: row.fileName, fileType: row.ext.toLowerCase() }
  previewOpen.value = true
}

function lifecycleLabel(status: string): string {
  if (status === 'PUBLISHED') return '已发布'
  if (status === 'ARCHIVED') return '已归档'
  return '已下线'
}

function classesOf(courseId: number): TeachingClassOption[] {
  return classesByCourse.value.get(courseId) ?? []
}

function scopeLabel(courseId: number, teachingClassId: number | null): string {
  if (!teachingClassId) return '全班学生'
  return (
    classesOf(courseId).find((item) => item.id === teachingClassId)?.name ?? `#${teachingClassId}`
  )
}

async function loadClassesForCourse(courseId: number) {
  try {
    const body = unwrap(await getTeachingClasses(courseId))
    const list = (Array.isArray(body) ? body : []) as Array<Record<string, unknown>>
    const options = list
      .map((item) => ({
        id: Number(item.id ?? 0),
        name: String(item.name ?? '').trim(),
        status: String(item.status ?? ''),
      }))
      .filter((item) => item.id > 0 && item.name)
    classesByCourse.value.set(courseId, options)
    if (scopeOpen.value && scopeCourseId.value === courseId) {
      scopeClassError.value = options.length ? '' : '该课程暂无教学班，只能按全班可见'
    }
  } catch (err) {
    classesByCourse.value.set(courseId, [])
    if (scopeOpen.value && scopeCourseId.value === courseId) {
      scopeClassError.value = '教学班加载失败，暂不能修改班级范围'
    }
    logger.warn(`加载课程 ${courseId} 教学班失败`, err)
  }
}

function openScope(courseId: number, row: ResourceRow) {
  scopeCourseId.value = courseId
  scopeRow.value = row
  scopeClassId.value = row.teachingClassId ?? 0
  scopeClassError.value = ''
  scopeOpen.value = true
  if (!classesOf(courseId).length) {
    scopeClassError.value = '教学班加载失败或该课程暂无教学班'
    void loadClassesForCourse(courseId)
  }
}

async function saveScope() {
  const row = scopeRow.value
  if (!row || scopeSaving.value) return
  scopeSaving.value = true
  scopeClassError.value = ''
  try {
    await bindResourceTeachingClass(row.id, scopeClassId.value > 0 ? scopeClassId.value : null)
    toast('班级范围已更新', 'ok')
    scopeOpen.value = false
    await load()
  } catch (err) {
    logger.error('更新资源班级范围失败', err)
    scopeClassError.value = '班级范围保存失败；请确认教学班已启用后重试'
  } finally {
    scopeSaving.value = false
  }
}

/** 上传只落库；教师批量上传后点一次同步，把新增资源送入 RAG 候选集。 */
async function syncCorpus(courseId: number) {
  if (syncingCourseId.value) return
  syncingCourseId.value = courseId
  try {
    const data = unwrap(await rebuildCourseCorpus(courseId)) as Record<string, unknown> | null
    const mode = String(data?.ragSync ?? '')
    const stale = Number(data?.stale ?? 0)
    if (mode === 'FAILED') {
      toast('知识库同步失败，请稍后重试', 'danger')
    } else if (mode === 'UNAVAILABLE') {
      toast('知识库引擎不可用，未执行同步', 'warn')
    } else if (mode === 'SKIPPED') {
      toast('该课程无需同步知识库', 'warn')
    } else {
      toast(`知识库已同步（残留 ${Number.isFinite(stale) ? stale : 0} 条）`, 'ok')
    }
  } catch (err) {
    logger.error(`同步课程 ${courseId} 知识库失败`, err)
    toast('知识库同步失败，请稍后重试', 'danger')
  } finally {
    syncingCourseId.value = 0
  }
}

async function toggleLifecycle(row: ResourceRow, action: 'PUBLISH' | 'ARCHIVE' | 'OFFLINE') {
  acting.value = row.key
  try {
    const data = unwrap<Record<string, unknown>>(
      await changeLifecycle(row.id, action, '教师资源中心手动变更'),
    ) as Record<string, unknown> | null
    const sync = String(data?.ragSync ?? '')
    const stale = Number(data?.stale ?? 0)
    if (sync === 'FAILED' || sync === 'UNAVAILABLE') {
      toast('状态已保存，但知识库同步失败；请稍后重建并复查', 'danger')
    } else if (sync !== 'ENGINE') {
      toast('状态已保存；知识库未接入，未执行同步', 'warn')
    } else if (action === 'OFFLINE') {
      toast(`已下线，知识库已同步（残留 ${stale} 条）`, 'ok')
    } else if (action === 'ARCHIVE') {
      toast(`已归档，知识库已同步（残留 ${stale} 条）`, 'ok')
    } else {
      toast(`已重新发布，知识库已同步（残留 ${stale} 条）`, 'ok')
    }
    await load()
  } catch (err) {
    logger.error('更新资源语料生命周期失败', err)
    toast('语料状态更新失败，请稍后重试', 'danger')
  } finally {
    acting.value = ''
  }
}

async function download(row: ResourceRow) {
  try {
    await downloadResourceFile(row.id, row.fileName)
  } catch (err) {
    logger.error('下载资源失败', err)
    toast('资源下载失败，请稍后重试', 'danger')
  }
}

async function openAccessStats(row: ResourceRow) {
  accessRow.value = row
  accessStats.value = null
  accessError.value = ''
  accessOpen.value = true
  try {
    accessStats.value = unwrap(await getResourceAccessStats(row.id)) as AccessStats | null
  } catch (err) {
    logger.error('加载资源访问统计失败', err)
    accessError.value = '访问统计加载失败，请稍后重试'
  }
}

function openRequired(row: ResourceRow) {
  requiredRow.value = row
  requiredDwell.value = 60
  requiredError.value = ''
  requiredOpen.value = true
}

async function saveRequired() {
  const row = requiredRow.value
  if (!row || !row.chapterId || requiredSaving.value) return
  const dwell = Number(requiredDwell.value)
  requiredSaving.value = true
  requiredError.value = ''
  try {
    await createChapterItem(row.chapterId, {
      itemType: 'DOCUMENT',
      title: row.fileName,
      resourceId: row.id,
      isTaskPoint: true,
      requiredValue: dwell,
      isPublished: true,
    })
    toast('已设为必读任务点', 'ok')
    requiredOpen.value = false
  } catch (err) {
    logger.error('设为必读失败', err)
    requiredError.value = '设为必读失败，请稍后重试'
  } finally {
    requiredSaving.value = false
  }
}

async function openPointBind(courseId: number, row: ResourceRow) {
  pointBindOpen.value = true
  pointBindRow.value = row
  pointBindOptions.value = []
  pointBindSelected.value = []
  pointBindKeyword.value = ''
  pointBindError.value = ''
  pointBindLoading.value = true
  pointBindLoaded.value = false
  try {
    const [pointsBody, boundBody] = await Promise.all([
      knowledgeApi.getKnowledgePoints(courseId),
      knowledgeApi.getResourcePoints(row.id),
    ])
    const rawPoints = unwrap(pointsBody)
    const points: Array<{ id?: number | string; name?: string }> = Array.isArray(rawPoints)
      ? rawPoints
      : []
    pointBindOptions.value = points
      .map((item) => ({ id: item.id, name: String(item.name || '').trim() }))
      .filter((item): item is { id: number | string; name: string } => {
        return item.id !== undefined && Boolean(item.name)
      })
    const rawBound = unwrap(boundBody)
    const bound: Array<{ id?: number | string }> = Array.isArray(rawBound) ? rawBound : []
    pointBindSelected.value = bound
      .map((item) => item.id)
      .filter((id): id is number | string => id !== undefined)
    pointBindLoaded.value = true
  } catch (err) {
    logger.error('加载资源知识点失败', err)
    pointBindError.value = '知识点加载失败，请稍后重试'
  } finally {
    pointBindLoading.value = false
  }
}

async function savePointBind() {
  const row = pointBindRow.value
  if (!row || pointBindSaving.value || !pointBindLoaded.value) return
  pointBindSaving.value = true
  pointBindError.value = ''
  try {
    await knowledgeApi.replaceResourcePoints(row.id, pointBindSelected.value)
    toast('资源知识点已保存', 'ok')
    pointBindOpen.value = false
  } catch (err) {
    logger.error('保存资源知识点失败', err)
    pointBindError.value = '保存失败，请稍后重试'
  } finally {
    pointBindSaving.value = false
  }
}

function openUpload(courseId: number) {
  uploadCourseId.value = courseId
  uploadOpen.value = true
}

function onUploaded() {
  uploadOpen.value = false
  load()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    courses.value = await getCourses('teacher', true)
    if (!courses.value.length) {
      resourcesByCourse.value = new Map()
      failedCourses.value = new Set()
      return
    }
    const failed = new Set<number>()
    const map = new Map<number, ResourceRow[]>()
    const statsMap = new Map<number, CourseResourceStats>()
    await Promise.all(
      courses.value.map(async (course) => {
        try {
          const body = pickList<Record<string, unknown>>(unwrap(await getResourceList(course.id)))
          map.set(
            course.id,
            body.map((item) => {
              const fileName = String(item.fileName ?? `资源 #${item.id ?? ''}`)
              const uploadedAt = new Date(String(item.uploadTime ?? item.createdAt ?? 0)).getTime()
              return {
                key: String(item.id ?? fileName),
                id: Number(item.id ?? 0),
                fileName,
                ext: extOf(fileName, String(item.fileType ?? '')),
                description: String(item.description ?? ''),
                visibleToAll: Boolean(item.visibleToAll),
                teachingClassId:
                  item.teachingClassId === null || item.teachingClassId === undefined
                    ? null
                    : Number(item.teachingClassId),
                lifecycleStatus: String(item.lifecycleStatus ?? 'PUBLISHED'),
                chapterId:
                  item.chapterId === null || item.chapterId === undefined
                    ? null
                    : Number(item.chapterId),
                uploadTimeText: fmtTime(item.uploadTime ?? item.createdAt),
                uploadedAt: Number.isFinite(uploadedAt) ? uploadedAt : 0,
              }
            }),
          )
        } catch (err) {
          logger.error(`加载课程 ${course.id} 资源失败`, err)
          failed.add(course.id)
          map.set(course.id, [])
        }
        try {
          const stats = unwrap(await getResourceStats(course.id)) as CourseResourceStats | null
          if (stats) statsMap.set(course.id, stats)
        } catch (err) {
          // 统计失败不影响资源列表：热度条只是附加信息
          logger.warn(`加载课程 ${course.id} 访问统计失败`, err)
        }
        await loadClassesForCourse(course.id)
      }),
    )
    resourcesByCourse.value = map
    statsByCourse.value = statsMap
    failedCourses.value = failed
  } catch (err) {
    logger.error('加载资源中心失败', err)
    error.value = '资源中心加载失败，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.resources-hub {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.res-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.res-filters {
  display: inline-flex;
  gap: 3px;
  padding: 4px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-chip);
  background: var(--glass-chip);
}

.res-filter {
  height: 30px;
  padding: 0 13px;
  border: 0;
  border-radius: var(--r-chip);
  background: transparent;
  color: var(--ink-3);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    background 0.16s ease,
    color 0.16s ease;
}

.res-filter b {
  margin-left: 4px;
  color: var(--ink-4);
  font-weight: 600;
}

.res-filter:hover {
  color: var(--ink);
}

.res-filter.is-active {
  background: var(--glass-ctl-hover);
  color: var(--ink);
  box-shadow: 0 1px 2px rgba(28, 38, 56, 0.08);
}

.res-filter.is-active b {
  color: var(--accent);
}

.res-search {
  height: 34px;
  width: 240px;
  padding: 0 12px;
  border: 1px solid var(--white-line);
  border-radius: var(--r-chip);
  background: var(--glass-ctl);
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
}

.res-search:focus {
  outline: none;
  border-color: var(--accent);
}

.res-groups {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* 分组卡自己撑边：.card 的 16px 内边距与外层 head / 空态各自的内边距叠了两层，
   一张「暂无资源」的课程卡因此做到 144px。这里清掉外层内边距，只留内容行自己的。
   用 body 前缀提高特异性，否则会被空间层的 .card 规则压回去。 */
body[data-app='ui'] .res-group {
  overflow: hidden;
  padding: 0;
}

.res-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 16px 9px;
}

.res-group-title {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.res-mark {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: var(--r-sm);
  background: var(--accent-soft);
  color: var(--accent);
}

.res-group-title h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
}

.res-group-title p {
  margin: 3px 0 0;
  color: var(--ink-4);
  font-size: 11.5px;
}

.res-group-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.res-note,
.res-empty {
  padding: 8px 16px 9px;
  border-top: 1px solid var(--line-soft);
  color: var(--ink-3);
  font-size: 12px;
}

.res-table {
  border: 0;
  border-top: 1px solid var(--line-soft);
  border-radius: var(--r-none);
}

.res-name {
  display: block;
  max-width: 460px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
}

.kp-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 12px;
  max-height: 260px;
  overflow: auto;
}

.form-row {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin: 10px 0;
  color: var(--ink-3);
  font-size: 12px;
}

.form-row .input {
  width: 100%;
}

.access-summary {
  margin: 14px 0 8px;
  padding: 12px 14px;
  border: 1px solid var(--line-soft);
  border-radius: var(--r-sm);
  background: var(--glass-ctl);
  color: var(--ink-2);
  font-size: 13px;
  line-height: 2;
}

.access-summary b {
  margin: 0 2px;
  color: var(--ink);
  font-size: 18px;
  font-weight: 650;
}

.kp-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-2);
}

@media (max-width: 760px) {
  .res-tools {
    width: 100%;
  }

  .res-search {
    width: 100%;
  }

  .res-group-head {
    align-items: flex-start;
    flex-direction: column;
  }

  .res-group-actions {
    width: 100%;
    justify-content: space-between;
  }

  .res-name {
    max-width: 200px;
  }
}
</style>
