<!-- 量规逐项给分（L0-05）：输入分项得分，合计由父组件回填总分 -->
<template>
  <div class="rubric-editor">
    <div v-for="criterion in criteria" :key="criterion.id" class="rubric-row">
      <div class="rubric-name">
        <strong>{{ criterion.name }}</strong>
        <em>满分 {{ criterion.maxScore }}</em>
        <p v-if="criterion.description" class="rubric-desc">{{ criterion.description }}</p>
      </div>
      <input
        :value="scores[String(criterion.id)] ?? ''"
        class="input rubric-input"
        type="number"
        min="0"
        :max="criterion.maxScore"
        step="0.5"
        placeholder="0"
        @input="updateScore(criterion.id, ($event.target as HTMLInputElement).value)"
      />
    </div>
    <div class="rubric-total">
      <span>量规合计</span>
      <strong>{{ total }}</strong>
      <span>/ {{ maxTotal }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { TaskRubricCriterion } from '@/features/assessment/api/task'

const props = defineProps<{
  criteria: TaskRubricCriterion[]
  scores: Record<string, number | string>
}>()

const emit = defineEmits<{
  (event: 'update:scores', value: Record<string, number | string>): void
}>()

const maxTotal = computed(() =>
  props.criteria.reduce((sum, criterion) => sum + Number(criterion.maxScore || 0), 0),
)

const total = computed(() =>
  props.criteria.reduce((sum, criterion) => {
    const value = Number(props.scores[String(criterion.id)] ?? 0)
    return sum + (Number.isFinite(value) ? value : 0)
  }, 0),
)

function updateScore(id: number, raw: string) {
  emit('update:scores', { ...props.scores, [String(id)]: raw })
}
</script>

<style scoped>
.rubric-editor {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.rubric-row {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
}
.rubric-name {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.rubric-name em,
.rubric-desc {
  color: var(--ink-3);
  font-style: normal;
  font-size: 12px;
  margin: 0;
}
.rubric-input {
  width: 96px;
  flex: none;
}
.rubric-total {
  display: flex;
  gap: 6px;
  align-items: baseline;
  justify-content: flex-end;
  border-top: 1px solid var(--line-1);
  padding-top: 10px;
}
</style>
