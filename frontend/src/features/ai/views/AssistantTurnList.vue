<template>
  <div class="sa-turns">
    <article v-if="!messages.length" class="sa-turn sa-turn-ai">
      <span class="sa-avatar ai" aria-hidden="true">
        <img :src="brandMark" alt="" />
      </span>
      <div class="sa-bubble">
        <p class="sa-text">{{ greetingText }}</p>
      </div>
    </article>
    <article
      v-for="(message, index) in messages"
      :key="index"
      :class="['sa-turn', `sa-turn-${message.role}`]"
    >
      <span v-if="message.role === 'ai'" class="sa-avatar ai" aria-hidden="true">
        <img :src="brandMark" alt="" />
      </span>
      <div class="sa-bubble">
        <div v-if="message.content" class="sa-text">
          <AiMarkdown v-if="message.role === 'ai'" :text="message.content" />
          <template v-else>{{ message.content }}</template>
          <span v-if="message.streaming" class="sa-caret"></span>
        </div>
        <div v-if="message.streaming && !message.content" class="sa-thinking">
          <span class="sa-dot"></span><span class="sa-dot"></span><span class="sa-dot"></span>
          <span>{{ scopeId ? '正在思考并调用知识图谱…' : '正在思考…' }}</span>
        </div>
        <div v-if="message.failed" class="sa-fail">
          <span>{{ message.failure || '回答失败，请稍后重试。' }}</span>
          <button class="text-btn" @click="emit('retry', index)">重试</button>
        </div>
        <div v-if="message.sources?.length" class="sa-sources">
          <button
            v-for="(source, sourceIndex) in message.sources"
            :key="sourceIndex"
            class="sa-source"
            @click="emit('open-source', source)"
          >
            <span class="sa-source-no" aria-hidden="true">{{ sourceIndex + 1 }}</span>
            <span class="sa-source-copy">
              <b>{{ source.documentName || `资料 ${sourceIndex + 1}` }}</b>
              <span v-if="source.snippet">{{ source.snippet }}</span>
              <span v-if="source.locator" class="sa-source-locator">
                {{ locatorLabel(source.locator) }}
              </span>
            </span>
            <span v-if="source.relevanceScore != null" class="sa-source-score">
              {{ formatScore(source.relevanceScore) }}
            </span>
          </button>
        </div>
        <div
          v-if="
            message.role === 'ai' &&
            !message.streaming &&
            message.content &&
            index === messages.length - 1
          "
          class="sa-actions"
        >
          <span v-if="message.stopped" class="sa-stopped">已停止生成</span>
          <button class="sa-action" @click="emit('copy', message)">复制</button>
          <button class="sa-action" @click="emit('regenerate', index)">重新生成</button>
        </div>
      </div>
      <span v-if="message.role === 'user'" class="sa-avatar user" aria-hidden="true">{{
        userInitial
      }}</span>
    </article>
  </div>
</template>

<script setup lang="ts">
import AiMarkdown from '../components/AiMarkdown.vue'
import type { QaSourcePayload } from '@/features/ai/api/ai'
import type { AssistantMessage } from './assistantTypes'

defineProps<{
  messages: AssistantMessage[]
  brandMark: string
  userInitial: string
  greetingText: string
  scopeId: number
}>()

const emit = defineEmits<{
  (e: 'open-source', source: QaSourcePayload): void
  (e: 'retry', index: number): void
  (e: 'regenerate', index: number): void
  (e: 'copy', message: AssistantMessage): void
}>()

function formatScore(value: number): string {
  const score = Number(value)
  if (!Number.isFinite(score)) return ''
  return score <= 1 ? score.toFixed(2) : String(Math.round(score))
}

function locatorLabel(locator: {
  page?: number | null
  charStart?: number
  charEnd?: number
  chunkNo?: number
  precise?: boolean
}): string {
  const page = locator.page
  if (page != null) return `第 ${page} 页`
  if (locator.charStart != null && locator.charEnd != null) {
    return locator.precise
      ? `第 ${locator.charStart}–${locator.charEnd} 字`
      : `第 ${locator.chunkNo ?? 1} 段`
  }
  return locator.chunkNo != null ? `第 ${locator.chunkNo} 段` : ''
}
</script>

