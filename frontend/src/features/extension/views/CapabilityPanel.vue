<template>
  <section v-if="visibleActions.length" class="capability-panel">
    <header v-if="title" class="capability-head">
      <h3>{{ title }}</h3>
      <span v-if="visibleActions.length > 1" class="chip chip-mute">
        {{ visibleActions.length }} 项
      </span>
    </header>

    <label
      v-if="!fixedCourseId && showCoursePicker && courseOptions.length"
      class="capability-course"
    >
      <span>课程</span>
      <select class="input" :value="contextCourseId" @change="onContextCourseChange($event)">
        <option v-for="opt in courseOptions" :key="opt.id" :value="opt.id">
          {{ opt.label }}
        </option>
      </select>
    </label>

    <div class="capability-grid" :class="{ 'is-single': visibleActions.length === 1 }">
      <article v-for="action in visibleActions" :key="action.id" class="card capability-card">
        <header class="card-head">
          <div>
            <h4>{{ action.label }}</h4>
          </div>
          <button
            class="btn btn-sm btn-primary"
            :disabled="busyId === action.id || !ready(action)"
            @click="run(action)"
          >
            {{ busyId === action.id ? '处理中…' : actionVerb(action) }}
          </button>
        </header>

        <div v-if="visibleParams(action).length" class="capability-fields">
          <label v-for="param in visibleParams(action)" :key="param.key">
            <span>{{ param.label }}</span>
            <select
              v-if="paramOptions(action, param).length"
              v-model="state(action)[param.key]"
              class="input"
              @change="onParamChange(action, param.key)"
            >
              <option value="">请选择</option>
              <option
                v-for="opt in paramOptions(action, param)"
                :key="opt.value"
                :value="opt.value"
              >
                {{ opt.label }}
              </option>
            </select>
            <input
              v-else
              v-model.trim="state(action)[param.key]"
              class="input"
              :inputmode="param.text ? 'text' : 'numeric'"
              :placeholder="param.text ? '请输入' : '请输入 ID'"
            />
          </label>
        </div>

        <div v-if="fieldsFor(action).length" class="capability-fields is-body">
          <label
            v-for="field in fieldsFor(action)"
            :key="field.key"
            :class="{
              'is-wide':
                field.kind === 'textarea' ||
                field.kind === 'json' ||
                field.kind === 'multiselect' ||
                field.kind === 'checkbox',
            }"
          >
            <span>{{ field.label }}</span>
            <select v-if="field.kind === 'select'" v-model="state(action)[field.key]" class="input">
              <option value="">{{ field.required ? '请选择' : '不指定' }}</option>
              <option
                v-for="opt in fieldOptions(action, field)"
                :key="opt.value"
                :value="opt.value"
              >
                {{ opt.label }}
              </option>
            </select>
            <select
              v-else-if="field.kind === 'multiselect'"
              v-model="state(action)[field.key]"
              class="input"
              multiple
              size="4"
            >
              <option
                v-for="opt in fieldOptions(action, field)"
                :key="opt.value"
                :value="opt.value"
              >
                {{ opt.label }}
              </option>
            </select>
            <textarea
              v-else-if="field.kind === 'textarea' || field.kind === 'json'"
              v-model="state(action)[field.key]"
              class="input"
              rows="4"
              spellcheck="false"
            ></textarea>
            <input
              v-else-if="field.kind === 'checkbox'"
              v-model="state(action)[field.key]"
              type="checkbox"
            />
            <input
              v-else
              v-model="state(action)[field.key]"
              class="input"
              :type="inputType(field)"
              step="any"
            />
          </label>
        </div>

        <pre
          v-if="results[action.id]"
          class="capability-result"
          :class="{ 'is-error': errors[action.id] }"
          aria-live="polite"
          >{{ results[action.id] }}</pre>
      </article>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { getActivePinia } from 'pinia'
const props = withDefaults(
  defineProps<{
    actionIds?: string[]
    courseId?: number | string | null
    title?: string
  }>(),
  { actionIds: undefined, courseId: null, title: '' },
)
import request from '@/shared/api/request'
import { unwrap } from '@/shared/utils/response'
import { getAllMyCourses } from '@/features/course/api/course'
import { optionList, questionKind } from '@/shared/utils/assignmentQuestions'
import { useUi } from '@/design/composables/ui'

