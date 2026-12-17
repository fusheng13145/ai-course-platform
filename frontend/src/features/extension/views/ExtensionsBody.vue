<template>
  <section class="extensions-body">
    <div class="tabs page-tabs" role="tablist" aria-label="扩展功能">
      <button
        v-for="group in visibleGroups"
        :key="group.id"
        class="btn btn-sm"
        :class="{ 'is-active': activeGroup === group.id }"
        role="tab"
        :aria-selected="activeGroup === group.id"
        @click="activeGroup = group.id"
      >
        {{ group.label }}
      </button>
    </div>

    <div class="extension-grid">
      <article v-for="action in visibleActions" :key="action.id" class="card extension-card">
        <header class="card-head">
          <div>
            <h2>{{ action.label }}</h2>
            <code>{{ action.method }} {{ action.path }}</code>
          </div>
          <button
            class="btn btn-sm btn-primary"
            :disabled="busyId === action.id || !ready(action)"
            @click="run(action)"
          >
            {{ busyId === action.id ? '执行中…' : '执行' }}
          </button>
        </header>
        <div v-if="action.params?.length" class="extension-fields">
          <label v-for="param in action.params" :key="param.key">
            <span>{{ param.label }}</span>
            <select
              v-if="param.key === 'courseId' && courseOptions.length"
              v-model="state(action)[param.key]"
            >
              <option value="">请选择课程</option>
              <option v-for="opt in courseOptions" :key="opt.id" :value="opt.id">
                {{ opt.label }}
              </option>
            </select>
            <input
              v-else
              v-model="state(action)[param.key]"
              :inputmode="param.text ? 'text' : 'numeric'"
            />
          </label>
        </div>
        <label v-if="action.body" class="extension-body-input">
          <span>请求参数（JSON，可按字段修改）</span>
          <textarea v-model="state(action).__body" rows="4" spellcheck="false"></textarea>
        </label>
        <pre
          v-if="results[action.id]"
          class="extension-result"
          :class="{ 'is-error': errors[action.id] }"
          >{{ results[action.id] }}</pre>
      </article>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import request from '@/shared/api/request'
import { unwrap } from '@/shared/utils/response'
import { getAllMyCourses } from '@/features/course/api/course'
import { useUi } from '@/design/composables/ui'

type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
type GroupId = 'learning' | 'grade' | 'analytics' | 'platform' | 'admin'
type Role = 'student' | 'teacher' | 'admin'

interface ParamDef {
  key: string
  label: string
  text?: boolean
}

interface ActionDef {
  id: string
  group: GroupId
  label: string
  method: Method
  path: string
  params?: ParamDef[]
  body?: string
  roles?: Role[]
}

interface CourseOption {
  id?: number | string
  name?: string
  label?: string
}

const { role } = useUi()
const activeGroup = ref<GroupId>('learning')
const busyId = ref('')
const results = reactive<Record<string, string>>({})
const errors = reactive<Record<string, boolean>>({})
const forms = reactive<Record<string, Record<string, string>>>({})
const courseOptions = ref<Array<{ id: string; label: string }>>([])

