type DateInput = string | number | Date | null | undefined

/**
 * 轻量日期解析：只覆盖项目真实用到的「日期 / 日期时间」入参。
 *
 * 不用 dayjs 的原因：全仓只有本文件用到它，却把整个 dayjs 运行时代进了产物；
 * 这里用原生 Date 处理 ISO / 时间戳 / Date，并对 `YYYY-MM-DD[ HH:mm[:ss]]`
 * 这种不带时区的后端时间显式按本地时间构造，避免不同浏览器对空格分隔串的解析差异。
 */
function toDate(value: DateInput): Date | null {
  // 保持原实现的空值口径：null / undefined / '' / 0 都视为“未提供”，
  // 不把时间戳 0 渲染成 1970-01-01。
  if (!value) return null
  if (value instanceof Date) {
    return Number.isNaN(value.getTime()) ? null : value
  }
  if (typeof value === 'number') {
    const date = new Date(value)
    return Number.isNaN(date.getTime()) ? null : date
  }
  const text = String(value).trim()
  if (!text) return null
  const match = /^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T](\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?$/.exec(
    text,
  )
  if (match) {
    const year = Number(match[1])
    const month = Number(match[2])
    const day = Number(match[3])
    const hour = Number(match[4] ?? 0)
    const minute = Number(match[5] ?? 0)
    const second = Number(match[6] ?? 0)
    const date = new Date(year, month - 1, day, hour, minute, second)
    const valid =
      date.getFullYear() === year &&
      date.getMonth() === month - 1 &&
      date.getDate() === day &&
      date.getHours() === hour &&
      date.getMinutes() === minute &&
      date.getSeconds() === second
    return valid ? date : null
  }
  const date = new Date(text)
  return Number.isNaN(date.getTime()) ? null : date
}

function pad(value: number): string {
  return String(value).padStart(2, '0')
}

function datePart(date: Date): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function timePart(date: Date, withSeconds: boolean): string {
  const base = `${pad(date.getHours())}:${pad(date.getMinutes())}`
  return withSeconds ? `${base}:${pad(date.getSeconds())}` : base
}

/** 格式化时间：YYYY-MM-DD HH:mm */
export function formatTime(value: DateInput, fallback = '-'): string {
  const date = toDate(value)
  return date ? `${datePart(date)} ${timePart(date, false)}` : fallback
}

/** 格式化日期：YYYY-MM-DD */
export function formatDate(value: DateInput, fallback = '-'): string {
  const date = toDate(value)
  return date ? datePart(date) : fallback
}

/** 格式化日期时间（到秒）：YYYY-MM-DD HH:mm:ss */
export function formatDateTime(value: DateInput, fallback = '-'): string {
  const date = toDate(value)
  return date ? `${datePart(date)} ${timePart(date, true)}` : fallback
}