import {
  BODY_FIELDS,
  F,
  PARAM_ID_SOURCES,
  defs,
  type ActionDef,
  type CourseOption,
  type FieldDef,
  type OptionItem,
  type ParamDef,
  type Role,
} from './extensionsConfig'

function emptyContext(): Record<string, Array<Record<string, unknown>>> {
  return {
    teachingClasses: [],
    students: [],
    chapters: [],
    chapterItems: [],
    tasks: [],
    submissions: [],
    examPapers: [],
    examSessions: [],
    questions: [],
    groups: [],
    topics: [],
    posts: [],
    resources: [],
    knowledgePoints: [],
    activities: [],
    applications: [],
    reports: [],
    variants: [],
    quizAttempts: [],
    paths: [],
    nodes: [],
    appeals: [],
    picks: [],
  }
}

const ui = getActivePinia() ? useUi() : null
const busyId = ref('')
const results = reactive<Record<string, string>>({})
const errors = reactive<Record<string, boolean>>({})
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const forms = reactive<Record<string, Record<string, any>>>({})
const courseOptions = ref<Array<{ id: string; label: string }>>([])
const catalogOptions = ref<Array<{ id: string; label: string }>>([])
const contextCourseId = ref('')
const context = reactive<Record<string, Array<Record<string, unknown>>>>(emptyContext())
const adminData = reactive<Record<string, Array<Record<string, unknown>>>>({
  courses: [],
  teachers: [],
  definitions: [],
  tenants: [],
})

const currentRole = computed<Role>(() => {
  const value = String(ui?.role.value || 'student').toLowerCase()
  return value === 'teacher' || value === 'admin' ? value : 'student'
})

function allowed(action: ActionDef): boolean {
  return !action.roles || action.roles.includes(currentRole.value)
}

const fixedCourseId = computed(() =>
  props.courseId != null && String(props.courseId) !== '' ? String(props.courseId) : '',
)

const visibleActions = computed(() => {
  const picked = props.actionIds?.length
    ? props.actionIds
        .map((id) => defs.find((item) => item.id === id))
        .filter((item): item is ActionDef => Boolean(item))
    : defs
  return picked.filter(allowed)
})

const showCoursePicker = computed(() =>
  visibleActions.value.some((action) =>
    (action.params || []).some((param) => param.key === 'courseId'),
  ),
)

function labelOf(row: Record<string, unknown>, keys: string[]): string {
  for (const key of keys) {
    const value = row[key]
    if (value !== null && value !== undefined && String(value).trim()) return String(value)
  }
  return ''
}

function toIdOptions(
  rows: Array<Record<string, unknown>>,
  label: (row: Record<string, unknown>) => string,
  valueKey = 'id',
): OptionItem[] {
  return rows
    .filter((row) => row[valueKey] !== null && row[valueKey] !== undefined)
    .map((row) => ({ value: String(row[valueKey]), label: label(row) }))
}