const P = (key: string, label: string, text = false): ParamDef => ({ key, label, text })
const course = P('courseId', '课程')
const id = (label = 'ID') => P('id', label)
const ALL: Role[] = ['student', 'teacher', 'admin']
const STAFF: Role[] = ['teacher', 'admin']
const defs: ActionDef[] = [
  {
    id: 'qa-graph',
    group: 'learning',
    label: '图谱约束问答',
    method: 'POST',
    path: '/ai/qa/graph-constrained',
    params: [course],
    body: '{"question":"TCP 三次握手","courseId":{{courseId}}}',
    roles: ALL,
  },
  {
    id: 'ai-questions',
    group: 'learning',
    label: 'AI 约束出题',
    method: 'POST',
    path: '/questions/ai-constrained/course/{courseId}',
    params: [course],
    body: '{"knowledgePoints":["TCP"],"type":"SINGLE_CHOICE","difficulty":"MEDIUM","countPerPoint":1}',
    roles: ['teacher'],
  },
  {
    id: 'grading-suggestions',
    group: 'learning',
    label: '生成 AI 批改建议',
    method: 'POST',
    path: '/submissions/{id}/grading-suggestions',
    params: [id('提交 ID')],
    roles: STAFF,
  },
  {
    id: 'grading-suggestions-get',
    group: 'learning',
    label: '查看批改建议',
    method: 'GET',
    path: '/submissions/{id}/grading-suggestions',
    params: [id('提交 ID')],
    roles: STAFF,
  },
  {
    id: 'grading-adopt',
    group: 'learning',
    label: '批量采纳批改建议',
    method: 'POST',
    path: '/submissions/{id}/grading-suggestions/adopt',
    params: [id('提交 ID')],
    body: '{"suggestionIds":[1]}',
    roles: STAFF,
  },
  {
    id: 'variants-create',
    group: 'learning',
    label: '生成错题变式',
    method: 'POST',
    path: '/questions/{id}/variants',
    params: [id('题目 ID')],
    roles: ['teacher'],
  },
  {
    id: 'variants-attempt',
    group: 'learning',
    label: '作答变式题',
    method: 'POST',
    path: '/questions/variants/{id}/attempt',
    params: [id('变式 ID')],
    body: '{"answer":"A","threshold":3}',
    roles: ['student'],
  },
  {
    id: 'quiz-start',
    group: 'learning',
    label: '开始章节测验会话',
    method: 'POST',
    path: '/chapter-items/{id}/quiz-sessions/start',
    params: [id('任务点 ID')],
    roles: ['student'],
  },
  {
    id: 'quiz-get',
    group: 'learning',
    label: '读取测验会话',
    method: 'GET',
    path: '/chapter-quiz-sessions/{id}',
    params: [id('会话 ID')],
    roles: ['student'],
  },
  {
    id: 'quiz-submit',
    group: 'learning',
    label: '提交测验会话',
    method: 'POST',
    path: '/chapter-quiz-sessions/{id}/submit',
    params: [id('会话 ID')],
    body: '{"answers":{}}',
    roles: ['student'],
  },
  {
    id: 'quiz-stats',
    group: 'learning',
    label: '章节测验学情',
    method: 'GET',
    path: '/chapter-items/{id}/quiz-stats',
    params: [id('任务点 ID')],
    roles: STAFF,
  },
  {
    id: 'unlock-rule',
    group: 'learning',
    label: '设置章节解锁规则',
    method: 'PUT',
    path: '/chapters/{id}/unlock-rule',
    params: [id('章节 ID')],
    body: '{"mode":"OPEN","threshold":3}',
    roles: ['teacher'],
  },
  {
    id: 'chapter-access',
    group: 'learning',
    label: '章节门禁判定',
    method: 'GET',
    path: '/chapters/course/{courseId}/access',
    params: [course],
    roles: ALL,
  },
  {
    id: 'chapter-exempt',
    group: 'learning',
    label: '设置章节豁免',
    method: 'POST',
    path: '/chapters/{id}/exemptions',
    params: [id('章节 ID')],
    body: '{"studentId":1,"reason":"已具备基础"}',
    roles: ['teacher'],
  },
  {
    id: 'activity-class',
    group: 'learning',
    label: '设置课堂活动教学班',
    method: 'PATCH',
    path: '/interaction/{type}/{id}/class',
    params: [P('type', '活动类型', true), id('活动 ID')],
    body: '{"teachingClassId":1}',
    roles: ['teacher'],
  },
  {
    id: 'activity-stats',
    group: 'learning',
    label: '课堂活动按班统计',
    method: 'GET',
    path: '/interaction/course/{courseId}/stats/by-class',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'path-generate',
    group: 'learning',
    label: '生成学习路径',
    method: 'POST',
    path: '/learning-paths/course/{courseId}/generate',
    params: [course],
    body: '{"availableMinutesPerDay":60,"targetKnowledgePointId":1,"goal":"掌握核心知识点"}',
    roles: ['student'],
  },
  {
    id: 'path-my',
    group: 'learning',
    label: '我的学习路径',
    method: 'GET',
    path: '/learning-paths/course/{courseId}/my',
    params: [course],
    roles: ['student'],
  },
  {
    id: 'path-get',
    group: 'learning',
    label: '路径详情',
    method: 'GET',
    path: '/learning-paths/{id}',
    params: [id('路径 ID')],
    roles: ALL,
  },
  {
    id: 'node-bind',
    group: 'learning',
    label: '绑定路径节点目标',
    method: 'PATCH',
    path: '/learning-path-nodes/{id}/target',
    params: [id('节点 ID')],
    body: '{"targetType":"TASK","targetId":1}',
    roles: ALL,
  },
  {
    id: 'node-complete',
    group: 'learning',
    label: '完成路径节点',
    method: 'POST',
    path: '/learning-path-nodes/{id}/complete',
    params: [id('节点 ID')],
    roles: ALL,
  },
  {
    id: 'resource-recommend',
    group: 'learning',
    label: '资源智能推荐',
    method: 'GET',
    path: '/resources/recommendations/course/{courseId}',
    params: [course],
    roles: ['student'],
  },
  {
    id: 'resource-click',
    group: 'learning',
    label: '记录资源点击',
    method: 'POST',
    path: '/resources/recommendations/course/{courseId}/click',
    params: [course],
    body: '{"resourceId":1,"knowledgePointId":1}',
    roles: ['student'],
  },

  {
    id: 'grade-publish',
    group: 'grade',
    label: '成绩公示',
    method: 'POST',
    path: '/grade/publish/course/{courseId}',
    params: [course],
    body: '{"freezeDays":7}',
    roles: ['teacher'],
  },
  {
    id: 'grade-freeze',
    group: 'grade',
    label: '成绩冻结/解冻',
    method: 'POST',
    path: '/grade/freeze/course/{courseId}',
    params: [course],
    body: '{"freeze":true}',
    roles: STAFF,
  },
  {
    id: 'grade-snapshot',
    group: 'grade',
    label: '学生成绩快照',
    method: 'GET',
    path: '/grade/snapshots/course/{courseId}/student/{studentId}',
    params: [course, P('studentId', '学生 ID')],
    roles: STAFF,
  },
  {
    id: 'grade-my-snapshot',
    group: 'grade',
    label: '我的成绩快照',
    method: 'GET',
    path: '/grade/final/me/{courseId}/snapshot',
    params: [course],
    roles: ['student'],
  },
  {
    id: 'grade-xlsx',
    group: 'grade',
    label: '导出成绩报表 xlsx',
    method: 'GET',
    path: '/grade/report/course/{courseId}/xlsx',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'appeal-create',
    group: 'grade',
    label: '提交成绩申诉',
    method: 'POST',
    path: '/grade/appeals/course/{courseId}',
    params: [course],
    body: '{"component":"FINAL","reason":"核对最终成绩"}',
    roles: ['student'],
  },
  {
    id: 'appeal-list',
    group: 'grade',
    label: '申诉列表',
    method: 'GET',
    path: '/grade/appeals/course/{courseId}',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'appeal-handle',
    group: 'grade',
    label: '处理成绩申诉',
    method: 'PATCH',
    path: '/grade/appeals/{id}',
    params: [id('申诉 ID')],
    body: '{"status":"APPROVED","result":"核对无误"}',
    roles: STAFF,
  },
  {
    id: 'class-report',
    group: 'grade',
    label: '教学班成绩报表',
    method: 'GET',
    path: '/grade/report/course/{courseId}/class/{id}',
    params: [course, id('教学班 ID')],
    roles: STAFF,
  },
  {
    id: 'attendance',
    group: 'grade',
    label: '考试考勤列表',
    method: 'GET',
    path: '/exam-sessions/{id}/attendance',
    params: [id('考试会话 ID')],
    roles: STAFF,
  },
  {
    id: 'attendance-mark',
    group: 'grade',
    label: '登记考试考勤',
    method: 'PATCH',
    path: '/exam-sessions/{id}/attendance',
    params: [id('考试会话 ID')],
    body: '{"records":[{"studentId":1,"status":"PRESENT","reason":""}]}',
    roles: STAFF,
  },
  {
    id: 'makeup',
    group: 'grade',
    label: '创建补考会话',
    method: 'POST',
    path: '/exam-sessions/{id}/makeup',
    params: [id('考试会话 ID')],
    body: '{"studentId":1,"reason":"缺考"}',
    roles: STAFF,
  },
  {
    id: 'aggregate',
    group: 'grade',
    label: '成绩聚合 BEST/LAST',
    method: 'GET',
    path: '/exam-papers/{id}/aggregate/student/{studentId}',
    params: [id('试卷 ID'), P('studentId', '学生 ID')],
    roles: STAFF,
  },
  {
    id: 'qti-export',
    group: 'grade',
    label: '导出 QTI XML',
    method: 'GET',
    path: '/interop/qti/export/{id}',
    params: [id('试卷 ID')],
    roles: STAFF,
  },

  {
    id: 'exam-analysis',
    group: 'analytics',
    label: '考试分析报告',
    method: 'GET',
    path: '/exam-papers/{id}/analysis',
    params: [id('试卷 ID')],
    roles: STAFF,
  },
  {
    id: 'exam-analysis-xlsx',
    group: 'analytics',
    label: '导出考试分析 xlsx',
    method: 'GET',
    path: '/exam-papers/{id}/analysis/xlsx',
    params: [id('试卷 ID')],
    roles: STAFF,
  },
  {
    id: 'report-create',
    group: 'analytics',
    label: '生成课程运行报告',
    method: 'POST',
    path: '/analytics/course/{courseId}/reports',
    params: [course],
    body: '{"periodType":"WEEK","periodStart":"2026-12-01","periodEnd":"2026-12-07"}',
    roles: ['teacher'],
  },
  {
    id: 'report-list',
    group: 'analytics',
    label: '课程运行报告列表',
    method: 'GET',
    path: '/analytics/course/{courseId}/reports',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'report-xlsx',
    group: 'analytics',
    label: '导出运行报告 xlsx',
    method: 'GET',
    path: '/analytics/reports/{id}/xlsx',
    params: [id('报告 ID')],
    roles: STAFF,
  },
  {
    id: 'class-profile',
    group: 'analytics',
    label: '教学班画像',
    method: 'GET',
    path: '/analytics/course/{courseId}/teaching-class/{id}',
    params: [course, id('教学班 ID')],
    roles: STAFF,
  },
  {
    id: 'thresholds',
    group: 'analytics',
    label: '课程风险阈值',
    method: 'PUT',
    path: '/analytics/course/{courseId}/thresholds',
    params: [course],
    body: '{"items":[{"dimension":"SCORE","warn":70,"critical":50}]}',
    roles: ['teacher'],
  },
  {
    id: 'discussion-accept',
    group: 'analytics',
    label: '采纳讨论回复',
    method: 'POST',
    path: '/discussions/posts/{id}/accept',
    params: [id('帖子 ID')],
    roles: STAFF,
  },
  {
    id: 'wordcloud',
    group: 'analytics',
    label: '讨论词云',
    method: 'GET',
    path: '/discussions/topics/{id}/wordcloud',
    params: [id('话题 ID')],
    roles: ALL,
  },
  {
    id: 'rules-get',
    group: 'analytics',
    label: '查看发帖规则',
    method: 'GET',
    path: '/discussions/course/{courseId}/rules',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'rules-set',
    group: 'analytics',
    label: '设置发帖规则',
    method: 'PUT',
    path: '/discussions/course/{courseId}/rules',
    params: [course],
    body: '{"minChars":2,"maxChars":2000,"dailyPostLimit":20,"duplicateThreshold":0.9}',
    roles: ['teacher'],
  },
  {
    id: 'rules-check',
    group: 'analytics',
    label: '检查发帖合规',
    method: 'POST',
    path: '/discussions/course/{courseId}/rules/check',
    params: [course],
    body: '{"content":"示例讨论内容"}',
    roles: ALL,
  },
  {
    id: 'rush-config',
    group: 'analytics',
    label: '抢答规则配置',
    method: 'PUT',
    path: '/interaction/rush/{id}/config',
    params: [id('抢答活动 ID')],
    body: '{"scoreRule":[{"rank":1,"score":10}],"round":1,"parentId":null}',
    roles: ['teacher'],
  },
  {
    id: 'rush-join',
    group: 'analytics',
    label: '参与抢答',
    method: 'POST',
    path: '/interaction/rush/{id}/join',
    params: [id('抢答活动 ID')],
    roles: ['student'],
  },
  {
    id: 'rush-leaderboard',
    group: 'analytics',
    label: '抢答排行榜',
    method: 'GET',
    path: '/interaction/rush/{id}/leaderboard',
    params: [id('抢答活动 ID')],
    roles: STAFF,
  },
  {
    id: 'random-pick',
    group: 'analytics',
    label: '随机选人',
    method: 'POST',
    path: '/interaction/random-pick/course/{courseId}',
    params: [course],
    body: '{"teachingClassId":1,"activityId":1,"round":1}',
    roles: ['teacher'],
  },
  {
    id: 'pick-score',
    group: 'analytics',
    label: '随机选人打分',
    method: 'PATCH',
    path: '/interaction/random-pick/{id}/score',
    params: [id('抽选记录 ID')],
    body: '{"score":90,"note":""}',
    roles: ['teacher'],
  },
  {
    id: 'task-group-mode',
    group: 'analytics',
    label: '作业分组模式',
    method: 'PUT',
    path: '/tasks/{id}/group-mode',
    params: [id('作业 ID')],
    body: '{"groupMode":"GROUP","groupId":1}',
    roles: ['teacher'],
  },
  {
    id: 'task-group-grade',
    group: 'analytics',
    label: '按组批改作业',
    method: 'POST',
    path: '/tasks/{id}/groups/{groupId}/grade',
    params: [id('作业 ID'), P('groupId', '小组 ID')],
    body: '{"score":90,"feedback":""}',
    roles: STAFF,
  },
  {
    id: 'question-stats',
    group: 'analytics',
    label: '题库统计',
    method: 'GET',
    path: '/questions/stats/course/{courseId}',
    params: [course],
    roles: STAFF,
  },

  {
    id: 'catalog',
    group: 'platform',
    label: '课程门户目录',
    method: 'GET',
    path: '/courses/catalog',
    roles: ALL,
  },
  {
    id: 'catalog-detail',
    group: 'platform',
    label: '门户课程详情',
    method: 'GET',
    path: '/courses/catalog/{id}',
    params: [id('课程定义 ID')],
    roles: ALL,
  },
  {
    id: 'catalog-apply',
    group: 'platform',
    label: '申请加入课程',
    method: 'POST',
    path: '/courses/catalog/{id}/apply',
    params: [id('课程 ID')],
    body: '{"reason":"希望加入学习"}',
    roles: ['student'],
  },
  {
    id: 'catalog-my-apps',
    group: 'platform',
    label: '我的入课申请',
    method: 'GET',
    path: '/courses/catalog/applications/my',
    roles: ['student'],
  },
  {
    id: 'join-apps',
    group: 'platform',
    label: '课程入课申请列表',
    method: 'GET',
    path: '/courses/{courseId}/join-applications',
    params: [course],
    roles: STAFF,
  },
  {
    id: 'join-review',
    group: 'platform',
    label: '审核入课申请',
    method: 'PATCH',
    path: '/courses/join-applications/{id}',
    params: [id('申请 ID')],
    body: '{"status":"APPROVED","note":"同意"}',
    roles: STAFF,
  },
  {
    id: 'push-subscribe',
    group: 'platform',
    label: '登记推送订阅',
    method: 'POST',
    path: '/push/subscribe',
    body: '{"endpoint":"https://example.invalid/push","p256dh":"","auth":"","categories":["ASSIGNMENT"]}',
    roles: ALL,
  },
  {
    id: 'push-unsubscribe',
    group: 'platform',
    label: '取消推送订阅',
    method: 'POST',
    path: '/push/unsubscribe',
    body: '{"endpoint":"https://example.invalid/push"}',
    roles: ALL,
  },
  {
    id: 'push-list',
    group: 'platform',
    label: '我的推送订阅',
    method: 'GET',
    path: '/push/subscriptions',
    roles: ALL,
  },
  {
    id: 'push-status',
    group: 'platform',
    label: '推送通道状态',
    method: 'GET',
    path: '/push/status',
    roles: ALL,
  },
  {
    id: 'group-config',
    group: 'platform',
    label: '分组配置',
    method: 'PUT',
    path: '/course-groups/{id}/config',
    params: [id('小组 ID')],
    body: '{"leaderId":1,"teachingClassId":1,"maxMembers":6}',
    roles: ['teacher'],
  },
  {
    id: 'group-join',
    group: 'platform',
    label: '学生自选分组',
    method: 'POST',
    path: '/course-groups/{id}/join',
    params: [id('小组 ID')],
    roles: ['student'],
  },
  {
    id: 'peer-weights',
    group: 'platform',
    label: '互评权重配置',
    method: 'PUT',
    path: '/tasks/{id}/peer-review/weights',
    params: [id('作业 ID')],
    body: '{"selfWeight":10,"peerWeight":20,"groupWeight":20,"intergroupWeight":20,"teacherWeight":30}',
    roles: ['teacher'],
  },
  {
    id: 'group-attachment',
    group: 'platform',
    label: '小组附件提交',
    method: 'POST',
    path: '/tasks/{id}/groups/{groupId}/attachment',
    params: [id('作业 ID'), P('groupId', '小组 ID')],
    body: '{"content":"小组作业说明","attachmentUrls":["/uploads/example.pdf"]}',
    roles: ['student'],
  },
  {
    id: 'qti-import',
    group: 'platform',
    label: '导入 QTI XML',
    method: 'POST',
    path: '/interop/qti/import/{courseId}',
    params: [course],
    body: '{"xml":"<questestinterop/>"}',
    roles: ['teacher'],
  },
  {
    id: 'lti-deep-link',
    group: 'platform',
    label: 'LTI Deep Linking',
    method: 'POST',
    path: '/interop/lti/deep-linking/{courseId}',
    params: [course],
    roles: ['teacher'],
  },
  {
    id: 'lti-score',
    group: 'platform',
    label: 'LTI 成绩回传入队',
    method: 'POST',
    path: '/interop/lti/score-return/{courseId}',
    params: [course],
    body: '{"studentId":1,"score":90,"maxScore":100}',
    roles: ['teacher'],
  },
  {
    id: 'scorm-import',
    group: 'platform',
    label: 'SCORM 导入登记',
    method: 'POST',
    path: '/interop/scorm/import/{courseId}',
    params: [course],
    body: '{"items":[{"identifier":"scorm-item-1"}]}',
    roles: ['teacher'],
  },
  {
    id: 'sync-roster',
    group: 'platform',
    label: '教务名单同步',
    method: 'POST',
    path: '/integration/sync/{courseId}/roster',
    params: [course],
    body: '{"adapter":"FILE","rows":[{"studentNo":"242210709228"}]}',
    roles: ['teacher'],
  },
  {
    id: 'sync-grades',
    group: 'platform',
    label: '教务成绩同步',
    method: 'POST',
    path: '/integration/sync/{courseId}/grades',
    params: [course],
    body: '{"adapter":"FILE","rows":[{"studentNo":"242210709228","score":90}]}',
    roles: ['teacher'],
  },
  {
    id: 'sync-jobs',
    group: 'platform',
    label: '教务同步任务',
    method: 'GET',
    path: '/integration/sync/{courseId}/jobs',
    params: [course],
    roles: STAFF,
  },

  {
    id: 'admin-campus-dashboard',
    group: 'admin',
    label: '校级数据大屏',
    method: 'GET',
    path: '/admin/dashboard/campus',
    roles: ['admin'],
  },
  {
    id: 'admin-batch-teacher',
    group: 'admin',
    label: '批量调整课程教师',
    method: 'POST',
    path: '/admin/batch/course-teacher',
    body: '{"items":[{"courseId":4178,"teacherId":1002}]}',
    roles: ['admin'],
  },
  {
    id: 'admin-batch-withdraw',
    group: 'admin',
    label: '名单自动退选',
    method: 'POST',
    path: '/admin/batch/enrollments/auto-withdraw',
    body: '{"courseId":4178}',
    roles: ['admin'],
  },
  {
    id: 'admin-batch-recycle',
    group: 'admin',
    label: '课程定义自动回收',
    method: 'POST',
    path: '/admin/batch/course-definitions/recycle',
    body: '{"definitionIds":[]}',
    roles: ['admin'],
  },
  {
    id: 'admin-tenant-quota',
    group: 'admin',
    label: '租户配额查询',
    method: 'GET',
    path: '/admin/tenants/{id}/quota',
    params: [id('租户 ID')],
    roles: ['admin'],
  },
  {
    id: 'admin-tenant-quota-set',
    group: 'admin',
    label: '租户配额更新',
    method: 'PUT',
    path: '/admin/tenants/{id}/quota',
    params: [id('租户 ID')],
    body: '{"maxCourses":10,"maxUsers":500}',
    roles: ['admin'],
  },
]

