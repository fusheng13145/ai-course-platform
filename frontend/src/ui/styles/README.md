# 样式分层与命名

认证页、工作台和壳层的样式按职责分文件，不再用版本号命名。

## 加载顺序

1. `app.css`：历史全站样式，保持兼容，不再新增页面级规则。
2. `components/buttons.css`：按钮体系，必须在 `app.css` 之后。
3. `redesign.css`：早期重设计兼容层。
4. `foundation.css`：壳层、导航、页面骨架、表格与课程结构基础。
5. `workbench.css`：登录后的工作台视觉收口（卡片、指标、课程中心、课程空间）。
6. `auth.css`：认证页唯一样式来源（顶栏、居中表单列、字段、页脚），只由 `AuthShell.vue` 在最后注入；无氛围动效。

## 新增样式放哪里

| 改动对象 | 文件 |
| --- | --- |
| 全站壳层、导航、基础表格 | `foundation.css` |
| 工作台卡片、工作台指标、课程页视觉 | `workbench.css` |
| 登录、注册、找回密码（顶栏、表单列、字段、步骤、页脚） | `auth.css` |
| 单个组件的局部样式 | 组件内 `<style scoped>`，不要回流全局层 |

## 约束

- 不新增 `v5.css`、`v6.css` 这类版本号文件；`courseraLaw.test.ts` 会检查旧文件不再存在。
- `auth.css` 不得被 `Shell.vue` 引入；认证样式不参与全站壳层。
- 运动降级统一放在各层自己的 `prefers-reduced-motion` 块里。