function optionsForSource(source: string, action?: ActionDef): OptionItem[] {
  switch (source) {
    case 'course':
      return courseOptions.value.map((item) => ({ value: item.id, label: item.label }))
    case 'catalogDefs':
      return catalogOptions.value.map((item) => ({ value: item.id, label: item.label }))
    case 'globalCourses':
      return toIdOptions(adminData.courses, (row) => {
        const teacher = labelOf(row, ['teacher_name'])
        return `${labelOf(row, ['name'])} · #${String(row.id)}${teacher ? ` · ${teacher}` : ''}`
      })
    case 'teachers':
      return toIdOptions(
        adminData.teachers,
        (row) => `${labelOf(row, ['name', 'username'])} · #${String(row.id)}`,
      )
    case 'tenants':
      return toIdOptions(
        adminData.tenants,
        (row) => `${labelOf(row, ['name'])} · #${String(row.id)}`,
      )
    case 'students':
      return toIdOptions(context.students, (row) => {
        const no = labelOf(row, ['studentNo'])
        return `${labelOf(row, ['name'])} · #${String(row.id)}${no ? ` · ${no}` : ''}`
      })
    case 'teachingClasses':
      return toIdOptions(
        context.teachingClasses,
        (row) => `${labelOf(row, ['name'])} · #${String(row.id)}`,
      )
    case 'chapters':
      return toIdOptions(
        context.chapters,
        (row) => `${labelOf(row, ['title'])} · #${String(row.id)}`,
      )
    case 'chapterItems':
      return toIdOptions(
        context.chapterItems,
        (row) => `${labelOf(row, ['title', 'item_type'])} · #${String(row.id)}`,
      )
    case 'quizItems':
      return toIdOptions(
        context.chapterItems.filter((row) => row.item_type === 'QUIZ'),
        (row) => `${labelOf(row, ['title'])} · #${String(row.id)}`,
      )
    case 'tasks':
      return toIdOptions(context.tasks, (row) => `${labelOf(row, ['title'])} · #${String(row.id)}`)
    case 'submissions':
      return toIdOptions(
        context.submissions,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['student_name'])} · 作业 #${String(row.task_id ?? '')}`,
      )
    case 'examPapers':
      return toIdOptions(
        context.examPapers,
        (row) => `${labelOf(row, ['title'])} · #${String(row.id)}`,
      )
    case 'examSessions':
      return toIdOptions(
        context.examSessions,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['student_name'])} · ${labelOf(row, ['status'])} · 试卷 #${String(row.exam_paper_id ?? '')}`,
      )
    case 'questions':
      return toIdOptions(
        context.questions,
        (row) => `#${String(row.id)} · ${labelOf(row, ['content'])}`,
      )
    case 'groups':
      return toIdOptions(context.groups, (row) => `${labelOf(row, ['name'])} · #${String(row.id)}`)
    case 'topics':
      return toIdOptions(context.topics, (row) => `${labelOf(row, ['title'])} · #${String(row.id)}`)
    case 'posts':
      return toIdOptions(
        context.posts,
        (row) => `#${String(row.id)} · ${labelOf(row, ['content'])}`,
      )
    case 'resources':
      return toIdOptions(
        context.resources,
        (row) => `${labelOf(row, ['file_name'])} · #${String(row.id)}`,
      )
    case 'knowledgePoints':
      return context.knowledgePoints
        .filter((row) => labelOf(row, ['name']))
        .map((row) => ({ value: labelOf(row, ['name']), label: labelOf(row, ['name']) }))
    case 'applications':
      return toIdOptions(
        context.applications,
        (row) =>
          `#${String(row.id)} · 学生 #${String(row.student_id ?? '')} · ${labelOf(row, ['status'])}`,
      )
    case 'reports':
      return toIdOptions(
        context.reports,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['period_type'])} ${labelOf(row, ['period_start'])}~${labelOf(row, ['period_end'])}`,
      )
    case 'activities':
      return context.activities
        .filter((row) => row.id !== null && row.id !== undefined)
        .map((row) => ({
          value: String(row.id),
          label: labelOf(row, ['label']) || `活动 #${String(row.id)}`,
        }))
    case 'rush':
      return optionsForSource('activities').filter((opt, index) => {
        const row = context.activities[index]
        return row?.type === 'rush'
      })
    case 'activitiesByType': {
      const type = action ? String(state(action).type || '') : ''
      return context.activities
        .filter((row) => !type || row.type === type)
        .filter((row) => row.id !== null && row.id !== undefined)
        .map((row) => ({
          value: String(row.id),
          label: labelOf(row, ['label']) || `活动 #${String(row.id)}`,
        }))
    }
    case 'variants':
      return toIdOptions(
        context.variants,
        (row) => `#${String(row.id)} · ${labelOf(row, ['content'])}`,
      )
    case 'quizAttempts':
      return toIdOptions(
        context.quizAttempts,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['student_name'])} · 任务点 #${String(row.item_id ?? '')} · 第 ${String(row.attempt_no ?? '')} 次 · ${labelOf(row, ['status'])}`,
      )
    case 'paths':
      return toIdOptions(
        context.paths,
        (row) =>
          `${labelOf(row, ['path_name'])} · #${String(row.id)} · ${labelOf(row, ['status'])}`,
      )
    case 'nodes':
      return toIdOptions(
        context.nodes,
        (row) =>
          `${labelOf(row, ['title'])} · #${String(row.id)} · 路径 #${String(row.learning_path_id ?? '')}`,
      )
    case 'appeals':
      return toIdOptions(
        context.appeals,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['student_name'])} · ${labelOf(row, ['component'])} · ${labelOf(row, ['status'])}`,
      )
    case 'picks':
      return toIdOptions(
        context.picks,
        (row) =>
          `#${String(row.id)} · ${labelOf(row, ['student_name'])} · 第 ${String(row.round ?? '')} 轮`,
      )
    case 'target': {
      const type = action ? String(state(action).targetType || 'TASK') : 'TASK'
      if (type === 'QUIZ') return optionsForSource('quizItems', action)
      if (type === 'CHAPTER_ITEM') {
        const quizIds = new Set(optionsForSource('quizItems', action).map((opt) => opt.value))
        return optionsForSource('chapterItems', action).filter((opt) => !quizIds.has(opt.value))
      }
      if (type === 'RESOURCE') return optionsForSource('resources', action)
      return optionsForSource('tasks', action)
    }
    default:
      return []
  }
}

