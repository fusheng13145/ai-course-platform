<template>
  <section class="kg">
    <div v-if="!embedded" class="course-tab-bar">
      <div>
        <h2>知识图谱</h2>
      </div>
      <div class="course-tab-actions">
        <button
          v-if="!isStudent"
          class="btn btn-ghost"
          type="button"
          @click="extractionOpen = true"
        >
          AI 建图
        </button>
        <button class="btn btn-ghost" :disabled="graphLoading" @click="loadGraph">重载图谱</button>
        <button class="btn btn-ghost" :disabled="overviewLoading" @click="loadOverview">
          重载概览
        </button>
      </div>
    </div>

    <div v-if="loadError" class="callout">
      <span>加载失败</span>
      <p>{{ loadError }}</p>
    </div>

    <div class="kg-grid kg-graph-layout">
      <!-- ==================== 关系图 ==================== -->
      <section
        ref="graphCardEl"
        class="card kg-graph-card"
        :class="{ 'is-tree-fullscreen': isGraphFullscreen && activeView === 'tree' }"
      >
        <header class="card-head">
          <div>
            <h2>
              关系图
              <span v-if="activeView === 'tree' && treeHierarchy" class="chip chip-mute">
                {{ treeHierarchy.chapterCount }} 章 · {{ treeHierarchy.sectionCount }} 节 ·
                {{ treeHierarchy.attachedPointCount }} 点
                <template v-if="expandedTreeChapterIds.size">
                  · 已展开 {{ expandedTreeChapterIds.size }} 个分支
                </template>
                <template v-if="isDenseTree"> · 密集模式，节点名称自动换行 </template>
              </span>
              <span v-else class="chip chip-mute">
                {{
                  activeView === 'relations'
                    ? relationsGraphView.nodes.length
                    : visibleNodes.length
                }}/{{ nodes.length }} 节点 ·
                {{
                  activeView === 'relations'
                    ? relationsGraphView.links.length
                    : visibleLinks.length
                }}/{{ links.length }}
                边
              </span>
            </h2>
          </div>
          <div class="kg-head-actions">
            <div class="kg-segmented kg-view-switch" role="group" aria-label="图谱视图">
              <button
                class="btn btn-ghost"
                :class="{ 'is-active': activeView === 'panorama' }"
                :aria-pressed="activeView === 'panorama'"
                @click="activeView = 'panorama'"
              >
                全景
              </button>
              <button
                class="btn btn-ghost"
                :class="{ 'is-active': activeView === 'relations' }"
                :aria-pressed="activeView === 'relations'"
                @click="activeView = 'relations'"
              >
                全景图谱
              </button>
              <button
                class="btn btn-ghost"
                :class="{ 'is-active': activeView === 'tree' }"
                :aria-pressed="activeView === 'tree'"
                @click="activeView = 'tree'"
              >
                层次树
              </button>
              <button
                class="btn btn-ghost"
                :class="{ 'is-active': activeView === 'chapter' }"
                :aria-pressed="activeView === 'chapter'"
                @click="openChapterGraph"
              >
                章节图谱
              </button>
            </div>

            <div v-if="activeView === 'tree'" class="kg-tree-actions">
              <button
                class="text-btn"
                type="button"
                :disabled="!canExpandAllTreeChapters"
                @click="expandAllTreeChapters"
              >
                全部展开
              </button>
              <button
                class="text-btn"
                type="button"
                :disabled="!expandedTreeChapterIds.size"
                @click="collapseAllTreeChapters"
              >
                全部收起
              </button>
            </div>

            <span class="kg-head-divider" aria-hidden="true"></span>

            <div class="kg-head-tools">
              <button
                class="btn btn-ghost kg-side-toggle"
                type="button"
                :aria-expanded="sideOpen"
                aria-controls="kg-side-panel"
                @click="sideOpen = !sideOpen"
              >
                图例与目录
              </button>
              <button
                class="btn btn-ghost kg-fullscreen-btn"
                type="button"
                :aria-label="isGraphFullscreen ? '退出关系图全屏' : '全屏观看关系图'"
                :aria-pressed="isGraphFullscreen"
                @click="toggleGraphFullscreen"
              >
                {{ isGraphFullscreen ? '退出全屏' : '全屏观看' }}
              </button>
            </div>
          </div>
        </header>

        <div class="kg-controls" aria-label="图谱显示控制">
          <div class="kg-control-group">
            <span class="kg-control-label">显示</span>
            <div class="kg-segmented" role="group" aria-label="显示层级">
              <button
                v-for="level in DISPLAY_LEVELS"
                :key="level"
                class="btn btn-ghost"
                :class="{ 'is-active': effectiveDisplayLevel === level }"
                :aria-pressed="effectiveDisplayLevel === level"
                :disabled="!hasChapterStructure && level !== 'all'"
                @click="setDisplayLevel(level)"
              >
                {{ DISPLAY_LEVEL_LABELS[level] }}
              </button>
            </div>
          </div>

          <div class="kg-control-group">
            <span class="kg-control-label">学情</span>
            <div v-if="studyOverview" class="kg-segmented" role="group" aria-label="学情着色口径">
              <button
                v-for="metric in STUDY_METRICS"
                :key="metric"
                class="btn btn-ghost"
                :class="{ 'is-active': studyMetric === metric }"
                :aria-pressed="studyMetric === metric"
                @click="onStudyMetricChange(metric)"
              >
                {{ studyMetricLabel(metric) }}
              </button>
            </div>
            <button
              v-else-if="!isStudent"
              class="btn btn-ghost"
              type="button"
              :disabled="studyLoading"
              @click="loadStudyOverview()"
            >
              {{ studyLoading ? '加载中…' : '加载班级学情' }}
            </button>
            <span v-else class="kg-control-label">{{
              studyLoading ? '学情读取中…' : studyError || '暂无学情'
            }}</span>
          </div>

          <label v-if="!isStudent && studyClassStudents.length" class="kg-control-field">
            <span class="kg-control-label">看学生</span>
            <select
              v-model="studyStudentId"
              class="kg-select"
              aria-label="选择学生查看个人图谱"
              @change="onStudyStudentChange"
            >
              <option value="">班级平均</option>
              <option
                v-for="student in studyClassStudents"
                :key="`study-${student.studentId}`"
                :value="String(student.studentId)"
              >
                {{ student.studentName || student.studentNo || `学生 #${student.studentId}` }}
              </option>
            </select>
          </label>

          <label class="kg-control-field">
            <span class="kg-control-label">关系</span>
            <select
              v-model="relationFilter"
              class="kg-select"
              aria-label="关系类型"
              @change="onRelationFilterChange"
            >
              <option v-for="filter in RELATION_FILTERS" :key="filter" :value="filter">
                {{ RELATION_FILTER_LABELS[filter] }}
              </option>
            </select>
          </label>

          <label
            v-if="
              activeView === 'relations' || (activeView === 'panorama' && displayLevel === 'core')
            "
            class="kg-control-field"
          >
            <span class="kg-control-label">知识点</span>
            <select
              v-model="relationsCoreLimit"
              class="kg-select"
              aria-label="知识点数量"
              @change="onRelationsCoreLimitChange"
            >
              <option
                v-for="option in RELATIONS_CORE_LIMITS"
                :key="String(option.value)"
                :value="option.value"
              >
                {{ option.label }}
              </option>
            </select>
          </label>

          <div class="kg-control-field">
            <span class="kg-control-label">章节</span>
            <ChapterTreeSelect
              :options="chapterOptions"
              :model-value="focusedChapterId"
              placeholder="全部章节"
              aria-label="聚焦章节"
              @update:model-value="onFocusChapterChange"
            />
          </div>

          <div class="kg-search" role="search">
            <label class="kg-search-field">
              <span class="kg-control-label">查找</span>
              <input
                v-model="searchQuery"
                class="kg-search-input"
                type="search"
                placeholder="输入知识点名称"
                autocomplete="off"
                aria-label="查找知识点"
                @input="onSearchInput"
              />
            </label>
            <button
              v-if="searchQuery"
              class="text-btn kg-search-clear"
              type="button"
              aria-label="清除搜索"
              @click="searchQuery = ''"
            >
              清除
            </button>
            <ul v-if="searchQuery.trim()" class="kg-search-results" aria-label="搜索结果">
              <li v-if="!searchResults.length" class="kg-search-empty">没有匹配的知识点</li>
              <li v-for="node in searchResults" :key="`search-${node.id}`">
                <button type="button" @click="chooseSearchResult(node.id)">
                  <span>{{ node.name || `知识点 #${node.id}` }}</span>
                  <small>{{ categoryText(node.category) }}</small>
                </button>
              </li>
            </ul>
          </div>

          <button
            v-if="hasActiveGraphScope"
            class="btn btn-ghost kg-reset"
            type="button"
            @click="resetGraphScope"
          >
            重置筛选
          </button>
        </div>

        <div class="kg-scope-row">
          <span>{{ scopeText }}</span>
          <button
            v-if="selectedNode && String(selectedNode.category).toUpperCase() === 'CHAPTER'"
            class="text-btn"
            type="button"
            @click="focusChapter(selectedNode.id)"
          >
            聚焦本章
          </button>
          <button
            v-if="
              (activeView === 'panorama' || activeView === 'relations') &&
              panoramaViewBackStack.length
            "
            class="text-btn"
            type="button"
            @click="goBackPanoramaView"
          >
            ← 返回上一页
          </button>
          <button
            v-if="canReturnPanoramaOverview"
            class="text-btn"
            type="button"
            @click="returnToPanoramaOverview"
          >
            {{ activeView === 'relations' ? '清除聚焦' : '返回全景' }}
          </button>
        </div>

        <div v-if="studyOverview" class="kg-study-strip">
          <span class="kg-study-summary">
            {{ studyScopeLabel }} · 已评估 {{ studySummary?.assessedPointCount ?? 0 }}/{{
              studySummary?.pointCount ?? 0
            }}
            点
            <template
              v-if="
                studySummary?.averageMastery !== null && studySummary?.averageMastery !== undefined
              "
            >
              · 平均掌握 {{ Math.round(studySummary.averageMastery) }} 分
            </template>
            <template v-if="studyOverview.scope === 'class' && studySummary?.studentCount">
              · {{ studySummary.studentCount }} 人
            </template>
          </span>
          <span class="kg-study-legend" aria-label="学情颜色图例">
            <span v-for="item in studyLegend(studyMetric)" :key="`legend-${item.level}`">
              <i :style="{ background: item.color }"></i>{{ item.label }}
            </span>
          </span>
          <span v-if="studyError" class="kg-study-error">{{ studyError }}</span>
          <span v-else-if="studyLoading" class="kg-study-loading">更新中…</span>
        </div>

        <div v-if="!isStudent && weakStudyStudents.length" class="kg-study-weak">
          <span class="kg-study-weak-label">薄弱学生</span>
          <button
            v-for="student in weakStudyStudents"
            :key="`weak-${student.studentId}`"
            type="button"
            class="kg-study-weak-chip"
            :class="{ 'is-active': studyStudentId === String(student.studentId) }"
            @click="focusStudyStudent(student.studentId)"
          >
            {{ student.studentName || student.studentNo || `学生 #${student.studentId}` }}
            <b v-if="student.averageMastery !== null && student.averageMastery !== undefined">
              {{ Math.round(student.averageMastery) }}
            </b>
          </button>
          <button type="button" class="text-btn" @click="focusStudyStudent(null)">班级平均</button>
        </div>

        <div v-if="isStudent && weakStudyPoints.length" class="kg-study-weak">
          <span class="kg-study-weak-label">薄弱点</span>
          <button
            v-for="point in weakStudyPoints"
            :key="`weak-point-${point.pointId}`"
            type="button"
            class="kg-study-weak-chip"
            :title="`去练习：${point.pointName || `知识点 #${point.pointId}`}`"
            @click="practicePoint(point.pointId)"
          >
            {{ point.pointName || `知识点 #${point.pointId}` }}
            <b>{{ Math.round(point.masteryScore ?? 0) }}</b>
          </button>
        </div>

        <div v-if="activeView === 'chapter'" class="kg-chapter-picker">
          <button
            class="btn btn-ghost"
            type="button"
            :disabled="!canGoBackChapterGraph"
            @click="goBackChapterGraph"
          >
            ← 返回上一层
          </button>
          <label>选择章节：</label>
          <ChapterTreeSelect
            :options="chapterOptions"
            :model-value="selectedChapterId"
            placeholder="选择章节"
            aria-label="选择章节图谱"
            @update:model-value="onChapterGraphSelect"
          />
        </div>
        <div
          v-show="activeView !== 'panorama'"
          ref="echartsEl"
          class="kg-echarts"
          :class="{
            'is-loading': echartsLoading,
            'is-tree': activeView === 'tree',
            'is-relations': activeView === 'relations',
            'is-chapter': activeView === 'chapter',
          }"
          @wheel.capture="onEchartsWheelCapture"
        ></div>
        <div v-if="activeView === 'panorama' && layoutNodes.length" class="kg-panorama-stage">
          <svg
            class="kg-svg"
            :class="{ 'is-panning': panoramaIsPanning }"
            :viewBox="`0 0 ${SVG_W} ${SVG_H}`"
            role="img"
            aria-label="全景知识图谱，按住 Ctrl 并滚动滚轮可缩放，拖拽可移动"
            @wheel="onPanoramaWheel"
            @pointerdown="onPanoramaPointerDown"
            @pointermove="onPanoramaPointerMove"
            @pointerup="onPanoramaPointerUp"
            @pointercancel="onPanoramaPointerUp"
          >
            <defs>
              <marker
                id="kg-prerequisite-arrow"
                markerWidth="8"
                markerHeight="8"
                refX="8"
                refY="4"
                orient="auto"
                markerUnits="userSpaceOnUse"
              >
                <path class="kg-prerequisite-arrow-head" d="M0 0 L8 4 L0 8 Z" />
              </marker>
            </defs>
            <g class="kg-panorama-viewport" :transform="panoramaViewportTransform">
              <line
                v-for="(link, index) in layoutLinks"
                :key="`l${index}`"
                :x1="link.x1"
                :y1="link.y1"
                :x2="isPrerequisiteLink(link) ? link.arrowX : link.x2"
                :y2="isPrerequisiteLink(link) ? link.arrowY : link.y2"
                :marker-end="isPrerequisiteLink(link) ? 'url(#kg-prerequisite-arrow)' : undefined"
                :class="{
                  'is-related': isRelatedLink(link),
                  'is-prerequisite': isPrerequisiteLink(link),
                  'is-chapter-frame': link.relationType === '包含章节',
                  'is-hover-link': isPanoramaHoverLink(link),
                  'is-dim':
                    activePanoramaHoverId !== null
                      ? !isPanoramaHoverLink(link)
                      : (selectedId !== null && !link.touchesSelected) ||
                        (hasPath && !isPathLink(link)),
                  'is-path': hasPath && isPathLink(link),
                }"
              />
              <g
                v-for="node in layoutNodes"
                :key="`n${node.id}`"
                :class="[
                  'kg-node',
                  'kg-node--' + String(node.category ?? 'CONCEPT').toLowerCase(),
                  studyClassFor(node.id),
                  {
                    'is-selected': node.id === selectedId,
                    'is-path': inPath(node.id),
                    'is-dim': hasPath && !inPath(node.id),
                    'is-hovered':
                      activePanoramaHoverId !== null && String(node.id) === activePanoramaHoverId,
                    'is-neighbor': isPanoramaHoverNeighbor(node.id),
                    'is-hover-dim': isPanoramaHoverDim(node.id),
                  },
                ]"
                @mouseenter="setPanoramaHoveredNode(node.id)"
                @mouseleave="clearPanoramaHoveredNode(node.id)"
                @click="onPanoramaNodeClick(node.id)"
              >
                <line
                  v-if="node.showLabel && node.labelLeader"
                  class="kg-label-leader"
                  :x1="node.x"
                  :y1="node.y"
                  :x2="node.lx"
                  :y2="node.ly"
                />
                <circle :cx="node.x" :cy="node.y" :r="node.r" />
                <title>
                  {{ node.labelText }}<template v-if="studyOverview"> ·
                  {{ studyMetricLabel(studyMetric) }} {{ studyLabelFor(node.id) }}</template>
                </title>
                <text :x="node.lx" :y="node.ly" :text-anchor="node.anchor">
                  {{ node.labelText }}
                </text>
              </g>
            </g>
          </svg>
          <div class="kg-zoom-controls" role="group" aria-label="全景图缩放">
            <button
              class="kg-zoom-btn"
              type="button"
              aria-label="缩小全景图"
              :disabled="panoramaViewport.scale <= PANORAMA_MIN_SCALE"
              @click="zoomPanoramaBy(0.8)"
            >
              −
            </button>
            <button
              class="kg-zoom-reset"
              type="button"
              aria-label="重置全景缩放"
              :disabled="!panoramaCanReset"
              @click="resetPanoramaViewport"
            >
              {{ panoramaZoomLabel }}
            </button>
            <button
              class="kg-zoom-btn"
              type="button"
              aria-label="放大全景图"
              :disabled="panoramaViewport.scale >= PANORAMA_MAX_SCALE"
              @click="zoomPanoramaBy(1.25)"
            >
              +
            </button>
            <span class="kg-zoom-hint">Ctrl+滚轮缩放 · 拖拽移动</span>
          </div>
        </div>
        <div v-else-if="activeView === 'panorama' && graphLoading" class="empty-state compact">
          <b>正在加载图谱…</b>
        </div>
        <div v-else-if="activeView === 'panorama'" class="empty-state compact">
          <span class="e-ico"><Icon name="graph" /></span>
          <b v-if="graphError">图谱数据未能加载</b>
          <b v-else-if="nodes.length">当前筛选没有可显示的节点或关系</b>
          <b v-else>该课程还没有知识关系</b>
          <button
            v-if="nodes.length && !graphError"
            class="btn btn-ghost"
            type="button"
            @click="resetGraphScope"
          >
            重置筛选
          </button>
        </div>
        <footer v-if="selectedNode" class="card-foot">
          <span>{{ selectedNode.name }} · {{ categoryText(selectedNode.category) }}</span>
          <span v-if="isStudent" class="chip chip-mute" :title="masteryError || masteryHint">
            我的掌握度 {{ masteryText }}
          </span>
          <span
            v-if="isStudent && weakPrerequisitesText"
            class="chip chip-warn"
            :title="`直接前置知识点同样薄弱：${weakPrerequisitesText}`"
          >
            前置薄弱 {{ weakPrerequisitesText }}
          </span>
          <span
            v-if="studyPointFor(selectedNode.id)"
            class="chip chip-mute"
            :title="studyPointFor(selectedNode.id)?.note || ''"
          >
            {{ studyOverview?.scope === 'class' ? '班级' : '图谱'
            }}{{ studyMetricLabel(studyMetric) }}
            {{ studyLabelFor(selectedNode.id) }}
          </span>
          <button class="text-btn" @click="select(null)">取消选中</button>
        </footer>
      </section>

      <!-- ==================== 选中节点详情 / 图谱导读 ==================== -->
      <!-- 2026-12-06：导读不再占版心一列，改为浮在图谱右缘的抽屉，默认收起，
           把整个宽度让给图谱；选中节点时自动展开详情。 -->
      <section
        id="kg-side-panel"
        class="card kg-side"
        :class="{ 'is-open': sideOpen }"
        :aria-hidden="!sideOpen"
      >
        <button
          class="kg-side-close"
          type="button"
          aria-label="收起图例与目录"
          @click="sideOpen = false"
        >
          ×
        </button>
        <div class="kg-side-stats" aria-label="图谱规模">
          <div v-for="metric in sideMetrics" :key="metric.label">
            <b
              >{{ metric.value }}<i v-if="metric.unit">{{ metric.unit }}</i></b
            >
            <span>{{ metric.label }}</span>
          </div>
        </div>
        <!-- 未选中：图例与导读 -->
        <template v-if="!selectedNode">
          <header class="card-head">
            <div>
              <h2>图例</h2>
            </div>
          </header>
          <div class="legend">
            <div class="legend-row">
              <span class="legend-line legend-prerequisite" aria-hidden="true"></span>
              <span>前置依赖（先修 → 后继）</span>
            </div>
            <div class="legend-row">
              <span class="legend-line legend-related" aria-hidden="true"></span>
              <span>相关（同一主题的横向关联）</span>
            </div>
            <div class="legend-row">
              <span class="legend-line legend-chapter" aria-hidden="true"></span>
              <span>包含章节（教材章节骨架）</span>
            </div>
            <div class="legend-row">
              <span class="kg-dot kg-dot--chapter"></span>
              <span>章节（教材大纲，内环）</span>
            </div>
            <div class="legend-row">
              <span class="kg-dot kg-dot--concept"></span>
              <span>教材抽取实体（挂所属章节外环）</span>
            </div>
            <div class="legend-row">
              <span class="kg-dot kg-dot--skill"></span>
              <span>技能</span>
            </div>
          </div>
          <div v-if="chapterOptions.length" class="kg-chapter-index">
            <h3>章节目录</h3>
            <ul>
              <li
                v-for="option in visibleChapterIndexOptions"
                :key="`index-${option.id}`"
                :class="{
                  'has-index-toggle': activeView === 'panorama' && hasChildChapter(option.id),
                }"
              >
                <button
                  class="kg-chapter-index-main"
                  type="button"
                  :data-depth="option.depth"
                  :title="option.path"
                  :aria-label="`${option.label}，${option.members} 个直接挂接知识点`"
                  :style="{ paddingLeft: `${8 + Math.max(0, option.depth - 1) * 14}px` }"
                  :class="{
                    'is-active':
                      activeView === 'chapter'
                        ? selectedChapterId === String(option.id)
                        : focusedChapterId === String(option.id),
                    'is-expanded': activeView === 'tree' && isTreeChapterExpanded(option.id),
                  }"
                  :aria-expanded="
                    activeView === 'tree' ? isTreeChapterExpanded(option.id) : undefined
                  "
                  @click="onChapterIndexClick(option.id)"
                >
                  <span>{{ option.name }}</span>
                  <small>{{ option.members }} 点</small>
                </button>
                <button
                  v-if="activeView === 'panorama' && hasChildChapter(option.id)"
                  class="kg-chapter-index-toggle"
                  :class="{ 'is-expanded': isPanoramaChapterExpanded(option.id) }"
                  type="button"
                  :aria-label="`${
                    isPanoramaChapterExpanded(option.id) ? '收起' : '展开'
                  }${option.name}的小章节`"
                  :aria-expanded="isPanoramaChapterExpanded(option.id)"
                  :title="`${isPanoramaChapterExpanded(option.id) ? '收起' : '展开'}小章节`"
                  @click.stop="togglePanoramaChapter(option.id)"
                >
                  <span aria-hidden="true">{{
                    isPanoramaChapterExpanded(option.id) ? '↑' : '↓'
                  }}</span>
                </button>
              </li>
            </ul>
          </div>
        </template>

        <!-- 选中：节点详情 + 先修/后继分组 -->
        <template v-else>
          <header class="card-head">
            <div>
              <h2 class="kg-detail-name">{{ selectedNode.name }}</h2>
            </div>
            <div class="kg-detail-actions">
              <button
                v-if="activeView === 'chapter' && selectedNodeBackStack.length"
                class="text-btn"
                type="button"
                @click="goBackSelectedNode"
              >
                返回上一层
              </button>
              <button class="text-btn" type="button" @click="goAskAi">问 AI 讲解</button>
              <button class="text-btn" @click="select(null)">取消选中</button>
            </div>
          </header>

          <div class="kg-chips">
            <span
              class="chip"
              :class="selectedNode.category === 'SKILL' ? 'chip-accent' : 'chip-info'"
            >
              {{ categoryText(selectedNode.category) }}
            </span>
            <span v-if="selectedNode.difficultyLevel" class="chip chip-mute">
              难度 · {{ selectedNode.difficultyLevel }}
            </span>
          </div>

          <div
            v-if="isStudent && prerequisiteWarningItems.length"
            class="kg-prereq-guard"
            :class="prerequisiteBlocked ? 'is-blocked' : 'is-warn'"
            role="status"
          >
            <b>{{ prerequisiteBlocked ? '先修未掌握，学习入口已锁定' : '先修提醒' }}</b>
            <span>{{ prerequisiteWarningText }}</span>
            <span class="kg-prereq-guard-actions">
              <button
                v-for="item in prerequisiteWarningItems"
                :key="`guard-${item.id}`"
                class="text-btn"
                type="button"
                @click="select(item.id as number)"
              >
                去复习 {{ item.name }}
              </button>
            </span>
          </div>

          <p class="kg-desc">
            {{ nodeDetail?.description || (detailLoading ? '正在加载详情…' : '暂无知识点描述。') }}
          </p>

          <div
            v-if="String(selectedNode.category || '').toUpperCase() !== 'CHAPTER'"
            class="kg-study-actions"
            aria-label="打开当前知识点相关学习入口"
          >
            <button
              class="btn btn-sm btn-ghost"
              type="button"
              :disabled="prerequisiteBlocked"
              @click="goCourseTab('chapters')"
            >
              读教材
            </button>
            <button
              class="btn btn-sm btn-ghost"
              type="button"
              :disabled="prerequisiteBlocked"
              @click="goResources"
            >
              看资料
            </button>
            <button
              class="btn btn-sm btn-primary"
              type="button"
              :disabled="prerequisiteBlocked"
              @click="goCourseTab(isStudent ? 'practice' : 'bank')"
            >
              {{ isStudent ? '做练习' : '去题库' }}
            </button>
            <button
              class="btn btn-sm btn-ghost"
              type="button"
              :disabled="prerequisiteBlocked"
              @click="goAskAi"
            >
              问 AI
            </button>
          </div>

          <div class="kg-rel-groups">
            <div v-if="relationGroups.prereqIn.length" class="kg-rel-group">
              <h3>先修 · 需要先掌握（{{ relationGroups.prereqIn.length }}）</h3>
              <ul>
                <li v-for="item in relationGroups.prereqIn" :key="`in${item.id}`">
                  <button class="text-btn" @click="select(item.id)">{{ item.name }}</button>
                </li>
              </ul>
            </div>
            <div v-if="relationGroups.prereqOut.length" class="kg-rel-group">
              <h3>后继 · 学完它再学（{{ relationGroups.prereqOut.length }}）</h3>
              <ul>
                <li v-for="item in relationGroups.prereqOut" :key="`out${item.id}`">
                  <button class="text-btn" @click="select(item.id)">{{ item.name }}</button>
                </li>
              </ul>
            </div>
            <div v-if="relationGroups.related.length" class="kg-rel-group">
              <h3>相关 · 同一主题（{{ relationGroups.related.length }}）</h3>
              <ul>
                <li v-for="item in relationGroups.related" :key="`rel${item.id}`">
                  <button class="text-btn" @click="select(item.id)">{{ item.name }}</button>
                </li>
              </ul>
            </div>
            <p
              v-if="
                !relationGroups.prereqIn.length &&
                !relationGroups.prereqOut.length &&
                !relationGroups.related.length
              "
              class="modal-hint"
            >
              该节点暂无直接关系。
            </p>
          </div>

          <div class="kg-learn">
            <header class="kg-learn-head">
              <h3>学习内容</h3>
              <button
                v-if="selectedChapterIds.length"
                class="text-btn"
                type="button"
                @click="goCourseTab('chapters')"
              >
                章节页
              </button>
            </header>
            <p v-if="selectedChapterTitles.length" class="kg-learn-scope">
              {{ selectedChapterTitles.join(' · ') }}
            </p>
            <p v-else class="kg-learn-scope">该知识点尚未归入平台章节</p>

            <section class="kg-learn-group">
              <h4>
                资料 <em>{{ shownResources.length }}</em>
              </h4>
              <details v-if="!isStudent" class="kg-point-resource-manage">
                <summary>点级资料（{{ pointResources.length }}）</summary>
                <p v-if="pointResourcesLoading" class="kg-learn-empty">读取中…</p>
                <template v-else>
                  <div v-if="pointResourceCandidates.length" class="kg-point-resource-batch">
                    <button class="text-btn" type="button" @click="toggleAllPointResources">
                      {{ allPointResourcesPicked ? '全不选' : '全选' }}
                    </button>
                    <button
                      class="text-btn"
                      type="button"
                      :disabled="!pickedUnboundResourceIds.length"
                      @click="bindPickedResources"
                    >
                      绑定所选（{{ pickedUnboundResourceIds.length }}）
                    </button>
                    <button
                      class="text-btn"
                      type="button"
                      :disabled="!pickedBoundResourceIds.length"
                      @click="unbindPickedResources"
                    >
                      解绑所选（{{ pickedBoundResourceIds.length }}）
                    </button>
                  </div>
                  <p v-if="!pointResourceCandidates.length" class="kg-learn-empty">
                    本课程还没有可挂接的资料
                  </p>
                  <label
                    v-for="resource in pointResourceCandidates"
                    :key="`point-res-${resource.id}`"
                    class="kg-point-resource-row"
                  >
                    <input
                      v-model="pickedResourceIds"
                      type="checkbox"
                      :value="String(resource.id)"
                    />
                    <span>{{ resource.fileName || '未命名资料' }}</span>
                    <em v-if="isPointResourceBound(resource)">已挂接</em>
                  </label>
                </template>
              </details>
              <ul v-if="shownResources.length">
                <li v-for="resource in shownResources" :key="`learn-res-${resource.id}`">
                  <button class="text-btn" type="button" @click="openResource(resource)">
                    {{ resource.fileName || '未命名资料' }}
                  </button>
                  <span class="kg-learn-tag">{{
                    RESOURCE_KIND_LABEL[resourceKindOf(resource.fileType, resource.fileName)]
                  }}</span>
                </li>
              </ul>
              <p
                v-else-if="!selectedChapterIds.length && fallbackResources.length"
                class="kg-learn-empty"
              >
                未绑定章节，资料在课程资料中
                <button class="text-btn" type="button" @click="goCourseTab('chapters')">
                  去查看
                </button>
              </p>
              <p v-else class="kg-learn-empty">本章暂无资料</p>
            </section>

            <section class="kg-learn-group">
              <h4>
                作业 <em>{{ selectedTasks.length }}</em>
              </h4>
              <ul v-if="selectedTasks.length">
                <li v-for="task in selectedTasks" :key="`learn-task-${task.id}`">
                  <button class="text-btn" type="button" @click="goCourseTab('tasks')">
                    {{ task.title || '未命名作业' }}
                  </button>
                  <span class="kg-learn-tag">{{ formatDue(task.dueDate) }}</span>
                </li>
              </ul>
              <p v-else class="kg-learn-empty">本章暂无作业</p>
            </section>
          </div>

          <div class="kg-actions">
            <button class="btn btn-ghost" @click="setPathEndpoint('source')">设为路径起点</button>
            <button class="btn btn-ghost" @click="setPathEndpoint('target')">设为路径终点</button>
          </div>
        </template>
      </section>
    </div>

    <div class="kg-grid">
      <!-- 学习路径规划：POST /knowledge/path/plan 已在 SecurityConfig 放行给所有已登录用户，
           且控制器按课程可读性做 ACL；教师与学生共用同一入口。 -->
      <section class="card">
        <header class="card-head">
          <div>
            <h2>学习路径规划</h2>
          </div>
        </header>
        <div class="form-grid">
          <label class="field">
            <span>起点</span>
            <select v-model="pathSource" class="input">
              <option :value="0">选择知识点</option>
              <option v-for="node in nodes" :key="`s${node.id}`" :value="Number(node.id)">
                {{ node.name }}
              </option>
            </select>
          </label>
          <label class="field">
            <span>终点</span>
            <select v-model="pathTarget" class="input">
              <option :value="0">选择知识点</option>
              <option v-for="node in nodes" :key="`t${node.id}`" :value="Number(node.id)">
                {{ node.name }}
              </option>
            </select>
          </label>
          <label class="field">
            <span>最大跳数</span>
            <input v-model.number="maxHops" class="input" type="number" min="1" max="12" />
          </label>
          <div class="field">
            <span>&nbsp;</span>
            <button
              class="btn btn-primary"
              :disabled="planning || !pathSource || !pathTarget"
              @click="planPath"
            >
              {{ planning ? '规划中…' : '规划路径' }}
            </button>
          </div>
        </div>
        <p v-if="pathError" class="form-error">{{ pathError }}</p>
        <ol v-if="pathResult?.path?.length" class="path-list">
          <li v-for="(step, index) in pathResult.path" :key="`p${index}`">
            <b>{{ index + 1 }}</b>
            <span>{{ step.name || `知识点 #${step.id}` }}</span>
          </li>
        </ol>
        <p v-else-if="pathResult && !pathResult.found" class="modal-hint">没有找到可用路径。</p>
        <footer v-if="pathResult" class="card-foot">
          <span>{{ pathResult.hops ?? 0 }} 跳</span>
          <span class="chip" :class="modeChip(pathResult.mode)">{{
            modeText(pathResult.mode)
          }}</span>
        </footer>
        <p v-if="pathResult?.note" class="modal-hint">{{ pathResult.note }}</p>
      </section>

      <section v-if="!isStudent" class="card">
        <header class="card-head">
          <div>
            <h2>图谱引擎</h2>
          </div>
        </header>
        <div class="course-tab-actions engine-actions">
          <button class="btn btn-ghost" :disabled="syncing" @click="syncEngine">
            {{ syncing ? '同步中…' : '同步到引擎' }}
          </button>
          <button class="btn btn-ghost" :disabled="subLoading" @click="loadSubGraph">
            {{ subLoading ? '拉取中…' : '拉取引擎子图' }}
          </button>
          <button class="btn btn-ghost" :disabled="verifying" @click="verifyConsistency">
            {{ verifying ? '校验中…' : '校验一致性' }}
          </button>
        </div>
        <p v-if="syncError" class="form-error">{{ syncError }}</p>
        <p v-if="subError" class="form-error">{{ subError }}</p>
        <p v-if="verifyError" class="form-error" role="alert">{{ verifyError }}</p>
        <div v-if="consistency" class="engine-row" data-testid="kg-consistency">
          <span class="chip" :class="consistency.ok ? 'chip-ok' : 'chip-danger'">
            {{ consistency.ok ? '图谱与语料一致' : '存在差异' }}
          </span>
          <span
            v-for="item in consistency.checks"
            :key="item.key"
            class="engine-note"
            :class="item.ok ? '' : 'form-error'"
          >
            {{ item.detail }}
          </span>
        </div>
        <div v-if="syncMode || syncNote" class="engine-row">
          <span class="chip" :class="modeChip(syncMode)">{{ modeText(syncMode) }}</span>
          <span class="engine-note">{{ syncNote }}</span>
        </div>
        <template v-if="subGraph">
          <div class="engine-row">
            <span class="chip" :class="modeChip(subMode)">{{ modeText(subMode) }}</span>
            <span class="engine-note">
              子图 {{ subGraph.nodes.length }} 节点 / {{ subGraph.edges.length }} 边
            </span>
          </div>
          <ul class="nb-list">
            <li v-for="(node, index) in subGraph.nodes.slice(0, 6)" :key="`sn${index}`">
              <span class="nb-name">{{ node.name }}</span>
              <span class="nb-rel">{{ categoryText(node.type) }}</span>
            </li>
          </ul>
          <p v-if="subNote" class="modal-hint">{{ subNote }}</p>
        </template>
        <div v-else-if="!syncError && !subError" class="empty-state compact">
          <b>尚未与引擎交互</b>
        </div>
      </section>
    </div>

    <ResourcePreviewDialog v-model:open="previewOpen" :resource="previewRow" />
    <KnowledgeExtractionModal
      v-model:open="extractionOpen"
      :course-id="props.courseId"
      :chapters="chapterOptions"
      @applied="onExtractionApplied"
    />
  </section>
  <CapabilityPanel title="图谱约束问答" :course-id="props.courseId" :action-ids="['qa-graph']" />
