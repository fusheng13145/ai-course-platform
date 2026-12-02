<template>
  <section class="notices-body">
    <div class="tabs page-tabs" role="tablist" aria-label="通知与提醒">
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'notices' }"
        role="tab"
        :aria-selected="activeTab === 'notices'"
        @click="activeTab = 'notices'"
      >
        通知公告
      </button>
      <button
        class="btn btn-sm"
        :class="{ 'is-active': activeTab === 'reminders' }"
        role="tab"
        :aria-selected="activeTab === 'reminders'"
        data-testid="notices-reminders-tab"
        @click="activeTab = 'reminders'"
      >
        催交提醒
      </button>
    </div>

    <template v-if="activeTab === 'notices'">
      <section class="card table-card">
        <header class="card-head">
          <div>
            <h2>发布公告</h2>
          </div>
        </header>
        <div class="form-grid publish-grid">
          <label class="field"
            ><span>受众类型 *</span>
            <select v-model="form.audienceType" class="input" data-testid="notice-audience">
              <option value="course">课程（全部在读学生 + 授课教师）</option>
              <option value="teachingClass">教学班（班成员 + 主讲）</option>
              <option value="adminClass">行政班（在册学生 + 班主任）</option>
            </select>
          </label>
          <label v-if="form.audienceType === 'course'" class="field"
            ><span>课程 *</span>
            <select v-model="form.courseId" class="input">
              <option :value="null" disabled>请选择课程</option>
              <option v-for="course in courses" :key="String(course.id)" :value="course.id">
                {{ course.name }}（#{{ course.id }}）
              </option>
            </select>
          </label>
          <template v-if="form.audienceType === 'teachingClass'">
            <label class="field"
              ><span>课程 *</span>
              <select v-model="form.tcCourseId" class="input">
                <option :value="null" disabled>先选课程</option>
                <option v-for="course in courses" :key="String(course.id)" :value="course.id">
                  {{ course.name }}（#{{ course.id }}）
                </option>
              </select>
            </label>
            <label class="field"
              ><span>教学班 *</span>
              <select v-model="form.teachingClassId" class="input" :disabled="!form.tcCourseId">
                <option :value="null" disabled>
                  {{ form.tcCourseId ? '请选择教学班' : '先选课程' }}
                </option>
                <option v-for="tc in tcOptions" :key="String(tc.id)" :value="tc.id">
                  {{ tc.name }}
                </option>
              </select>
            </label>
          </template>
          <label v-if="form.audienceType === 'adminClass'" class="field"
            ><span>行政班 *</span>
            <select v-model="form.adminClassId" class="input">
              <option :value="null" disabled>请选择行政班</option>
              <option v-for="ac in adminClasses" :key="String(ac.id)" :value="ac.id">
                {{ ac.name }}（{{ ac.studentCount ?? 0 }} 人）
              </option>
            </select>
          </label>
          <label class="field span-2"
            ><span>标题 *</span>
            <input
              v-model="form.title"
              class="input"
              data-testid="notice-title"
              placeholder="公告标题"
            />
          </label>
          <label class="field span-2"
            ><span>正文 *</span>
            <textarea
              v-model="form.content"
              class="input textarea"
              data-testid="notice-content"
              rows="4"
              placeholder="公告正文；发布后按受众扇出到站内通知（去重）"
            ></textarea>
          </label>
          <label class="field span-2"
            ><span>附件</span>
            <AnnouncementAttachmentPicker v-model="form.attachments" />
          </label>
          <label class="field"
            ><span>定时发布（留空立即发布）</span>
            <input v-model="form.publishAt" class="input" type="datetime-local" />
          </label>
          <label class="checkbox-field">
            <input v-model="form.pinned" type="checkbox" />
            <span>置顶公告</span>
          </label>
        </div>
        <p v-if="publishError" class="form-error" role="alert">{{ publishError }}</p>
        <div class="publish-actions">
          <button
            class="btn btn-primary"
            :disabled="publishing"
            data-testid="notice-publish"
            @click="publish"
          >
            {{ publishing ? '发布中…' : '发布公告' }}
          </button>
          <span class="hint-inline">受众在发布时去重；非受众不可见（403）。</span>
        </div>
      </section>

      <section class="card table-card">
        <header class="card-head">
          <div>
            <h2>
              公告记录 <span class="chip chip-mute">{{ total }} 条</span>
            </h2>
          </div>
          <div class="filter-row class-tools">
            <input
              v-model="keyword"
              class="input search-input"
              type="search"
              placeholder="搜索标题 / 正文"
              aria-label="搜索公告"
              @keyup.enter="loadAnnouncements(true)"
            />
            <select
              v-model="targetType"
              class="input filter-select"
              aria-label="按受众类型筛选"
              @change="loadAnnouncements(true)"
            >
              <option :value="''">全部类型</option>
              <option value="course">课程</option>
              <option value="teachingClass">教学班</option>
              <option value="adminClass">行政班</option>
            </select>
            <select
              v-model="status"
              class="input filter-select"
              aria-label="按发布状态筛选"
              @change="loadAnnouncements(true)"
            >
              <option value="">全部状态</option>
              <option value="PUBLISHED">已发布</option>
              <option value="SCHEDULED">待发布</option>
              <option value="WITHDRAWN">已撤回</option>
            </select>
            <button class="btn btn-sm" :disabled="loading" @click="loadAnnouncements(true)">
              {{ loading ? '查询中…' : '查询' }}
            </button>
          </div>
        </header>
        <div v-if="rows.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>标题 / 正文摘要</th>
                <th class="w-140">受众</th>
                <th class="w-96">状态</th>
                <th class="w-140">发布人</th>
                <th class="w-140">发布时间</th>
                <th class="w-180">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in rows"
                :key="String(row.id)"
                class="clickable-row"
                @click="openAnnouncement(row.id)"
              >
                <td>
                  <b>{{ row.title || '—' }}</b>
                  <small class="cell-sub">{{ brief(row.content) }}</small>
                </td>
                <td>{{ audienceLabel(row) }}</td>
                <td>
                  <span class="chip" :class="statusChip(row.status)">{{
                    statusLabel(row.status)
                  }}</span>
                  <small v-if="row.pinned" class="cell-sub">置顶</small>
                </td>
                <td>{{ row.publisherRole || '—' }} #{{ row.publisherId ?? '—' }}</td>
                <td>{{ briefTime(row.publishAt || row.createdAt) }}</td>
                <td>
                  <div class="row-actions" @click.stop>
                    <button class="btn btn-sm btn-ghost" @click="openEdit(row)">编辑</button>
                    <button
                      class="btn btn-sm btn-ghost"
                      :disabled="row.status === 'WITHDRAWN'"
                      @click="togglePin(row)"
                    >
                      {{ row.pinned ? '取消置顶' : '置顶' }}
                    </button>
                    <button
                      v-if="row.status !== 'WITHDRAWN'"
                      class="btn btn-sm btn-ghost danger-text"
                      @click="askWithdraw(row)"
                    >
                      撤回
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else-if="loading" class="empty-state compact"><b>正在加载公告…</b></div>
        <div v-else class="empty-state compact">
          <b>暂无公告</b>
          <p>发布后会按受众扇出到站内通知。</p>
        </div>
        <footer v-if="total > pageSize" class="card-foot">
          <span>第 {{ page }} 页 · 共 {{ total }} 条</span>
          <div class="pager">
            <button class="btn btn-sm" :disabled="page <= 1 || loading" @click="turnPage(page - 1)">
              上一页
            </button>
            <button
              class="btn btn-sm"
              :disabled="page * pageSize >= total || loading"
              @click="turnPage(page + 1)"
            >
              下一页
            </button>
          </div>
        </footer>
      </section>
    </template>

    <RemindersPanel v-else />

    <AnnouncementDetailModal v-model:open="detailOpen" :announcement-id="detailId" />

    <Modal v-model:open="editOpen" title="编辑公告" width="560px">
      <div class="form-grid">
        <label class="field span-2"
          ><span>标题 *</span>
          <input v-model="editForm.title" class="input" maxlength="200" />
        </label>
        <label class="field span-2"
          ><span>正文 *</span>
          <textarea v-model="editForm.content" class="input textarea" rows="6"></textarea>
        </label>
        <label class="field span-2"
          ><span>附件</span>
          <AnnouncementAttachmentPicker v-model="editForm.attachments" />
        </label>
      </div>
      <p v-if="editError" class="form-error">{{ editError }}</p>
      <template #footer>
        <button class="btn btn-ghost" @click="editOpen = false">取消</button>
        <button class="btn btn-primary" :disabled="savingEdit" @click="saveEdit">
          {{ savingEdit ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal v-model:open="withdrawOpen" title="撤回公告" width="460px">
      <p class="modal-text">
        撤回后该公告立即从受众列表与详情消失，已扇出的站内提醒也会清理，且不可恢复。确定撤回？
      </p>
      <template #footer>
        <button class="btn btn-ghost" @click="withdrawOpen = false">取消</button>
        <button class="btn btn-danger" :disabled="withdrawing" @click="doWithdraw">
          {{ withdrawing ? '撤回中…' : '确定撤回' }}
        </button>
      </template>
    </Modal>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useUi } from '../../composables/ui'
import RemindersPanel from './RemindersPanel.vue'
import AnnouncementDetailModal from '../../components/AnnouncementDetailModal.vue'
import AnnouncementAttachmentPicker from '../../components/AnnouncementAttachmentPicker.vue'
import Modal from '../../components/Modal.vue'
import {
  setAnnouncementPinned,
  updateAnnouncement,
  withdrawAnnouncement,
  type AnnouncementAttachment,
} from '@/api/announcement'
import {
  getAllAnnouncements,
  getColleges,
  getMajors,
  getOrgAdminClasses,
  getTeachingClassesByCourse,
  publishAnnouncement,
} from '@/api/admin'
import { getCourseCatalog } from '../../data/api'
import { pickList, unwrap } from '@/utils/response'

interface NoticeRow {
  id?: number | string
  title?: string
  content?: string
  courseId?: number | string | null
  teachingClassId?: number | string | null
  adminClassId?: number | string | null
  publisherId?: number | string | null
  publisherRole?: string
  status?: string
  pinned?: boolean
  publishAt?: string
  withdrawnAt?: string
  createdAt?: string
  read?: boolean
  attachments?: AnnouncementAttachment[]
}

interface OptionRow {
  id?: number | string
  name?: string
  studentCount?: number | null
}

const { toast } = useUi()
const activeTab = ref<'notices' | 'reminders'>('notices')
const detailOpen = ref(false)
const detailId = ref<number | string | null>(null)

const rows = ref<NoticeRow[]>([])
const page = ref(1)
const pageSize = 10
const total = ref(0)
const loading = ref(false)
const keyword = ref('')
const targetType = ref('')
const status = ref('')

const courses = ref<OptionRow[]>([])
const adminClasses = ref<OptionRow[]>([])
const tcOptions = ref<OptionRow[]>([])

const publishing = ref(false)
const publishError = ref('')
const form = reactive({
  audienceType: 'course' as 'course' | 'teachingClass' | 'adminClass',
  courseId: null as number | string | null,
  tcCourseId: null as number | string | null,
  teachingClassId: null as number | string | null,
  adminClassId: null as number | string | null,
  title: '',
  content: '',
  publishAt: '',
  pinned: false,
  attachments: [] as AnnouncementAttachment[],
})

const editOpen = ref(false)
const editing = ref<NoticeRow | null>(null)
const editForm = reactive({ title: '', content: '', attachments: [] as AnnouncementAttachment[] })
const editorError = ref('')
const editError = editorError
const savingEdit = ref(false)
const withdrawOpen = ref(false)
const withdrawTarget = ref<NoticeRow | null>(null)
const withdrawing = ref(false)

watch(
  () => form.tcCourseId,
  async (courseId) => {
    form.teachingClassId = null
    tcOptions.value = []
    if (courseId) {
      const payload = unwrap(await getTeachingClassesByCourse(courseId))
      tcOptions.value = pickList<OptionRow>(payload)
    }
  },
)

function errorText(error: unknown, fallback: string): string {
  const err = error as { response?: { data?: { message?: string } }; message?: string } | null
  return err?.response?.data?.message || fallback
}

function brief(text: unknown): string {
  const raw = String(text ?? '')
  return raw.length > 60 ? raw.slice(0, 60) + '…' : raw
}

function briefTime(text: unknown): string {
  return (
    String(text ?? '')
      .replace('T', ' ')
      .slice(0, 16) || '—'
  )
}

function audienceLabel(row: NoticeRow): string {
  if (row.courseId != null) return `课程 #${row.courseId}`
  if (row.teachingClassId != null) return `教学班 #${row.teachingClassId}`
  if (row.adminClassId != null) return `行政班 #${row.adminClassId}`
  return '—'
}

async function loadAnnouncements(resetPage = false) {
  if (resetPage) page.value = 1
  loading.value = true
  try {
    const payload = unwrap(
      await getAllAnnouncements({
        page: page.value,
        size: pageSize,
        targetType: targetType.value || undefined,
        status: status.value || undefined,
        keyword: keyword.value.trim() || undefined,
      }),
    )
    const envelope = payload as { records?: NoticeRow[]; total?: number }
    rows.value = pickList<NoticeRow>(payload)
    total.value = Number(envelope?.total ?? rows.value.length)
  } catch (error) {
    toast(errorText(error, '公告列表加载失败'), 'danger')
  } finally {
    loading.value = false
  }
}

function turnPage(next: number) {
  page.value = next
  void loadAnnouncements()
}

function openAnnouncement(id?: number | string) {
  if (id == null) return
  detailId.value = id
  detailOpen.value = true
}

async function publish() {
  const title = form.title.trim()
  const content = form.content.trim()
  if (!title || !content) {
    publishError.value = '标题与正文必填'
    return
  }
  const body: Record<string, unknown> = { title, content }
  if (form.audienceType === 'course') {
    if (!form.courseId) {
      publishError.value = '请选择课程'
      return
    }
    body.courseId = form.courseId
  } else if (form.audienceType === 'teachingClass') {
    if (!form.teachingClassId) {
      publishError.value = '请选择教学班'
      return
    }
    body.teachingClassId = form.teachingClassId
  } else {
    if (!form.adminClassId) {
      publishError.value = '请选择行政班'
      return
    }
    body.adminClassId = form.adminClassId
  }
  if (form.publishAt) body.publishAt = form.publishAt
  if (form.pinned) body.pinned = true
  if (form.attachments.length) body.attachments = form.attachments
  publishing.value = true
  publishError.value = ''
  try {
    await publishAnnouncement(body)
    toast(
      form.publishAt ? '公告已排期，到点自动发布并扇出通知' : '公告已发布，已按受众扇出通知',
      'ok',
    )
    Object.assign(form, { title: '', content: '', publishAt: '', pinned: false, attachments: [] })
    await loadAnnouncements(true)
  } catch (error) {
    publishError.value = errorText(error, '发布失败，请稍后重试')
  } finally {
    publishing.value = false
  }
}

function statusLabel(value?: string): string {
  if (value === 'SCHEDULED') return '待发布'
  if (value === 'WITHDRAWN') return '已撤回'
  return '已发布'
}

function statusChip(value?: string): string {
  if (value === 'SCHEDULED') return 'chip-warn'
  if (value === 'WITHDRAWN') return 'chip-mute'
  return 'chip-ok'
}

function openEdit(row: NoticeRow) {
  if (row.status === 'WITHDRAWN') {
    toast('已撤回公告不能编辑', 'warn')
    return
  }
  editing.value = row
  editForm.title = String(row.title ?? '')
  editForm.content = String(row.content ?? '')
  editForm.attachments = [...(row.attachments ?? [])]
  editorError.value = ''
  editOpen.value = true
}

async function saveEdit() {
  if (!editing.value?.id) return
  if (!editForm.title.trim() || !editForm.content.trim()) {
    editorError.value = '标题与正文必填'
    return
  }
  savingEdit.value = true
  editorError.value = ''
  try {
    await updateAnnouncement(editing.value.id, {
      title: editForm.title.trim(),
      content: editForm.content.trim(),
      attachments: editForm.attachments,
    })
    toast('公告已保存', 'ok')
    editOpen.value = false
    await loadAnnouncements()
  } catch (error) {
    editorError.value = errorText(error, '保存失败')
  } finally {
    savingEdit.value = false
  }
}

async function togglePin(row: NoticeRow) {
  if (!row.id) return
  try {
    await setAnnouncementPinned(row.id, !row.pinned)
    toast(row.pinned ? '已取消置顶' : '已置顶', 'ok')
    await loadAnnouncements()
  } catch (error) {
    toast(errorText(error, '置顶操作失败'), 'danger')
  }
}

function askWithdraw(row: NoticeRow) {
  withdrawTarget.value = row
  withdrawOpen.value = true
}

async function doWithdraw() {
  if (!withdrawTarget.value?.id) return
  withdrawing.value = true
  try {
    await withdrawAnnouncement(withdrawTarget.value.id)
    toast('公告已撤回，受众提醒已清理', 'ok')
    withdrawOpen.value = false
    await loadAnnouncements()
  } catch (error) {
    toast(errorText(error, '撤回失败'), 'danger')
  } finally {
    withdrawing.value = false
  }
}

async function loadPickers() {
  try {
    const [catalog, adminClassPayload] = await Promise.all([
      getCourseCatalog(),
      getOrgAdminClasses({}),
    ])
    courses.value = (catalog || []).map((row) => ({ id: row.id, name: row.name }))
    adminClasses.value = pickList<OptionRow>(unwrap(adminClassPayload))
    void getColleges
    void getMajors
  } catch (error) {
    toast(errorText(error, '受众选项加载失败'), 'danger')
  }
}

onMounted(() => {
  void loadAnnouncements()
  void loadPickers()
})
</script>

<style scoped>
.notices-body {
  display: grid;
  gap: 14px;
}
.clickable-row {
  cursor: pointer;
}
.clickable-row:hover td {
  background: var(--surface-2);
}
.publish-grid {
  padding: 12px 16px;
}
.class-tools {
  width: auto;
  justify-content: flex-end;
}
.search-input {
  width: 200px;
  height: 30px;
}
.filter-select {
  width: 130px;
  height: 30px;
}
.publish-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 16px 14px;
}
.checkbox-field {
  display: flex;
  align-items: center;
  gap: 8px;
  align-self: end;
  padding-bottom: 8px;
}
.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
</style>
