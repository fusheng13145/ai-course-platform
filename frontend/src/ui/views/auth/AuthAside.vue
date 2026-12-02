<template>
  <aside class="av-brief" aria-label="课程、知识图谱与学习反馈">
    <div class="av-brief-stage">
      <div class="av-visual" aria-hidden="true">
        <svg class="av-curve" viewBox="0 0 440 620" preserveAspectRatio="none">
          <path
            d="M170 -20C200 10 225 35 250 60C285 120 315 190 350 260C380 320 330 380 295 440C260 500 245 570 235 650"
          />
        </svg>
        <span class="av-node av-node-a"><Icon name="book" /><b>课程</b></span>
        <span class="av-node av-node-b"><Icon name="graph" /><b>知识图谱</b></span>
        <span class="av-node av-node-c"><Icon name="target" /><b>学习反馈</b></span>
      </div>

      <div class="av-brief-copy">
        <h2>课程运行，<br />知识图谱与学习反馈，<br />放在同一条工作线上</h2>
        <ul class="av-points">
          <li>课程内容统一管理</li>
          <li>学习数据实时反馈</li>
          <li>教学过程协同追踪</li>
        </ul>
      </div>
    </div>
  </aside>
</template>

<script setup lang="ts">
import Icon from '../../components/Icon.vue'
</script>
