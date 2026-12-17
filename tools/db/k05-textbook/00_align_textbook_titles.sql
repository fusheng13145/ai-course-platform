-- K-05 前置：按教材《计算机网络》（谢希仁 第 8 版）对齐 4178 知识点相关标题与描述
-- 原则：一切与知识点相关的名称、描述、章节归属以教材为准；仅处理 course_id=4178，幂等可重跑。
-- 注意：本脚本只改名称/描述，不改挂接与关系结构；更细的 4.x 小节层级重算属后续“图谱重算”批次。

-- 1. 平台教学章标题：教材第 1、3 章
UPDATE course_chapters SET title = '第1章 概述' WHERE course_id = 4178 AND id = 7003001;
UPDATE course_chapters SET title = '第3章 数据链路层' WHERE course_id = 4178 AND id = 7003003;
-- 平台专题章 7003005 原题“4.5 路由算法与协议专题”与教材 4.5（IPv6）编号冲突，按教材 4.6 正名
UPDATE course_chapters SET title = '4.6 互联网的路由选择协议' WHERE course_id = 4178 AND id = 7003005;

-- 2. 知识图谱章节点名称
UPDATE knowledge_points SET name = '第1章 概述'
 WHERE course_id = 4178 AND id = 7100000;
UPDATE knowledge_points SET name = '第3章 数据链路层'
 WHERE course_id = 4178 AND id = 7100002;

-- 3. 章节点描述：清除旧平台编号（“第5章 路由算法与协议”“第6章 传输层”等）与“平台课程章节”口径
UPDATE knowledge_points SET description = '教材章节：第1章 概述'
 WHERE course_id = 4178 AND id = 7100000;
UPDATE knowledge_points SET description = '教材章节：第2章 物理层'
 WHERE course_id = 4178 AND id = 7100001;
UPDATE knowledge_points SET description = '教材章节：第3章 数据链路层'
 WHERE course_id = 4178 AND id = 7100002;
UPDATE knowledge_points SET description = '教材章节：第4章 网络层'
 WHERE course_id = 4178 AND id = 7100003;
UPDATE knowledge_points SET description = '教材第4章 4.6 互联网的路由选择协议（路由算法与协议）'
 WHERE course_id = 4178 AND id = 7100004;
UPDATE knowledge_points SET description = '教材章节：第5章 运输层'
 WHERE course_id = 4178 AND id = 7100005;
UPDATE knowledge_points SET description = '教材章节：第6章 应用层'
 WHERE course_id = 4178 AND id = 7100006;
UPDATE knowledge_points SET description = '教材章节：第7章 网络安全'
 WHERE course_id = 4178 AND id = 7100007;
UPDATE knowledge_points SET description = '教材章节：第8章 互联网上的音频/视频服务'
 WHERE course_id = 4178 AND id = 7100008;
UPDATE knowledge_points SET description = '教材章节：第9章 无线网络和移动网络'
 WHERE course_id = 4178 AND id = 7100009;