<style scoped>
.sa-turns {
  max-width: 760px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.sa-turn {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}
.sa-turn-user {
  justify-content: flex-end;
}
.sa-avatar {
  flex: none;
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border-radius: var(--r-circle);
  background: var(--surface-2);
  color: var(--ink-3);
  font-size: var(--fs-meta);
  font-weight: 600;
}
.sa-avatar.ai {
  background: var(--surface);
  color: var(--ink-3);
}
.sa-avatar.ai img {
  width: 20px;
  height: 20px;
  object-fit: contain;
}
.sa-avatar.user {
  background: linear-gradient(150deg, #f0d9bd, #dcb78c);
  color: #5c4022;
}
.sa-avatar .icon {
  width: 14px;
  height: 14px;
}
.sa-bubble {
  min-width: 0;
  max-width: 78%;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.sa-turn-ai .sa-bubble {
  padding: 12px 14px;
  border: 1px solid var(--white-line, var(--line));
  border-radius: var(--r-xs) var(--r-bubble) var(--r-bubble) var(--r-bubble);
  background: var(--glass-2, var(--surface));
  box-shadow: var(--sh-card);
}
.sa-turn-user .sa-bubble {
  align-items: flex-end;
}
.sa-text {
  margin: 0;
  color: var(--ink);
  font-size: 14px;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.sa-turn-user .sa-text {
  padding: 10px 14px;
  border-radius: var(--r-bubble) var(--r-bubble) 6px var(--r-bubble);
  background: linear-gradient(160deg, #178578, #0c5c52);
  color: #fff;
  box-shadow: 0 8px 20px rgba(16, 111, 99, 0.22);
}
.sa-turn-ai .sa-text {
  white-space: normal;
}
.sa-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
}
.sa-action {
  border: 0;
  background: transparent;
  padding: 2px 6px;
  border-radius: var(--r-sm);
  color: var(--ink-3);
  font-size: 12px;
  cursor: pointer;
}
.sa-action:hover {
  background: var(--glass-ctl);
  color: var(--ink);
}
.sa-stopped {
  color: var(--ink-3);
  font-size: 12px;
}
.sa-caret {
  display: inline-block;
  width: 2px;
  height: 1.05em;
  margin-left: 2px;
  vertical-align: -0.15em;
  background: var(--ai);
  animation: saCaret 0.9s step-end infinite;
}
@keyframes saCaret {
  50% {
    opacity: 0;
  }
}
.sa-thinking {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--ink-3);
  font-size: var(--fs-meta);
}
.sa-thinking span:last-child {
  margin-left: 4px;
}
.sa-dot {
  width: 4px;
  height: 4px;
  border-radius: var(--r-circle);
  background: var(--ink-3);
  animation: saDot 1.1s infinite ease-in-out;
}
.sa-dot:nth-child(2) {
  animation-delay: 0.16s;
}
.sa-dot:nth-child(3) {
  animation-delay: 0.32s;
}
@keyframes saDot {
  0%,
  70%,
  100% {
    opacity: 0.28;
    transform: translateY(0);
  }
  35% {
    opacity: 1;
    transform: translateY(-2px);
  }
}
.sa-fail {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  color: var(--ink-2);
  font-size: var(--fs-meta);
}
.sa-source-locator {
  display: block;
  margin-top: 2px;
  font-size: var(--fs-meta);
  color: var(--ink-3);
}

.sa-sources {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.sa-source {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  border: 1px solid rgba(16, 111, 99, 0.12);
  border-radius: var(--r-sm);
  background: var(--accent-soft);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast) ease;
}
.sa-source:hover {
  background: color-mix(in srgb, var(--accent) 12%, transparent);
}
.sa-source-no {
  flex: none;
  width: 18px;
  height: 18px;
  display: grid;
  place-items: center;
  border-radius: var(--r-xs);
  background: var(--glass-ctl-hover, #fff);
  color: var(--accent);
  font-size: 10px;
  font-weight: 700;
}
.sa-source-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.sa-source-score {
  margin-left: auto;
  flex: none;
  color: var(--accent);
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.sa-source b {
  color: var(--ink-2);
  font-size: var(--fs-meta);
  font-weight: 600;
}
.sa-source-copy > span {
  display: -webkit-box;
  overflow: hidden;
  color: var(--ink-3);
  font-size: var(--fs-meta);
  line-height: 1.55;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
</style>
