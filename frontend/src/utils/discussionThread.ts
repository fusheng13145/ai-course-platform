/** 讨论区楼中楼展示：把后端平铺的回复按 parentId 还原成带层级的列表。 */
export interface DiscussionThreadSource {
  id?: number | string
  parentId?: number | string | null
  floor?: number
  [key: string]: unknown
}

export interface DiscussionThreadRow<T> {
  post: T
  depth: number
  parentFloor?: number
}

/**
 * 构建楼中楼展示顺序。
 *
 * <p>后端按 floor 升序返回全部回复；前端不能直接平铺，否则“回复某条回复”看不出归属。
 * 父回复缺失（例如历史脏数据或已隐藏）时按顶层处理，保证消息不丢；环引用用 visited 截断。</p>
 */
export function buildDiscussionThread<T extends DiscussionThreadSource>(posts: T[]): DiscussionThreadRow<T>[] {
  const byId = new Map<string, T>()
  const children = new Map<string, T[]>()
  const roots: T[] = []
  for (const post of posts) {
    const id = String(post.id)
    if (byId.has(id)) continue
    byId.set(id, post)
  }
  for (const post of posts) {
    const id = String(post.id)
    const parentId = post.parentId == null || post.parentId === 0 ? null : String(post.parentId)
    if (parentId && byId.has(parentId)) {
      const list = children.get(parentId) || []
      list.push(post)
      children.set(parentId, list)
    } else {
      roots.push(post)
    }
  }
  roots.sort(byFloor)
  children.forEach((list) => list.sort(byFloor))

  const rows: DiscussionThreadRow<T>[] = []
  const visited = new Set<string>()
  const walk = (post: T, depth: number, parentFloor?: number) => {
    const id = String(post.id)
    if (visited.has(id)) return
    visited.add(id)
    rows.push({ post, depth, parentFloor })
    for (const child of children.get(id) || []) {
      walk(child, depth + 1, post.floor)
    }
  }
  roots.forEach((post) => walk(post, 0))
  // 防御环引用/全孤立节点：未被任何根覆盖的回复仍要出现在列表里。
  posts.forEach((post) => {
    if (!visited.has(String(post.id))) walk(post, 0)
  })
  return rows
}

function byFloor(a: DiscussionThreadSource, b: DiscussionThreadSource): number {
  return (a.floor ?? 0) - (b.floor ?? 0)
}
