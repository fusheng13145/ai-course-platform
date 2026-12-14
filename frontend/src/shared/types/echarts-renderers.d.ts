/* ============================================
 * echarts 渲染器子路径的最小类型声明
 * ============================================
 * echarts 5.5.1 的 package.json 在 exports 里为 "./renderers" 只配了 js，
 * 没有 "types" 入口，而 node_modules/echarts/types 下也没有对应的
 * renderers.d.ts —— 于是按需引入 `echarts/renderers` 时 tsc 报 TS7016。
 *
 * 这里只补知识图谱用到的两个渲染器安装器（echarts.use 的参数类型），
 * 语义与 echarts 源码一致：接收 ec 注册器、返回 void 的安装函数。
 * 若后续 echarts 版本自带该子路径类型，可删除本文件。
 */
declare module 'echarts/renderers' {
  type RendererInstaller = (ec: unknown) => void

  export const CanvasRenderer: RendererInstaller
  export const SVGRenderer: RendererInstaller
}