const GROUPS: Array<{ id: GroupId; label: string }> = [
  { id: 'learning', label: '学习与 AI' },
  { id: 'grade', label: '成绩与考试' },
  { id: 'analytics', label: '分析、互动与报告' },
  { id: 'platform', label: '平台、门户与互操作' },
  { id: 'admin', label: '管理员批处理' },
]

const currentRole = computed<Role>(() => {
  const value = String(role.value || 'student').toLowerCase()
  return value === 'teacher' || value === 'admin' ? value : 'student'
})

function allowed(action: ActionDef): boolean {
  return !action.roles || action.roles.includes(currentRole.value)
}

const visibleGroups = computed(() =>
  GROUPS.filter((group) => defs.some((a) => a.group === group.id && allowed(a))),
)
const visibleActions = computed(() =>
  defs.filter((a) => a.group === activeGroup.value && allowed(a)),
)

function state(action: ActionDef): Record<string, string> {
  if (!forms[action.id]) {
    const initial: Record<string, string> = {}
    for (const param of action.params || []) initial[param.key] = ''
    if (action.body) initial.__body = action.body
    forms[action.id] = initial
  }
  return forms[action.id]
}

function ready(action: ActionDef): boolean {
  return (action.params || []).every(
    (param) => String(state(action)[param.key] || '').trim().length > 0,
  )
}

