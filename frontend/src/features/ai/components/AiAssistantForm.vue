<template>
  <form class="assistant-form" @submit.prevent="submit">
    <div class="assistant-identity">
      <div class="assistant-avatar">
        <img :src="avatarSrc" alt="" />
      </div>
      <div class="assistant-identity-main">
        <label class="assistant-field">
          <span>助手名称</span>
          <input
            v-model.trim="form.name"
            maxlength="60"
            required
            placeholder="例如：我的复习搭子"
          />
        </label>
        <p class="assistant-hint">
          {{
            isDefault
              ? '默认助教由管理员维护，所有课程与通用问答共用同一配置，头像固定为平台 Logo。'
              : '个人助手仅你自己可见；头像留空时统一使用平台 Logo。'
          }}
        </p>
      </div>
    </div>

    <label v-if="!isDefault" class="assistant-field">
      <span>头像地址</span>
      <div class="assistant-avatar-row">
        <input
          v-model.trim="form.avatarUrl"
          maxlength="255"
          placeholder="留空使用平台 Logo；也可上传图片"
        />
        <label class="assistant-upload">
          <input type="file" accept="image/png,image/jpeg,image/webp" @change="uploadAvatar" />
          <span>{{ uploading ? '上传中…' : '上传' }}</span>
        </label>
      </div>
    </label>

    <label class="assistant-field">
      <span>人设</span>
      <textarea
        v-model.trim="form.persona"
        rows="3"
        maxlength="1000"
        placeholder="例如：耐心、严谨，先讲概念再举例。"
      ></textarea>
    </label>

    <label class="assistant-field">
      <span>系统提示词</span>
      <textarea
        v-model.trim="form.systemPrompt"
        rows="5"
        maxlength="4000"
        placeholder="描述回答边界、语气和必须遵守的规则。"
      ></textarea>
    </label>

    <details class="assistant-api" :open="apiOpen">
      <summary>
        <span>API 配置</span>
        <small>{{ providerLabel }}</small>
      </summary>
      <div class="assistant-api-grid">
        <label class="assistant-field">
          <span>供应商</span>
          <select v-model="form.apiProvider" @change="apiOpen = true">
            <option value="inherit">继承平台当前供应商</option>
            <option value="deepseek">DeepSeek</option>
            <option value="openai">OpenAI</option>
            <option value="qwen">通义千问</option>
            <option value="ollama">本机 Ollama</option>
          </select>
        </label>
        <label class="assistant-field">
          <span>模型名</span>
          <input v-model.trim="form.apiModel" maxlength="80" placeholder="留空继承服务端默认" />
        </label>
        <label class="assistant-field assistant-span-2">
          <span>API Base URL</span>
          <input
            v-model.trim="form.apiBaseUrl"
            maxlength="255"
            :placeholder="form.apiProvider === 'inherit' ? '继承服务端配置' : '留空使用官方地址'"
          />
        </label>
        <label class="assistant-field assistant-span-2">
          <span>API Key</span>
          <input
            v-model="form.apiKey"
            type="password"
            maxlength="512"
            autocomplete="new-password"
            :placeholder="
              form.apiKeyConfigured ? '已配置，留空表示不修改' : '留空沿用服务端当前供应商 Key'
            "
          />
        </label>
        <label v-if="form.apiKeyConfigured" class="assistant-clear-key">
          <input v-model="form.clearApiKey" type="checkbox" />
          <span>清除已保存的 API Key</span>
        </label>
      </div>
      <p class="assistant-hint">
        自定义地址只允许对应供应商的官方域名；Ollama 只允许本机回环。Key 只保存密文，不会回传页面。
      </p>
    </details>

    <div class="assistant-params">
      <label class="assistant-field">
        <span>温度</span>
        <input v-model.number="form.temperature" type="number" min="0" max="2" step="0.05" />
      </label>
      <label class="assistant-field">
        <span>最大输出 token</span>
        <input v-model.number="form.maxTokens" type="number" min="128" max="8192" step="128" />
      </label>
      <label class="assistant-field">
        <span>历史窗口</span>
        <input v-model.number="form.historyLimit" type="number" min="0" max="40" step="1" />
      </label>
    </div>

    <footer class="assistant-actions">
      <button
        v-if="form.id && !isDefault"
        type="button"
        class="btn btn-ghost danger"
        @click="$emit('remove')"
      >
        删除助手
      </button>
      <span class="assistant-actions-space"></span>
      <button type="button" class="btn btn-ghost" @click="$emit('cancel')">取消</button>
      <button type="submit" class="btn btn-primary" :disabled="saving">
        {{ saving ? '保存中…' : '保存' }}
      </button>
    </footer>
  </form>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { AiAssistantPayload } from '@/features/ai/api/ai'