function paramSource(action: ActionDef, param: ParamDef): string {
  if (param.key === 'courseId') return 'course'
  if (param.key === 'studentId') return 'students'
  if (param.key === 'groupId') return 'groups'
  if (param.key === 'id') return PARAM_ID_SOURCES[action.id] || ''
  return ''
}

function paramOptions(action: ActionDef, param: ParamDef): OptionItem[] {
  if (action.id === 'activity-class' && param.key === 'type') {
    return [
      { value: 'signin', label: '签到' },
      { value: 'vote', label: '投票' },
      { value: 'rush', label: '抢答' },
      { value: 'quiz', label: '课堂测验' },
    ]
  }
  const source = paramSource(action, param)
  return source ? optionsForSource(source, action) : []
}

const quizQuestions = ref<Array<Record<string, unknown>>>([])

function quizAnswerFields(): FieldDef[] {
  return quizQuestions.value.map((q, index) => {
    const type = String(q.type || '')
    const rawOptions =
      q.options == null
        ? null
        : typeof q.options === 'string'
          ? q.options
          : JSON.stringify(q.options)
    const kind = questionKind({ type, options: rawOptions })
    const opts =
      kind === 'fill' || kind === 'essay' ? [] : optionList({ type, options: rawOptions })
    const label = `第 ${index + 1} 题 · ${String(q.content || '')}`
    if (kind === 'fill' || kind === 'essay')
      return F(String(q.id), label, 'text', { required: false })
    const judge = /TRUE|JUDGE|判断/i.test(type)
    const values = opts.map((opt, index) =>
      judge ? (index === 0 ? 'true' : 'false') : String.fromCharCode(65 + index),
    )
    const optionLabels: Record<string, string> = {}
    opts.forEach((opt, index) => {
      optionLabels[values[index]] = judge ? opt.text : `${opt.key}. ${opt.text}`
    })
    return F(String(q.id), label, kind === 'multiple' ? 'multiselect' : 'select', {
      options: values,
      optionLabels,
      required: false,
    })
  })
}

function fieldsFor(action: ActionDef): FieldDef[] {
  if (action.id === 'quiz-submit' && quizQuestions.value.length) return quizAnswerFields()
  return BODY_FIELDS[action.id] || []
}

function fieldOptions(action: ActionDef, field: FieldDef): OptionItem[] {
  if (field.options) {
    return field.options.map((opt) => ({
      value: opt,
      label: field.optionLabels?.[opt] || opt,
    }))
  }
  return field.source ? optionsForSource(field.source, action) : []
}

function defaultValue(field: FieldDef): unknown {
  if (field.kind === 'checkbox') return field.default === true
  if (field.kind === 'multiselect') return Array.isArray(field.default) ? [...field.default] : []
  if (field.default !== undefined && field.default !== null) return String(field.default)
  return ''
}

