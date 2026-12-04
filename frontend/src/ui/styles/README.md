# 样式分层与命名

认证页、工作台和壳层的样式按职责分文件，不再用版本号命名。

## 加载顺序

规范链由 `main.ts` 单点注入（2026-12-04 起），与导航路径无关；组件不得再自带层内样式导入。

1. `app.css`：历史全站样式，保持兼容，不再新增页面级规则。
2. `components/buttons.css`：按钮体系，必须在 `app.css` 之后。
3. `redesign.css`：早期重设计兼容层。
4. `foundation.css`：壳层、导航、页面骨架、表格与课程结构基础。
5. `workbench.css`：登录后的工作台视觉收口（卡片、指标、课程中心、课程空间）。
6. `auth.css`：认证页字段与步骤样式（几何与最终视觉值由 space.css 承担）；无氛围动效。
7. `space.css`：唯一氛围层（渐变地、玻璃表面、青绿主色、形状阶）。
8. `motion.css`：唯一动效层（页级入场、指针反馈、顶部加载条、骨架屏、降级），链内最后注入。

## 新增样式放哪里

| 改动对象 | 文件 |
| --- | --- |
| 全站壳层、导航、基础表格 | `foundation.css` |
| 工作台卡片、工作台指标、课程页视觉 | `workbench.css` |
| 登录、注册、找回密码（顶栏、表单列、字段、步骤、页脚） | `auth.css` |
| 页级入场、指针反馈、加载与滚动反馈 | `motion.css` |
| 单个组件的局部样式 | 组件内 `<style scoped>`，不要回流全局层 |

## 约束

- 不新增 `v5.css`、`v6.css` 这类版本号文件；`courseraLaw.test.ts` 会检查旧文件不再存在。
- 层内样式只允许 `main.ts` 一处导入；`courseraLaw.test.ts` 与 `motionLaw.test.ts` 会检查组件不再自带层导入。
- 运动降级统一口径：`prefers-reduced-motion` 与 `html[data-motion='off']` 必须瞬时化；低性能设备由 `lite` 档关闭背景模糊与长位移（判定见 `ui/composables/useMotion.ts`）。各层自己的降级块保留，但新增动效只能写在 `motion.css`。
- 不做卡片滚动淡入、视差、滚动劫持；滚动只承载顶栏景深与返回顶部。
- `app.css` 与 `redesign.css` 是历史兼容层：**只减不增**。`courseraLaw.test.ts` 冻结了两者的规则块数与类名数，
  新增页面级样式按上表落到 `foundation.css` / `workbench.css` / `space.css` 或组件内 `<style scoped>`。
- 死规则清理口径：选择器里的类名在 `src`、`e2e`、`index.html` 中**全部**零引用才可整条删除；
  可能由模板字面量拼出的类名（如 `course-${x}`、`role-${role}`、`chip-${cell.chip}`）先不删。
- 混合规则中的零引用选择器（同一规则里还有存活选择器）暂不拆：拆选择器需要运行时类名清单佐证，
  当前只有静态口径；待补运行时清单后再处理，不靠肉眼判断。
