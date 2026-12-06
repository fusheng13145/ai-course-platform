// 图表主题工具 · 云枢教学平台
// ECharts 不读取 CSS 变量，故按主题返回协调的系列配色。
// 色板对齐 theme.css 的低饱和学术色系：主色蓝 + 状态色，避免多色系。

function resolveTheme() {
  const t = document.documentElement.getAttribute('data-theme')
  if (t === 'dark') return 'dark'
  if (t === 'light') return 'light'
  return typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light'
}

/**
 * 导出函数 getChartTheme：获取/查询数据
 */
export function getChartTheme() {
  const dark = resolveTheme() === 'dark'
  return {
    text: dark ? '#eef1f6' : '#1c2128',
    subText: dark ? '#b7bec9' : '#6a7380',
    axis: dark ? 'rgba(255,255,255,0.10)' : '#dfe3e8',
    split: dark ? 'rgba(255,255,255,0.06)' : 'rgba(24,32,48,0.05)',
    tooltipBg: dark ? '#1c2330' : '#ffffff',
    tooltipBorder: dark ? 'rgba(255,255,255,0.12)' : '#dfe3e8',
    tooltiptext: dark ? '#eef1f6' : '#1c2128',
    sliceBorder: dark ? '#0f1419' : '#ffffff',
  }
}

const PALETTE_LIGHT = [
  '#2e5c9a',
  '#2f6b55',
  '#8a5d24',
  '#3c6389',
  '#6a7380',
  '#244a7e',
  '#7d8fa3',
  '#aab4c0',
]
const PALETTE_DARK = [
  '#d45b50',
  '#4d8ad6',
  '#4a9e6e',
  '#d59a2a',
  '#8b6cc0',
  '#2fb5a8',
  '#d97a4c',
  '#6d8a9a',
]
/**
 * 导出函数 getMonoSeries：获取/查询数据
 */
export function getMonoSeries() {
  return resolveTheme() === 'dark' ? PALETTE_DARK : PALETTE_LIGHT
}

/**
 * 导出函数 getMonoStatus：获取/查询数据
 */
export function getMonoStatus() {
  const d = resolveTheme() === 'dark'
  return {
    EASY: d ? '#4a9e6e' : '#2f6b55',
    MEDIUM: d ? '#4d8ad6' : '#3c6389',
    HARD: d ? '#d45b50' : '#9c4146',
    SUCCESS: d ? '#4a9e6e' : '#2f6b55',
    WARNING: d ? '#d59a2a' : '#8a5d24',
    DANGER: d ? '#d45b50' : '#9c4146',
    INFO: d ? '#4d8ad6' : '#3c6389',
  }
}

/**
 * 导出函数 monoScore：业务逻辑处理
 * @param {*} v - 参数
 * @returns {*} - 返回值
 */
export function monoScore(v: number) {
  const d = resolveTheme() === 'dark'
  if (v >= 90) return d ? '#4a9e6e' : '#2f6b55'
  if (v >= 80) return d ? '#4d8ad6' : '#2e5c9a'
  if (v >= 70) return d ? '#8b8f99' : '#7d8fa3'
  if (v >= 60) return d ? '#d59a2a' : '#8a5d24'
  return d ? '#d45b50' : '#9c4146'
}

/**
 * 知识图谱配色：恢复结构层级原本的高辨识色板。
 * 章节、实体、技能分别使用蓝、绿、橙色系；深色主题使用同色相的高亮版本。
 */
export function getGraphPalette() {
  const d = resolveTheme() === 'dark'
  return {
    root: d ? '#69a7ff' : '#4a90d9',
    depth1: d ? '#50d890' : '#42b983',
    depth2: d ? '#ffc65c' : '#f5b041',
    deeper: d ? '#788391' : '#b2b8be',
    chapter: d ? '#ff766b' : '#e74c3c',
    entity: d ? '#55aaf0' : '#3498db',
    skill: d ? '#40d17e' : '#27ae60',
    label: d ? '#eef1f6' : '#1c2128',
    subText: d ? '#b7bec9' : '#7c8a96',
    line: d ? 'rgba(255,255,255,0.20)' : '#b8c3cb',
  }
}

export const THEME_CHANGE_EVENT = 'ac-theme-change'
const listeners: Array<() => void> = []
/**
 * 导出函数 onThemeChange：业务逻辑处理
 * @param {*} cb - 参数
 * @returns {*} - 返回值
 */
export function onThemeChange(cb: () => void) {
  if (!listeners.includes(cb)) listeners.push(cb)
}
/**
 * 导出函数 emitThemeChange：业务逻辑处理
 */
export function emitThemeChange() {
  window.dispatchEvent(new CustomEvent(THEME_CHANGE_EVENT))
  listeners.forEach((cb) => cb())
}
