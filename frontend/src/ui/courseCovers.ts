import generic from './assets/covers/generic.jpg'
import network from './assets/covers/network.jpg'
import math from './assets/covers/math.jpg'
import ml from './assets/covers/ml.jpg'
import python from './assets/covers/python.jpg'
import db from './assets/covers/db.jpg'
import ds from './assets/covers/ds.jpg'
import web from './assets/covers/web.jpg'
import deep from './assets/covers/deep.jpg'

/**
 * 课程封面。
 *
 * 课程没有上传封面的能力，这里按课程名/课程号挑一张学科主题的通用封面，
 * 命中不了就落到「通用书本」那张。规则顺序有讲究：先具体（深度学习）后宽泛（学习/数据），
 * 否则「深度学习」会被「学习」吃掉、「数据结构」会被「数据」吃掉。
 */
const RULES: Array<{ test: RegExp; cover: string }> = [
  { test: /深度学习|神经网络|deep\s*learning|neural/i, cover: deep },
  { test: /机器学习|人工智能|数据挖掘|machine\s*learning|\bAI\b/i, cover: ml },
  { test: /数据库|database|\bSQL\b|数据仓库/i, cover: db },
  { test: /数据结构|算法|data\s*structure|algorithm/i, cover: ds },
  { test: /计算机网络|网络原理|通信|networking|\bCN\d/i, cover: network },
  { test: /数学|高数|微积分|线性代数|概率|统计|\bMATH/i, cover: math },
  { test: /前端|web|html|css|javascript|\bvue\b|\breact\b/i, cover: web },
  { test: /python|程序设计|编程|开发|java|语言|软件工程/i, cover: python },
]

export function courseCover(name?: string | null, code?: string | null): string {
  const text = `${name || ''} ${code || ''}`.trim()
  if (!text) return generic
  for (const rule of RULES) {
    if (rule.test.test(text)) return rule.cover
  }
  return generic
}
