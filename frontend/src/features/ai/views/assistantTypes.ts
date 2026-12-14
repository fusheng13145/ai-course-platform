/** 会话内一条消息（StudentAssistantView 状态与 AssistantTurnList 展示共用）。 */
export interface AssistantMessage {
  role: 'user' | 'ai'
  content: string
  sources?: import('@/features/ai/api/ai').QaSourcePayload[]
  streaming?: boolean
  failed?: boolean
  stopped?: boolean
  retryText?: string
  failure?: string
}
