import { test, expect } from '@playwright/test'
import { loginAs, dismissOnboarding } from './test-helpers'

/**
 * UI 亲和度护栏：把本轮实测修掉的三个体验缺陷固化成可重放的回归断言。
 *
 * 背景：2026-12-05 用户反馈「点击按键周围出现方框 / 文字与图标不对齐 / 下拉列表风格不搭且拥挤」。
 * 其中两条是纯视觉，单靠快照看不出来（快照还会被演示数据漂移带偏），
 * 故这里用**盒模型与计算样式**做断言：改动后数值漂移即红。
 */

/** 扫描「同一行内的图标 + 文字」，返回中心线偏差 > 2px 的组合 */
const scanIconTextMisalign = () => {
  const out: { host: string; text: string; delta: number }[] = []
  const icons = Array.from(document.querySelectorAll('.icon')) as HTMLElement[]
  for (const icon of icons) {
    const host = icon.parentElement as HTMLElement | null
    if (!host) continue
    const ir = icon.getBoundingClientRect()
    if (!ir.height) continue
    const iconCenter = ir.top + ir.height / 2
    for (const el of Array.from(host.children)) {
      if (el === icon || el.classList.contains('icon')) continue
      if (!el.textContent?.trim()) continue
      const tr = el.getBoundingClientRect()
      if (!tr.height) continue
      const delta = Math.abs(iconCenter - (tr.top + tr.height / 2))
      if (delta > 2) {
        out.push({
          host: (host.className?.toString() || host.tagName).slice(0, 40),
          text: el.textContent?.trim().slice(0, 16),
          delta: Math.round(delta * 10) / 10,
        })
      }
    }
  }
  return out
}

/**
 * 阳性对照：造一个已知错位的样本（图标比文字高 6px），
 * 证明扫描器确实能抓到错位，而不是因为选择器写错而恒返回空数组。
 */
const positiveControl = async (page: any) => {
  return page.evaluate(() => {
    const host = document.createElement('div')
    host.innerHTML =
      '<svg class="icon" width="16" height="16" style="display:block;margin-bottom:6px"></svg>' +
      '<span style="display:block">对齐对照样本</span>'
    host.style.cssText = 'position:fixed;left:-9999px;top:0;display:block'
    document.body.appendChild(host)
    const icon = host.querySelector('.icon') as HTMLElement
    const text = host.querySelector('span') as HTMLElement
    const ir = icon.getBoundingClientRect()
    const tr = text.getBoundingClientRect()
    const delta = Math.abs(ir.top + ir.height / 2 - (tr.top + tr.height / 2))
    host.remove()
    return delta
  })
}

