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
      <div class="sk-main">
        <div v-if="loading" class="card empty-state"><b>正在加载课程…</b></div>
        <div v-else-if="!courses.length" class="card empty-state">
          <span class="e-ico"><Icon name="graph" /></span>
          <b>还没有可查看的课程图谱</b>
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
import PageHead from '../../../design/components/PageHead.vue'
import Icon from '../../../design/components/Icon.vue'
import KnowledgeGraphTab from '../../course/views/tabs/KnowledgeGraphTab.vue'
import { getCourses, type CourseCard } from '../../course/api/index'
import { useUi } from '../../../design/composables/ui'
import logger from '@/shared/utils/logger'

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
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-4);
  align-items: start;
}
.sk-main {
  min-width: 0;
}
</style>
