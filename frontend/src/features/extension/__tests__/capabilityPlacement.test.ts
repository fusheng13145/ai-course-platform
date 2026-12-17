import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { defs } from '../views/extensionsConfig'

const FRONTEND_SRC = join(__dirname, '../../..')
const FEATURES = join(FRONTEND_SRC, 'features')

function vueFiles(dir: string): string[] {
  const out: string[] = []
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name)
    if (entry.isDirectory()) out.push(...vueFiles(full))
    else if (entry.name.endsWith('.vue')) out.push(full)
  }
  return out
}

describe('扩展能力页面落位', () => {
  it('不再保留独立扩展能力页面与导航入口', () => {
    const nav = JSON.parse(
      readFileSync(join(FRONTEND_SRC, 'app/navigation/data/nav.json'), 'utf8'),
    ) as { nav: Record<string, Array<{ items: Array<{ id: string }> }>> }
    for (const groups of Object.values(nav.nav)) {
      for (const group of groups) {
        expect(group.items.some((item) => item.id === 'extensions')).toBe(false)
      }
    }
    expect(existsSync(join(FEATURES, 'extension/views/ExtensionsBody.vue'))).toBe(false)
  })

  it('84 个动作全部有业务页面承接，校级大屏由教学监督页原生承载', () => {
    const placed = new Set<string>()
    for (const file of vueFiles(FEATURES)) {
      const source = readFileSync(file, 'utf8')
      if (!source.includes('CapabilityPanel')) continue
      for (const match of source.matchAll(/:action-ids="\[([^\]]+)\]"/g)) {
        for (const id of match[1].matchAll(/'([^']+)'/g)) placed.add(id[1])
      }
    }
    const missing = defs
      .map((item) => item.id)
      .filter((id) => id !== 'admin-campus-dashboard' && !placed.has(id))
    expect(missing).toEqual([])
    const supervision = readFileSync(join(FEATURES, 'admin/views/SupervisionBody.vue'), 'utf8')
    expect(supervision).toContain('/admin/dashboard/campus')
  })
})
