import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ChapterTreeSelect from '../components/ChapterTreeSelect.vue'
import type { KnowledgeChapterOption } from '../../knowledge/composables/knowledgeGraphView'

const options: KnowledgeChapterOption[] = [
  {
    id: 1,
    name: '第1章 概述',
    label: '第1章 概述',
    depth: 1,
    path: '第1章 概述',
    members: 3,
  },
  {
    id: 2,
    name: '1.1 基本概念',
    label: '1.1 基本概念（第1章 概述下）',
    depth: 2,
    parentId: 1,
    parentName: '第1章 概述',
    path: '第1章 概述 / 1.1 基本概念',
    members: 0,
  },
  {
    id: 3,
    name: '1.1.1 分层结构',
    label: '1.1.1 分层结构（1.1 基本概念下）',
    depth: 3,
    parentId: 2,
    parentName: '1.1 基本概念',
    path: '第1章 概述 / 1.1 基本概念 / 1.1.1 分层结构',
    members: 1,
  },
  {
    id: 4,
    name: '第2章 物理层',
    label: '第2章 物理层',
    depth: 1,
    path: '第2章 物理层',
    members: 2,
  },
  {
    id: 5,
    name: '2.1 数据通信',
    label: '2.1 数据通信（第2章 物理层下）',
    depth: 2,
    parentId: 4,
    parentName: '第2章 物理层',
    path: '第2章 物理层 / 2.1 数据通信',
    members: 0,
  },
]

async function openMenu(modelValue = '') {
  const wrapper = mount(ChapterTreeSelect, { props: { options, modelValue } })
  await wrapper.get('.chapter-trigger').trigger('click')
  return wrapper
}

describe('章节折叠选择器', () => {
  it('默认只展开章与一级小节，更深层保持折叠', async () => {
    const wrapper = await openMenu()
    const labels = wrapper.findAll('.chapter-tree-row').map((row) => row.text())
    expect(labels).toHaveLength(4)
    expect(labels[0]).toContain('第1章 概述')
    expect(labels[1]).toContain('1.1 基本概念')
    expect(labels[2]).toContain('第2章 物理层')
    expect(labels[3]).toContain('2.1 数据通信')
    expect(wrapper.text()).not.toContain('1.1.1 分层结构')
    wrapper.unmount()
  })

  it('展开一级小节后才显示更深层小节', async () => {
    const wrapper = await openMenu()
    await wrapper.findAll('.chapter-fold')[1].trigger('click')
    expect(wrapper.text()).toContain('1.1.1 分层结构')
    wrapper.unmount()
  })

  it('选中深层小节时自动展开其祖先链', async () => {
    const wrapper = await openMenu('3')
    expect(wrapper.text()).toContain('1.1.1 分层结构')
    wrapper.unmount()
  })

  it('选择章节后向父级回传字符串 id', async () => {
    const wrapper = await openMenu()
    await wrapper.findAll('.chapter-pick')[0].trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['1'])
    wrapper.unmount()
  })
})
