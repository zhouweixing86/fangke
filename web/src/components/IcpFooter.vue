<template>
  <div v-if="icp || police" class="icp-footer">
    <a v-if="icp" href="https://beian.miit.gov.cn/" target="_blank" rel="noopener noreferrer">{{ icp }}</a>
    <a v-if="police" class="police" href="https://beian.mps.gov.cn/" target="_blank" rel="noopener noreferrer">
      {{ police }}
    </a>
  </div>
</template>

<script setup lang="ts">
/**
 * 备案号页脚（ICP + 公安联网备案）。
 *
 * <p>工信部要求网站在首页底部展示 ICP 备案号并链接到 beian.miit.gov.cn；
 * 公安联网备案号同理。号码通过构建变量注入（web/.env.production），留空则整块不渲染。
 */
const icp = import.meta.env.VITE_ICP_BEIAN || ''
const police = import.meta.env.VITE_POLICE_BEIAN || ''
</script>

<style scoped>
.icp-footer {
  padding: 12px 0 16px;
  text-align: center;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.8;
}
.icp-footer a {
  color: var(--el-text-color-secondary);
  text-decoration: none;
}
.icp-footer a:hover {
  color: var(--el-color-primary);
}
.icp-footer .police {
  margin-left: 12px;
}
</style>
