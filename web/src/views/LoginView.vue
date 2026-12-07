<template>
  <div class="login-page" :style="bgStyle">
    <div class="login-wrap">
      <div class="login-card">
        <div class="login-title">粮储黑龙江局二三五处安全管理智慧平台</div>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="请输入用户名" autocomplete="username" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码"
              autocomplete="current-password" @keyup.enter="submit" />
          </el-form-item>
          <el-button type="primary" :loading="loading" style="width: 100%" @click="submit">
            登录
          </el-button>
        </el-form>
        <div class="text-muted" style="margin-top: 16px; text-align: center">
          首次部署请使用配置的初始管理员账号，登录后立即修改密码
        </div>
      </div>
      <!-- 进门前先亮明安全要求：内容与小程序、管理端「安全须知」同源，无需登录即可读 -->
      <SafetyPanel />
      <IcpFooter />
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { getLoginBgInfo } from '@/api'
import { useAuthStore } from '@/stores/auth'
import IcpFooter from '@/components/IcpFooter.vue'
import SafetyPanel from '@/components/SafetyPanel.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

/** 登录页背景图：后台「运维中心 → 登录页背景」上传；未配置时用 CSS 渐变 */
const bgStyle = ref<Record<string, string>>({})

async function loadLoginBg() {
  try {
    const info = await getLoginBgInfo()
    if (info.configured) {
      bgStyle.value = {
        // 叠一层半透明深色，保证白卡与文字在任意照片上都清晰
        backgroundImage:
          'linear-gradient(rgba(15, 30, 50, 0.55), rgba(15, 30, 50, 0.55)),' +
          ` url(/api/public/login-bg?v=${info.version})`,
        backgroundSize: 'cover',
        backgroundPosition: 'center'
      }
    }
  } catch {
    // 读不到就用默认渐变，不影响登录
  }
}

const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    const result = await auth.login(form.username, form.password)
    ElMessage.success(`欢迎，${result.displayName || result.username}`)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.replace(redirect)
  } finally {
    loading.value = false
  }
}

onMounted(loadLoginBg)
</script>

<style scoped>
/* 登录页改成纵向：登录卡 → 安全须知 → 备案号；窗口矮时可滚动 */
.login-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  width: 100%;
  max-width: 760px;
  max-height: 100%;
  overflow-y: auto;
  padding: 24px 16px;
  box-sizing: border-box;
}
</style>