</template>

<script setup lang="ts">
import CapabilityPanel from '@/features/extension/views/CapabilityPanel.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/shared/stores/auth'
import Icon from '../../../../design/components/Icon.vue'
import ChapterTreeSelect from '../../components/ChapterTreeSelect.vue'
import KnowledgeExtractionModal from './KnowledgeExtractionModal.vue'
import { useUi } from '../../../../design/composables/ui'
import {
  buildChapterOptions,
  buildKnowledgeHierarchy,
  buildVisibleGraph,
  DEFAULT_RELATIONS_CORE_LIMIT,
  DISPLAY_LEVEL_LABELS,
  limitCoreKnowledgeGraph,
  relationKindOf,
  relationTypeOf,
  RELATION_FILTER_LABELS,
  type KnowledgeGraphCoreLimit,
  type KnowledgeHierarchy,
  type KnowledgeHierarchyNode,
  type KnowledgeGraphDisplayLevel,
  type KnowledgeGraphRelationFilter,
} from '../../../knowledge/composables/knowledgeGraphView'
import { buildRelationsGraphOption } from '../../../knowledge/composables/knowledgeGraphRelations'
import {
  studyClassOf,
  studyColorOf,
  studyLegend,
  studyMetricLabel,
  studyRateOf,
  studyValueText,
  toStudyMap,
  weakPointsOf,
  weakStudentsOf,
  type PointStudy,
  type StudentStudySummary,
  type StudyMetric,
  type StudyOverview,
} from '../../../knowledge/composables/knowledgeGraphStudy'
import knowledgeApi from '@/features/knowledge/api/knowledge'
import ragApi from '@/features/knowledge/api/rag'
import {
  evaluateCourseGraphConsistency,
  type CourseGraphConsistencyResult,
} from '@/features/knowledge/composables/courseGraphConsistency'
import { unwrap } from '@/shared/utils/response'
import { getGraphPalette } from '@/design/chartTheme'
import logger from '@/shared/utils/logger'
import {
  chapterIdsForKnowledgeNode,
  formatDue,
  RESOURCE_KIND_LABEL,
  resourceKindOf,
  resourcesInChapters,
  tasksInChapters,
  unboundResources,
  type LearningMap,
  type LearningResource,
  type LearningTask,
} from '@/features/course/utils/learningMap'
import { aiTutorLocation } from '@/shared/utils/aiTutor'
import ResourcePreviewDialog from '../ResourcePreviewDialog.vue'
import type { Metric } from '../../../../app/navigation/nav'

interface KgNode {
  id: number | string
  name?: string
  category?: string
  difficultyLevel?: string
  importance?: number
}

interface KgLink {
  source: number | string
  target: number | string
  relationType?: string
  type?: string
}

interface LayoutNode extends KgNode {
  x: number
  y: number
  r: number
  lx: number
  ly: number
  anchor: 'start' | 'end' | 'middle'
  labelText: string
  showLabel: boolean
  labelLeader: boolean
}

interface LayoutLink extends KgLink {
  x1: number
  y1: number
  x2: number
  y2: number
  arrowX: number
  arrowY: number
  touchesSelected: boolean
}

interface KgNodeDetail extends KgNode {
  description?: string
}

interface PathStep {
  id?: number | string
  name?: string
}

interface PathResult {
  path?: PathStep[]
  hops?: number
  found?: boolean
  mode?: string
  note?: string
}

interface SubGraph {
  nodes: { id?: number | string; name?: string; type?: string }[]
  edges: { source_id?: number | string; target_id?: number | string }[]
}

const SVG_W = 900
const SVG_H = 640
const CX = SVG_W / 2
const CY = SVG_H / 2
const PANORAMA_NODE_RADIUS = 8
const PANORAMA_MIN_SCALE = 0.65
const PANORAMA_MAX_SCALE = 3.5
const PANORAMA_FOCUS_SCALE = 1.18
const panoramaViewport = reactive({ scale: 1, x: 0, y: 0 })
const panoramaIsPanning = ref(false)
let panoramaDrag: {
  pointerId: number
  startClientX: number
  startClientY: number
  startLocalX: number
  startLocalY: number
  startX: number
  startY: number
  moved: boolean
} | null = null
let panoramaSuppressClickUntil = 0
let panoramaViewportAnimationFrame: number | null = null
const panoramaViewportTransform = computed(
  () => `translate(${panoramaViewport.x} ${panoramaViewport.y}) scale(${panoramaViewport.scale})`,
)
const panoramaZoomLabel = computed(() => `${Math.round(panoramaViewport.scale * 100)}%`)
const panoramaCanReset = computed(
  () =>
    Math.abs(panoramaViewport.scale - 1) > 0.001 ||
    Math.abs(panoramaViewport.x) > 0.1 ||
    Math.abs(panoramaViewport.y) > 0.1,
)
const MODE_TEXT: Record<string, string> = {
  ENGINE: '引擎计算',
  LOCAL: '本地兜底',
  UNAVAILABLE: '引擎不可用',
}
const CATEGORY_TEXT: Record<string, string> = {
  CHAPTER: '章节',
  CONCEPT: '概念',
  SKILL: '技能',
  SUMMARY: '小结',
}

