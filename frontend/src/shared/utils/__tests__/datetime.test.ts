import { describe, it, expect } from 'vitest'
import { formatTime, formatDate, formatDateTime } from '@/shared/utils/datetime'

describe('datetime 日期格式化工具', () => {
  describe('formatTime (YYYY-MM-DD HH:mm)', () => {
    it('null / undefined 返回默认 fallback', () => {
      expect(formatTime(null)).toBe('-')
      expect(formatTime(undefined)).toBe('-')
    })

    it('支持自定义 fallback', () => {
      expect(formatTime(null, 'N/A')).toBe('N/A')
    })

    it('有效日期字符串格式化到分钟', () => {
      expect(formatTime('2026-09-05 08:30:59')).toBe('2026-09-05 08:30')
    })

    it('无效输入返回 fallback', () => {
      expect(formatTime('not-a-date')).toBe('-')
    })

    it('支持 Date、时间戳与 T 分隔的本地时间', () => {
      expect(formatTime(new Date(2026, 8, 5, 8, 30, 59))).toBe('2026-09-05 08:30')
      expect(formatTime(new Date(2026, 8, 5, 8, 30, 0).getTime())).toBe('2026-09-05 08:30')
      expect(formatTime('2026-09-05T08:30:00')).toBe('2026-09-05 08:30')
    })

    it('拒绝会被 Date 自动进位的非法日期', () => {
      expect(formatTime('2026-02-31 08:30:00')).toBe('-')
    })

    it('保持原口径：时间戳 0 视为未提供而不是 1970-01-01', () => {
      expect(formatTime(0)).toBe('-')
    })
  })

  describe('formatDate (YYYY-MM-DD)', () => {
    it('有效日期字符串只保留日期', () => {
      expect(formatDate('2026-09-05 08:30:00')).toBe('2026-09-05')
    })

    it('空值返回 fallback', () => {
      expect(formatDate('')).toBe('-')
    })
  })

  describe('formatDateTime (YYYY-MM-DD HH:mm:ss)', () => {
    it('有效日期时间保留到秒', () => {
      expect(formatDateTime('2026-09-05 08:30:00')).toBe('2026-09-05 08:30:00')
    })

    it('无效值返回 fallback', () => {
      expect(formatDateTime('invalid')).toBe('-')
    })
  })
})
