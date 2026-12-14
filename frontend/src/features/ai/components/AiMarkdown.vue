<template>
  <div class="ai-md">
    <template v-for="(block, index) in blocks" :key="index">
      <div v-if="block.type === 'code'" class="ai-md-code">
        <span class="ai-md-code-head">
          <span>{{ block.language || 'text' }}</span>
          <button type="button" class="ai-md-copy" @click="copyCode(block.content, index)">
            {{ copiedIndex === index ? '已复制' : '复制' }}
          </button>
        </span>
        <pre class="ai-md-code-body"><code>{{ block.content }}</code></pre>
      </div>

      <component :is="headingTag(block.level)" v-else-if="block.type === 'heading'" class="ai-md-h">
        <template v-for="(token, tokenIndex) in block.tokens" :key="tokenIndex">
          <strong v-if="token.type === 'strong'">{{ token.text }}</strong>
          <em v-else-if="token.type === 'em'">{{ token.text }}</em>
          <code v-else-if="token.type === 'code'" class="ai-md-inline-code">{{ token.text }}</code>
          <template v-else>{{ token.text }}</template>
        </template>
      </component>

      <ul v-else-if="block.type === 'list'" class="ai-md-list" :class="{ ordered: block.ordered }">
        <li v-for="(item, itemIndex) in block.items" :key="itemIndex">
          <template v-for="(token, tokenIndex) in item" :key="tokenIndex">
            <strong v-if="token.type === 'strong'">{{ token.text }}</strong>
            <em v-else-if="token.type === 'em'">{{ token.text }}</em>
            <code v-else-if="token.type === 'code'" class="ai-md-inline-code">{{
              token.text
            }}</code>
            <template v-else>{{ token.text }}</template>
          </template>
        </li>
      </ul>

      <blockquote v-else-if="block.type === 'quote'" class="ai-md-quote">
        <template v-for="(token, tokenIndex) in block.tokens" :key="tokenIndex">
          <strong v-if="token.type === 'strong'">{{ token.text }}</strong>
          <em v-else-if="token.type === 'em'">{{ token.text }}</em>
          <code v-else-if="token.type === 'code'" class="ai-md-inline-code">{{ token.text }}</code>
          <template v-else>{{ token.text }}</template>
        </template>
      </blockquote>

      <p v-else class="ai-md-p">
        <template v-for="(token, tokenIndex) in block.tokens" :key="tokenIndex">
          <strong v-if="token.type === 'strong'">{{ token.text }}</strong>
          <em v-else-if="token.type === 'em'">{{ token.text }}</em>
          <code v-else-if="token.type === 'code'" class="ai-md-inline-code">{{ token.text }}</code>
          <template v-else>{{ token.text }}</template>
        </template>
      </p>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseAiMarkdown } from '@/features/ai/utils/aiMarkdown'

const props = defineProps<{ text: string }>()

const blocks = computed(() => parseAiMarkdown(props.text))
const copiedIndex = ref(-1)

function headingTag(level: number) {
  return level <= 1 ? 'h3' : 'h4'
}

async function copyCode(content: string, index: number) {
  try {
    await navigator.clipboard.writeText(content)
    copiedIndex.value = index
    window.setTimeout(() => {
      if (copiedIndex.value === index) copiedIndex.value = -1
    }, 1600)
  } catch {
    // 剪贴板不可用时保留原文供用户手动选择
  }
}
</script>

<style scoped>
.ai-md {
  display: flex;
  flex-direction: column;
  gap: 8px;
  line-height: 1.7;
  word-break: break-word;
}
.ai-md-p,
.ai-md-h,
.ai-md-list,
.ai-md-quote {
  margin: 0;
}
.ai-md-h {
  font-weight: 700;
  color: var(--ink);
}
.ai-md-list {
  padding-left: 20px;
}
.ai-md-list.ordered {
  list-style: decimal;
}
.ai-md-list:not(.ordered) {
  list-style: disc;
}
.ai-md-quote {
  border-left: 2px solid var(--line);
  padding-left: 10px;
  color: var(--ink-3);
}
.ai-md-inline-code {
  padding: 1px 5px;
  border-radius: var(--r-sm);
  background: var(--glass-ctl);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 0.92em;
}
.ai-md-code {
  position: relative;
  margin: 2px 0;
  padding: 30px 12px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-card);
  background: var(--glass-ctl);
  overflow-x: auto;
}
.ai-md-code-head {
  position: absolute;
  inset: 0 8px auto 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 28px;
  color: var(--ink-3);
  font-size: 11px;
  text-transform: lowercase;
}
.ai-md-copy {
  border: 0;
  background: transparent;
  color: var(--ink-3);
  cursor: pointer;
  font-size: 11px;
}
.ai-md-copy:hover {
  color: var(--ink);
}
.ai-md-code-body {
  margin: 0;
}
.ai-md-code code {
  white-space: pre;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12.5px;
}
</style>