function ensureDefaults(action: ActionDef) {
  const s = state(action)
  const isQuery = action.method === 'GET'
  for (const param of action.params || []) {
    if (param.key === 'courseId' && fixedCourseId.value) {
      s[param.key] = fixedCourseId.value
      continue
    }
    if (!isQuery) continue
    const opts = paramOptions(action, param)
    if (!opts.length) continue
    const cur = String(s[param.key] ?? '')
    if (!cur) {
      s[param.key] = opts[0].value
    }
  }
  // 写操作绝不替用户挑第一个选项：课程/教师/学生/定义等 ID 一旦默认选中，
  // 一次误点就会改到真实对象（如批处理把 4178 直接移交给第一个教师）。
  // 只有查询动作保留首项预选以便快速查看；写操作依赖显式选择或字段自身 default。
  if (!isQuery) return
  for (const field of fieldsFor(action)) {
    const opts = fieldOptions(action, field)
    if (!opts.length) continue
    if (field.kind === 'multiselect') {
      const cur = s[field.key]
      if (!Array.isArray(cur) || cur.length === 0) s[field.key] = [opts[0].value]
    } else if (field.kind === 'select') {
      const cur = String(s[field.key] ?? '')
      if (!cur) s[field.key] = opts[0].value
    }
  }
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function state(action: ActionDef): Record<string, any> {
  if (!forms[action.id]) {
    const initial: Record<string, unknown> = {}
    for (const param of action.params || []) initial[param.key] = ''
    for (const field of fieldsFor(action)) initial[field.key] = defaultValue(field)
    forms[action.id] = initial
    ensureDefaults(action)
  }
  return forms[action.id]
}

function isBlank(value: unknown): boolean {
  if (Array.isArray(value)) return value.length === 0
  return value === null || value === undefined || String(value).trim() === ''
}

function ready(action: ActionDef): boolean {
  if ((action.params || []).some((param) => isBlank(state(action)[param.key]))) return false
  return fieldsFor(action)
    .filter((field) => field.required)
    .every((field) => !isBlank(state(action)[field.key]))
}

function inputType(field: FieldDef): string {
  if (field.kind === 'number') return 'number'
  if (field.kind === 'date') return 'date'
  return 'text'
}

function requestPath(action: ActionDef): string {
  let url = action.path
  for (const param of action.params || []) {
    url = url.replace(`{${param.key}}`, encodeURIComponent(String(state(action)[param.key]).trim()))
  }
  return url
}

function parseTags(value: unknown): string[] {
  return String(value ?? '')
    .split(/[,，\s]+/)
    .map((item) => item.trim())
    .filter(Boolean)
}

function parseNumberList(value: unknown): number[] {
  return parseTags(value)
    .map((item) => Number(item))
    .filter((item) => Number.isFinite(item))
}

function buildBody(action: ActionDef): Record<string, unknown> {
  const s = state(action)
  switch (action.id) {
    case 'quiz-submit': {
      const answers: Record<string, unknown> = {}
      for (const field of fieldsFor(action)) {
        const raw = s[field.key]
        if (field.kind === 'multiselect') {
          const picked = (Array.isArray(raw) ? raw : []).map(String).filter(Boolean).sort()
          if (picked.length) answers[field.key] = picked.join(',')
        } else if (!isBlank(raw)) {
          answers[field.key] = String(raw).trim()
        }
      }
      return { answers }
    }
    case 'qa-graph':
      return { question: String(s.question || ''), courseId: Number(s.courseId) }
    case 'attendance-mark':
      return {
        records: [
          {
            studentId: Number(s.studentId),
            status: String(s.status || 'PRESENT'),
            reason: String(s.reason || ''),
          },
        ],
      }
    case 'thresholds':
      return {
        items: [
          {
            dimension: String(s.dimension || 'FINAL_SCORE'),
            warn: Number(s.warn),
            critical: Number(s.critical),
          },
        ],
      }
    case 'rush-config':
      return {
        scoreRule: [{ rank: Number(s.rank), score: Number(s.score) }],
        round: Number(s.round || 1),
        parentId: isBlank(s.parentId) ? null : Number(s.parentId),
      }
    case 'group-attachment':
      return {
        content: String(s.content || ''),
        attachmentUrls: parseTags(s.attachmentUrls),
      }
    case 'push-subscribe':
      return {
        endpoint: String(s.endpoint || '').trim(),
        p256dh: String(s.p256dh || '').trim(),
        auth: String(s.auth || '').trim(),
        categories: parseTags(s.categories),
      }
    case 'scorm-import':
      return { items: [{ identifier: String(s.identifier || '').trim() }] }
    case 'sync-roster':
      return {
        adapter: String(s.adapter || 'FILE'),
        rows: [{ studentNo: String(s.studentNo || '').trim() }],
      }
    case 'sync-grades':
      return {
        adapter: String(s.adapter || 'FILE'),
        rows: [{ studentNo: String(s.studentNo || '').trim(), score: Number(s.score) }],
      }
    case 'admin-batch-teacher':
      return {
        items: [{ courseId: Number(s.courseId), teacherId: Number(s.teacherId) }],
      }
    case 'admin-batch-withdraw':
      return { courseId: Number(s.courseId) }
    case 'admin-batch-recycle':
      return { definitionIds: parseNumberList(s.definitionIds) }
    case 'random-pick':
      return {
        teachingClassId: isBlank(s.teachingClassId) ? null : Number(s.teachingClassId),
        activityId: isBlank(s.activityId) ? null : Number(s.activityId),
        round: Number(s.round || 1),
      }
    case 'path-generate': {
      const body: Record<string, unknown> = {
        availableMinutesPerDay: Number(s.availableMinutesPerDay || 60),
        goal: String(s.goal || '').trim(),
      }
      if (!isBlank(s.targetKnowledgePointId)) {
        body.targetKnowledgePointId = Number(s.targetKnowledgePointId)
      }
      return body
    }
    default:
      break
  }

  const body: Record<string, unknown> = {}
  for (const field of fieldsFor(action)) {
    const raw = s[field.key]
    if (field.kind === 'checkbox') {
      body[field.key] = Boolean(raw)
      continue
    }
    if (field.kind === 'number') {
      if (!isBlank(raw)) body[field.key] = Number(raw)
      continue
    }
    if (field.kind === 'tags') {
      body[field.key] = parseTags(raw)
      continue
    }
    if (field.kind === 'numberList') {
      body[field.key] = parseNumberList(raw)
      continue
    }
    if (field.kind === 'multiselect') {
      body[field.key] = (Array.isArray(raw) ? raw : []).map(String).filter(Boolean)
      continue
    }
    if (field.kind === 'json') {
      body[field.key] = JSON.parse(String(raw || '{}'))
      continue
    }
    if (isBlank(raw)) continue
    const text = String(raw).trim()
    body[field.key] = field.key === 'id' || field.key.endsWith('Id') ? Number(text) : text
  }
  return body
}

function visibleParams(action: ActionDef): ParamDef[] {
  const params = action.params || []
  if (!fixedCourseId.value) return params
  return params.filter((param) => param.key !== 'courseId')
}

function isFileAction(action: ActionDef): boolean {
  return (
    action.method === 'GET' &&
    (action.path.endsWith('/xlsx') || action.path.includes('/qti/export/'))
  )
}

function actionVerb(action: ActionDef): string {
  if (isFileAction(action)) return '下载'
  if (action.method === 'GET') return '查询'
  if (action.method === 'DELETE') return '删除'
  return '提交'
}

function triggerDownload(blob: Blob, action: ActionDef) {
  const ext = action.path.endsWith('/xlsx') ? 'xlsx' : 'xml'
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `${action.id}-${Date.now()}.${ext}`
  link.click()
  URL.revokeObjectURL(link.href)
}

async function run(action: ActionDef) {
  busyId.value = action.id
  errors[action.id] = false
  try {
    const url = requestPath(action)
    if (isFileAction(action)) {
      const blob = await request.get(url, { responseType: 'blob' })
      triggerDownload(blob as unknown as Blob, action)
      results[action.id] = '文件已开始下载'
      return
    }
    const data = fieldsFor(action).length ? buildBody(action) : undefined
    let response: unknown
    if (action.method === 'GET') response = await request.get(url)
    else if (action.method === 'POST') response = await request.post(url, data)
    else if (action.method === 'PUT') response = await request.put(url, data)
    else if (action.method === 'PATCH') response = await request.patch(url, data)
    else response = await request.delete(url)
    const payload = unwrap(response)
    results[action.id] = JSON.stringify(payload, null, 2)
    if (action.method !== 'GET') {
      if (action.id === 'quiz-start' && payload && typeof payload === 'object') {
        const created = (payload as Record<string, unknown>).id
        const submitAction = defs.find((item) => item.id === 'quiz-submit')
        if (created != null && submitAction) state(submitAction).id = String(created)
      }
      await refreshCourseContext()
    }
  } catch (error) {
    errors[action.id] = true
    const err = error as { response?: { data?: unknown }; message?: string }
    results[action.id] = JSON.stringify(
      err?.response?.data || { message: err?.message || '请求失败' },
      null,
      2,
    )
  } finally {
    busyId.value = ''
  }
}

async function loadQuizSession(sessionId: string) {
  quizQuestions.value = []
  if (!sessionId) return
  try {
    const response = await request.get(`/chapter-quiz-sessions/${encodeURIComponent(sessionId)}`)
    const data = unwrap(response) as { questions?: Array<Record<string, unknown>> }
    if (String(state(defs.find((item) => item.id === 'quiz-submit')!).id || '') === sessionId) {
      quizQuestions.value = Array.isArray(data?.questions) ? data.questions : []
    }
  } catch {
    quizQuestions.value = []
  }
}

watch(
  () => forms['quiz-submit']?.id,
  (value) => {
    void loadQuizSession(String(value || ''))
  },
)

function applyContextDefaults() {
  for (const action of defs) {
    if (forms[action.id]) ensureDefaults(action)
  }
}

async function refreshCourseContext() {
  const courseId = contextCourseId.value
  if (!courseId) return
  try {
    const response = await request.get(`/extension/workbench/course/${courseId}`)
    const data = unwrap(response) as Record<string, Array<Record<string, unknown>>>
    for (const key of Object.keys(context)) {
      context[key] = Array.isArray(data[key]) ? data[key] : []
    }
  } catch {
    // 刷新参考数据失败不覆盖当前表单与已有结果
  }
}

async function loadCourseContext(courseId: string) {
  if (!ui || !courseId) return
  try {
    const response = await request.get(`/extension/workbench/course/${courseId}`)
    const data = unwrap(response) as Record<string, Array<Record<string, unknown>>>
    for (const key of Object.keys(context)) {
      context[key] = Array.isArray(data[key]) ? data[key] : []
    }
    contextCourseId.value = String(courseId)
    for (const [actionId, form] of Object.entries(forms)) {
      const action = defs.find((item) => item.id === actionId)
      if (!action) continue
      for (const param of action.params || []) {
        if (paramSource(action, param) && param.key !== 'courseId') form[param.key] = ''
      }
      for (const field of fieldsFor(action)) {
        if (field.source) form[field.key] = defaultValue(field)
      }
    }
    applyContextDefaults()
  } catch {
    for (const key of Object.keys(context)) context[key] = []
  }
}

function onContextCourseChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  void loadCourseContext(value)
}

