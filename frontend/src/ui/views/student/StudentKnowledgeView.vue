<template>
  <section class="sk">
    <PageHead title="知识图谱">
      <template #actions>
        <label v-if="courses.length" class="sk-course-select">
          <span class="sr-only">选择课程</span>
          <select
            class="input"
            :value="activeCourseId"
            @change="switchCourse(($event.target as HTMLSelectElement).value)"
          >
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name }}
            </option>
          </select>
        </label>
        <button
          v-if="activeCourse"
          class="btn btn-ghost"
          @click="go(`/student/courses/${activeCourse.id}/graph`)"
        >
          在课程中打开
        </button>
      </template>
    </PageHead>

    <div class="sk-layout">
      <aside class="sk-rail" aria-label="课程图谱目录">
        <header class="sk-rail-head">
          <b>课程</b>
          <span>{{ courses.length }} 门</span>
        </header>
        <button
          v-for="course in courses"
          :key="course.id"
          class="sk-course"
          :class="{ 'is-active': course.id === activeCourseId }"
          @click="switchCourse(String(course.id))"
        >
          <span class="sk-course-icon" aria-hidden="true"><Icon name="book" /></span>
          <span class="sk-course-copy">
            <strong>{{ course.name }}</strong>
            <small>{{ course.teacher || course.semester || '课程图谱' }}</small>
          </span>
        </button>
        <div v-if="!courses.length && !loading" class="sk-rail-empty">还没有在学课程</div>
      </aside>

      <div class="sk-main">
        <div v-if="loading" class="card empty-state"><b>正在加载课程…</b></div>
        <div v-else-if="!courses.length" class="card empty-state">
          <span class="e-ico"><Icon name="graph" /></span>
          <b>还没有可查看的课程图谱</b>
          <p>先在课程中心加入课程，课程知识点同步后即可在这里查看关系图。</p>
        </div>
        <KnowledgeGraphTab
          v-else-if="activeCourseId"
          :key="activeCourseId"
          :course-id="activeCourseId"
          mode="student"
          embedded
        />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHead from '../../components/PageHead.vue'
import Icon from '../../components/Icon.vue'
import KnowledgeGraphTab from '../course/tabs/KnowledgeGraphTab.vue'
import { getCourses, type CourseCard } from '../../data/api'
import { useUi } from '../../composables/ui'
import logger from '@/utils/logger'

const route = useRoute()
const router = useRouter()
const { toast } = useUi()

const courses = ref<CourseCard[]>([])
const loading = ref(true)
const selectedId = ref(0)

const activeCourseId = computed(() => selectedId.value || 0)
const activeCourse = computed(() =>
  courses.value.find((course) => course.id === activeCourseId.value),
)

function pickCourseId(): number {
  const fromQuery = Number(route.query.courseId)
  if (fromQuery && courses.value.some((course) => course.id === fromQuery)) return fromQuery
  return courses.value[0]?.id || 0
}

function switchCourse(value: string) {
  const id = Number(value)
  if (!id || id === selectedId.value) return
  selectedId.value = id
}

function go(path: string) {
  router.push(path)
}

async function load() {
  loading.value = true
  try {
    courses.value = await getCourses('student')
    selectedId.value = pickCourseId()
  } catch (error) {
    logger.error('加载课程图谱失败', error)
    toast('课程列表加载失败，请稍后重试', 'danger')
  } finally {
    loading.value = false
  }
}

watch(
  () => route.query.courseId,
  () => {
    if (loading.value) return
    const id = Number(route.query.courseId)
    if (id && courses.value.some((course) => course.id === id) && id !== selectedId.value) {
      selectedId.value = id
    }
  },
)

onMounted(load)
</script>

<style scoped>
.sk {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}
.sk-course-select select {
  min-width: 190px;
}
.sk-layout {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  gap: var(--space-4);
  align-items: start;
}
.sk-rail {
  position: sticky;
  top: calc(var(--header-h) + var(--space-4));
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--surface);
}
.sk-rail-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: var(--space-1) var(--space-2) var(--space-2);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sk-rail-head b {
  color: var(--ink-2);
  font-size: var(--fs-meta);
  font-weight: 600;
}
.sk-course {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-2);
  border: 1px solid transparent;
  border-radius: var(--r-ctl);
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition:
    border-color 0.16s ease-out,
    background 0.16s ease-out;
}
.sk-course:hover {
  background: var(--surface-2);
}
.sk-course.is-active {
  border-color: color-mix(in srgb, var(--graph) 20%, var(--line));
  background: var(--graph-soft);
}
.sk-course-icon {
  flex: none;
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: var(--r-xs);
  background: var(--surface-3);
  color: var(--ink-2);
}
.sk-course.is-active .sk-course-icon {
  background: var(--graph-soft);
  color: var(--graph);
}
.sk-course-icon .icon {
  width: 14px;
  height: 14px;
}
.sk-course-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.sk-course-copy strong {
  overflow: hidden;
  color: var(--ink);
  font-size: var(--fs-meta);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sk-course-copy small {
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sk-rail-empty {
  padding: var(--space-3);
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sk-main {
  min-width: 0;
}
.sk-main :deep(.kpi-grid) {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
@media (max-width: 1200px) {
  .sk-main :deep(.kpi-grid) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 1000px) {
  .sk-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .sk-rail {
    position: static;
    flex-direction: row;
    flex-wrap: wrap;
  }
  .sk-rail-head {
    width: 100%;
  }
  .sk-course {
    flex: 1 1 180px;
  }
}
</style>