import commonApi from '@/shared/api/common'
import brandMark from '@/design/assets/brand/brand-mark.png'
import { unwrap } from '@/shared/utils/response'
import { useUi } from '../../../design/composables/ui'

defineProps<{
  isDefault?: boolean
  saving?: boolean
}>()
const emit = defineEmits<{
  submit: []
  cancel: []
  remove: []
}>()

const form = defineModel<AiAssistantPayload>({ required: true })
const { toast } = useUi()
const uploading = ref(false)
const apiOpen = ref(false)

const avatarSrc = computed(() => form.value.avatarUrl || brandMark)
const providerLabel = computed(() => {
  const labels: Record<string, string> = {
    inherit: '继承平台',
    deepseek: 'DeepSeek',
    openai: 'OpenAI',
    qwen: '通义千问',
    ollama: '本机 Ollama',
  }
  return labels[form.value.apiProvider] || form.value.apiProvider
})

watch(
  () => form.value.apiProvider,
  (value) => {
    if (value !== 'inherit') apiOpen.value = true
  },
)

function submit() {
  if (!form.value.name.trim()) {
    toast('助手名称不能为空', 'danger')
    return
  }
  emit('submit')
}

async function uploadAvatar(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploading.value = true
  try {
    const data = unwrap<{ url?: string; path?: string }>(await commonApi.uploadFile(file))
    const url = data?.url || data?.path
    if (!url) throw new Error('上传响应缺少 url')
    form.value.avatarUrl = url
  } catch {
    toast('头像上传失败，请重试', 'danger')
  } finally {
    uploading.value = false
  }
}
</script>

<style scoped>
.assistant-form {
  display: grid;
  gap: 14px;
}
.assistant-identity {
  display: grid;
  grid-template-columns: 56px minmax(0, 1fr);
  gap: 12px;
  align-items: start;
}
.assistant-avatar {
  width: 56px;
  height: 56px;
  display: grid;
  place-items: center;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--r-pop);
  background: var(--surface-2);
}
.assistant-avatar img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.assistant-identity-main {
  display: grid;
  gap: 6px;
  min-width: 0;
}
.assistant-field {
  display: grid;
  gap: 6px;
  min-width: 0;
  color: var(--ink-2);
  font-size: 12px;
}
.assistant-field input,
.assistant-field select,
.assistant-field textarea {
  width: 100%;
  border: 1px solid var(--line);
  border-radius: var(--r-xl);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  padding: 9px 10px;
}
.assistant-field textarea {
  resize: vertical;
  line-height: 1.65;
}
.assistant-field input:focus,
.assistant-field select:focus,
.assistant-field textarea:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 14%, transparent);
}
.assistant-hint {
  margin: 0;
  color: var(--ink-4);
  font-size: 11px;
  line-height: 1.6;
}
.assistant-avatar-row {
  display: flex;
  gap: 8px;
}
.assistant-avatar-row input {
  flex: 1;
}
.assistant-upload {
  flex: none;
  display: grid;
  place-items: center;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-xl);
  background: var(--surface-2);
  color: var(--ink-2);
  font-size: 12px;
  cursor: pointer;
}
.assistant-upload input {
  display: none;
}
.assistant-api {
  border-top: 1px solid var(--line);
  padding-top: 12px;
}
.assistant-api summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--ink);
  cursor: pointer;
  list-style: none;
}
.assistant-api summary small {
  color: var(--ink-3);
  font-size: 11px;
}
.assistant-api-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 12px;
}
.assistant-span-2,
.assistant-clear-key {
  grid-column: 1 / -1;
}
.assistant-clear-key {
  display: flex;
  gap: 8px;
  align-items: center;
  color: var(--ink-3);
  font-size: 12px;
}
.assistant-clear-key input {
  width: auto;
}
.assistant-params {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
.assistant-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 4px;
}
.assistant-actions-space {
  flex: 1;
}
.danger {
  color: var(--danger, #b42318);
}
@media (max-width: 620px) {
  .assistant-api-grid,
  .assistant-params {
    grid-template-columns: minmax(0, 1fr);
  }
  .assistant-span-2,
  .assistant-clear-key {
    grid-column: auto;
  }
}
</style>
