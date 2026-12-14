/**
 * 全局页 special → Body 组件的命名约定：`users` → `UsersBody.vue`。
 *
 * Body 按域落在 `features/<域>/views/`；注册表只按文件名约定查找，不维护第二张
 * 页面清单。未落地时返回 null，页面回落到明确空态。
 */
const BODY_MODULES = import.meta.glob('../features/*/views/*Body.vue')

/** 只接受小写开头的驼峰标识符，避免把空值、路径穿越或任意字符串拼成路径。 */
const SPECIAL_NAME = /^[a-z][A-Za-z0-9]*$/

/** 按约定拼出 Body 路径；special 非法或为空时返回 null。 */
export function specialBodyFile(special?: string): string | null {
  if (!special || !SPECIAL_NAME.test(special)) return null
  return `./${special.charAt(0).toUpperCase()}${special.slice(1)}Body.vue`
}

/** 只有约定路径命中真实文件才返回懒加载器，否则 null（调用方回落明确空态）。 */
export function specialBodyLoader(special?: string): (() => Promise<unknown>) | null {
  const file = specialBodyFile(special)
  if (!file) return null
  const basename = file.slice(2)
  const key = Object.keys(BODY_MODULES).find((path) => path.endsWith(`/${basename}`))
  return key ? BODY_MODULES[key] : null
}
