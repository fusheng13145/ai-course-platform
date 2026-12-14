import { describe, expect, it } from 'vitest'
import {
  chapterIdsForKnowledgeNode,
  descendantChapterIds,
  formatDue,
  resourceKindOf,
  resourcesInChapters,
  tasksInChapters,
  unboundResources,
  unboundTasks,
  type LearningMap,
} from '../learningMap'

const map: LearningMap = {
  chapters: [
    {
      id: 10,
      title: '第1章',
      parentId: null,
      knowledgeChapterIds: [100],
      knowledgePointIds: [101],
    },
    { id: 11, title: '第1节', parentId: 10, knowledgeChapterIds: [100], knowledgePointIds: [201] },
    {
      id: 12,
      title: '第2章',
      parentId: null,
      knowledgeChapterIds: [102],
      knowledgePointIds: [202],
    },
  ],
  resources: [
    { id: 1, chapterId: 10, fileName: '课件.pdf', fileType: 'application/pdf' },
    { id: 2, chapterId: 11, fileName: '实验.mp4', fileType: 'video/mp4' },
    { id: 3, chapterId: 12, fileName: '第二章.pdf' },
    { id: 4, chapterId: null, fileName: '大纲.docx' },
  ],
  tasks: [
    { id: 21, chapterId: 10, title: '作业1', dueDate: '2026-12-01T10:00:00' },
    { id: 22, chapterId: 12, title: '作业2' },
    { id: 23, chapterId: null, title: '课程作业' },
  ],
}

describe('learningMap · 章节与知识点归属', () => {
  it('章节节点带子章节：父章节的资料与作业包含子章节', () => {
    expect(descendantChapterIds(map.chapters ?? [], 10)).toEqual(['10', '11'])
    expect(
      resourcesInChapters(map, descendantChapterIds(map.chapters ?? [], 10)).map((r) => r.id),
    ).toEqual([1, 2])
    expect(
      tasksInChapters(map, descendantChapterIds(map.chapters ?? [], 10)).map((t) => t.id),
    ).toEqual([21])
  })

  it('知识点节点命中直接挂载与章节节点映射', () => {
    expect(chapterIdsForKnowledgeNode(map, 101)).toEqual(['10'])
    expect(chapterIdsForKnowledgeNode(map, 201)).toEqual(['11'])
    expect(chapterIdsForKnowledgeNode(map, 100)).toEqual(['10', '11'])
    expect(chapterIdsForKnowledgeNode(map, 999)).toEqual([])
  })

  it('章节节点的后代知识点一起参与匹配', () => {
    expect(chapterIdsForKnowledgeNode(map, 100, [202])).toEqual(['10', '11', '12'])
  })

  it('未归章节的课程级资料与作业单独列出', () => {
    expect(unboundResources(map).map((r) => r.id)).toEqual([4])
    expect(unboundTasks(map).map((t) => t.id)).toEqual([23])
  })
})

describe('learningMap · 资源类型与截止时间', () => {
  it('按 MIME 或扩展名归类，未知类型不猜测', () => {
    expect(resourceKindOf('application/pdf')).toBe('document')
    expect(resourceKindOf('', '第1章.pptx')).toBe('document')
    expect(resourceKindOf('video/mp4')).toBe('video')
    expect(resourceKindOf('', 'a.mp3')).toBe('audio')
    expect(resourceKindOf('image/png')).toBe('image')
    expect(resourceKindOf('application/octet-stream', 'a.bin')).toBe('other')
  })

  it('截止时间缺省时如实写未设置', () => {
    expect(formatDue('2026-12-01T10:00:00')).toBe('2026-12-01 10:00')
    expect(formatDue(null)).toBe('未设置截止')
  })
})