// 学生复用同一张图：只读、隐藏引擎写入面板，并在选中节点时叠加「我的掌握度」
const props = defineProps<{ courseId: number; mode?: 'teacher' | 'student'; embedded?: boolean }>()
const isStudent = computed(() => props.mode === 'student')
const auth = useAuthStore()
const { toast } = useUi()
const route = useRoute()
const router = useRouter()

/** 课程学习地图：图谱节点详情里的资料/作业/考试与章节页共用同一份章节归属。 */
const learningMap = ref<LearningMap | null>(null)
const previewOpen = ref(false)
const extractionOpen = ref(false)
const previewRow = ref<{ id: number | string; fileName?: string; fileType?: string } | null>(null)

const overview = reactive<Record<string, number | null>>({
  totalPoints: null,
  totalRelations: null,
  corePoints: null,
  coverageRate: null,
})
const overviewLoading = ref(false)
const overviewError = ref('')

/** 全图学情：学生自动加载自己的；教师按需加载班级或指定学生，避免默认拖慢图谱。 */
const studyOverview = ref<StudyOverview | null>(null)
const studyLoading = ref(false)
const studyError = ref('')
const studyMetric = ref<StudyMetric>('mastery')
const STUDY_METRICS: StudyMetric[] = ['mastery', 'completion']
const studyStudentId = ref('')
/** 教师从班级视角下钻到单个学生后，班级名单不能随当前 overview 丢失，单独缓存。 */
const studyClassStudents = ref<StudentStudySummary[]>([])
const studyMap = computed(() => toStudyMap(studyOverview.value))
const studySummary = computed(() => studyOverview.value?.summary ?? null)
const weakStudyStudents = computed(() => weakStudentsOf(studyClassStudents.value, 5))
const weakStudyPoints = computed(() => weakPointsOf(studyOverview.value?.points, 5))
const studyScopeLabel = computed(() => {
  const overview = studyOverview.value
  if (!overview) return ''
  if (overview.scope === 'class') return '班级平均'
  if (isStudent.value) return '我的学情'
  return overview.studentName || '学生学情'
})
const studyColorFor = (pointId: number | string): string | null => {
  const point = studyMap.value.get(String(pointId))
  if (!point) return null
  if (studyRateOf(point, studyMetric.value) === null) return null
  return studyColorOf(point, studyMetric.value)
}
const studyClassFor = (pointId: number | string): string => {
  if (!studyOverview.value) return ''
  const point = studyMap.value.get(String(pointId))
  if (!point) return 'is-study-unknown'
  return studyClassOf(point, studyMetric.value)
}
const studyLabelFor = (pointId: number | string): string => {
  const point = studyMap.value.get(String(pointId))
  return studyValueText(point, studyMetric.value)
}
const studyPointFor = (pointId: number | string): PointStudy | undefined =>
  studyMap.value.get(String(pointId))

const nodes = ref<KgNode[]>([])
const links = ref<KgLink[]>([])
const graphLoading = ref(false)
const graphError = ref('')
const selectedId = ref<number | string | null>(null)
const panoramaHoveredId = ref<number | string | null>(null)
const displayLevel = ref<KnowledgeGraphDisplayLevel>('core')
/** 关系视图默认展示全量网络，独立于结构导航全景，互不覆盖。 */
const relationsDisplayLevel = ref<KnowledgeGraphDisplayLevel>('all')
const relationsCoreLimit = ref<KnowledgeGraphCoreLimit>(DEFAULT_RELATIONS_CORE_LIMIT)
const relationFilter = ref<KnowledgeGraphRelationFilter>('all')
const searchQuery = ref('')
const focusedChapterId = ref('')
interface PanoramaViewSnapshot {
  selectedId: number | string | null
  focusedChapterId: string
  displayLevel: KnowledgeGraphDisplayLevel
  relationFilter: KnowledgeGraphRelationFilter
}
/** 全景浏览历史：节点点击和章节聚焦都作为可返回的浏览步骤。 */
const panoramaViewBackStack = ref<PanoramaViewSnapshot[]>([])
/** 视图切换：全景（SVG 分层径向）/ 全景图谱 / 层次树 / 章节图谱。 */
type KnowledgeGraphView = 'panorama' | 'relations' | 'tree' | 'chapter'
const activeView = ref<KnowledgeGraphView>('panorama')
const graphCardEl = ref<HTMLElement | null>(null)
const isGraphFullscreen = ref(false)
const echartsEl = ref<HTMLDivElement | null>(null)
const echartsLoading = ref(false)
const selectedChapterId = ref('')
const chapterGraphEntryView = ref<Exclude<KnowledgeGraphView, 'chapter'>>('panorama')
const chapterGraphBackStack = ref<string[]>([])
const selectedNodeBackStack = ref<(number | string | null)[]>([])
/** 层次树只同步 ECharts 的展开态用于目录和计数，不驱动整图重绘。 */
const expandedTreeChapterIds = ref<Set<string>>(new Set())
/** 全屏重排时用于恢复 ECharts 已展开的章节，不参与响应式依赖。 */
const currentTreeExpandedIds = new Set<string>()

const DISPLAY_LEVELS: KnowledgeGraphDisplayLevel[] = ['chapter', 'core', 'all']
const RELATION_FILTERS: KnowledgeGraphRelationFilter[] = [
  'all',
  'learning',
  'prerequisite',
  'related',
  'structure',
]
const RELATIONS_CORE_LIMITS: {
  value: KnowledgeGraphCoreLimit
  label: string
}[] = [
  { value: 30, label: '前 30 个' },
  { value: 50, label: '前 50 个' },
  { value: 100, label: '前 100 个' },
  { value: 200, label: '前 200 个' },
  { value: 'all', label: '全部知识点' },
]

const pathSource = ref(0)
const pathTarget = ref(0)
const maxHops = ref(12)
const planning = ref(false)
const pathError = ref('')
const pathResult = ref<PathResult | null>(null)

const syncing = ref(false)
const syncError = ref('')
const syncMode = ref('')
const syncNote = ref('')
const subLoading = ref(false)
const subError = ref('')
const subMode = ref('')
const subNote = ref('')
const subGraph = ref<SubGraph | null>(null)
const verifying = ref(false)
const verifyError = ref('')
const consistency = ref<CourseGraphConsistencyResult | null>(null)

const loadError = computed(() => overviewError.value || graphError.value)

const metrics = computed<Metric[]>(() => [
  {
    label: '图谱节点',
    value: display(overview.totalPoints),
    unit: '个',
    note: '运行时索引',
    icon: 'path',
  },
  {
    label: '图谱边',
    value: display(overview.totalRelations),
    unit: '条',
    note: '运行时索引',
    icon: 'graph',
  },
  {
    label: '核心知识点',
    value: display(overview.corePoints),
    unit: '个',
    note: '运行时索引',
    icon: 'award',
    tone: 'ok',
  },
  {
    label: '覆盖率',
    value:
      overview.coverageRate === null ? '—' : `${Math.round(Number(overview.coverageRate) * 100)}%`,
    note: '课程口径',
    icon: 'check',
    tone: 'warn',
  },
])

/** 右侧详情栏的紧凑规模读数：与 demo 的三格统计对齐 */
const sideMetrics = computed(() => {
  const wanted = ['图谱节点', '图谱边', '覆盖率']
  return metrics.value.filter((metric) => wanted.includes(metric.label))
})

/**
 * UI 骨架的唯一展示入口：保留完整接口数据，按当前交互状态裁剪出可见节点/边。
 * 所有图谱视图和统计文案都读取这一份结果，避免筛选后视图口径不一致。
 */
const graphView = computed(() =>
  buildVisibleGraph<KgNode, KgLink>({
    nodes: nodes.value,
    links: links.value,
    displayLevel: displayLevel.value,
    relationFilter: relationFilter.value,
    focusedChapterId: focusedChapterId.value,
    selectedId: selectedId.value,
    query: searchQuery.value,
    pinnedIds:
      pathResult.value?.found && Array.isArray(pathResult.value.path)
        ? pathResult.value.path
            .map((step) => step.id)
            .filter((id): id is number | string => id !== undefined && id !== null)
        : [],
  }),
)
/**
 * 全景图谱不因点击节点收缩成“一跳邻域”，否则用户刚打开详情，
 * 正在探索的关系网络就会突然消失。搜索、章节聚焦、层级和关系筛选仍然生效。
 */
const relationsGraphBaseView = computed(() =>
  buildVisibleGraph<KgNode, KgLink>({
    nodes: nodes.value,
    links: links.value,
    displayLevel: relationsDisplayLevel.value,
    relationFilter: relationFilter.value,
    focusedChapterId: focusedChapterId.value,
    selectedId: null,
    query: searchQuery.value,
    pinnedIds:
      pathResult.value?.found && Array.isArray(pathResult.value.path)
        ? pathResult.value.path
            .map((step) => step.id)
            .filter((id): id is number | string => id !== undefined && id !== null)
        : [],
  }),
)
/**
 * 默认将数百个知识点压缩成前 100 个核心点，章节骨架继续显示。
 * 选择器直接作用于全量知识点，而不是先被“重要性阈值”筛剩的少量核心点；
 * 否则 100、200、全部会得到同一批节点，看起来就像选择器失效。
 * 搜索、章节聚焦、选中节点和路径结果属于明确的临时探索范围，此时不应用
 * Top N，防止目标点被裁掉。
 */
const panoramaCoreSelection = computed(() => {
  if (activeView.value !== 'panorama' || displayLevel.value !== 'core') return null
  if (
    searchQuery.value.trim() ||
    focusedChapterId.value ||
    selectedId.value !== null ||
    pathResult.value?.found
  ) {
    return null
  }
  const base = buildVisibleGraph<KgNode, KgLink>({
    nodes: nodes.value,
    links: links.value,
    displayLevel: 'all',
    relationFilter: relationFilter.value,
    selectedId: null,
    query: '',
  })
  return limitCoreKnowledgeGraph({
    nodes: base.nodes,
    links: base.links,
    limit: relationsCoreLimit.value,
  })
})
const panoramaGraphView = computed(() => {
  if (!panoramaCoreSelection.value) return graphView.value
  return {
    ...graphView.value,
    nodes: panoramaCoreSelection.value.nodes,
    links: panoramaCoreSelection.value.links,
  }
})
const visibleNodes = computed(() =>
  activeView.value === 'panorama' ? panoramaGraphView.value.nodes : graphView.value.nodes,
)
const visibleLinks = computed(() =>
  activeView.value === 'panorama' ? panoramaGraphView.value.links : graphView.value.links,
)
const relationsCoreSelection = computed(() =>
  limitCoreKnowledgeGraph({
    nodes: relationsGraphBaseView.value.nodes,
    links: relationsGraphBaseView.value.links,
    limit: searchQuery.value.trim() || focusedChapterId.value ? 'all' : relationsCoreLimit.value,
  }),
)
const relationsGraphView = computed(() => ({
  ...relationsGraphBaseView.value,
  nodes: relationsCoreSelection.value.nodes,
  links: relationsCoreSelection.value.links,
}))
const activeDisplayLevel = computed(() =>
  activeView.value === 'relations' ? relationsDisplayLevel.value : displayLevel.value,
)
/** 指针离开或数据切换后，旧 ID 不能继续淡化整张图。 */
const activePanoramaHoverId = computed<string | null>(() => {
  const id = panoramaHoveredId.value
  if (id === null) return null
  const key = String(id)
  return visibleNodes.value.some((node) => String(node.id) === key) ? key : null
})
const panoramaHoverNeighborIds = computed<Set<string>>(() => {
  const id = activePanoramaHoverId.value
  if (id === null) return new Set()
  const neighbors = new Set<string>()
  for (const link of visibleLinks.value) {
    const source = String(link.source)
    const target = String(link.target)
    if (source === id) neighbors.add(target)
    if (target === id) neighbors.add(source)
  }
  return neighbors
})

function setPanoramaHoveredNode(id: number | string) {
  panoramaHoveredId.value = id
}

function clearPanoramaHoveredNode(id: number | string) {
  if (String(panoramaHoveredId.value) === String(id)) panoramaHoveredId.value = null
}

function isPanoramaHoverNeighbor(id: unknown): boolean {
  return panoramaHoverNeighborIds.value.has(String(id))
}

function isPanoramaHoverDim(id: unknown): boolean {
  const hovered = activePanoramaHoverId.value
  if (hovered === null) return false
  const key = String(id)
  return key !== hovered && !panoramaHoverNeighborIds.value.has(key)
}

function isPanoramaHoverLink(link: KgLink): boolean {
  const hovered = activePanoramaHoverId.value
  return hovered !== null && (String(link.source) === hovered || String(link.target) === hovered)
}
const effectiveDisplayLevel = computed(() =>
  activeView.value === 'relations'
    ? relationsGraphView.value.effectiveLevel
    : graphView.value.effectiveLevel,
)
const hasChapterStructure = computed(() => graphView.value.hasChapterStructure)
const searchResults = computed(() => {
  const keyword = searchQuery.value.trim().toLocaleLowerCase()
  if (!keyword) return []
  return nodes.value
    .filter((node) =>
      String(node.name ?? '')
        .toLocaleLowerCase()
        .includes(keyword),
    )
    .slice(0, 8)
})
const focusedChapter = computed(
  () => nodes.value.find((node) => String(node.id) === focusedChapterId.value) ?? null,
)
const canReturnPanoramaOverview = computed(
  () =>
    (activeView.value === 'panorama' || activeView.value === 'relations') &&
    (Boolean(focusedChapterId.value) || selectedId.value !== null),
)
const scopeText = computed(() => {
  const current = nodes.value.find((node) => String(node.id) === String(selectedId.value))
  if (searchQuery.value.trim()) {
    return searchResults.value.length
      ? `搜索“${searchQuery.value.trim()}”：显示命中点、直接邻居与章节位置`
      : `没有找到“${searchQuery.value.trim()}”`
  }
  if (
    activeView.value === 'panorama' &&
    displayLevel.value === 'core' &&
    !focusedChapterId.value &&
    selectedId.value === null &&
    panoramaCoreSelection.value
  ) {
    const selection = panoramaCoreSelection.value
    const scope =
      relationsCoreLimit.value === 'all'
        ? `${selection.totalCoreCount} 个知识点`
        : `知识点前 ${selection.selectedCoreCount} 个（共 ${selection.totalCoreCount} 个）`
    return `核心视图 · ${scope} + ${selection.chapterCount} 个章节 · ${panoramaGraphView.value.links.length} 条关系`
  }
  if (activeView.value === 'relations') {
    const current = nodes.value.find((node) => String(node.id) === String(selectedId.value))
    if (current) {
      return `全景图谱 · 已选中「${current.name ?? '未知节点'}」 · 点击其他节点切换详情`
    }
    const selection = relationsCoreSelection.value
    const scope =
      searchQuery.value.trim() || focusedChapterId.value || relationsCoreLimit.value === 'all'
        ? `${selection.totalCoreCount} 个知识点`
        : `核心知识点前 ${selection.selectedCoreCount} 个（共 ${selection.totalCoreCount} 个）`
    return `全景图谱 · ${scope} + ${selection.chapterCount} 个章节 · ${relationsGraphView.value.links.length} 条关系 · 拖拽平移，滚轮滚动页面`
  }
  if (current) {
    return `已聚焦「${current.name ?? '未知节点'}」：仅显示直接关系`
  }
  if (activeView.value === 'tree' && treeHierarchy.value) {
    const unassigned = treeHierarchy.value.unassignedPointCount
    return `层次树 · 点击章节或节展开/收起 · 点击知识点查看详情${unassigned ? ` · ${unassigned} 个点尚未挂接章节` : ''}`
  }
  if (activeView.value === 'chapter') {
    const chapter = nodes.value.find((node) => String(node.id) === selectedChapterId.value)
    const childCount = chapterOptions.value.filter(
      (option) =>
        option.parentId !== undefined && String(option.parentId) === selectedChapterId.value,
    ).length
    return `章节图谱 · 当前「${chapter?.name ?? '未命名章节'}」${childCount ? ` · 可下钻 ${childCount} 个子章节` : ''} · 点击知识点查看详情`
  }
  if (focusedChapter.value) {
    return `已聚焦「${focusedChapter.value.name ?? '未命名章节'}」`
  }
  if (!hasChapterStructure.value) {
    return '当前课程没有章节结构，已自动显示全部节点'
  }
  return `${DISPLAY_LEVEL_LABELS[effectiveDisplayLevel.value]}视图 · 从章节骨架逐步展开知识点`
})
const hasActiveGraphScope = computed(
  () =>
    Boolean(searchQuery.value.trim()) ||
    Boolean(focusedChapterId.value) ||
    selectedId.value !== null ||
    activeDisplayLevel.value !== (activeView.value === 'relations' ? 'all' : 'core') ||
    (activeView.value === 'relations' &&
      relationsCoreLimit.value !== DEFAULT_RELATIONS_CORE_LIMIT) ||
    relationFilter.value !== 'all',
)

/**
 * 章节骨架与归属（layoutNodes / chapterOptions / treeOption / chapterGraphOption
 * 四处视图共用的唯一事实来源，消除各视图重复实现导致的口径漂移）：
 * - parentOf/childrenOf/roots/depthOf：包含章节骨架（source=子章节 → target=父章节）；
 * - memberChapter：属于归属（source=实体 → target=章节）；
 * - chapterWeight：子树权重 = 1 + 子章节子树权重 + 直接挂靠实体数（记忆化）；
 * - degree：全图度数（默认标签密度用）。
 */
const chapterSkeleton = computed(() => {
  const chapterIds = new Set(
    nodes.value.filter((n) => String(n.category ?? '') === 'CHAPTER').map((n) => String(n.id)),
  )
  const parentOf = new Map<string, string>()
  const memberChapter = new Map<string, string>()
  for (const link of links.value) {
    const s = String(link.source)
    const t = String(link.target)
    if (link.relationType === '包含章节' && chapterIds.has(s) && chapterIds.has(t)) {
      parentOf.set(s, t)
    } else if (link.relationType === '属于' && chapterIds.has(t)) {
      memberChapter.set(s, t)
    }
  }
  const childrenOf = new Map<string, string[]>()
  const roots: string[] = []
  for (const id of chapterIds) {
    const parent = parentOf.get(id)
    if (!parent || !chapterIds.has(parent)) {
      roots.push(id)
      continue
    }
    if (!childrenOf.has(parent)) childrenOf.set(parent, [])
    childrenOf.get(parent)!.push(id)
  }
  const depthOf = new Map<string, number>()
  const computeDepth = (id: string, seen: Set<string>): number => {
    const known = depthOf.get(id)
    if (known !== undefined) return known
    const parent = parentOf.get(id)
    if (!parent || !chapterIds.has(parent) || seen.has(id)) {
      depthOf.set(id, 1)
      return 1
    }
    seen.add(id)
    const depth = Math.min(4, computeDepth(parent, seen) + 1)
    depthOf.set(id, depth)
    return depth
  }
  for (const id of chapterIds) computeDepth(id, new Set())
  const directMembers = new Map<string, number>()
  for (const [, chapterId] of memberChapter) {
    directMembers.set(chapterId, (directMembers.get(chapterId) ?? 0) + 1)
  }
  const chapterWeight = new Map<string, number>()
  const computeWeight = (id: string, seen: Set<string>): number => {
    const known = chapterWeight.get(id)
    if (known !== undefined) return known
    if (seen.has(id)) return 1
    seen.add(id)
    let weight = 1 + (directMembers.get(id) ?? 0)
    for (const child of childrenOf.get(id) ?? []) {
      weight += computeWeight(child, seen)
    }
    chapterWeight.set(id, weight)
    return weight
  }
  for (const id of chapterIds) computeWeight(id, new Set())
  const degree = new Map<string, number>()
  for (const link of links.value) {
    const s = String(link.source)
    const t = String(link.target)
    degree.set(s, (degree.get(s) ?? 0) + 1)
    degree.set(t, (degree.get(t) ?? 0) + 1)
  }
  return { chapterIds, parentOf, childrenOf, roots, depthOf, memberChapter, chapterWeight, degree }
})

function nodeDisplayName(node: KgNode): string {
  const name = String(node.name ?? '').trim()
  if (name) return name
  const category = String(node.category ?? '').toUpperCase()
  const fallback =
    category === 'CHAPTER'
      ? '未命名章节'
      : category === 'SKILL'
        ? '未命名技能'
        : category === 'SUMMARY'
          ? '未命名小结'
          : '未命名知识点'
  return `${fallback} #${String(node.id)}`
}

interface PanoramaLabelCandidate {
  lx: number
  ly: number
  anchor: LayoutNode['anchor']
}

interface PanoramaLabelRect {
  left: number
  right: number
  top: number
  bottom: number
}