function onParamChange(action: ActionDef, key: string) {
  const s = state(action)
  if (key === 'courseId' && String(s.courseId || '') !== contextCourseId.value) {
    void loadCourseContext(String(s.courseId || ''))
  }
  if (action.id === 'activity-class' && key === 'type') {
    s.id = ''
    ensureDefaults(action)
  }
}

async function loadCourses() {
  try {
    if (currentRole.value === 'student') {
      const response = await request.get('/courses/enrolled', { params: { page: 1, size: 100 } })
      const payload = unwrap(response) as {
        list?: Array<Record<string, unknown>>
        records?: Array<Record<string, unknown>>
      }
      const rows = Array.isArray(payload?.list)
        ? payload.list
        : Array.isArray(payload?.records)
          ? payload.records
          : []
      const ids = Array.from(
        new Set(
          rows
            .filter((row) => row.isActive !== false && row.approvalStatus !== 'REJECTED')
            .map((row) => Number(row.courseId))
            .filter((id) => Number.isFinite(id) && id > 0),
        ),
      )
      const items: Array<{ id: string; label: string }> = []
      for (const id of ids) {
        let name = `课程 ${id}`
        try {
          const detail = await request.get(`/courses/${id}`)
          name = String((unwrap(detail) as Record<string, unknown>)?.name || name)
        } catch {
          // 课程详情不可读时仍保留课程 ID 供下拉选择
        }
        items.push({ id: String(id), label: name })
      }
      courseOptions.value = items
      return
    }
    if (currentRole.value === 'admin') {
      const response = await request.get('/courses', { params: { page: 1, size: 100 } })
      const payload = unwrap(response) as {
        list?: Array<Record<string, unknown>>
        records?: Array<Record<string, unknown>>
      }
      const rows = Array.isArray(payload?.list)
        ? payload.list
        : Array.isArray(payload?.records)
          ? payload.records
          : []
      courseOptions.value = rows
        .filter((row) => row.id != null)
        .map((row) => ({
          id: String(row.id),
          label: String(row.name || row.label || `课程 ${String(row.id)}`),
        }))
      return
    }
    const rows = (await getAllMyCourses()) as CourseOption[]
    courseOptions.value = rows
      .filter((item) => item.id != null)
      .map((item) => ({
        id: String(item.id),
        label: String(item.name || item.label || `课程 ${item.id}`),
      }))
  } catch {
    courseOptions.value = []
  }
}

