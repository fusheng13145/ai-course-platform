import generic from './assets/covers/generic.jpg'
import generic2 from './assets/covers/generic-2.jpg'
import generic3 from './assets/covers/generic-3.jpg'
import network from './assets/covers/network.jpg'
import network2 from './assets/covers/network-2.jpg'
import network3 from './assets/covers/network-3.jpg'
import math from './assets/covers/math.jpg'
import ml from './assets/covers/ml.jpg'
import python from './assets/covers/python.jpg'
import db from './assets/covers/db.jpg'
import ds from './assets/covers/ds.jpg'
import web from './assets/covers/web.jpg'
import deep from './assets/covers/deep.jpg'

/**
 * 课程封面（网图，640×360，来源见 assets/covers）。
 *
 * 课程没有上传封面的能力，这里按课程名/课程号挑学科主题的实拍照片，
 * 命中不了就落到「通用课堂」那组。
 *
 * 两个约定：
 * 1. 规则顺序先具体后宽泛——「深度学习」必须排在「学习」之前，「数据结构」必须排在「数据」之前，
 *    否则会被宽规则吃掉。
 * 2. 同一学科准备多张时（目前是计算机网络与通用），按课程 id 取模轮换，
 *    避免同一页里几张卡用同一张图（测试库里有 3 门同名「计算机网络」）。
 */
const RULES: Array<{ test: RegExp; covers: string[] }> = [
  { test: /深度学习|神经网络|deep\s*learning|neural/i, covers: [deep] },
  { test: /机器学习|人工智能|数据挖掘|machine\s*learning|\bAI\b/i, covers: [ml] },
  { test: /数据库|database|\bSQL\b|数据仓库/i, covers: [db] },
  { test: /数据结构|算法|data\s*structure|algorithm/i, covers: [ds] },
  { test: /计算机网络|网络原理|通信|networking|\bCN\d/i, covers: [network, network2, network3] },
  { test: /数学|高数|微积分|线性代数|概率|统计|\bMATH/i, covers: [math] },
  { test: /前端|web|html|css|javascript|\bvue\b|\breact\b/i, covers: [web] },
  { test: /python|程序设计|编程|开发|java|语言|软件工程/i, covers: [python] },
]

const GENERIC = [generic, generic2, generic3]

export function courseCover(
  name?: string | null,
  code?: string | null,
  id?: number | null,
): string {
  const text = `${name || ''} ${code || ''}`.trim()
  // 同一门课每次都要拿到同一张图，但同组里的课要尽量分散——
  // 用「课程号 + id」的字符和做种子，而不是 id 取模：测试库里有几门同名课，id 是连号。
  const seed = [...`${text}#${id ?? ''}`].reduce(
    (acc, ch) => (acc * 31 + ch.charCodeAt(0)) % 1000003,
    7,
  )
  const pick = (list: string[]) => (list.length === 1 ? list[0] : list[seed % list.length])
  if (!text) return pick(GENERIC)
  for (const rule of RULES) {
    if (rule.test.test(text)) return pick(rule.covers)
  }
  return pick(GENERIC)
}