/** 使用偏保守的字体宽度估算，给中文和拉丁字符分别留出安全间距。 */
function estimatePanoramaLabelWidth(text: string): number {
  let width = 0
  for (const character of text) {
    width += /[\u2e80-\u9fff\uff00-\uffef]/.test(character) ? 12 : 7
  }
  return width + 8
}

function panoramaLabelRect(
  node: LayoutNode,
  candidate: PanoramaLabelCandidate,
  padding = 2,
): PanoramaLabelRect {
  const width = estimatePanoramaLabelWidth(node.labelText)
  const left =
    candidate.anchor === 'start'
      ? candidate.lx
      : candidate.anchor === 'end'
        ? candidate.lx - width
        : candidate.lx - width / 2
  return {
    left: left - padding,
    right: left + width + padding,
    top: candidate.ly - 12 - padding,
    bottom: candidate.ly + 4 + padding,
  }
}

function panoramaRectsOverlap(a: PanoramaLabelRect, b: PanoramaLabelRect, gap = 3): boolean {
  return !(
    a.right + gap <= b.left ||
    b.right + gap <= a.left ||
    a.bottom + gap <= b.top ||
    b.bottom + gap <= a.top
  )
}

function panoramaRectHitsNode(rect: PanoramaLabelRect, node: LayoutNode, gap = 4): boolean {
  return !(
    rect.right + gap <= node.x - node.r ||
    node.x + node.r + gap <= rect.left ||
    rect.bottom + gap <= node.y - node.r ||
    node.y + node.r + gap <= rect.top
  )
}

function panoramaLabelCandidates(node: LayoutNode): PanoramaLabelCandidate[] {
  const candidates: PanoramaLabelCandidate[] = [{ lx: node.lx, ly: node.ly, anchor: node.anchor }]
  const horizontalDistances = [14, 24, 36, 50, 68, 88]
  const verticalOffsets = [4, -10, 18, -24, 32, -38]
  for (const distance of horizontalDistances) {
    for (const offset of verticalOffsets) {
      candidates.push({
        lx: node.x + distance,
        ly: node.y + offset,
        anchor: 'start',
      })
      candidates.push({
        lx: node.x - distance,
        ly: node.y + offset,
        anchor: 'end',
      })
    }
  }
  for (const distance of [0, 12, 24, 38, 54, 72]) {
    candidates.push({
      lx: node.x,
      ly: node.y - node.r - 8 - distance,
      anchor: 'middle',
    })
    candidates.push({
      lx: node.x,
      ly: node.y + node.r + 14 + distance,
      anchor: 'middle',
    })
  }
  for (const distance of [18, 30, 44, 60, 80, 105]) {
    for (let index = 0; index < 12; index += 1) {
      const angle = (Math.PI * 2 * index) / 12
      const cos = Math.cos(angle)
      candidates.push({
        lx: node.x + cos * distance,
        ly: node.y + Math.sin(angle) * distance + 4,
        anchor: cos > 0.35 ? 'start' : cos < -0.35 ? 'end' : 'middle',
      })
    }
  }
  const seen = new Set<string>()
  return candidates.filter((candidate) => {
    const key = `${Math.round(candidate.lx)}:${Math.round(candidate.ly)}:${candidate.anchor}`
    if (seen.has(key)) return false
    seen.add(key)
    return true
  })
}

/**
 * 全景标签全局避让：
 * 1. 章节和重要实体优先选位；
 * 2. 每个标签依次尝试离开节点、上下左右错位和外扩位置；
 * 3. 同时避开所有节点圆和已放置标签，移动后保留引线说明归属。
 */
function avoidPanoramaLabelCollisions(draft: LayoutNode[]): LayoutNode[] {
  const ordered = [...draft].sort((a, b) => {
    const aChapter = String(a.category ?? '').toUpperCase() === 'CHAPTER' ? 1 : 0
    const bChapter = String(b.category ?? '').toUpperCase() === 'CHAPTER' ? 1 : 0
    if (aChapter !== bChapter) return bChapter - aChapter
    return Number(b.importance ?? 0) - Number(a.importance ?? 0)
  })
  const placed = new Map<string, LayoutNode>()
  const occupied: PanoramaLabelRect[] = []

  for (const node of ordered) {
    let best:
      | {
          candidate: PanoramaLabelCandidate
          score: number
        }
      | undefined
    for (const [index, candidate] of panoramaLabelCandidates(node).entries()) {
      const rect = panoramaLabelRect(node, candidate)
      const nodeHits = draft.reduce(
        (total, other) => total + (panoramaRectHitsNode(rect, other) ? 1 : 0),
        0,
      )
      const labelHits = occupied.reduce(
        (total, other) => total + (panoramaRectsOverlap(rect, other) ? 1 : 0),
        0,
      )
      const overflow =
        Math.max(0, 6 - rect.left) +
        Math.max(0, rect.right - (SVG_W - 6)) +
        Math.max(0, 6 - rect.top) +
        Math.max(0, rect.bottom - (SVG_H - 6))
      const score = nodeHits * 10000 + labelHits * 2000 + overflow * 50 + index
      if (!best || score < best.score) best = { candidate, score }
      if (nodeHits === 0 && labelHits === 0 && overflow === 0) break
    }
    const candidate = best?.candidate ?? {
      lx: node.lx,
      ly: node.ly,
      anchor: node.anchor,
    }
    const moved = Math.hypot(candidate.lx - node.lx, candidate.ly - node.ly) > 1
    const placedNode = {
      ...node,
      ...candidate,
      labelLeader: node.labelLeader || moved,
    }
    occupied.push(panoramaLabelRect(placedNode, candidate))
    placed.set(String(node.id), placedNode)
  }

  return draft.map((node) => placed.get(String(node.id)) ?? node)
}

/**
 * 全景视图：分层径向布局（内环章节骨架、外环教材抽取实体）。
 * 骨架/归属/权重/度数全部来自共享 computed chapterSkeleton（唯一事实来源）。
 */
const layoutNodes = computed<LayoutNode[]>(() => {
  const list = visibleNodes.value
  if (!list.length) return []
  const skeleton = chapterSkeleton.value
  const R_MAX = Math.min(CX, CY) - 60
  const visibleIds = new Set(list.map((node) => String(node.id)))
  const visibleChapterIds = new Set(
    list
      .filter((node) => String(node.category ?? '').toUpperCase() === 'CHAPTER')
      .map((node) => String(node.id)),
  )
  const visibleChildrenOf = new Map<string, string[]>()
  for (const chapterId of visibleChapterIds) {
    const parent = skeleton.parentOf.get(chapterId)
    if (!parent || !visibleChapterIds.has(parent)) continue
    if (!visibleChildrenOf.has(parent)) visibleChildrenOf.set(parent, [])
    visibleChildrenOf.get(parent)!.push(chapterId)
  }
  const visibleMemberChapter = new Map(
    [...skeleton.memberChapter].filter(
      ([entityId, chapterId]) => visibleIds.has(entityId) && visibleChapterIds.has(chapterId),
    ),
  )
  const visibleChapterWeight = new Map<string, number>()
  const computeVisibleWeight = (id: string, seen: Set<string>): number => {
    const known = visibleChapterWeight.get(id)
    if (known !== undefined) return known
    if (seen.has(id)) return 1
    seen.add(id)
    let weight = 1
    for (const [, chapterId] of visibleMemberChapter) {
      if (chapterId === id) weight += 1
    }
    for (const child of visibleChildrenOf.get(id) ?? []) {
      weight += computeVisibleWeight(child, seen)
    }
    visibleChapterWeight.set(id, weight)
    return weight
  }

  // 稳定散列：知识点 id 均以同一数字开头，旧实现只看首字符导致抖动全部同值失效
  const idHash = (id: string) => [...id].reduce((acc, ch) => acc + ch.charCodeAt(0), 0)

  const positions = new Map<string, { x: number; y: number; angle: number; root?: boolean }>()

  const placeChapter = (id: string, startAngle: number, endAngle: number, depth: number) => {
    const mid = (startAngle + endAngle) / 2
    const ring =
      R_MAX * [0, 0.6, 0.72, 0.82, 0.9][Math.min(depth, 4)] +
      ((idHash(id) % 9) - 4) * (R_MAX * 0.006)
    positions.set(id, {
      x: CX + ring * Math.cos(mid),
      y: CY + ring * Math.sin(mid),
      angle: mid,
      root: depth === 1,
    })
    // 子章节按权重瓜分扇区内带
    const children = visibleChildrenOf.get(id) ?? []
    let cursor = startAngle
    const totalChildWeight = children.reduce(
      (sum, c) => sum + computeVisibleWeight(c, new Set()),
      0,
    )
    for (const child of children) {
      const span =
        ((endAngle - startAngle) * computeVisibleWeight(child, new Set())) /
        Math.max(1, totalChildWeight)
      placeChapter(child, cursor, cursor + span, depth + 1)
      cursor += span
    }
    // 直接挂在本章的实体：扇区内按子环错开（每 20 个一圈），避免全部堆在同一圆上
    const members = [...visibleMemberChapter.entries()]
      .filter(([, cid]) => cid === id)
      .map(([eid]) => eid)
    const memberRingBase = Math.min(R_MAX * 0.94, ring + R_MAX * (depth === 1 ? 0.26 : 0.1))
    const inner = Math.min(startAngle, endAngle)
    const outer = Math.max(startAngle, endAngle)
    members.forEach((eid, index) => {
      if (positions.has(eid)) return
      const subRing = Math.floor(index / 20)
      const inRing = index % 20
      const angle =
        inner + ((outer - inner) * (inRing + 0.5)) / Math.max(1, Math.min(20, members.length))
      const radius = memberRingBase + subRing * R_MAX * 0.045
      const jitter = ((idHash(eid) % 9) - 4) * (R_MAX * 0.005)
      positions.set(eid, {
        x: CX + (radius + jitter) * Math.cos(angle),
        y: CY + (radius + jitter) * Math.sin(angle),
        angle,
      })
    })
  }

  // 根章扇区占比 ∝ 子树权重（章节 + 实体），保证同章内容视觉聚合。
  // 使用平方根压缩极大/极小章节的差距，给暂时没有核心实体的章节保留可读角度。
  const roots = skeleton.roots.filter((root) => visibleChapterIds.has(root))
  const totalRootWeight = roots.reduce(
    (sum, root) => sum + Math.sqrt(computeVisibleWeight(root, new Set())),
    0,
  )
  const looseOthers = list.filter(
    (n) => !skeleton.chapterIds.has(String(n.id)) && !skeleton.memberChapter.has(String(n.id)),
  )
  const gap = Math.PI * 2 * 0.012
  const usable = Math.PI * 2 - gap * Math.max(0, roots.length - 1) - (looseOthers.length ? gap : 0)
  let cursor = -Math.PI / 2
  for (const root of roots) {
    const weight = Math.sqrt(computeVisibleWeight(root, new Set()))
    const span = (usable * weight) / Math.max(1, totalRootWeight)
    placeChapter(root, cursor, cursor + span, 1)
    cursor += span + gap
  }

  // 无归属散点：最外环均分
  looseOthers.forEach((node, index) => {
    const angle = (Math.PI * 2 * index) / Math.max(1, looseOthers.length)
    positions.set(String(node.id), {
      x: CX + R_MAX * 0.985 * Math.cos(angle),
      y: CY + R_MAX * 0.985 * Math.sin(angle),
      angle,
    })
  })

  const draft = list.flatMap<LayoutNode>((node) => {
    const pos = positions.get(String(node.id))
    if (!pos) return []
    const r = PANORAMA_NODE_RADIUS
    const cos = Math.cos(pos.angle)
    const sin = Math.sin(pos.angle)
    let lx = pos.x
    let ly = pos.y
    let anchor: 'start' | 'end' | 'middle' = 'middle'
    const isChapterNode = String(node.category ?? '').toUpperCase() === 'CHAPTER'
    if (isChapterNode) {
      // 章节名较长：始终沿圆环左右两侧向外展开。旧逻辑在圆环上下方把
      // 多个章节名居中压到同一行，第 7—9 章尤其容易叠在一起。
      const pointsRight = cos >= 0
      anchor = pointsRight ? 'start' : 'end'
      lx = pos.x + (pointsRight ? 13 : -13)
      ly = pos.y + 4
    } else if (cos > 0.35) {
      lx = pos.x + 13
      ly = pos.y + 4
      anchor = 'start'
    } else if (cos < -0.35) {
      lx = pos.x - 13
      ly = pos.y + 4
      anchor = 'end'
    } else if (sin < 0) {
      ly = pos.y - r - 8
    } else {
      ly = pos.y + r + 14
    }
    const labelText = nodeDisplayName(node)
    return [
      {
        ...node,
        x: pos.x,
        y: pos.y,
        r,
        lx,
        ly,
        anchor,
        labelText,
        showLabel: true,
        labelLeader: false,
      },
    ]
  })

  return avoidPanoramaLabelCollisions(draft)
})

const treeHierarchy = computed(() =>
  buildKnowledgeHierarchy({
    nodes: nodes.value,
    links: links.value,
    rootName: '课程知识树',
  }),
)

/** 章节下拉选项（层次树/章节图谱共用），沿用树的前序与父子层级。 */
const chapterOptions = computed(() => {
  const memberCount = new Map<string, number>()
  const hierarchy = treeHierarchy.value
  const collectCounts = (node: KnowledgeHierarchyNode) => {
    if (node.id !== undefined && node.category === 'CHAPTER') {
      memberCount.set(String(node.id), node.memberCount)
    }
    for (const child of node.children ?? []) collectCounts(child)
  }
  if (hierarchy) collectCounts(hierarchy.root)
  return hierarchy ? buildChapterOptions(hierarchy.root, memberCount) : []
})

/** 全景目录默认只展示一级章节；展开状态只影响右侧目录，不改变图谱节点。 */
const panoramaExpandedChapterIds = ref<Set<string>>(new Set())

const visibleChapterIndexOptions = computed(() => {
  if (activeView.value !== 'panorama') return chapterOptions.value

  const options = chapterOptions.value
  const byId = new Map(options.map((option) => [String(option.id), option]))
  const ancestorsAreExpanded = (option: (typeof options)[number]): boolean => {
    let parentId = option.parentId
    const seen = new Set<string>()
    while (parentId !== undefined && parentId !== null) {
      const parentKey = String(parentId)
      if (seen.has(parentKey)) return true
      seen.add(parentKey)
      if (!panoramaExpandedChapterIds.value.has(parentKey)) return false
      const parent = byId.get(parentKey)
      if (!parent) return true
      parentId = parent.parentId
    }
    return true
  }

  return options.filter((option) => option.depth === 1 || ancestorsAreExpanded(option))
})

function hasChildChapter(id: number | string): boolean {
  const chapterId = String(id)
  return chapterOptions.value.some(
    (option) => option.parentId !== undefined && String(option.parentId) === chapterId,
  )
}

function isPanoramaChapterExpanded(id: number | string): boolean {
  return panoramaExpandedChapterIds.value.has(String(id))
}

function togglePanoramaChapter(id: number | string) {
  const chapterId = String(id)
  const next = new Set(panoramaExpandedChapterIds.value)
  if (next.has(chapterId)) next.delete(chapterId)
  else next.add(chapterId)
  panoramaExpandedChapterIds.value = next
}

const canGoBackChapterGraph = computed(() => activeView.value === 'chapter')

/** 默认选中实体最多的章节 */
watch(
  chapterOptions,
  (options) => {
    if (!options.length) {
      selectedChapterId.value = ''
      return
    }
    if (!options.some((option) => option.id === selectedChapterId.value)) {
      const best = [...options].sort((a, b) => b.members - a.members)[0]
      selectedChapterId.value = String(best.id)
    }
  },
  { immediate: true },
)

const TREE_COLORS = getGraphPalette()

function findTreeChapter(
  node: KnowledgeHierarchyNode,
  chapterId: string,
): KnowledgeHierarchyNode | null {
  if (String(node.id) === chapterId) return node
  for (const child of node.children ?? []) {
    const found = findTreeChapter(child, chapterId)
    if (found) return found
  }
  return null
}

interface TreeChartNode {
  id?: number | string
  name: string
  category: KnowledgeHierarchyNode['category']
  memberCount: number
  collapsed?: boolean
  children?: TreeChartNode[]
  [key: string]: unknown
}

function collectExpandableTreeChapterIds(hierarchy: KnowledgeHierarchyNode | null): Set<string> {
  const ids = new Set<string>()
  if (!hierarchy) return ids
  const visit = (node: KnowledgeHierarchyNode) => {
    if (node.category === 'CHAPTER' && node.id !== undefined && Boolean(node.children?.length)) {
      ids.add(String(node.id))
    }
    for (const child of node.children ?? []) visit(child)
  }
  visit(hierarchy)
  return ids
}

function countVisibleTreeNodes(
  hierarchy: KnowledgeHierarchyNode | null,
  expandedChapterIds: ReadonlySet<string>,
): { total: number; leaves: number; chapters: number } {
  if (!hierarchy) return { total: 0, leaves: 0, chapters: 0 }
  let total = 0
  let leaves = 0
  let chapters = 0

  const visit = (node: KnowledgeHierarchyNode) => {
    total += 1
    if (node.category === 'CHAPTER') chapters += 1
    const children = node.children ?? []
    if (!children.length) {
      if (!['ROOT', 'CHAPTER'].includes(node.category)) leaves += 1
      return
    }
    const branchOpen =
      node.category === 'ROOT' ||
      node.category !== 'CHAPTER' ||
      expandedChapterIds.has(String(node.id))
    if (!branchOpen) return
    for (const child of children) visit(child)
  }

  visit(hierarchy)
  return { total, leaves, chapters }
}

const expandableTreeChapterIds = computed(() =>
  collectExpandableTreeChapterIds(treeHierarchy.value?.root ?? null),
)
const canExpandAllTreeChapters = computed(() =>
  [...expandableTreeChapterIds.value].some(
    (chapterId) => !expandedTreeChapterIds.value.has(chapterId),
  ),
)
const treeExpansionStats = computed(() =>
  countVisibleTreeNodes(treeHierarchy.value?.root ?? null, expandedTreeChapterIds.value),
)
const isDenseTree = computed(() => treeExpansionStats.value.leaves > 60)

/**
 * ECharts 的树数据按前序写入 SeriesData，option.data 中的真实根节点就是
 * dataIndex 0。这里按同一份前序结构建立索引，供原生展开事件与侧栏互控。
 */
const treeNodeIndex = computed(() => {
  const byDataIndex = new Map<number, KnowledgeHierarchyNode>()
  const dataIndexById = new Map<string, number>()
  const hierarchy = treeHierarchy.value?.root
  if (!hierarchy) return { byDataIndex, dataIndexById }

  let dataIndex = 0
  const visit = (node: KnowledgeHierarchyNode) => {
    if (node.id !== undefined) dataIndexById.set(String(node.id), dataIndex)
    byDataIndex.set(dataIndex, node)
    dataIndex += 1
    for (const child of node.children ?? []) visit(child)
  }
  visit(hierarchy)
  return { byDataIndex, dataIndexById }
})

watch(
  [activeView, treeHierarchy],
  () => {
    // 进入层次树或切换到新课程时，统一从全部收起的骨架开始。
    currentTreeExpandedIds.clear()
    expandedTreeChapterIds.value = new Set()
  },
  { immediate: true },
)

