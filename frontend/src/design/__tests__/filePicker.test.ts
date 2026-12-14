import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import FilePicker from '../components/FilePicker.vue'

function setFiles(input: HTMLInputElement, files: File[]) {
  Object.defineProperty(input, 'files', { value: files, configurable: true })
}

function fileOf(name: string, size: number, type = 'application/octet-stream') {
  const file = new File(['x'], name, { type })
  Object.defineProperty(file, 'size', { value: size })
  return file
}

describe('FilePicker', () => {
  it('选择文件后同时抛出原生 change 与 pick，老页面可继续读 event.target.files', async () => {
    const wrapper = mount(FilePicker)
    const file = fileOf('report.pdf', 1024)
    const input = wrapper.find('input[type="file"]').element as HTMLInputElement
    setFiles(input, [file])
    await wrapper.find('input[type="file"]').trigger('change')

    const change = wrapper.emitted('change')
    expect(change).toHaveLength(1)
    const event = change?.[0]?.[0] as Event
    expect((event.target as HTMLInputElement).files).toHaveLength(1)
    expect(wrapper.emitted('pick')?.[0]?.[0]).toHaveLength(1)
  })

  it('超过数量上限时本地拦下，不抛 change', async () => {
    const wrapper = mount(FilePicker, { props: { maxCount: 10 } })
    const files = Array.from({ length: 11 }, (_, index) => fileOf(`f${index}.txt`, 10))
    const input = wrapper.find('input[type="file"]').element as HTMLInputElement
    setFiles(input, files)
    await wrapper.find('input[type="file"]').trigger('change')

    expect(wrapper.text()).toContain('最多上传 10 个文件')
    expect(wrapper.emitted('change')).toBeUndefined()
  })

  it('超过单文件大小上限时给出具体文案与文件名', async () => {
    const wrapper = mount(FilePicker, { props: { maxSizeMb: 50 } })
    const input = wrapper.find('input[type="file"]').element as HTMLInputElement
    setFiles(input, [fileOf('big.zip', 60 * 1024 * 1024)])
    await wrapper.find('input[type="file"]').trigger('change')

    expect(wrapper.text()).toContain('单个文件不超过 50MB：big.zip')
    expect(wrapper.emitted('change')).toBeUndefined()
  })

  it('扩展名不在白名单时拦下', async () => {
    const wrapper = mount(FilePicker, { props: { accept: '.pdf,.docx' } })
    const input = wrapper.find('input[type="file"]').element as HTMLInputElement
    setFiles(input, [fileOf('setup.exe', 10)])
    await wrapper.find('input[type="file"]').trigger('change')

    expect(wrapper.text()).toContain('不支持该文件格式：setup.exe')
    expect(wrapper.emitted('change')).toBeUndefined()
  })

  it('文件卡展示名称与大小，移除时抛出 remove', async () => {
    const wrapper = mount(FilePicker, {
      props: {
        items: [{ id: 'a', name: '很长的课程报告文件名称.pdf', size: 2048, status: 'done' }],
      },
    })

    expect(wrapper.find('.file-card-name').text()).toBe('很长的课程报告文件名称.pdf')
    expect(wrapper.find('.file-card-name').attributes('title')).toBe('很长的课程报告文件名称.pdf')
    expect(wrapper.text()).toContain('2.0 KB')

    await wrapper.find('.file-card .text-btn').trigger('click')
    expect(wrapper.emitted('remove')?.[0]?.[0]).toMatchObject({ id: 'a' })
  })

  it('compact 模式只渲染按钮与提示', () => {
    const wrapper = mount(FilePicker, {
      props: { compact: true, label: '更换头像', hint: 'JPG / PNG，2MB 以内' },
    })

    expect(wrapper.find('.file-drop').exists()).toBe(false)
    expect(wrapper.find('button').text()).toContain('更换头像')
    expect(wrapper.text()).toContain('JPG / PNG，2MB 以内')
    expect(wrapper.find('input[type="file"]').exists()).toBe(true)
  })
})