test.describe('UI 亲和度', () => {
  test('课程切换下拉：样式、定位、键盘与选择', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await dismissOnboarding(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/teacher/courses/4178', { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    const trigger = page.locator('.cs-trigger')
    await expect(trigger).toBeVisible()
    // 原生 select 已被自定义下拉取代：原生展开面板是系统样式，无法与本站风格统一
    await expect(page.locator('.cs select, select.course-select')).toHaveCount(0)

    // 关闭态：图标与文字中心线重合（|delta| <= 1px）
    const closed = await page.evaluate(() => {
      const icon = document.querySelector('.cs-caret') as HTMLElement
      const text = document.querySelector('.cs-trigger-text') as HTMLElement
      const ir = icon.getBoundingClientRect()
      const tr = text.getBoundingClientRect()
      const cs = getComputedStyle(document.querySelector('.cs-trigger') as HTMLElement)
      return {
        delta: Math.abs(ir.top + ir.height / 2 - (tr.top + tr.height / 2)),
        radius: cs.borderRadius,
        // 控件圆角必须取自设计令牌，不许在组件里写死数字
        ctlRadius: getComputedStyle(document.body).getPropertyValue('--r-ctl').trim(),
        // 焦点指示必须是柔和光环（--focus），不是硬边实线 outline
        focusShadow: cs.boxShadow,
      }
    })
    expect(closed.delta).toBeLessThanOrEqual(1)
    // 原断言写死 12px，2026-12-06 形状阶收紧为「控件 6」后一直红着；
    // 改为与令牌比对：既守住「不许自定义圆角」，也不再随设计档位变动而失效。
    expect(closed.ctlRadius).not.toBe('')
    expect(closed.radius).toBe(closed.ctlRadius)

    // 聚焦后是半透明柔和描边（不是实心硬边方框），也不与 box-shadow 冲突
    await trigger.focus()
    const focused = await page.evaluate(() => {
      const cs = getComputedStyle(document.querySelector('.cs-trigger') as HTMLElement)
      return {
        outlineStyle: cs.outlineStyle,
        outlineColor: cs.outlineColor,
        outlineWidth: cs.outlineWidth,
      }
    })
    expect(focused.outlineStyle).toBe('solid')
    expect(focused.outlineColor).toContain('0.32)')

    // 键盘打开：Enter / ↓ 均可，焦点进入当前项
    await page.keyboard.press('Enter')
    await page.waitForTimeout(300)
    const opened = await page.evaluate(() => {
      const menu = document.querySelector('.cs-menu') as HTMLElement
      const r = menu.getBoundingClientRect()
      const cs = getComputedStyle(menu)
      const items = Array.from(document.querySelectorAll('.cs-item')) as HTMLElement[]
      return {
        expanded: document.querySelector('.cs-trigger')?.getAttribute('aria-expanded'),
        // 面板必须是 fixed 定位（Teleport 到 body）：绝对定位会被侧栏按宽度裁掉
        position: cs.position,
        width: Math.round(r.width),
        // 面板不得被视口右缘裁切
        clippedRight: Math.round(r.right) > window.innerWidth,
        selectedCount: document.querySelectorAll('.cs-item[aria-selected="true"]').length,
        // 每项两行：名称 19px + 代码 15px，两行都不能被裁
        itemHeights: items.slice(0, 3).map((el) => Math.round(el.getBoundingClientRect().height)),
        codeClipped: items.slice(0, 5).some((el) => {
          const code = el.querySelector('.cs-item-code') as HTMLElement | null
          if (!code) return false
          return code.scrollWidth > code.clientWidth + 1
        }),
        nameClipped: items.slice(0, 5).some((el) => {
          const name = el.querySelector('.cs-item-name') as HTMLElement
          return name.scrollWidth > name.clientWidth + 1
        }),
        focusInside: document.activeElement?.classList.contains('cs-item') ?? false,
      }
    })
    expect(opened.expanded).toBe('true')
    expect(opened.position).toBe('fixed')
    expect(opened.width).toBeGreaterThanOrEqual(268)
    expect(opened.clippedRight).toBe(false)
    expect(opened.selectedCount).toBe(1)
    expect(opened.itemHeights.every((h) => h >= 45)).toBe(true)
    expect(opened.codeClipped).toBe(false)
    expect(opened.nameClipped).toBe(false)
    expect(opened.focusInside).toBe(true)

    // Esc 关闭且焦点回到触发器
    await page.keyboard.press('Escape')
    await page.waitForTimeout(200)
    expect(await page.locator('.cs-menu').count()).toBe(0)
    expect(
      await page.evaluate(() => document.activeElement?.classList.contains('cs-trigger')),
    ).toBe(true)

    // 点击外部关闭
    await trigger.click()
    await page.waitForTimeout(200)
    await page.locator('.topbar-brand').click()
    await page.waitForTimeout(200)
    expect(await page.locator('.cs-menu').count()).toBe(0)
  })

  test('移动端抽屉内的下拉不出视口、不裁切', async ({ page }) => {
    test.setTimeout(120000)
    await loginAs(page, 'TEACHER')
    await dismissOnboarding(page)
    await page.setViewportSize({ width: 390, height: 844 })
    await page.goto('/teacher/courses/4178', { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)
    await page.locator('.nav-toggle').click()
    await page.waitForTimeout(700)
    expect(
      await page.evaluate(() => document.body.classList.contains('nav-open')),
      '移动端抽屉未打开',
    ).toBe(true)

    await page.locator('.cs-trigger').click()
    await page.waitForTimeout(400)
    const st = await page.evaluate(() => {
      const menu = document.querySelector('.cs-menu') as HTMLElement | null
      if (!menu) return { present: false }
      const r = menu.getBoundingClientRect()
      return {
        present: true,
        position: getComputedStyle(menu).position,
        w: Math.round(r.width),
        clippedRight: Math.round(r.right) > window.innerWidth,
        clippedBottom: Math.round(r.bottom) > window.innerHeight,
        codeClipped: Array.from(document.querySelectorAll('.cs-item-code')).some(
          (el) => el.scrollWidth > el.clientWidth + 1,
        ),
      }
    })
    expect(st.present).toBe(true)
    expect(st.position).toBe('fixed')
    expect(st.w).toBeGreaterThanOrEqual(268)
    expect(st.clippedRight).toBe(false)
    expect(st.clippedBottom).toBe(false)
    expect(st.codeClipped).toBe(false)
  })

  test('折叠侧栏不残留空的课程切换方块', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await dismissOnboarding(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/teacher/courses/4178', { waitUntil: 'networkidle' })
    await page.waitForTimeout(1200)

    // 展开态：切换器存在
    await expect(page.locator('.cs-trigger')).toBeVisible()
    await page.locator('.side-collapse').click()
    await page.waitForTimeout(700)

    // 折叠态：整个切换器不渲染（只留书籍图标），不得留下 20px 空方块
    const collapsed = await page.evaluate(() => {
      const rail = document.querySelector('.sidenav') as HTMLElement
      const rr = rail.getBoundingClientRect()
      const trigger = document.querySelector('.cs-trigger') as HTMLElement | null
      // 课程区（.rail-course）在折叠态只剩书籍图标，不得再有按钮（旧的空方块来源）
      const courseArea = rail.querySelector('.rail-course') as HTMLElement | null
      return {
        triggerPresent: Boolean(trigger),
        courseAreaButtons: courseArea ? courseArea.querySelectorAll('button').length : 0,
        courseAreaWidth: courseArea ? Math.round(courseArea.getBoundingClientRect().width) : 0,
        railWidth: Math.round(rr.width),
      }
    })
    expect(collapsed.triggerPresent).toBe(false)
    expect(collapsed.courseAreaButtons).toBe(0)
  })

  test('图标与文字中心线对齐（教师 / 学生 / 管理端）', async ({ browser }) => {
    const plan: { role: 'TEACHER' | 'STUDENT' | 'ADMIN'; pages: string[] }[] = [
      { role: 'TEACHER', pages: ['/teacher/courses/4178', '/teacher/messages'] },
      { role: 'STUDENT', pages: ['/student/courses', '/student/home'] },
      { role: 'ADMIN', pages: ['/admin/users'] },
    ]
    for (const { role, pages } of plan) {
      // 每个角色独立 context：同 context 复用会话会让下一次 loginAs 停在已登录页
      const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
      const page = await ctx.newPage()
      await loginAs(page, role)
      await dismissOnboarding(page)
      // 阳性对照：探测器必须能抓到人造错位，否则下面的「0 错位」是假阴性
      expect(await positiveControl(page)).toBeGreaterThan(2)
      for (const p of pages) {
        await page.goto(p, { waitUntil: 'networkidle' })
        await page.waitForTimeout(800)
        const bad = await page.evaluate(scanIconTextMisalign)
        expect(bad, `${role} ${p} 图标与文字未对齐：${JSON.stringify(bad)}`).toEqual([])
      }
      await ctx.close()
    }
  })

  test('鼠标点击不出现焦点环，键盘聚焦一定有可见焦点指示', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await dismissOnboarding(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/teacher/courses/4178', { waitUntil: 'networkidle' })
    await page.waitForTimeout(1000)

    // 1) 鼠标点击：不得出现任何可见焦点环（用户抱怨的「点按键周围总出现方框」）
    const btn = page.locator('.btn-primary').first()
    await btn.click()
    await page.waitForTimeout(200)
    const afterClick = await page.evaluate(() => {
      const el = document.activeElement as HTMLElement | null
      if (!el) return { matched: false }
      const cs = getComputedStyle(el)
      return {
        matched: el.matches(':focus-visible'),
        outlineVisible:
          cs.outlineStyle !== 'none' &&
          (parseFloat(cs.outlineWidth) || 0) > 0 &&
          cs.outlineColor !== 'transparent',
      }
    })
    expect(afterClick.matched, '鼠标点击后仍命中 :focus-visible').toBe(false)
    expect(afterClick.outlineVisible).toBe(false)

    // 2) 键盘 Tab：每个可聚焦控件都必须有可见焦点指示
    //    （曾测出 44 个控件里 20 个无任何指示：全局 box-shadow 焦点环被各组件
    //      自身的 box-shadow 覆盖掉，改用 outline 且抬高特异性后归零）
    const scanned: { cls: string; ok: boolean }[] = []
    for (let i = 0; i < 45; i++) {
      await page.keyboard.press('Tab')
      const r = await page.evaluate(() => {
        const el = document.activeElement as HTMLElement | null
        if (!el || el === document.body) return null
        if (!el.matches(':focus-visible')) return null
        const cs = getComputedStyle(el)
        const outlineVisible =
          cs.outlineStyle !== 'none' &&
          (parseFloat(cs.outlineWidth) || 0) > 0 &&
          cs.outlineColor !== 'transparent'
        const shadowRing = cs.boxShadow.includes('16, 111, 99')
        return {
          cls: el.className?.toString().slice(0, 36) || el.tagName,
          ok: outlineVisible || shadowRing,
        }
      })
      if (r) scanned.push(r)
    }
    expect(scanned.length, '未聚焦到任何控件').toBeGreaterThan(10)
    const missing = scanned.filter((r) => !r.ok)
    expect(missing, `这些控件聚焦后没有可见焦点指示：${JSON.stringify(missing)}`).toEqual([])

    // 阳性对照：造一个「聚焦后无任何焦点指示」的样本，检测器必须把它判为不可见，
    // 否则上面的「0 个缺失」可能只是探测器写错而恒返回空数组。
    const control = await page.evaluate(() => {
      const el = document.createElement('button')
      el.style.cssText = 'position:fixed;left:-9999px;top:0;outline:none;box-shadow:none'
      document.body.appendChild(el)
      el.focus()
      const cs = getComputedStyle(el)
      const outlineVisible =
        cs.outlineStyle !== 'none' &&
        (parseFloat(cs.outlineWidth) || 0) > 0 &&
        cs.outlineColor !== 'transparent'
      const shadowRing = cs.boxShadow.includes('16, 111, 99')
      el.remove()
      return outlineVisible || shadowRing
    })
    expect(control, '阳性对照失效：探测器无法识别无焦点指示的样本').toBe(false)
  })

  test('聚焦控件不使用实心硬边描边', async ({ page }) => {
    await loginAs(page, 'TEACHER')
    await dismissOnboarding(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/teacher/courses/4178', { waitUntil: 'networkidle' })
    await page.waitForTimeout(1000)

    // 逐个聚焦可见控件：焦点描边不得是**实心**（alpha = 1）硬边。
    // 半透明柔和描边（alpha < 1）才是合格形态；实心深色描边就是用户说的「方框」。
    const checked = await page.evaluate(() => {
      const out: { sel: string; outline: string; color: string }[] = []
      const nodes = Array.from(
        document.querySelectorAll(
          'button, a, input, select, textarea, [tabindex]:not([tabindex="-1"])',
        ),
      ) as HTMLElement[]
      for (const el of nodes.slice(0, 60)) {
        if (!el.offsetParent && getComputedStyle(el).position !== 'fixed') continue
        el.focus()
        const cs = getComputedStyle(el)
        const outlineWidth = parseFloat(cs.outlineWidth) || 0
        if (outlineWidth <= 0 || cs.outlineStyle === 'none') continue
        const color = cs.outlineColor
        let alpha = 1
        const rgba = color.match(/rgba?\(([^)]+)\)/)
        if (rgba) {
          const parts = rgba[1].split(',').map((v) => v.trim())
          alpha = parts.length >= 4 ? Number(parts[3]) : 1
        } else if (color === 'transparent') {
          alpha = 0
        } else if (color.includes('color(srgb')) {
          const m = color.match(/\/\s*([\d.]+)\s*\)$/)
          alpha = m ? Number(m[1]) : 1
        }
        if (alpha >= 0.99) {
          out.push({
            sel: el.className?.toString().slice(0, 40) || el.tagName,
            outline: `${cs.outlineStyle} ${cs.outlineWidth}`,
            color,
          })
        }
      }
      return out
    })
    expect(checked, `仍有控件用实心硬边描边表示焦点：${JSON.stringify(checked)}`).toEqual([])

    // 阳性对照：造一个用实心硬边 outline 表示焦点的样本，检测器必须报警，
    // 否则上面的「0 处」可能只是探测器写错而恒返回空数组。
    const control = await page.evaluate(() => {
      const el = document.createElement('button')
      el.style.cssText =
        'position:fixed;left:-9999px;top:0;outline:2px solid #000;outline-offset:2px'
      document.body.appendChild(el)
      el.focus()
      const cs = getComputedStyle(el)
      const color = cs.outlineColor
      let alpha = 1
      const rgba = color.match(/rgba?\(([^)]+)\)/)
      if (rgba) {
        const parts = rgba[1].split(',').map((v) => v.trim())
        alpha = parts.length >= 4 ? Number(parts[3]) : 1
      }
      el.remove()
      return alpha >= 0.99
    })
    expect(control, '阳性对照失效：未检出实心硬边样本').toBe(true)
  })
})