/** 层次树视图：教材章节为可展开分支，已挂接知识点作为叶子节点。 */
function buildTreeOption(
  hierarchy: KnowledgeHierarchy | null,
  expandedChapterIds: ReadonlySet<string> = new Set(),
  graphFullscreen = false,
  studyColor?: (id: number | string) => string | null,
) {
  if (!hierarchy) return null
  const visibleTreeStats = countVisibleTreeNodes(hierarchy.root, expandedChapterIds)
  const hasDenseLabels = visibleTreeStats.leaves > 60 || visibleTreeStats.total > 180
  // 径向树的外圈长度有限。知识点超过 60 个后按数量逐级缩小圆点，
  // 让每个圆形仍能独立显示；节点名称始终保留，密集时只缩小字号并允许换行。
  const leafSymbolSize =
    visibleTreeStats.leaves <= 60
      ? 18
      : Math.max(4, Math.min(12, Math.floor(1100 / visibleTreeStats.leaves)))
  const branchSymbolSize =
    visibleTreeStats.chapters <= 24
      ? 18
      : Math.max(6, Math.min(16, Math.floor(900 / visibleTreeStats.chapters)))
  const toTreeNode = (node: KnowledgeHierarchyNode, depth: number): TreeChartNode => {
    const isRoot = node.category === 'ROOT'
    const isChapter = node.category === 'CHAPTER'
    const isTopChapter = isChapter && depth === 1
    const chapterPrefix = isChapter ? (node.name.match(/^第\s*\d+\s*章/)?.[0] ?? '') : ''
    const chapterTitle = isChapter ? node.name.slice(chapterPrefix?.length ?? 0).trim() : ''
    const chapterLabel = isChapter
      ? chapterPrefix
        ? `${chapterPrefix}\n${chapterTitle}`
        : node.name
      : undefined
    const categoryColor = isRoot
      ? TREE_COLORS.root
      : isChapter
        ? depth === 1
          ? TREE_COLORS.depth1
          : TREE_COLORS.depth2
        : node.category === 'SKILL'
          ? TREE_COLORS.skill
          : TREE_COLORS.subText
    const color =
      isRoot || node.id === undefined ? categoryColor : (studyColor?.(node.id) ?? categoryColor)
    return {
      id: node.id,
      name: node.name,
      category: node.category,
      memberCount: node.memberCount,
      itemStyle: { color },
      label: {
        // 文字是层次树的核心信息，任何密度下都不隐藏、不截断。
        show: true,
        position: isRoot ? 'inside' : 'bottom',
        formatter: isRoot ? '课程\n知识树' : isChapter ? chapterLabel : undefined,
        fontSize: isRoot
          ? 13
          : isChapter
            ? hasDenseLabels
              ? 10.5
              : 12
            : hasDenseLabels
              ? 9
              : 10.5,
        fontWeight: isRoot ? 700 : isChapter ? 600 : 400,
        color: isRoot ? '#ffffff' : isChapter ? TREE_COLORS.label : TREE_COLORS.subText,
        width: isRoot
          ? undefined
          : isChapter
            ? hasDenseLabels
              ? 130
              : 150
            : hasDenseLabels
              ? 92
              : 130,
        overflow: isRoot ? undefined : 'break',
        lineHeight: isRoot ? undefined : hasDenseLabels ? 11 : isChapter ? 16 : 14,
        rotate: 0,
      },
      lineStyle: { color: TREE_COLORS.line },
      symbolSize: isRoot ? 54 : isTopChapter ? 18 : isChapter ? branchSymbolSize : leafSymbolSize,
      emphasis: {
        label: {
          show: true,
          fontSize: isChapter ? 12 : 11,
        },
      },
      collapsed:
        node.category === 'ROOT'
          ? false
          : isChapter && node.children?.length
            ? !expandedChapterIds.has(String(node.id))
            : undefined,
      children: node.children?.map((child) => toTreeNode(child, depth + 1)),
    }
  }
  return {
    tooltip: { trigger: 'item', triggerOn: 'mousemove' },
    series: [
      {
        type: 'tree',
        data: [toTreeNode(hierarchy.root, 0)],
        layout: 'radial',
        // 2026-12-06：漫游只保留拖拽平移，滚轮交还页面滚动，避免滑到画布就缩放。
        roam: 'move',
        // 径向树已按画布自动铺满，不再额外放大。缩放只改变节点间距，
        // 节点圆形始终保持固定屏幕尺寸，避免全屏时外圈被裁切或相互遮挡。
        zoom: 1,
        top: graphFullscreen ? '10%' : '12%',
        left: graphFullscreen ? '8%' : '10%',
        bottom: graphFullscreen ? '13%' : '12%',
        right: graphFullscreen ? '8%' : '10%',
        symbol: 'circle',
        nodeScaleRatio: 0,
        expandAndCollapse: true,
        initialTreeDepth: 0,
        animationDuration: 350,
        lineStyle: { width: 1.15, color: '#b8c3cb', curveness: 0.12 },
        emphasis: { focus: 'none' },
        // 展开后即使标签很密，也让 ECharts 显示每一条名称，不自动做隐藏消歧。
        labelLayout: { hideOverlap: false },
      },
    ],
  }
}

const treeOption = computed(() =>
  buildTreeOption(
    treeHierarchy.value,
    currentTreeExpandedIds,
    isGraphFullscreen.value,
    studyColorFor,
  ),
)

interface ForceGraphNode {
  id: string
  name: string
  category: number
  symbolSize: number
  itemStyle: {
    color: string
    borderColor?: string
    borderWidth?: number
    shadowBlur?: number
    shadowColor?: string
  }
  label?: {
    fontWeight: number | string
    fontSize: number
    show?: boolean
    position?: string
    color?: string
  }
  degree?: number
  x?: number
  y?: number
}

/** 章节图谱视图：所选章节的实体子图（force graph，边带关系标签） */
const chapterGraphOption = computed(() => {
  if (!selectedChapterId.value) return null
  const skeleton = chapterSkeleton.value
  // 章节图谱是独立的章节下钻视图，必须从课程完整图谱取数。
  // 不能复用全景的 visibleNodes，否则默认“核心”层只会留下少数节点，
  // 切换到其他章节时会因章节节点被筛掉而显示空白。
  const chapterNode = nodes.value.find((n) => String(n.id) === selectedChapterId.value)
  if (!chapterNode) return null
  // 子章节必须直接出现在当前图中，画布上的点击才有“下一层”可去。
  // 使用层次树展开后的父级关系，可同时覆盖教材章、节及透明模块下的子节点。
  const childChapters = chapterOptions.value
    .filter(
      (option) =>
        option.parentId !== undefined && String(option.parentId) === selectedChapterId.value,
    )
    .flatMap((option) => {
      const node = nodes.value.find((item) => String(item.id) === String(option.id))
      return node ? [node] : []
    })
  const childChapterIds = new Set(childChapters.map((node) => String(node.id)))
  const memberIds = new Set<string>()
  for (const [entityId, chapterId] of skeleton.memberChapter) {
    if (
      chapterId === selectedChapterId.value &&
      !skeleton.chapterIds.has(String(entityId)) &&
      !childChapterIds.has(String(entityId))
    ) {
      memberIds.add(entityId)
    }
  }
  const inChapter = (id: string) =>
    memberIds.has(String(id)) ||
    childChapterIds.has(String(id)) ||
    String(id) === selectedChapterId.value
  const data: ForceGraphNode[] = [
    {
      id: selectedChapterId.value,
      name: nodeDisplayName(chapterNode),
      category: 0,
      symbolSize: 18,
      itemStyle: { color: studyColorFor(selectedChapterId.value) ?? TREE_COLORS.chapter },
      label: { fontWeight: 600, fontSize: 13 },
    },
    ...childChapters.map((n) => ({
      id: String(n.id),
      name: nodeDisplayName(n),
      category: 2,
      symbolSize: 18,
      itemStyle: { color: studyColorFor(n.id) ?? '#f39c12' },
      label: { fontWeight: 600, fontSize: 11 },
    })),
    ...nodes.value
      .filter((n) => memberIds.has(String(n.id)))
      .map((n) => ({
        id: String(n.id),
        name: nodeDisplayName(n),
        category: 1,
        symbolSize: 18,
        itemStyle: { color: studyColorFor(n.id) ?? TREE_COLORS.entity },
      })),
  ]
  const linksIn = links.value
    .filter((link) => inChapter(String(link.source)) && inChapter(String(link.target)))
    .filter(
      (link) => link.relationType !== '属于' || String(link.target) === selectedChapterId.value,
    )
    .map((link) => ({
      source: String(link.source),
      target: String(link.target),
      value: link.relationType ?? '相关',
    }))
  return {
    tooltip: {},
    legend: { show: false },
    series: [
      {
        type: 'graph',
        layout: 'force',
        // 2026-12-06：漫游只保留拖拽平移，滚轮交还页面滚动，避免滑到画布就缩放。
        roam: 'move',
        draggable: true,
        data,
        links: linksIn,
        categories: [{ name: '当前章节' }, { name: '知识点' }, { name: '下一层章节' }],
        force: { repulsion: 220, edgeLength: 90, gravity: 0.08 },
        label: { show: true, fontSize: 11, color: TREE_COLORS.label },
        edgeLabel: {
          show: true,
          fontSize: 9,
          color: TREE_COLORS.subText,
          formatter: '{c}',
        },
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: 7,
        lineStyle: { color: TREE_COLORS.line, width: 1.1, curveness: 0.08 },
        emphasis: { focus: 'adjacency', lineStyle: { width: 2.2 } },
      },
    ],
  }
})

const relationsGraphOption = computed(() =>
  relationsGraphView.value.nodes.length
    ? buildRelationsGraphOption(relationsGraphView.value, nodeDisplayName, (node) =>
        studyColorFor(node.id),
      )
    : null,
)

const activeEchartsOption = computed(() => {
  if (activeView.value === 'tree') return treeOption.value
  if (activeView.value === 'relations') return relationsGraphOption.value
  return chapterGraphOption.value
})

let echartsModule: Record<string, unknown> | null = null
interface EchartsEventParams {
  dataIndex?: number
  data?: { id?: string | number; category?: string }
}

interface EchartsInstance {
  setOption: (option: unknown, opts?: { notMerge?: boolean }) => void
  resize: () => void
  dispose: () => void
  dispatchAction?: (payload: { type: string; dataIndex?: number }) => void
  on: (event: string, handler: (params: EchartsEventParams) => void) => void
}

let chartInstance: {
  setOption: EchartsInstance['setOption']
  resize: EchartsInstance['resize']
  dispose: EchartsInstance['dispose']
  dispatchAction?: EchartsInstance['dispatchAction']
  on: EchartsInstance['on']
} | null = null

function exposeChartForDevTools() {
  if (!import.meta.env.DEV || !echartsEl.value) return
  const host = echartsEl.value as HTMLDivElement & {
    __knowledgeGraphChart?: NonNullable<typeof chartInstance>
  }
  host.__knowledgeGraphChart = chartInstance ?? undefined
}

function resizeGraphCanvas() {
  requestAnimationFrame(() => {
    chartInstance?.resize()
    // 全屏切换会改变卡片与标题区的最终高度，第二帧再对齐一次容器尺寸。
    requestAnimationFrame(() => chartInstance?.resize())
  })
}

function syncGraphFullscreenState() {
  isGraphFullscreen.value = document.fullscreenElement === graphCardEl.value
  resizeGraphCanvas()
}

async function toggleGraphFullscreen() {
  const card = graphCardEl.value
  if (!card) return

  try {
    if (document.fullscreenElement === card) {
      await document.exitFullscreen()
    } else {
      await card.requestFullscreen()
    }
  } catch (error) {
    logger.error('关系图全屏切换失败', error)
    toast('无法进入全屏，请检查浏览器全屏权限后重试', 'info')
  }
}