async function loadCatalog() {
  try {
    const response = await request.get('/courses/catalog')
    const rows = unwrap(response) as Array<Record<string, unknown>>
    catalogOptions.value = rows
      .filter((row) => row.definition_id != null)
      .map((row) => ({
        id: String(row.definition_id),
        label: `${labelOf(row, ['code'])} · ${labelOf(row, ['name'])}`,
      }))
  } catch {
    catalogOptions.value = []
  }
}

async function loadAdminContext() {
  if (currentRole.value !== 'admin') return
  try {
    const response = await request.get('/extension/workbench/admin')
    const data = unwrap(response) as Record<string, Array<Record<string, unknown>>>
    for (const key of Object.keys(adminData)) {
      adminData[key] = Array.isArray(data[key]) ? data[key] : []
    }
    applyContextDefaults()
  } catch {
    for (const key of Object.keys(adminData)) adminData[key] = []
  }
}

const CONTEXT_SOURCES = new Set([
  'students',
  'teachingClasses',
  'chapters',
  'chapterItems',
  'quizItems',
  'tasks',
  'submissions',
  'examPapers',
  'examSessions',
  'questions',
  'groups',
  'topics',
  'posts',
  'resources',
  'knowledgePoints',
  'applications',
  'reports',
  'variants',
  'quizAttempts',
  'paths',
  'nodes',
  'appeals',
  'picks',
  'activities',
  'rush',
  'target',
])
const ADMIN_SOURCES = new Set(['globalCourses', 'teachers', 'tenants'])

