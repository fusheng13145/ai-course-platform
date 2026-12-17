<template>
  <section class="course-resources" aria-label="课程资料">
    <div class="course-tab-bar">
      <div>
        <h2>
          课程资料 <span class="chip chip-mute">{{ resources.length }} 个</span>
        </h2>
      </div>
      <div class="course-tab-actions">
        <button class="btn btn-ghost" type="button" :disabled="loading" @click="refresh">
          刷新
        </button>
      </div>
    </div>

    <div v-if="error" class="callout danger" role="alert">
      <span>{{ error }}</span>
      <button class="btn btn-sm" type="button" :disabled="loading" @click="refresh">重试</button>
    </div>

    <div v-else class="card">
      <div v-if="resources.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>文件名称</th>
              <th class="w-96">类型</th>
              <th class="w-160">归属章节</th>
              <th class="w-140">上传时间</th>
              <th class="w-128 th-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, index) in resources" :key="rowKey(row, index)">
              <td>
                <button
                  class="res-name res-link"
                  type="button"
                  :title="`预览 ${row.fileName || '未命名资源'}`"
                  @click="openPreview(row)"
                >
                  {{ row.fileName || '未命名资源' }}
                </button>
              </td>
              <td>
                <span class="chip" :class="kindOf(row).cls">{{ kindOf(row).label }}</span>
              </td>
              <td>{{ chapterTitle(row.chapterId) }}</td>
              <td>{{ formatTime(row.uploadTime) }}</td>
              <td>
                <div class="row-actions">
                  <button class="text-btn" type="button" @click="openPreview(row)">预览</button>
                  <button
                    class="text-btn"
                    type="button"
                    :disabled="downloadingId === row.id"
                    @click="download(row)"
                  >
                    {{ downloadingId === row.id ? '下载中…' : '下载' }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-else-if="loading" class="empty-state compact"><b>正在加载课程资料…</b></div>
      <div v-else class="empty-state compact">
        <span class="e-ico"><Icon name="file" /></span>
        <b>本课程暂无资料</b>
      </div>
    </div>

    <ResourcePreviewDialog v-model:open="previewOpen" :resource="previewRow" />
  </section>
  <CapabilityPanel
    title="资源推荐与反馈"
    :course-id="props.courseId"
    :action-ids="['resource-recommend', 'resource-click']"
  />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, onMounted, ref, watch } from 'vue'
import ResourcePreviewDialog from '../ResourcePreviewDialog.vue'
import Icon from '../../../../design/components/Icon.vue'
import chapterApi from '@/features/course/api/chapter'
import resourceApi from '@/features/resource/api/resource'
import { useUi } from '../../../../design/composables/ui'
import { unwrap } from '@/shared/utils/response'
import { downloadResourceFile } from '@/features/resource/utils/resourceFiles'
import { normalizeOutline, type ChapterOutline } from '@/shared/utils/chapterOutline'

interface ResourceRow {
  id: number | string
  chapterId?: number | string | null
  fileName?: string
  fileType?: string
  uploadTime?: string | null
}
interface PreviewTarget {
  id: number | string
  fileName?: string
  fileType?: string
}

/** 学生「资料」页签：与教师端同一端点（GET /resources/course/{id}），预览与下载都走站内鉴权。 */
const props = defineProps<{ courseId: number }>()
const ui = useUi()

const resources = ref<ResourceRow[]>([])
const outline = ref<ChapterOutline | null>(null)
const loading = ref(false)
const error = ref('')
const downloadingId = ref<number | string | null>(null)
const previewOpen = ref(false)
const previewRow = ref<PreviewTarget | null>(null)

const chapterTitles = computed(() => {
  const map = new Map<number, string>()
  const walk = (rows: ChapterOutline['chapters']) =>
    rows.forEach((chapter) => {
      map.set(chapter.id, chapter.title)
      walk(chapter.children)
    })
  walk(outline.value?.chapters || [])
  return map
})

function rowKey(row: ResourceRow, index: number): string {
  return String(row.id ?? index)
}

function chapterTitle(chapterId?: number | string | null): string {
  if (chapterId == null || chapterId === '') return '课程资料'
  return chapterTitles.value.get(Number(chapterId)) || '已归章节'
}

function kindOf(row: ResourceRow): { label: string; cls: string } {
  const type = String(row.fileType || '').toLowerCase()
  const ext =
    String(row.fileName || '')
      .split('.')
      .pop()
      ?.toLowerCase() || ''
  if (type.startsWith('video/') || ['mp4', 'webm', 'mov', 'm4v'].includes(ext)) {
    return { label: '视频', cls: 'chip-info' }
  }
  if (type === 'application/pdf' || ext === 'pdf') return { label: 'PDF', cls: 'chip-mute' }
  if (type.startsWith('image/') || ['png', 'jpg', 'jpeg', 'gif', 'webp'].includes(ext)) {
    return { label: '图片', cls: 'chip-mute' }
  }
  if (['doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'md'].includes(ext)) {
    return { label: '文档', cls: 'chip-mute' }
  }
  return { label: '文件', cls: 'chip-mute' }
}

/** 无上传时间时如实写「未知」，不伪造日期 */
function formatTime(value?: string | null): string {
  if (!value) return '上传时间未知'
  return String(value).replace('T', ' ').slice(0, 16)
}

function openPreview(row: ResourceRow) {
  previewRow.value = { id: row.id, fileName: row.fileName, fileType: row.fileType }
  previewOpen.value = true
}

async function download(row: ResourceRow) {
  if (downloadingId.value === row.id) return
  downloadingId.value = row.id
  try {
    await downloadResourceFile(row.id, row.fileName)
  } catch {
    ui.toast('资源下载失败（可能未选该课或文件已移除），请稍后重试', 'danger')
  } finally {
    downloadingId.value = null
  }
}

async function load() {
  if (!props.courseId) return
  loading.value = true
  error.value = ''
  try {
    // 空数组＝确实没有资源；非数组＝响应形状变了，按失败态呈现，不把「读不到」画成「没有」
    const body = unwrap(await resourceApi.getResourceList(props.courseId))
    if (!Array.isArray(body)) throw new Error('资源列表响应格式无效')
    resources.value = body as ResourceRow[]
  } catch {
    resources.value = []
    error.value = '课程资料加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function loadOutline() {
  try {
    outline.value = normalizeOutline(unwrap(await chapterApi.getStudentOutline(props.courseId)))
  } catch {
    outline.value = null
  }
}

function refresh() {
  void load()
  void loadOutline()
}

onMounted(refresh)
watch(() => props.courseId, refresh)
</script>

<style scoped>
.course-resources {
  display: grid;
  gap: 12px;
}
.res-link {
  border: 0;
  padding: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.res-link:hover,
.res-link:focus-visible {
  color: var(--accent);
  text-decoration: underline;
}
</style>