function onTreeExpandAndCollapse(params: EchartsEventParams) {
  if (activeView.value !== 'tree' || params.dataIndex === undefined) return
  const node = treeNodeIndex.value.byDataIndex.get(params.dataIndex)
  if (node?.category !== 'CHAPTER' || !node.children?.length || node.id === undefined) return

  const id = String(node.id)
  const previousDense = isDenseTree.value
  const next = new Set(expandedTreeChapterIds.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  currentTreeExpandedIds.clear()
  for (const expandedId of next) currentTreeExpandedIds.add(expandedId)
  expandedTreeChapterIds.value = next

  // 原生展开不重绘整棵树。只有跨入/退出密集阈值时才重建一次，
  // 以同步圆点尺寸和标签密度，同时保留当前展开集合。
  if (previousDense !== isDenseTree.value) {
    requestAnimationFrame(() => {
      const option = buildTreeOption(
        treeHierarchy.value,
        currentTreeExpandedIds,
        isGraphFullscreen.value,
        studyColorFor,
      )
      if (option) chartInstance?.setOption(option, { notMerge: true })
    })
  }
}

async function renderEchartsView() {
  if (activeView.value === 'panorama' || !echartsEl.value) {
    chartInstance?.dispose()
    chartInstance = null
    exposeChartForDevTools()
    return
  }
  const option = activeEchartsOption.value
  if (!option) {
    chartInstance?.dispose()
    chartInstance = null
    exposeChartForDevTools()
    return
  }
  echartsLoading.value = true
  try {
    // 关键：等 DOM 真正可见（v-show 的 display 已恢复、卡片完成布局）再 init——
    // 隐藏容器宽高为 0，ECharts 力导/树布局会塌缩成一条竖带（2026-11-22 实测根因）
    await nextTick()
    if (!echartsEl.value || echartsEl.value.clientWidth < 80) {
      await new Promise((resolve) => requestAnimationFrame(resolve))
      if (!echartsEl.value || echartsEl.value.clientWidth < 80) return
    }
    if (!echartsModule) {
      const echarts = await import('echarts/core')
      const { TreeChart, GraphChart } = await import('echarts/charts')
      const { TooltipComponent, LegendComponent, TitleComponent } =
        await import('echarts/components')
      const { CanvasRenderer } = await import('echarts/renderers')
      echarts.use([
        TreeChart,
        GraphChart,
        TooltipComponent,
        LegendComponent,
        TitleComponent,
        CanvasRenderer,
      ])
      echartsModule = echarts as unknown as Record<string, unknown>
    }
    const echarts = echartsModule as unknown as {
      init: (el: HTMLElement) => EchartsInstance
    }
    if (!chartInstance) {
      chartInstance = echarts.init(echartsEl.value)
      exposeChartForDevTools()
      chartInstance.on('click', (params) => {
        const id = params?.data?.id
        if (id === undefined) return
        if (activeView.value === 'chapter') {
          const clickedNode = nodes.value.find((node) => String(node.id) === String(id))
          if (
            String(clickedNode?.category ?? '').toUpperCase() === 'CHAPTER' &&
            String(id) !== selectedChapterId.value
          ) {
            navigateChapterGraph(id)
            return
          }
        }
        if (
          activeView.value === 'tree' &&
          ['CHAPTER', 'ROOT'].includes(String(params.data?.category ?? ''))
        ) {
          return
        }
        select(id)
      })
      chartInstance.on('treeExpandAndCollapse', onTreeExpandAndCollapse)
    }
    chartInstance.setOption(option, { notMerge: true })
    chartInstance.dispatchAction?.({ type: 'downplay' })
    chartInstance.resize()
    requestAnimationFrame(() => chartInstance?.resize())
  } catch (error) {
    logger.error('ECharts 渲染失败', error)
  } finally {
    echartsLoading.value = false
  }
}

watch(
  [activeView, activeEchartsOption],
  () => {
    void renderEchartsView()
  },
  { flush: 'post' },
)
onMounted(() => {
  document.addEventListener('fullscreenchange', syncGraphFullscreenState)
})
onBeforeUnmount(() => {
  cancelPanoramaViewportAnimation()
  document.removeEventListener('fullscreenchange', syncGraphFullscreenState)
  if (document.fullscreenElement === graphCardEl.value) {
    void document.exitFullscreen().catch((error) => {
      logger.error('离开页面时退出关系图全屏失败', error)
    })
  }
  chartInstance?.dispose()
  chartInstance = null
})

/**
 * 路径高亮（doc 11 F2.2「路径规划与路径高亮」）：只对 **found 的路径** 生效。
 * 未找到路径时集合为空，图上一个点都不点亮——否则"不可达"会被画成"整张图都重要"。
 */
const pathIds = computed<Set<string>>(() => {
  const plan = pathResult.value
  if (!plan || !plan.found || !Array.isArray(plan.path)) return new Set()
  return new Set(
    plan.path.map((step) => String(step.id ?? '')).filter((id) => id && id !== 'undefined'),
  )
})

/** 路径上相邻两步之间的边（无向，两个方向都记，接口不保证 source/target 与路径顺序一致） */
const pathEdgeKeys = computed<Set<string>>(() => {
  const plan = pathResult.value
  const steps = plan?.path || []
  if (!plan || !plan.found || steps.length < 2) return new Set()
  const keys = new Set<string>()
  for (let i = 0; i < steps.length - 1; i += 1) {
    const from = String(steps[i].id ?? '')
    const to = String(steps[i + 1].id ?? '')
    if (!from || !to) continue
    keys.add(`${from}-${to}`)
    keys.add(`${to}-${from}`)
  }
  return keys
})

const hasPath = computed(() => pathIds.value.size > 0)

function inPath(id: unknown): boolean {
  return pathIds.value.has(String(id))
}

function isPathLink(link: KgLink): boolean {
  return pathEdgeKeys.value.has(`${String(link.source)}-${String(link.target)}`)
}

function isRelatedLink(link: KgLink): boolean {
  return relationKindOf(link) === 'related'
}

function isPrerequisiteLink(link: KgLink): boolean {
  return relationKindOf(link) === 'prerequisite'
}

function setPanoramaZoom(nextScale: number, anchorX = CX, anchorY = CY) {
  const scale = Math.min(PANORAMA_MAX_SCALE, Math.max(PANORAMA_MIN_SCALE, nextScale))
  if (Math.abs(scale - panoramaViewport.scale) < 0.001) return
  const ratio = scale / panoramaViewport.scale
  panoramaViewport.x = anchorX - (anchorX - panoramaViewport.x) * ratio
  panoramaViewport.y = anchorY - (anchorY - panoramaViewport.y) * ratio
  panoramaViewport.scale = scale
}

function zoomPanoramaBy(factor: number) {
  cancelPanoramaViewportAnimation()
  setPanoramaZoom(panoramaViewport.scale * factor)
}

function resetPanoramaViewport() {
  cancelPanoramaViewportAnimation()
  panoramaViewport.scale = 1
  panoramaViewport.x = 0
  panoramaViewport.y = 0
  panoramaDrag = null
  panoramaIsPanning.value = false
  panoramaSuppressClickUntil = 0
}

function cancelPanoramaViewportAnimation() {
  if (panoramaViewportAnimationFrame === null) return
  cancelAnimationFrame(panoramaViewportAnimationFrame)
  panoramaViewportAnimationFrame = null
}

function animatePanoramaViewportTo(
  targetScale: number,
  targetX: number,
  targetY: number,
  duration = 320,
) {
  cancelPanoramaViewportAnimation()
  const fromScale = panoramaViewport.scale
  const fromX = panoramaViewport.x
  const fromY = panoramaViewport.y
  const reduceMotion =
    typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

  if (reduceMotion || duration <= 0) {
    panoramaViewport.scale = targetScale
    panoramaViewport.x = targetX
    panoramaViewport.y = targetY
    return
  }

  const startedAt = performance.now()
  const step = (now: number) => {
    const progress = Math.min(1, (now - startedAt) / duration)
    const eased = 1 - Math.pow(1 - progress, 3)
    panoramaViewport.scale = fromScale + (targetScale - fromScale) * eased
    panoramaViewport.x = fromX + (targetX - fromX) * eased
    panoramaViewport.y = fromY + (targetY - fromY) * eased
    if (progress < 1) {
      panoramaViewportAnimationFrame = requestAnimationFrame(step)
    } else {
      panoramaViewportAnimationFrame = null
    }
  }
  panoramaViewportAnimationFrame = requestAnimationFrame(step)
}

function focusPanoramaNode(id: number | string) {
  const layoutNode = layoutNodes.value.find((node) => String(node.id) === String(id))
  if (!layoutNode) return
  const targetScale = Math.min(
    PANORAMA_MAX_SCALE,
    Math.max(PANORAMA_FOCUS_SCALE, panoramaViewport.scale),
  )
  animatePanoramaViewportTo(
    targetScale,
    CX - layoutNode.x * targetScale,
    CY - layoutNode.y * targetScale,
  )
}

function panoramaPointFromEvent(
  svg: SVGSVGElement,
  event: Pick<PointerEvent | WheelEvent, 'clientX' | 'clientY'>,
) {
  const matrix = svg.getScreenCTM()
  if (!matrix) return null
  const pointer = svg.createSVGPoint()
  pointer.x = event.clientX
  pointer.y = event.clientY
  return pointer.matrixTransform(matrix.inverse())
}

function onPanoramaPointerDown(event: PointerEvent) {
  const svg = event.currentTarget
  if (!(svg instanceof SVGSVGElement) || event.button !== 0) return
  cancelPanoramaViewportAnimation()
  const local = panoramaPointFromEvent(svg, event)
  if (!local) return
  panoramaDrag = {
    pointerId: event.pointerId,
    startClientX: event.clientX,
    startClientY: event.clientY,
    startLocalX: local.x,
    startLocalY: local.y,
    startX: panoramaViewport.x,
    startY: panoramaViewport.y,
    moved: false,
  }
  panoramaIsPanning.value = false
}

function onPanoramaPointerMove(event: PointerEvent) {
  if (!panoramaDrag || panoramaDrag.pointerId !== event.pointerId) return
  const distance = Math.hypot(
    event.clientX - panoramaDrag.startClientX,
    event.clientY - panoramaDrag.startClientY,
  )
  if (!panoramaDrag.moved && distance < 4) return
  const svg = event.currentTarget
  if (!(svg instanceof SVGSVGElement)) return
  if (!panoramaDrag.moved) {
    panoramaDrag.moved = true
    panoramaIsPanning.value = true
    svg.setPointerCapture(event.pointerId)
  }
  const local = panoramaPointFromEvent(svg, event)
  if (!local) return
  panoramaViewport.x = panoramaDrag.startX + (local.x - panoramaDrag.startLocalX)
  panoramaViewport.y = panoramaDrag.startY + (local.y - panoramaDrag.startLocalY)
  event.preventDefault()
}

function onPanoramaPointerUp(event: PointerEvent) {
  if (!panoramaDrag || panoramaDrag.pointerId !== event.pointerId) return
  const moved = panoramaDrag.moved
  const svg = event.currentTarget
  if (svg instanceof SVGSVGElement && svg.hasPointerCapture(event.pointerId)) {
    svg.releasePointerCapture(event.pointerId)
  }
  panoramaDrag = null
  panoramaIsPanning.value = false
  if (moved) panoramaSuppressClickUntil = performance.now() + 250
}

function onPanoramaNodeClick(id: number | string) {
  if (performance.now() < panoramaSuppressClickUntil) return
  select(id)
  focusPanoramaNode(id)
}

function onPanoramaWheel(event: WheelEvent) {
  // 2026-12-06：滚轮默认归还页面滚动，只有按住 Ctrl/⌘ 才缩放——
  // 否则滑到图谱上就再也滚不动页面了。
  if (!event.ctrlKey && !event.metaKey) return
  event.preventDefault()
  const svg = event.currentTarget
  if (!(svg instanceof SVGSVGElement)) return
  cancelPanoramaViewportAnimation()
  const local = panoramaPointFromEvent(svg, event)
  if (!local) return
  const delta =
    event.deltaMode === WheelEvent.DOM_DELTA_LINE
      ? event.deltaY * 16
      : event.deltaMode === WheelEvent.DOM_DELTA_PAGE
        ? event.deltaY * SVG_H
        : event.deltaY
  const boundedDelta = Math.max(-180, Math.min(180, delta))
  const factor = Math.exp(-boundedDelta * 0.0018)
  setPanoramaZoom(panoramaViewport.scale * factor, local.x, local.y)
}

// 2026-12-06：ECharts 漫游即使设成 'move'，zrender 仍会在 canvas 上拦滚轮，
// 导致鼠标停在图上时整页滚不动。捕获阶段把「非 Ctrl 滚轮」截住，交还页面。
function onEchartsWheelCapture(event: WheelEvent) {
  if (!event.ctrlKey && !event.metaKey) event.stopPropagation()
}

const layoutLinks = computed<LayoutLink[]>(() => {
  const byId = new Map(layoutNodes.value.map((node) => [String(node.id), node]))
  return visibleLinks.value.flatMap((link) => {
    const from = byId.get(String(link.source))
    const to = byId.get(String(link.target))
    if (!from || !to) return []
    const dx = to.x - from.x
    const dy = to.y - from.y
    const distance = Math.hypot(dx, dy)
    // 箭头停在目标节点外沿，避免被节点圆覆盖。
    const arrowX = distance > to.r + 3 ? to.x - (dx / distance) * (to.r + 3) : to.x
    const arrowY = distance > to.r + 3 ? to.y - (dy / distance) * (to.r + 3) : to.y
    return [
      {
        ...link,
        x1: from.x,
        y1: from.y,
        x2: to.x,
        y2: to.y,
        arrowX,
        arrowY,
        touchesSelected:
          selectedId.value === null ||
          String(link.source) === String(selectedId.value) ||
          String(link.target) === String(selectedId.value),
      },
    ]
  })
})

const selectedNode = computed(() =>
  selectedId.value === null
    ? null
    : nodes.value.find((node) => String(node.id) === String(selectedId.value)) || null,
)

/**
 * 导读抽屉：默认收起，图谱独占版面；点节点时自动展开，关闭后仍可手动再开。
 */
const sideOpen = ref(false)
watch(selectedNode, (node) => {
  if (node) sideOpen.value = true
})
/* 全屏时导读抽屉不是全屏元素的子节点，按钮也无处可落，直接收起。 */
watch(isGraphFullscreen, (fullscreen) => {
  if (fullscreen) sideOpen.value = false
})

/**
 * 选中节点的直接关系按学习语义分组：先修（谁在我前面）/ 后继（学完它再学什么）/ 相关（横向关联）。
 * 旧版「来自/指向」不区分关系类型，用户需要脑补方向，是本次重设计的直接动因。
 */
const relationGroups = computed(() => {
  const prereqIn: { id: number | string; name: string }[] = []
  const prereqOut: { id: number | string; name: string }[] = []
  const related: { id: number | string; name: string }[] = []
  if (selectedId.value === null) return { prereqIn, prereqOut, related }
  const byId = new Map(nodes.value.map((node) => [String(node.id), node]))
  const seen = new Set<string>()
  for (const link of links.value) {
    const isSource = String(link.source) === String(selectedId.value)
    const isTarget = String(link.target) === String(selectedId.value)
    if (!isSource && !isTarget) continue
    const peerId = String(isSource ? link.target : link.source)
    const peer = byId.get(peerId)
    if (!peer) continue
    const dedupe = `${link.relationType ?? ''}-${peerId}`
    if (seen.has(dedupe)) continue
    seen.add(dedupe)
    const item = { id: peerId, name: peer.name || '未知节点' }
    if (link.relationType === 'RELATED') related.push(item)
    else if (isSource) prereqOut.push(item)
    else prereqIn.push(item)
  }
  return { prereqIn, prereqOut, related }
})

/**
 * 章节节点下的知识点：沿结构边向下展开。
 * CONTAINS_CHAPTER 的语义是「源属于目标」，CONTAINS 是「源包含目标」。
 */
function descendantNodeIds(nodeId: number | string): string[] {
  const childrenOf = new Map<string, string[]>()
  const addChild = (parent: string, child: string) => {
    if (!childrenOf.has(parent)) childrenOf.set(parent, [])
    childrenOf.get(parent)!.push(child)
  }
  for (const link of links.value) {
    if (relationKindOf(link) !== 'structure') continue
    const rawType = relationTypeOf(link)
    const type = rawType.toUpperCase().replace(/[-\s]+/g, '_')
    const source = String(link.source)
    const target = String(link.target)
    if (
      ['CONTAINS_CHAPTER', '属于', '归属', 'BELONGS_TO', 'BELONG', 'BELONGS'].includes(type) ||
      ['属于', '归属'].includes(rawType)
    ) {
      addChild(target, source)
    } else if (['CONTAINS', '包含'].includes(type) || rawType === '包含') {
      addChild(source, target)
    }
  }
  const result: string[] = []
  const seen = new Set<string>()
  const stack = [String(nodeId)]
  while (stack.length) {
    const current = stack.pop()!
    if (seen.has(current)) continue
    seen.add(current)
    result.push(current)
    stack.push(...(childrenOf.get(current) ?? []))
  }
  return result
}

/** 从当前节点向上找教材章节节点；知识点本身不直接挂章节时靠祖先完成归属。 */
function ancestorNodeIds(nodeId: number | string): string[] {
  const parentOf = new Map<string, string>()
  for (const link of links.value) {
    if (relationKindOf(link) !== 'structure') continue
    const rawType = relationTypeOf(link)
    const type = rawType.toUpperCase().replace(/[-\s]+/g, '_')
    const source = String(link.source)
    const target = String(link.target)
    if (
      ['CONTAINS_CHAPTER', '属于', '归属', 'BELONGS_TO', 'BELONG', 'BELONGS'].includes(type) ||
      ['属于', '归属'].includes(rawType)
    ) {
      parentOf.set(source, target)
    } else if (['CONTAINS', '包含'].includes(type) || rawType === '包含') {
      parentOf.set(target, source)
    }
  }
  const result: string[] = []
  const seen = new Set<string>()
  let current = parentOf.get(String(nodeId))
  while (current && !seen.has(current)) {
    seen.add(current)
    result.push(current)
    current = parentOf.get(current)
  }
  return result
}

/** 选中知识点对应的平台章节与学习内容；章节节点会带上其下全部知识点一起匹配。 */
const selectedChapterIds = computed(() => {
  if (selectedId.value === null) return []
  return chapterIdsForKnowledgeNode(learningMap.value, selectedId.value, [
    ...descendantNodeIds(selectedId.value),
    ...ancestorNodeIds(selectedId.value),
  ])
})

const selectedChapterTitles = computed(() => {
  const scope = new Set(selectedChapterIds.value)
  return (learningMap.value?.chapters ?? [])
    .filter((chapter) => scope.has(String(chapter.id)))
    .map((chapter) => String(chapter.title || `章节 #${chapter.id}`))
})

const selectedResources = computed<LearningResource[]>(() =>
  resourcesInChapters(learningMap.value, selectedChapterIds.value),
)
/** 教师显式挂到当前知识点的资料；与章节资料合并展示，点级优先。 */
const pointResources = ref<LearningResource[]>([])
const pointResourcesLoading = ref(false)
const shownResources = computed<LearningResource[]>(() => {
  const seen = new Set<string>()
  return [...pointResources.value, ...selectedResources.value].filter((resource) => {
    const key = String(resource.id)
    if (seen.has(key)) return false
    seen.add(key)
    return true
  })
})
const selectedTasks = computed<LearningTask[]>(() =>
  tasksInChapters(learningMap.value, selectedChapterIds.value),
)
const fallbackResources = computed(() =>
  unboundResources(learningMap.value).filter(
    (resource) => !shownResources.value.some((item) => String(item.id) === String(resource.id)),
  ),
)

/** 选中节点的描述/时长不在图负载里，按需拉取一次并缓存 */
const nodeDetail = ref<KgNodeDetail | null>(null)
const detailLoading = ref(false)
const detailCache = new Map<string, KgNodeDetail>()

watch(selectedId, async (id) => {
  nodeDetail.value = null
  mastery.value = null
  masteryError.value = ''
  prerequisiteGuard.value = null
  pointResources.value = []
  // 换节点时清空勾选：否则会把上一个点的选中集带到新点，一次批量写错地方
  pickedResourceIds.value = []
  if (id === null) return
  void loadPointResources(id)
  const key = String(id)
  if (detailCache.has(key)) {
    nodeDetail.value = detailCache.get(key) ?? null
    if (isStudent.value) {
      void loadMastery(Number(id))
      void loadPrerequisiteGuard(Number(id))
    }
    return
  }
  detailLoading.value = true
  try {
    const raw = unwrap(await knowledgeApi.getKnowledgePointById(id)) as KgNodeDetail | null
    if (raw) {
      detailCache.set(key, raw)
      if (selectedId.value !== null && String(selectedId.value) === key) nodeDetail.value = raw
    }
  } catch (error) {
    logger.error('知识点详情加载失败', error)
  } finally {
    detailLoading.value = false
  }
  if (isStudent.value) {
    void loadMastery(Number(id))
    void loadPrerequisiteGuard(Number(id))
  }
})

function display(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

function modeText(mode?: string): string {
  return MODE_TEXT[String(mode || '')] || '未知'
}

function modeChip(mode?: string): string {
  const key = String(mode || '')
  if (key === 'ENGINE') return 'chip-ok'
  if (key === 'LOCAL') return 'chip-warn'
  if (key === 'UNAVAILABLE') return 'chip-danger'
  return 'chip-mute'
}

function categoryText(value?: string): string {
  return CATEGORY_TEXT[String(value || '')] || String(value || '概念')
}

/** 把选中节点一键填进下方路径规划的起点/终点 */
function setPathEndpoint(which: 'source' | 'target') {
  if (selectedId.value === null) return
  const id = Number(selectedId.value)
  if (!id) return
  if (which === 'source') pathSource.value = id
  else pathTarget.value = id
  toast('已填入路径规划表单，调整跳数后点击「规划路径」', 'info')
}

function setDisplayLevel(level: KnowledgeGraphDisplayLevel) {
  if (activeView.value === 'relations') relationsDisplayLevel.value = level
  else displayLevel.value = level
  selectedId.value = null
  panoramaViewBackStack.value = []
  selectedNodeBackStack.value = []
}

function onRelationFilterChange() {
  selectedId.value = null
  panoramaViewBackStack.value = []
  selectedNodeBackStack.value = []
}

function onRelationsCoreLimitChange() {
  selectedId.value = null
  panoramaViewBackStack.value = []
  selectedNodeBackStack.value = []
}

function onSearchInput() {
  selectedId.value = null
  focusedChapterId.value = ''
  panoramaViewBackStack.value = []
  selectedNodeBackStack.value = []
}

function chooseSearchResult(id: number | string) {
  searchQuery.value = ''
  focusedChapterId.value = ''
  panoramaViewBackStack.value = []
  selectedId.value = id
  selectedNodeBackStack.value = []
}

function capturePanoramaView(): PanoramaViewSnapshot {
  return {
    selectedId: selectedId.value,
    focusedChapterId: focusedChapterId.value,
    displayLevel: displayLevel.value,
    relationFilter: relationFilter.value,
  }
}

function restorePanoramaView(snapshot: PanoramaViewSnapshot) {
  selectedId.value = snapshot.selectedId
  focusedChapterId.value = snapshot.focusedChapterId
  displayLevel.value = snapshot.displayLevel
  relationFilter.value = snapshot.relationFilter
  searchQuery.value = ''
  selectedNodeBackStack.value = []
}

function applyPanoramaChapterFocus(id: number | string | null) {
  const chapterId = id === null ? '' : String(id)
  const chapter = nodes.value.find((node) => String(node.id) === chapterId)
  if (chapterId && String(chapter?.category ?? '').toUpperCase() !== 'CHAPTER') return
  focusedChapterId.value = chapterId
  searchQuery.value = ''
  selectedId.value = null
  chapterGraphBackStack.value = []
  selectedNodeBackStack.value = []
}

function focusChapter(id: number | string | null) {
  const chapterId = id === null ? '' : String(id)
  const chapter = nodes.value.find((node) => String(node.id) === chapterId)
  if (chapterId && String(chapter?.category ?? '').toUpperCase() !== 'CHAPTER') return
  if (chapterId !== focusedChapterId.value || selectedId.value !== null) {
    panoramaViewBackStack.value.push(capturePanoramaView())
  }
  applyPanoramaChapterFocus(chapterId)
}

function goBackPanoramaView() {
  const previousView = panoramaViewBackStack.value.pop()
  if (previousView) restorePanoramaView(previousView)
}

function returnToPanoramaOverview() {
  panoramaViewBackStack.value = []
  applyPanoramaChapterFocus(null)
}

function isTreeChapterExpanded(id: number | string): boolean {
  return expandedTreeChapterIds.value.has(String(id))
}

function toggleTreeChapter(id: number | string) {
  const chapterId = String(id)
  const hierarchy = treeHierarchy.value
  const node = hierarchy ? findTreeChapter(hierarchy.root, chapterId) : null
  if (!node?.children?.length) {
    toast('该章节暂无已挂接知识点，请先补齐章节归属数据', 'info')
    return
  }
  const dataIndex = treeNodeIndex.value.dataIndexById.get(chapterId)
  if (dataIndex === undefined) return
  chartInstance?.dispatchAction?.({
    type: 'treeExpandAndCollapse',
    dataIndex,
  })
}

function collapseAllTreeChapters() {
  const expandedIds = new Set<string>()
  const option = buildTreeOption(
    treeHierarchy.value,
    expandedIds,
    isGraphFullscreen.value,
    studyColorFor,
  )
  if (!chartInstance || !option) return

  // 连续派发多个 treeExpandAndCollapse 会基于不断变化的树状态互相覆盖。
  // 一次重绘为“根展开、所有章节收起”的确定状态，再同步目录与计数。
  chartInstance.setOption(option, { notMerge: true })
  currentTreeExpandedIds.clear()
  expandedTreeChapterIds.value = new Set()
}

function expandAllTreeChapters() {
  const expandedIds = new Set(expandableTreeChapterIds.value)
  const option = buildTreeOption(
    treeHierarchy.value,
    expandedIds,
    isGraphFullscreen.value,
    studyColorFor,
  )
  if (!chartInstance || !option) return

  chartInstance.setOption(option, { notMerge: true })
  currentTreeExpandedIds.clear()
  for (const id of expandedIds) currentTreeExpandedIds.add(id)
  expandedTreeChapterIds.value = new Set(expandedIds)
}

function onChapterIndexClick(id: number | string) {
  if (activeView.value === 'tree') {
    toggleTreeChapter(id)
    return
  }
  if (activeView.value === 'chapter') {
    navigateChapterGraph(id)
    return
  }
  focusChapter(id)
}

function onChapterGraphSelect(value: string) {
  if (value) navigateChapterGraph(value)
}

function openChapterGraph() {
  if (activeView.value === 'chapter') return
  chapterGraphEntryView.value =
    activeView.value === 'tree' || activeView.value === 'relations' ? activeView.value : 'panorama'
  chapterGraphBackStack.value = []
  selectedNodeBackStack.value = []
  activeView.value = 'chapter'
}

function navigateChapterGraph(id: number | string) {
  const chapterId = String(id)
  if (!chapterOptions.value.some((option) => String(option.id) === chapterId)) return
  if (chapterId === selectedChapterId.value) return
  if (selectedChapterId.value) chapterGraphBackStack.value.push(selectedChapterId.value)
  selectedChapterId.value = chapterId
  selectedId.value = null
  selectedNodeBackStack.value = []
}

function goBackSelectedNode() {
  const previous = selectedNodeBackStack.value.pop()
  selectedId.value = previous ?? null
}

function goBackChapterGraph() {
  if (selectedNodeBackStack.value.length) {
    goBackSelectedNode()
    return
  }
  const previousChapterId = chapterGraphBackStack.value.pop()
  if (previousChapterId) {
    selectedChapterId.value = previousChapterId
    selectedId.value = null
    return
  }
  selectedId.value = null
  activeView.value = chapterGraphEntryView.value
}

function onFocusChapterChange(value: string) {
  if (value) focusChapter(value)
  else returnToPanoramaOverview()
}

function resetGraphScope() {
  displayLevel.value = 'core'
  relationsDisplayLevel.value = 'all'
  relationsCoreLimit.value = DEFAULT_RELATIONS_CORE_LIMIT
  relationFilter.value = 'all'
  searchQuery.value = ''
  focusedChapterId.value = ''
  panoramaViewBackStack.value = []
  selectedId.value = null
  chapterGraphBackStack.value = []
  selectedNodeBackStack.value = []
}

function select(id: number | string | null) {
  if (id === null) {
    selectedId.value = null
    selectedNodeBackStack.value = []
    return
  }
  if (
    activeView.value === 'panorama' &&
    (selectedId.value === null || String(selectedId.value) !== String(id))
  ) {
    panoramaViewBackStack.value.push(capturePanoramaView())
    selectedId.value = id
    selectedNodeBackStack.value = []
    return
  }
  if (
    activeView.value === 'chapter' &&
    (selectedId.value === null || String(selectedId.value) !== String(id))
  ) {
    const history = selectedNodeBackStack.value
    if (!history.length || String(history.at(-1)) !== String(selectedId.value)) {
      history.push(selectedId.value)
    }
  }
  selectedId.value = id
}

const mastery = ref<{
  score: number | null
  level?: string
  answered?: boolean
  answeredQuestions?: number
  totalQuestions?: number
  note?: string
  weakPrerequisites?: Array<{ id?: number; name?: string; score?: number | null }>
} | null>(null)
const masteryLoading = ref(false)
const masteryError = ref('')
const masteryHint = computed(() => {
  if (masteryLoading.value) return '正在读取掌握度…'
  if (masteryError.value) return masteryError.value
  if (!mastery.value) return '选择知识点后按当前登录学生读取'
  if (!mastery.value.answered || mastery.value.score === null) {
    return mastery.value.note || '该知识点暂无作答记录'
  }
  const total = mastery.value.totalQuestions ?? 0
  const answered = mastery.value.answeredQuestions ?? 0
  return total > 0 ? `基于 ${answered}/${total} 道关联题` : '基于真实作答记录'
})
const masteryText = computed(() => {
  if (masteryLoading.value) return '读取中…'
  if (masteryError.value) return '—'
  if (!mastery.value || !mastery.value.answered || mastery.value.score === null) return '未评估'
  return `${Math.round(mastery.value.score)} 分${mastery.value.level ? ' · ' + mastery.value.level : ''}`
})
const weakPrerequisitesText = computed(() =>
  (mastery.value?.weakPrerequisites ?? [])
    .map((item) => item.name || '')
    .filter(Boolean)
    .join('、'),
)

interface PrerequisiteGuardItem {
  id?: number
  name?: string
  score?: number | null
  level?: string
  status?: 'MASTERED' | 'WEAK' | 'UNASSESSED'
}
const prerequisiteGuard = ref<{
  mode?: 'OFF' | 'WARN' | 'LOCK'
  blocked?: boolean
  message?: string
  items?: PrerequisiteGuardItem[]
} | null>(null)
const prerequisiteGuardLoading = ref(false)
const prerequisiteWarningItems = computed(() =>
  (prerequisiteGuard.value?.items ?? []).filter((item) => item.status !== 'MASTERED'),
)
const prerequisiteBlocked = computed(
  () => prerequisiteGuard.value?.blocked === true && prerequisiteWarningItems.value.length > 0,
)
const prerequisiteWarningText = computed(() =>
  prerequisiteWarningItems.value
    .map(
      (item) =>
        `${item.name || '未命名知识点'}${item.status === 'UNASSESSED' ? '（未评估）' : '（未掌握）'}`,
    )
    .join('、'),
)

async function loadPrerequisiteGuard(pointId: number) {
  const userId = auth.userId
  if (!userId) return
  prerequisiteGuardLoading.value = true
  try {
    const raw = unwrap(await knowledgeApi.getPrerequisiteGuard(pointId, userId)) as {
      mode?: 'OFF' | 'WARN' | 'LOCK'
      blocked?: boolean
      message?: string
      items?: PrerequisiteGuardItem[]
    } | null
    if (selectedId.value !== null && String(selectedId.value) === String(pointId)) {
      prerequisiteGuard.value = raw
    }
  } catch (error) {
    logger.error('加载先修约束失败', error)
  } finally {
    prerequisiteGuardLoading.value = false
  }
}

async function loadMastery(pointId: number) {
  const userId = auth.userId
  if (!userId) return
  masteryLoading.value = true
  masteryError.value = ''
  try {
    const raw = unwrap(unwrap(await knowledgeApi.getMastery(pointId, userId))) as
      | number
      | {
          score?: number | null
          masteryScore?: number | null
          level?: string
          answered?: boolean
          answeredQuestions?: number
          totalQuestions?: number
          note?: string
          weakPrerequisites?: Array<{ id?: number; name?: string; score?: number | null }>
        }
      | null
    if (typeof raw === 'number') {
      // 兼容旧版后端：裸数值代表有证据的百分比，而不是“暂无数据”。
      mastery.value = { score: raw, answered: true }
      return
    }
    const score = raw?.score ?? raw?.masteryScore ?? null
    mastery.value = {
      score: typeof score === 'number' ? score : null,
      level: raw?.level,
      answered: raw?.answered ?? typeof score === 'number',
      answeredQuestions: raw?.answeredQuestions ?? 0,
      totalQuestions: raw?.totalQuestions ?? 0,
      note: raw?.note,
      weakPrerequisites: Array.isArray(raw?.weakPrerequisites) ? raw.weakPrerequisites : [],
    }
  } catch (e) {
    masteryError.value = e instanceof Error ? e.message : '掌握度读取失败'
  } finally {
    masteryLoading.value = false
  }
}

async function loadOverview() {
  if (!props.courseId) return
  overviewLoading.value = true
  overviewError.value = ''
  try {
    const body = (unwrap(unwrap(await knowledgeApi.getKnowledgeOverview(props.courseId))) ||
      {}) as Record<string, unknown>
    overview.totalPoints = numberOrNull(body.totalPoints)
    overview.totalRelations = numberOrNull(body.totalRelations)
    overview.corePoints = numberOrNull(body.corePoints)
    overview.coverageRate = numberOrNull(body.coverageRate)
  } catch (error) {
    logger.error('加载知识概览失败', error)
    overviewError.value = '知识概览加载失败，请检查网络后重试'
  } finally {
    overviewLoading.value = false
  }
}

function numberOrNull(value: unknown): number | null {
  const number = Number(value)
  return value === null || value === undefined || !Number.isFinite(number) ? null : number
}

async function loadStudyOverview(studentId?: number | string | null) {
  if (!props.courseId) return
  studyLoading.value = true
  studyError.value = ''
  try {
    const targetId = isStudent.value ? null : (studentId ?? studyStudentId.value ?? null)
    const body = (unwrap(await knowledgeApi.getStudyOverview(props.courseId, targetId)) ||
      null) as StudyOverview | null
    studyOverview.value = body
    if (body?.scope === 'class') {
      studyClassStudents.value = body.students ?? []
      if (!isStudent.value) studyStudentId.value = ''
    }
    if (body?.scope === 'student' && body.studentId !== undefined && body.studentId !== null) {
      studyStudentId.value = String(body.studentId)
    }
  } catch (error) {
    logger.error('加载图谱学情失败', error)
    studyOverview.value = null
    studyError.value = '图谱学情加载失败，请检查网络后重试'
  } finally {
    studyLoading.value = false
  }
}

function onStudyStudentChange() {
  void loadStudyOverview(studyStudentId.value || null)
}

function focusStudyStudent(studentId: number | string | null) {
  studyStudentId.value = studentId === null ? '' : String(studentId)
  void loadStudyOverview(studyStudentId.value || null)
}

function onStudyMetricChange(metric: StudyMetric) {
  studyMetric.value = metric
}

async function loadLearningMap() {
  if (!props.courseId) return
  try {
    learningMap.value = (unwrap(await knowledgeApi.getLearningMap(props.courseId)) ||
      null) as LearningMap | null
  } catch (error) {
    logger.error('加载课程学习地图失败', error)
    learningMap.value = null
  }
}

/** 从章节页带 ?chapter=<知识点章节 id> 进入时，直接落到该章节图谱。 */
function applyChapterQuery() {
  const raw = String(route.query.chapter ?? '')
  if (!raw) return
  const target = nodes.value.find(
    (node) => String(node.id) === raw && String(node.category ?? '').toUpperCase() === 'CHAPTER',
  )
  if (!target) return
  activeView.value = 'chapter'
  selectedChapterId.value = raw
  focusedChapterId.value = raw
  selectedId.value = null
}

function openResource(resource: LearningResource) {
  previewRow.value = { id: resource.id, fileName: resource.fileName, fileType: resource.fileType }
  previewOpen.value = true
}

async function loadPointResources(id: number | string) {
  pointResourcesLoading.value = true
  try {
    const rows = unwrap(await knowledgeApi.getPointResources(id)) as LearningResource[]
    if (selectedId.value === null || String(selectedId.value) !== String(id)) return
    pointResources.value = Array.isArray(rows) ? rows : []
  } catch (error) {
    logger.error('知识点资料加载失败', error)
  } finally {
    pointResourcesLoading.value = false
  }
}

function isPointResourceBound(resource: LearningResource): boolean {
  return pointResources.value.some((item) => String(item.id) === String(resource.id))
}

/** 可挂接的候选资料 = 本课程资料库全集；勾选后一次性绑定/解绑。 */
const pointResourceCandidates = computed<LearningResource[]>(
  () => learningMap.value?.resources ?? [],
)
const pickedResourceIds = ref<string[]>([])
const pickedBoundResourceIds = computed(() =>
  pointResourceCandidates.value
    .filter((resource) => pickedResourceIds.value.includes(String(resource.id)))
    .filter((resource) => isPointResourceBound(resource))
    .map((resource) => String(resource.id)),
)
const pickedUnboundResourceIds = computed(() =>
  pointResourceCandidates.value
    .filter((resource) => pickedResourceIds.value.includes(String(resource.id)))
    .filter((resource) => !isPointResourceBound(resource))
    .map((resource) => String(resource.id)),
)
const allPointResourcesPicked = computed(
  () =>
    pointResourceCandidates.value.length > 0 &&
    pointResourceCandidates.value.every((resource) =>
      pickedResourceIds.value.includes(String(resource.id)),
    ),
)

function toggleAllPointResources() {
  pickedResourceIds.value = allPointResourcesPicked.value
    ? []
    : pointResourceCandidates.value.map((resource) => String(resource.id))
}

async function bindPickedResources() {
  if (selectedId.value === null || pointResourcesLoading.value) return
  const ids = pickedUnboundResourceIds.value
  if (!ids.length) return
  try {
    const result = unwrap(await knowledgeApi.bindPointResources(selectedId.value, ids)) as {
      bound?: number
      skipped?: number
    } | null
    await loadPointResources(selectedId.value)
    pickedResourceIds.value = []
    toast(`已挂接 ${result?.bound ?? ids.length} 项资料`, 'ok')
  } catch (error) {
    logger.error('知识点资料批量挂接失败', error)
    toast(error instanceof Error ? error.message : '点级资料挂接失败', 'danger')
  }
}

async function unbindPickedResources() {
  if (selectedId.value === null || pointResourcesLoading.value) return
  const ids = pickedBoundResourceIds.value
  if (!ids.length) return
  try {
    const removed = unwrap(await knowledgeApi.unbindPointResources(selectedId.value, ids)) as number
    await loadPointResources(selectedId.value)
    pickedResourceIds.value = []
    const missed = ids.length - (typeof removed === 'number' ? removed : 0)
    toast(
      missed > 0 ? `已解绑 ${removed} 项，${missed} 项本就没有挂接` : `已解绑 ${removed} 项资料`,
      'ok',
    )
  } catch (error) {
    logger.error('知识点资料批量解绑失败', error)
    toast(error instanceof Error ? error.message : '点级资料解绑失败', 'danger')
  }
}

function goCourseTab(tab: 'chapters' | 'tasks' | 'exams' | 'practice' | 'bank') {
  const pointId = selectedNode.value?.id
  router.push({
    path: `/${isStudent.value ? 'student' : 'teacher'}/courses/${props.courseId}/${tab}`,
    query: pointId == null ? {} : { point: String(pointId) },
  })
}

/** 薄弱点清单直接进入该点练习，不要求先在图里选中节点。 */
function practicePoint(pointId: number | string) {
  router.push({
    path: `/${isStudent.value ? 'student' : 'teacher'}/courses/${props.courseId}/practice`,
    query: { point: String(pointId) },
  })
}

/** “看资料”直接打开本知识点匹配章节的资源区，仍保留 point 以便切回练习/AI。 */
function goResources() {
  const pointId = selectedNode.value?.id
  router.push({
    path: `/${isStudent.value ? 'student' : 'teacher'}/courses/${props.courseId}/chapters`,
    query: pointId == null ? {} : { point: String(pointId) },
    hash: '#reader-resources',
  })
}

/** 图谱节点 → AI：带上知识点上下文，回答可结合先修/后继与本章资料。 */
function goAskAi() {
  const node = selectedNode.value
  if (!node) return
  const name = String(node.name || `知识点 #${node.id}`)
  router.push(
    aiTutorLocation(isStudent.value ? 'student' : 'teacher', props.courseId, {
      knowledgePointId: node.id,
      ask: `请讲解「${name}」的核心概念，并结合先修知识给出一个例子。`,
    }),
  )
}

async function loadGraph() {
  if (!props.courseId) return
  graphLoading.value = true
  graphError.value = ''
  try {
    const body = (unwrap(await knowledgeApi.getRelationGraphData(props.courseId)) || {}) as {
      nodes?: KgNode[]
      links?: KgLink[]
    }
    nodes.value = Array.isArray(body.nodes) ? body.nodes : []
    links.value = Array.isArray(body.links) ? body.links : []
    if (
      selectedId.value &&
      !nodes.value.some((node) => String(node.id) === String(selectedId.value))
    ) {
      selectedId.value = null
    }
    if (
      focusedChapterId.value &&
      !nodes.value.some(
        (node) =>
          String(node.id) === focusedChapterId.value &&
          String(node.category ?? '').toUpperCase() === 'CHAPTER',
      )
    ) {
      focusedChapterId.value = ''
      panoramaViewBackStack.value = []
    }
    if (String(route.query.chapter ?? '')) applyChapterQuery()
  } catch (error) {
    logger.error('加载图谱数据失败', error)
    nodes.value = []
    links.value = []
    graphError.value = '图谱数据加载失败，请检查网络后重试'
  } finally {
    graphLoading.value = false
  }
}

async function onExtractionApplied(result: Record<string, unknown>) {
  const createdNodes = Number(result.createdNodes ?? 0)
  const createdRelations = Number(result.createdRelations ?? 0)
  toast(`建图已入库：新增 ${createdNodes} 点 / ${createdRelations} 关系`)
  await Promise.all([loadGraph(), loadOverview(), loadLearningMap()])
}

async function planPath() {
  if (!pathSource.value || !pathTarget.value) return
  planning.value = true
  pathError.value = ''
  pathResult.value = null
  try {
    const body = (unwrap(
      unwrap(
        await knowledgeApi.planLearningPath(pathSource.value, pathTarget.value, maxHops.value),
      ),
    ) || {}) as PathResult
    pathResult.value = body
  } catch (error) {
    // 后端在「两点之间没有可达路径」时返回 **404 + note**（见 KnowledgeController）。
    // 这是业务结论，不是故障：照"规划失败"提示会让学生以为系统坏了、并去重试一条不存在的路。
    const status = (error as { response?: { status?: number; data?: { message?: string } } })
      ?.response
    if (status?.status === 404) {
      pathResult.value = {
        found: false,
        hops: 0,
        path: [],
        mode: 'UNAVAILABLE',
        note: status.data?.message || '',
      }
      return
    }
    logger.error('路径规划失败', error)
    pathError.value = '路径规划失败，请稍后重试'
  } finally {
    planning.value = false
  }
}

async function syncEngine() {
  syncing.value = true
  syncError.value = ''
  syncMode.value = ''
  syncNote.value = ''
  try {
    const body = (unwrap(unwrap(await knowledgeApi.ingestKnowledgeGraph(props.courseId))) ||
      {}) as {
      mode?: string
      note?: string
    }
    syncMode.value = body.mode || ''
    syncNote.value =
      body.note || (body.mode === 'ENGINE' ? '已同步至图谱引擎' : '已在消费侧确认数据')
    toast('引擎同步完成', 'ok')
  } catch (error) {
    logger.error('图谱引擎同步失败', error)
    syncError.value = '图谱引擎同步失败，请检查网络后重试'
  } finally {
    syncing.value = false
  }
}

async function verifyConsistency() {
  verifying.value = true
  verifyError.value = ''
  consistency.value = null
  try {
    const [dbResp, engineResp, lifecycleResp] = await Promise.all([
      knowledgeApi.getRelationGraphData(props.courseId),
      knowledgeApi.getKnowledgeSubGraph(props.courseId, 12),
      ragApi.ragCourseLifecycle(props.courseId),
    ])
    const db = (unwrap(dbResp) || {}) as { nodes?: unknown[]; links?: unknown[] }
    const engine = (unwrap(unwrap(engineResp)) || {}) as {
      mode?: string
      nodes?: unknown[]
      edges?: unknown[]
    }
    const lifecycle = (unwrap(lifecycleResp) || {}) as {
      mode?: string
      totalCandidates?: number
      indexedManaged?: number
      stale?: unknown[]
      missing?: unknown[]
    }
    consistency.value = evaluateCourseGraphConsistency({
      dbNodes: Array.isArray(db.nodes) ? db.nodes.length : 0,
      dbEdges: Array.isArray(db.links) ? db.links.length : 0,
      engineMode: String(engine.mode ?? '').toUpperCase(),
      engineNodes: Array.isArray(engine.nodes) ? engine.nodes.length : 0,
      engineEdges: Array.isArray(engine.edges) ? engine.edges.length : 0,
      lifecycleMode: String(lifecycle.mode ?? '').toUpperCase(),
      totalCandidates: Number(lifecycle.totalCandidates ?? 0),
      indexedManaged: Number(lifecycle.indexedManaged ?? 0),
      staleCount: Array.isArray(lifecycle.stale) ? lifecycle.stale.length : 0,
      missingCount: Array.isArray(lifecycle.missing) ? lifecycle.missing.length : 0,
    })
    toast(
      consistency.value.ok ? '图谱与语料一致' : '图谱与语料存在差异',
      consistency.value.ok ? 'ok' : 'warn',
    )
  } catch (error) {
    logger.error('图谱一致性校验失败', error)
    verifyError.value = '一致性校验失败，请检查网络后重试'
  } finally {
    verifying.value = false
  }
}

async function loadSubGraph() {
  subLoading.value = true
  subError.value = ''
  try {
    const body = (unwrap(unwrap(await knowledgeApi.getKnowledgeSubGraph(props.courseId, 3))) ||
      {}) as {
      mode?: string
      note?: string
      nodes?: SubGraph['nodes']
      edges?: SubGraph['edges']
    }
    subMode.value = body.mode || ''
    subNote.value = body.note || ''
    subGraph.value = {
      nodes: Array.isArray(body.nodes) ? body.nodes : [],
      edges: Array.isArray(body.edges) ? body.edges : [],
    }
  } catch (error) {
    logger.error('引擎子图加载失败', error)
    subGraph.value = null
    subError.value = '引擎子图加载失败，请检查网络后重试'
  }
}

function loadAll() {
  resetPanoramaViewport()
  pathResult.value = null
  pathError.value = ''
  pathSource.value = 0
  pathTarget.value = 0
  selectedId.value = null
  displayLevel.value = 'core'
  relationsDisplayLevel.value = 'all'
  relationsCoreLimit.value = DEFAULT_RELATIONS_CORE_LIMIT
  relationFilter.value = 'all'
  searchQuery.value = ''
  focusedChapterId.value = ''
  panoramaViewBackStack.value = []
  activeView.value = 'panorama'
  selectedChapterId.value = ''
  chapterGraphBackStack.value = []
  selectedNodeBackStack.value = []
  subGraph.value = null
  subMode.value = ''
  subNote.value = ''
  syncMode.value = ''
  syncNote.value = ''
  verifyError.value = ''
  consistency.value = null
  studyOverview.value = null
  studyError.value = ''
  studyMetric.value = 'mastery'
  studyStudentId.value = ''
  void loadOverview()
  void loadLearningMap()
  void loadGraph()
  if (isStudent.value) void loadStudyOverview()
}

watch(() => props.courseId, loadAll, { immediate: true })
watch(
  () => route.query.chapter,
  () => {
    if (nodes.value.length) applyChapterQuery()
  },
)
</script>

<style scoped>
.kg {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.kg-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 20px;
  align-items: start;
}
/* 2026-12-06：图谱页改成单列——导读收进浮动抽屉，整幅宽度留给图谱。 */
.kg-graph-layout {
  position: relative;
  grid-template-columns: minmax(0, 1fr);
}
.kg-graph-card {
  min-width: 0;
}
.kg-graph-card:fullscreen {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100vw;
  height: 100vh;
  max-height: none;
  padding: 18px;
  overflow: auto;
  border-radius: var(--r-none);
  background: var(--surface);
}
.kg-graph-card:fullscreen .card-head,
.kg-graph-card:fullscreen .kg-controls,
.kg-graph-card:fullscreen .kg-scope-row,
.kg-graph-card:fullscreen .kg-chapter-picker,
.kg-graph-card:fullscreen .card-foot {
  flex: none;
}
.kg-graph-card:fullscreen .kg-view-switch {
  flex-wrap: wrap;
  justify-content: flex-end;
}
.kg-graph-card:fullscreen .kg-side-toggle {
  display: none;
}
.kg-graph-card:fullscreen .kg-svg,
.kg-graph-card:fullscreen .kg-echarts {
  flex: 1 1 0;
  min-height: 0;
  height: auto;
}
.kg-graph-card:fullscreen .kg-panorama-stage {
  flex: 1 1 0;
  min-height: 0;
  display: flex;
}
.kg-graph-card:fullscreen .kg-panorama-stage .kg-svg {
  width: 100%;
  height: 100%;
  min-height: 0;
}
.kg-graph-card.is-tree-fullscreen {
  gap: 8px;
  overflow: hidden;
}
.kg-graph-card.is-tree-fullscreen .kg-controls,
.kg-graph-card.is-tree-fullscreen .kg-scope-row {
  display: none;
}
.kg-graph-card.is-tree-fullscreen .kg-echarts.is-tree {
  flex: 1 1 0;
  min-height: 0;
  height: auto;
}
.kg-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 10px 14px;
  padding: 10px 0 12px;
  margin-bottom: 4px;
  border-top: 1px solid var(--line);
  border-bottom: 1px solid var(--line);
}
.kg-control-group,
.kg-control-field,
.kg-search-field {
  display: flex;
  align-items: center;
  gap: 7px;
}
.kg-control-label {
  flex: none;
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-3);
}
.kg-segmented {
  display: inline-flex;
  padding: 2px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
}
.kg-segmented .btn {
  min-height: 28px;
  padding: 3px 10px;
  border: 0;
  border-radius: max(0px, calc(var(--r-ctl) - 2px));
  background: transparent;
  font-size: 12px;
}
.kg-segmented .btn.is-active,
.kg-view-switch .btn.is-active {
  background: var(--accent-soft);
  color: var(--accent);
}
/* 2026-12-06：卡片头右侧分三段——视图分段控件 / 当前视图的批量动作 / 工具，
   中间用竖线隔开，避免八个按钮挤成一排。 */