function fieldsForActions(): Array<{ source?: string }> {
  return visibleActions.value.flatMap((action) => fieldsFor(action))
}

const needsCourseContext = computed(
  () =>
    Boolean(fixedCourseId.value) ||
    visibleActions.value.some(
      (action) =>
        action.path.includes('{courseId}') ||
        (action.params || []).some(
          (param) => param.key !== 'courseId' && PARAM_ID_SOURCES[action.id],
        ) ||
        fieldsFor(action).some((field) => field.source && CONTEXT_SOURCES.has(field.source)),
    ),
)
const needsCourseOptions = computed(() =>
  visibleActions.value.some(
    (action) =>
      !fixedCourseId.value &&
      ((action.params || []).some((param) => param.key === 'courseId') ||
        fieldsFor(action).some(
          (field) => field.source === 'course' || field.source === 'globalCourses',
        )),
  ),
)
const needsAdminContext = computed(
  () =>
    currentRole.value === 'admin' &&
    fieldsForActions().some((field) => field.source && ADMIN_SOURCES.has(field.source)),
)

async function refresh() {
  if (!ui) return
  if (fixedCourseId.value) {
    await loadCourseContext(fixedCourseId.value)
    if (needsAdminContext.value) await loadAdminContext()
    return
  }
  if (needsCourseOptions.value || needsAdminContext.value) await loadCourses()
  if (visibleActions.value.some((action) => action.id.startsWith('catalog-'))) await loadCatalog()
  if (needsAdminContext.value) await loadAdminContext()
  if (needsCourseContext.value && courseOptions.value.length) {
    await loadCourseContext(courseOptions.value[0].id)
  }
}

watch(currentRole, async () => {
  await refresh()
})

watch(fixedCourseId, async (value) => {
  if (!value) return
  for (const action of visibleActions.value) {
    if (forms[action.id] && (action.params || []).some((param) => param.key === 'courseId')) {
      forms[action.id].courseId = value
    }
  }
  await loadCourseContext(value)
})

onMounted(async () => {
  await refresh()
})
</script>

<style scoped>
.capability-panel {
  display: grid;
  gap: 12px;
}
.capability-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.capability-head h3 {
  margin: 0;
  font-size: var(--fs-title);
}
.capability-course {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--fs-meta);
  color: var(--ink-3);
}
.capability-course select {
  min-width: 180px;
}
.capability-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 12px;
}
.capability-grid.is-single {
  grid-template-columns: minmax(0, 1fr);
}
.capability-card {
  display: grid;
  gap: 10px;
  align-content: start;
}
.capability-card h4 {
  margin: 0;
}
.capability-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 8px;
}
.capability-fields.is-body {
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
}
.capability-fields label {
  display: grid;
  gap: 4px;
  align-content: start;
  font-size: var(--fs-meta);
  color: var(--ink-3);
}
.capability-fields label.is-wide {
  grid-column: 1 / -1;
}
.capability-fields label input[type='checkbox'] {
  width: 16px;
  height: 16px;
  justify-self: start;
}
.capability-fields textarea {
  font-family: inherit;
  font-size: 12px;
  resize: vertical;
}
.capability-fields select[multiple] {
  min-height: 84px;
}
.capability-result {
  margin: 0;
  max-height: 240px;
  overflow: auto;
  padding: 8px;
  border-radius: var(--r-ctl);
  background: rgba(16, 111, 99, 0.06);
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
.capability-result.is-error {
  background: rgba(190, 60, 60, 0.08);
}
</style>