function requestPath(action: ActionDef): string {
  let url = action.path
  for (const param of action.params || []) {
    url = url.replace(`{${param.key}}`, encodeURIComponent(String(state(action)[param.key]).trim()))
  }
  return url
}

function bodyText(action: ActionDef): string {
  let body = String(state(action).__body || '{}')
  for (const param of action.params || []) {
    body = body.replaceAll(`{{${param.key}}}`, String(state(action)[param.key]).trim())
  }
  return body
}

function isFileAction(action: ActionDef): boolean {
  return (
    action.method === 'GET' &&
    (action.path.endsWith('/xlsx') || action.path.includes('/qti/export/'))
  )
}

function triggerDownload(blob: Blob, action: ActionDef) {
  const ext = action.path.endsWith('/xlsx') ? 'xlsx' : 'xml'
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `${action.id}-${Date.now()}.${ext}`
  link.click()
  URL.revokeObjectURL(link.href)
}

async function run(action: ActionDef) {
  busyId.value = action.id
  errors[action.id] = false
  try {
    const url = requestPath(action)
    let response: unknown
    if (isFileAction(action)) {
      const blob = await request.get(url, { responseType: 'blob' })
      triggerDownload(blob as unknown as Blob, action)
      results[action.id] = '文件已开始下载'
      return
    }
    const data = action.body ? JSON.parse(bodyText(action)) : undefined
    if (action.method === 'GET') response = await request.get(url)
    else if (action.method === 'POST') response = await request.post(url, data)
    else if (action.method === 'PUT') response = await request.put(url, data)
    else if (action.method === 'PATCH') response = await request.patch(url, data)
    else response = await request.delete(url)
    results[action.id] = JSON.stringify(unwrap(response), null, 2)
  } catch (error) {
    errors[action.id] = true
    const err = error as { response?: { data?: unknown }; message?: string }
    results[action.id] = JSON.stringify(
      err?.response?.data || { message: err?.message || '请求失败' },
      null,
      2,
    )
  } finally {
    busyId.value = ''
  }
}

async function loadCourses() {
  try {
    const rows = (await getAllMyCourses()) as CourseOption[]
    courseOptions.value = rows
      .filter((item) => item.id != null)
      .map((item) => ({
        id: String(item.id),
        label: String(item.name || item.label || `课程 ${item.id}`),
      }))
  } catch {
    courseOptions.value = []
  }
}

onMounted(() => void loadCourses())
</script>

<style scoped>
.extensions-body {
  display: grid;
  gap: 14px;
}
.extension-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 12px;
}
.extension-card {
  display: grid;
  gap: 10px;
  align-content: start;
}
.extension-card code {
  font-size: var(--fs-meta);
  color: var(--ink-3);
  word-break: break-all;
}
.extension-fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 8px;
}
.extension-fields label,
.extension-body-input {
  display: grid;
  gap: 4px;
  font-size: var(--fs-meta);
  color: var(--ink-3);
}
.extension-body-input textarea {
  font-family: inherit;
  font-size: 12px;
}
.extension-result {
  margin: 0;
  max-height: 220px;
  overflow: auto;
  padding: 8px;
  border-radius: 12px;
  background: rgba(16, 111, 99, 0.06);
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
.extension-result.is-error {
  background: rgba(190, 60, 60, 0.08);
}
</style>
