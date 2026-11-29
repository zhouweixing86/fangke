<template>
  <div class="login-page">
    <div class="login-wrap">
      <div class="login-card">
        <div class="login-title">访客管理系统</div>
        <div class="login-sub">管理后台 · 保安工作台</div>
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
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import IcpFooter from '@/components/IcpFooter.vue'
import SafetyPanel from '@/components/SafetyPanel.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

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