.kg-head-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px 10px;
}
.kg-head-divider {
  width: 1px;
  height: 18px;
  background: var(--line);
}
.kg-tree-actions,
.kg-head-tools {
  display: flex;
  align-items: center;
  gap: 6px;
}
.kg-tree-actions .text-btn[disabled] {
  opacity: 0.45;
  cursor: not-allowed;
}
.kg-head-tools .btn {
  min-height: 30px;
  padding: 4px 10px;
  font-size: 12px;
}
.kg-select,
.kg-search-input {
  min-height: 32px;
  padding: 5px 9px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  font-size: 12px;
}
.kg-select {
  min-width: 132px;
}
/* 2026-12-06：章节下拉的选项文案很长，不封顶会把「查找」挤到第二行。 */
.kg-control-field .kg-select {
  max-width: 210px;
}
.kg-search {
  position: relative;
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: min(100%, 240px);
  margin-left: auto;
}
.kg-search-input {
  width: 190px;
}
.kg-search-input::placeholder {
  color: var(--ink-3);
}
.kg-search-clear {
  padding: 4px;
  font-size: 12px;
}
.kg-search-results {
  position: absolute;
  z-index: 12;
  top: calc(100% + 5px);
  right: 0;
  left: 38px;
  max-height: 260px;
  overflow: auto;
  margin: 0;
  padding: 4px;
  list-style: none;
  border: 1px solid var(--line-strong);
  border-radius: var(--r-ctl);
  background: var(--surface);
  box-shadow: var(--sh-pop);
}
.kg-search-results button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 7px 8px;
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}
.kg-search-results button:hover {
  background: var(--surface-2);
}
.kg-search-results small,
.kg-search-empty {
  color: var(--ink-3);
  font-size: 12px;
}
.kg-search-empty {
  padding: 8px;
}
.kg-reset {
  min-height: 32px;
}
.kg-scope-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 34px;
  margin-bottom: 8px;
  color: var(--ink-2);
  font-size: 12px;
}
.kg-scope-row .text-btn {
  flex: none;
}
.kg-svg {
  width: 100%;
  height: auto;
  display: block;
  cursor: grab;
  user-select: none;
}
.kg-svg.is-panning,
.kg-svg.is-panning .kg-node {
  cursor: grabbing;
}
.kg-panorama-stage {
  position: relative;
  min-width: 0;
}
.kg-zoom-controls {
  position: absolute;
  right: 12px;
  bottom: 12px;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: color-mix(in srgb, var(--surface) 92%, transparent);
  box-shadow: 0 4px 16px rgb(15 23 42 / 10%);
  backdrop-filter: blur(8px);
}
.kg-zoom-btn,
.kg-zoom-reset {
  height: 28px;
  border: 0;
  border-radius: calc(var(--r-ctl) - 2px);
  background: transparent;
  color: var(--ink-2);
  cursor: pointer;
}
.kg-zoom-btn {
  width: 28px;
  font-size: 18px;
  line-height: 1;
}
.kg-zoom-reset {
  min-width: 48px;
  padding: 0 8px;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.kg-zoom-btn:hover:not(:disabled),
.kg-zoom-reset:hover:not(:disabled) {
  background: var(--surface-2);
  color: var(--ink);
}
.kg-zoom-btn:disabled,
.kg-zoom-reset:disabled {
  opacity: 0.45;
  cursor: default;
}
.kg-zoom-hint {
  padding: 0 7px 0 4px;
  color: var(--ink-3);
  font-size: 10px;
  white-space: nowrap;
}
.kg-echarts {
  width: 100%;
  /* 2026-12-06：导读让出宽度后，图谱按视口增高，避免底部贴着抽屉被切断。 */
  height: clamp(560px, 66vh, 840px);
}
.kg-echarts.is-tree {
  height: clamp(680px, 76vh, 820px);
}
.kg-echarts.is-loading {
  opacity: 0.5;
}
.kg-chapter-picker {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
  font-size: 13px;
  color: var(--ink-2);
}

.kg-detail-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.kg-chapter-select {
  min-width: 320px;
  padding: 6px 10px;
  border: 1px solid var(--line);
  border-radius: var(--r-ctl);
  background: var(--surface-2);
  color: var(--ink);
}
.kg-svg line {
  stroke: var(--line-strong, var(--line));
  stroke-width: 1.3;
  transition:
    stroke-opacity 0.2s,
    stroke 0.2s,
    stroke-width 0.18s;
}
.kg-svg line.is-related {
  stroke-dasharray: 5 4;
  stroke: var(--ink-3);
}
.kg-svg line.is-prerequisite {
  stroke: #168b9c;
  stroke-width: 2.1;
  stroke-dasharray: 10 4 2 4;
  stroke-linecap: round;
}
.kg-prerequisite-arrow-head {
  fill: #168b9c;
}
.kg-svg line.is-dim {
  stroke-opacity: 0.08;
}
.kg-node {
  cursor: pointer;
  transition: opacity 0.18s ease;
}
.kg-node circle {
  fill: var(--surface-3);
  stroke: var(--accent);
  stroke-width: 1.4;
  transform-box: fill-box;
  transform-origin: center;
  transition:
    stroke-width 0.15s,
    fill 0.15s,
    transform 0.18s ease,
    filter 0.18s ease;
}
/* 分层径向：章节骨架（橙）/教材抽取实体（蓝）/技能（绿） */
.kg-node--chapter circle {
  fill: #f5b041;
  stroke: #b95c00;
}
.kg-node--chapter text {
  font-size: 12px;
  font-weight: 600;
  fill: #8a4a00;
}
.kg-node--concept circle {
  stroke: var(--accent);
}
.kg-node--concept text {
  font-size: 9.5px;
  fill: var(--ink-3);
}
.kg-node--skill circle {
  fill: var(--ok-soft);
  stroke: var(--ok);
}
.kg-node--skill text {
  font-size: 10px;
  fill: var(--ok);
}
/* 学情着色：放在节点类型之后，确保同一节点不再被类型色覆盖。 */
.kg-node.is-study-excellent circle {
  fill: #2f9e76;
  stroke: #1c6d52;
}
.kg-node.is-study-good circle {
  fill: #3b9ab8;
  stroke: #226e83;
}
.kg-node.is-study-pass circle {
  fill: #d9a441;
  stroke: #9c6d1d;
}
.kg-node.is-study-weak circle {
  fill: #cf5b4a;
  stroke: #8f3024;
}
.kg-node.is-study-unknown circle {
  fill: #c9d1d9;
  stroke: #9aa4ae;
}
.kg-study-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  margin-top: 8px;
  color: var(--ink-3);
  font-size: 12px;
}
.kg-study-summary {
  color: var(--ink-2);
}
.kg-study-legend {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
}
.kg-study-legend span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.kg-study-legend i {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: var(--r-pill);
}
.kg-study-error {
  color: var(--danger, #b42318);
}
.kg-study-loading {
  color: var(--ink-3);
}
.kg-study-weak {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  font-size: 12px;
}
.kg-study-weak-label {
  color: var(--ink-3);
}
.kg-study-weak-chip {
  border: 1px solid var(--line-soft, #e3e7eb);
  border-radius: var(--r-pill);
  background: transparent;
  color: var(--ink-2);
  padding: 2px 9px;
  font-size: 12px;
  cursor: pointer;
}
.kg-study-weak-chip:hover {
  border-color: var(--accent, #106f63);
}
.kg-study-weak-chip.is-active {
  border-color: var(--accent, #106f63);
  color: var(--accent, #106f63);
}
.kg-study-weak-chip b {
  margin-left: 3px;
  font-weight: 600;
}
/* 章节骨架边（包含章节）：暖黄色框架线；先修关系：青色长点划线并带方向箭头。 */
.kg-svg line.is-chapter-frame {
  stroke: #e6b973;
  stroke-width: 1.6;
  pointer-events: none;
}
/* 路径高亮放在关系样式之后，确保命中的边不会被章节或先修样式覆盖。 */
.kg-svg line.is-path {
  stroke: var(--accent);
  stroke-width: 2.6;
  stroke-dasharray: none;
  stroke-opacity: 1;
}
.kg-svg line.is-hover-link {
  stroke-width: 3;
  stroke-opacity: 1;
  filter: drop-shadow(0 0 2px color-mix(in srgb, currentColor 45%, transparent));
}
.kg-svg line.kg-label-leader {
  stroke: #d9a24d;
  stroke-width: 0.8;
  stroke-dasharray: 2 3;
  stroke-opacity: 0.65;
  pointer-events: none;
}
/* 路径高亮放在关系样式之后，确保命中的边不会被章节或先修样式覆盖。 */
.kg-svg line.is-path {
  stroke: var(--accent);
  stroke-width: 2.6;
  stroke-dasharray: none;
  stroke-opacity: 1;
}
.kg-svg line.is-hover-link {
  stroke-width: 3;
  stroke-opacity: 1;
  filter: drop-shadow(0 0 2px color-mix(in srgb, currentColor 45%, transparent));
}
.kg-svg line.kg-label-leader {
  stroke: #d9a24d;
  stroke-width: 0.8;
  stroke-dasharray: 2 3;
  stroke-opacity: 0.65;
  pointer-events: none;
}
.kg-dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: var(--r-circle, 50%);
  margin-right: 6px;
  vertical-align: middle;
}
.kg-dot--chapter {
  background: #f5b041;
  border: 1px solid #b95c00;
}
.kg-dot--concept {
  background: var(--surface-3);
  border: 1.4px solid var(--accent);
}
.kg-dot--skill {
  background: var(--ok-soft);
  border: 1.4px solid var(--ok);
}
.kg-node text {
  font-size: 12px;
  fill: var(--ink-2);
  paint-order: stroke;
  stroke: var(--surface);
  stroke-width: 3px;
  stroke-linejoin: round;
  pointer-events: auto;
  cursor: pointer;
  transition:
    fill 0.18s ease,
    opacity 0.18s ease;
}
.kg-node.is-selected circle {
  fill: var(--accent-soft);
  stroke-width: 2.6;
}
.kg-node.is-selected text {
  fill: var(--accent);
  font-weight: 600;
}
.kg-node.is-path circle {
  fill: var(--accent);
  stroke: var(--accent-strong);
  stroke-width: 2.6;
}
.kg-node.is-path text {
  fill: var(--accent-ink);
  font-weight: 600;
}
.kg-node.is-dim {
  opacity: 0.35;
}
.kg-node.is-hovered circle {
  transform: scale(1.25);
  stroke-width: 2.8;
  filter: drop-shadow(0 0 5px color-mix(in srgb, var(--accent) 55%, transparent));
}
.kg-node.is-hovered text {
  fill: var(--accent);
  font-weight: 600;
}
.kg-node.is-neighbor circle {
  stroke-width: 2.2;
  filter: drop-shadow(0 0 2px color-mix(in srgb, var(--accent) 30%, transparent));
}
.kg-node.is-neighbor text {
  fill: var(--ink);
}
.kg-node.is-hover-dim {
  opacity: 0.12;
}

/* ---- 右侧：详情 / 导读 ---- */
.kg-side {
  display: flex;
  flex-direction: column;
  gap: 12px;
  /* 2026-12-06：由版心右列改为浮在图谱右缘的抽屉——默认收起，
     把整幅宽度让给图谱；内部滚动，长目录不再被容器截断。 */
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  z-index: 6;
  width: 360px;
  max-width: 92vw;
  padding: 16px;
  overflow-y: auto;
  overscroll-behavior: contain;
  background: var(--surface);
  box-shadow: -12px 0 32px rgba(17, 24, 39, 0.12);
  opacity: 0;
  visibility: hidden;
  transform: translateX(16px);
  transition:
    opacity 0.18s ease,
    transform 0.18s ease,
    visibility 0.18s;
}
.kg-side.is-open {
  opacity: 1;
  visibility: visible;
  transform: none;
}
.kg-side-close {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 1;
  display: grid;
  width: 26px;
  height: 26px;
  padding: 0;
  place-items: center;
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink-3);
  font-size: 17px;
  line-height: 1;
  cursor: pointer;
}
.kg-side-close:hover,
.kg-side-close:focus-visible {
  background: var(--accent-soft);
  color: var(--accent);
}
.kg-side .card-head {
  padding: 0 26px 0 0;
  border-bottom: 0;
  background: transparent;
}
.kg-side-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  padding: 0 26px 2px 0;
}
.kg-side-stats div {
  min-width: 0;
  padding: 10px 11px;
  border: 1px solid var(--white-line, var(--line));
  border-radius: var(--r-ctl);
  background: var(--glass-ctl, var(--surface-2));
}
.kg-side-stats b {
  display: block;
  color: var(--ink);
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -0.02em;
  font-variant-numeric: tabular-nums;
}
.kg-side-stats b i {
  margin-left: 2px;
  color: var(--ink-3);
  font-size: 10px;
  font-style: normal;
  font-weight: 500;
}
.kg-side-stats span {
  display: block;
  margin-top: 2px;
  color: var(--ink-3);
  font-size: 10.5px;
}
.kg-detail-name {
  word-break: break-all;
}
.kg-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.kg-prereq-guard {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
  line-height: 1.6;
  border-radius: var(--r-ctl);
  padding: 9px 11px;
  border: 1px solid var(--line);
}
.kg-prereq-guard.is-warn {
  color: var(--ink-2);
  background: color-mix(in srgb, var(--warn) 8%, var(--surface));
}
.kg-prereq-guard.is-blocked {
  color: var(--ink);
  background: color-mix(in srgb, var(--danger) 8%, var(--surface));
  border-color: color-mix(in srgb, var(--danger) 30%, var(--line));
}
.kg-prereq-guard-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
}
.kg-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-2);
  background: var(--surface-2);
  border-radius: var(--r-ctl);
  padding: 10px 12px;
}
.kg-study-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 7px;
}
.kg-study-actions .btn {
  width: 100%;
  justify-content: center;
}
.kg-rel-groups {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.kg-rel-group h3 {
  margin: 0 0 4px;
  font-size: 12px;
  color: var(--ink-3);
  font-weight: 600;
}
.kg-rel-group ul {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.kg-rel-group li {
  display: flex;
}
.kg-rel-group .text-btn {
  border: 1px solid var(--line);
  border-radius: var(--r-chip);
  padding: 3px 10px;
  font-size: 12px;
  background: var(--surface);
}
.kg-rel-group .text-btn:hover {
  border-color: var(--accent);
  color: var(--accent);
}
.kg-actions {
  display: flex;
  gap: 8px;
}
.kg-learn {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}
.kg-learn-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.kg-learn-head h3 {
  margin: 0;
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 600;
}
.kg-learn-scope {
  margin: -4px 0 0;
  color: var(--ink-3);
  font-size: 11px;
  line-height: 1.6;
}
.kg-learn-group h4 {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 0 4px;
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 600;
}
.kg-learn-group h4 em {
  color: var(--ink-3);
  font-style: normal;
  font-weight: 500;
}
.kg-learn-group ul {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.kg-learn-group li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
}
.kg-learn-group li .text-btn {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: left;
}
.kg-learn-tag {
  flex: none;
  color: var(--ink-3);
  font-size: 11px;
}
.kg-learn-empty {
  margin: 0;
  color: var(--ink-3);
  font-size: 12px;
}
.kg-point-resource-manage {
  margin: 0 0 6px;
  color: var(--ink-3);
  font-size: 12px;
}
.kg-point-resource-manage summary {
  cursor: pointer;
}
.kg-point-resource-manage .text-btn {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: left;
}
.kg-point-resource-batch {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
  margin: 2px 0 6px;
}
.kg-point-resource-batch .text-btn {
  display: inline-block;
  max-width: none;
}
.kg-point-resource-batch .text-btn:disabled {
  color: var(--ink-4);
  cursor: default;
}
.kg-point-resource-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 3px 0;
  cursor: pointer;
}
.kg-point-resource-row input {
  flex: none;
  margin: 0;
  accent-color: var(--accent);
}
.kg-point-resource-row span {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink-2);
}
.kg-point-resource-row em {
  flex: none;
  color: var(--accent);
  font-size: 11px;
  font-style: normal;
}
.legend {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.legend-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--ink-2);
}
.legend-line {
  position: relative;
  width: 64px;
  height: 10px;
  flex: none;
}
.legend-line::before {
  content: '';
  position: absolute;
  top: 5px;
  right: 2px;
  left: 2px;
  border-top: 1.6px solid var(--line-strong, var(--line));
}
.legend-related::before {
  border-top-style: dashed;
  border-top-color: var(--ink-3);
}
.legend-prerequisite::before {
  border-top: 2.1px dashed #168b9c;
}
.legend-prerequisite::after {
  content: '';
  position: absolute;
  top: 2px;
  right: 1px;
  border-top: 3px solid transparent;
  border-bottom: 3px solid transparent;
  border-left: 7px solid #168b9c;
}
.legend-chapter::before {
  border-top-color: color-mix(in srgb, var(--accent) 45%, transparent);
}
.kg-chapter-index {
  padding-top: 12px;
  border-top: 1px solid var(--line);
}
.kg-chapter-index h3 {
  margin: 0 0 7px;
  font-size: 12px;
  color: var(--ink-3);
}
.kg-chapter-index ul {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.kg-chapter-index li {
  position: relative;
}
.kg-chapter-index .kg-chapter-index-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 6px 8px;
  border: 0;
  border-radius: var(--r-ctl);
  background: transparent;
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
}
.kg-chapter-index li.has-index-toggle .kg-chapter-index-main {
  padding-right: 38px;
}
.kg-chapter-index .kg-chapter-index-main:hover,
.kg-chapter-index .kg-chapter-index-main.is-active,
.kg-chapter-index .kg-chapter-index-main.is-expanded {
  background: var(--accent-soft);
  color: var(--accent);
}
.kg-chapter-index .kg-chapter-index-main.is-expanded span::before {
  content: '▾';
  display: inline-block;
  width: 14px;
  color: var(--accent);
}
.kg-chapter-index .kg-chapter-index-main[aria-expanded='false'] span::before {
  content: '▸';
  display: inline-block;
  width: 14px;
  color: var(--ink-3);
}
.kg-chapter-index .kg-chapter-index-main span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kg-chapter-index .kg-chapter-index-main small {
  flex: none;
  color: var(--ink-3);
  font-size: 11px;
}
.kg-chapter-index-toggle {
  position: absolute;
  top: 50%;
  right: 7px;
  display: inline-grid;
  width: 22px;
  height: 22px;
  padding: 0;
  place-items: center;
  transform: translateY(-50%);
  border: 1px solid var(--line);
  border-radius: var(--r-circle);
  background: var(--surface);
  color: var(--ink-3);
  font: inherit;
  font-size: 15px;
  line-height: 1;
  cursor: pointer;
}
.kg-chapter-index-toggle:hover,
.kg-chapter-index-toggle:focus-visible,
.kg-chapter-index-toggle.is-expanded {
  border-color: color-mix(in srgb, var(--accent) 55%, var(--line));
  background: var(--accent-soft);
  color: var(--accent);
}
.kg-chapter-index-toggle:focus-visible {
  outline: 2px solid color-mix(in srgb, var(--accent) 45%, transparent);
  outline-offset: 1px;
}
.nb-list,
.path-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.nb-list li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}
.nb-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nb-rel {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-3);
}
.path-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
}
.path-list b {
  display: inline-grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border-radius: var(--r-circle);
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 12px;
}
.engine-actions {
  margin-bottom: 12px;
}
.engine-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.engine-note {
  font-size: 12px;
  color: var(--ink-2);
}
@media (max-width: 1100px) {
  .kg-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 760px) {
  .kg-side {
    width: 100%;
    max-width: none;
  }
  .kg-controls {
    align-items: stretch;
  }
  .kg-control-group,
  .kg-control-field,
  .kg-search {
    flex: 1 1 100%;
  }
  .kg-segmented {
    flex: 1;
  }
  .kg-segmented .btn {
    flex: 1;
  }
  .kg-select,
  .kg-search-input {
    flex: 1;
    width: auto;
  }
  .kg-search-results {
    left: 38px;
  }
  .kg-scope-row {
    align-items: flex-start;
    flex-wrap: wrap;
  }
}
</style>
