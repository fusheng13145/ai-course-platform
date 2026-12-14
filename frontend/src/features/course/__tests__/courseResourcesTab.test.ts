import { describe, expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'

/**
 * 学生「资料」页签（CourseResourcesTab，PRD §3.1 资源预览 / 下载）。
 * 这组用例原先钉在阅读列（ReaderTab）上，2026-12-05 随学习通式改造迁到资料页签：
 * 空态 / 失败态可区分、下载真的打端点、失败不谎报成功——四条保证原样带过来。
 */

const resourceApi = vi.hoisted(() => ({
  getResourceList: vi.fn(),
  downloadResource: vi.fn(),
  previewResource: vi.fn(),
}))
const chapterApi = vi.hoisted(() => ({ getStudentOutline: vi.fn() }))

vi.mock('@/features/resource/api/resource', () => ({ default: resourceApi }))
vi.mock('@/features/course/api/chapter', () => ({ default: chapterApi }))

const toast = vi.hoisted(() => vi.fn())
vi.mock('../../../design/composables/ui', () => ({
  useUi: () => ({ toast }),
}))

import CourseResourcesTab from '../views/tabs/CourseResourcesTab.vue'

const COURSE_ID = 4007

/** 预览弹窗内部走 Blob / iframe，这里换成存根，只确认它被以正确的资源打开 */
const stubs = {
  ResourcePreviewDialog: {
    props: ['open', 'resource'],
    template:
      '<div class="preview-stub" :data-open="String(open)" :data-id="resource ? String(resource.id) : \'\'"></div>',
  },
}

const openMock = vi.fn()

function mountTab() {
  return mount(CourseResourcesTab, { props: { courseId: COURSE_ID }, global: { stubs } })
}

const findButton = (wrapper: ReturnType<typeof mount>, label: string) =>
  wrapper.findAll('button').find((node) => node.text().includes(label))

const rows = (wrapper: ReturnType<typeof mount>) => wrapper.findAll('tbody tr')

beforeEach(() => {
  vi.clearAllMocks()
  toast.mockReset()
  openMock.mockReset()
  vi.stubGlobal('open', openMock)
  resourceApi.getResourceList.mockResolvedValue({ data: [] })
  resourceApi.downloadResource.mockResolvedValue(new Blob(['pdf-bytes']))
  chapterApi.getStudentOutline.mockResolvedValue({
    data: {
      chapters: [
        { id: 7, title: '传输层', items: [], children: [] },
        { id: 8, title: '应用层', items: [], children: [] },
      ],
    },
  })
})

describe('学生课程 · 资料页签', () => {
  it('挂载即按课程拉资源，渲染文件名、类型与上传时间', async () => {
    resourceApi.getResourceList.mockResolvedValue({
      data: [
        {
          id: 91,
          fileName: '第三章-传输层.pdf',
          fileType: 'application/pdf',
          uploadTime: '2026-11-01T09:30:00',
        },
        { id: 92, fileName: '实验指导.docx', uploadTime: null },
        { id: 93, fileName: '课堂录像.mp4', uploadTime: '2026-11-02T10:00:00' },
      ],
    })
    const wrapper = mountTab()
    await flushPromises()

    expect(resourceApi.getResourceList).toHaveBeenCalledWith(COURSE_ID)
    expect(wrapper.findAll('.course-resources tbody tr')).toHaveLength(3)
    const text = wrapper.text()
    expect(text).toContain('第三章-传输层.pdf')
    expect(text).toContain('2026-11-01 09:30')
    // 无上传时间时如实写"未知"，不伪造日期
    expect(text).toContain('上传时间未知')
    expect(text).toContain('PDF')
    expect(text).toContain('视频')
    expect(text).toContain('3 个')
    wrapper.unmount()
  })

  it('「归属章节」列用大纲把章节 id 换成章节标题；没有章节归属的不乱猜', async () => {
    resourceApi.getResourceList.mockResolvedValue({
      data: [
        { id: 91, fileName: 'a.pdf', chapterId: 8 },
        { id: 92, fileName: 'b.pdf' },
        { id: 93, fileName: 'c.pdf', chapterId: 999 },
      ],
    })
    const wrapper = mountTab()
    await flushPromises()

    const cells = rows(wrapper).map((row) => row.findAll('td')[2].text())
    expect(cells).toEqual(['应用层', '课程资料', '已归章节'])
    wrapper.unmount()
  })

  it('点「预览」以该资源打开预览对话框', async () => {
    resourceApi.getResourceList.mockResolvedValue({
      data: [{ id: 91, fileName: '讲义.pdf', fileType: 'application/pdf' }],
    })
    const wrapper = mountTab()
    await flushPromises()

    expect(wrapper.find('.preview-stub').attributes('data-open')).toBe('false')
    await findButton(wrapper, '预览')?.trigger('click')
    const stub = wrapper.find('.preview-stub')
    expect(stub.attributes('data-open')).toBe('true')
    expect(stub.attributes('data-id')).toBe('91')
    wrapper.unmount()
  })

  it('空数组＝确实没有资源，给可执行空态而不是空表', async () => {
    const wrapper = mountTab()
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(0)
    expect(wrapper.text()).toContain('本课程暂无资料')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('响应形状不对时按失败态呈现，不画成"没有资源"；重试成功后恢复空态', async () => {
    resourceApi.getResourceList.mockResolvedValueOnce({ data: { records: [] } })
    const wrapper = mountTab()
    await flushPromises()

    const alert = wrapper.find('[role="alert"]')
    expect(alert.exists()).toBe(true)
    expect(alert.text()).toContain('课程资料加载失败')
    // 失败态不得同时显示"没有资料"的空态文案
    expect(wrapper.text()).not.toContain('本课程暂无资料')

    await findButton(wrapper, '重试')?.trigger('click')
    await flushPromises()
    expect(resourceApi.getResourceList).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('本课程暂无资料')
    wrapper.unmount()
  })

  it('点下载会真的打下载端点；失败时提示且不谎报成功', async () => {
    resourceApi.getResourceList.mockResolvedValue({
      data: [{ id: 93, fileName: '讲义.pdf', uploadTime: '2026-11-02T10:00:00' }],
    })
    resourceApi.downloadResource.mockRejectedValueOnce(new Error('403'))
    const wrapper = mountTab()
    await flushPromises()

    const button = findButton(wrapper, '下载')
    expect(button, '缺少下载按钮').toBeTruthy()
    await button!.trigger('click')
    await flushPromises()
    expect(resourceApi.downloadResource).toHaveBeenCalledWith(93)
    expect(toast).toHaveBeenCalledWith(expect.stringContaining('资源下载失败'), 'danger')
    // 失败后按钮恢复可点，不卡在「下载中…」
    expect(button!.attributes('disabled')).toBeUndefined()
    expect(button!.text()).toBe('下载')

    // 成功路径：拿到 Blob 后发起浏览器下载（jsdom 没有 createObjectURL，退回直链），不弹失败提示
    toast.mockClear()
    await button!.trigger('click')
    await flushPromises()
    expect(resourceApi.downloadResource).toHaveBeenCalledTimes(2)
    expect(openMock).toHaveBeenCalledWith('/api/resources/download/93', '_blank', 'noopener')
    expect(toast).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
