<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { AxiosError } from 'axios'
import { ElMessage } from 'element-plus'
import { MagicStick, Lock, User } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import type { ApiResponse } from '@/types/auth'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()

const activeTab = ref<'login' | 'register'>('login')
const submitting = ref(false)
const guestLoading = ref(false)

const form = reactive({
  username: '',
  password: '',
  confirmPassword: ''
})

function getErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof AxiosError) {
    const resp = err.response?.data as ApiResponse<unknown> | undefined
    if (resp?.message) return resp.message
  }
  return fallback
}

function getRedirectTarget(): string {
  const redirect = route.query.redirect
  return typeof redirect === 'string' && redirect.startsWith('/') ? redirect : '/workspace'
}

async function handleSubmit() {
  const username = form.username.trim()
  const password = form.password

  if (username.length < 3 || username.length > 32) {
    ElMessage.warning('用户名长度须在 3 到 32 个字符之间')
    return
  }
  if (password.length < 6) {
    ElMessage.warning('密码长度至少为 6 个字符')
    return
  }
  if (activeTab.value === 'register' && password !== form.confirmPassword) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }

  submitting.value = true
  try {
    if (activeTab.value === 'login') {
      await authStore.login(username, password)
      ElMessage.success('登录成功')
    } else {
      await authStore.register(username, password)
      ElMessage.success('注册成功，欢迎使用 Get-It-Tutor')
    }
    await router.push(getRedirectTarget())
  } catch (err) {
    ElMessage.error(
      getErrorMessage(err, activeTab.value === 'login' ? '登录失败，请检查用户名或密码' : '注册失败')
    )
  } finally {
    submitting.value = false
  }
}

async function handleGuestExperience() {
  guestLoading.value = true
  try {
    const payload = await authStore.loginAsGuest()
    ElMessage.success(`已创建独立游客账号 ${payload.user.username}`)
    await router.push('/workspace')
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '创建游客账号失败，请稍后重试'))
  } finally {
    guestLoading.value = false
  }
}
</script>

<template>
  <div class="min-h-screen bg-slate-50 flex flex-col justify-center items-center px-4 py-10">
    <div class="w-full max-w-md">
      <!-- Brand -->
      <div class="text-center mb-8">
        <div
          class="inline-flex items-center justify-center w-12 h-12 rounded-2xl bg-blue-600 text-white font-bold text-xl shadow-sm mb-3"
        >
          GT
        </div>
        <h1 class="text-2xl font-semibold tracking-tight text-slate-900">Get-It-Tutor</h1>
        <p class="mt-1.5 text-sm text-slate-500">
          基于记忆架构的计算机自适应学习辅导系统
        </p>
      </div>

      <!-- Guest Quick Start Card -->
      <div
        class="mb-5 rounded-2xl border border-blue-200 bg-gradient-to-br from-blue-50 to-white p-5 shadow-sm"
      >
        <div class="flex items-start justify-between gap-3 mb-3">
          <div>
            <h2 class="text-sm font-semibold text-slate-900">无需注册，立即体验完整闭环</h2>
            <p class="mt-1 text-xs leading-relaxed text-slate-600">
              每次点击自动派生独立临时账号，预置 6 领域定级档案、5 个典型 CS 知识点与 3 张知识卡片，24 小时后自动清理。
            </p>
          </div>
        </div>
        <el-button
          type="primary"
          size="large"
          class="w-full !rounded-xl !font-medium"
          :loading="guestLoading"
          data-testid="guest-login-btn"
          @click="handleGuestExperience"
        >
          <el-icon class="mr-1.5"><MagicStick /></el-icon>
          一键游客体验
        </el-button>
      </div>

      <!-- Standard Login / Register Card -->
      <div class="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <div class="grid grid-cols-2 rounded-xl bg-slate-100 p-1 mb-5">
          <button
            type="button"
            class="py-2 text-sm font-medium rounded-lg transition-colors"
            :class="
              activeTab === 'login'
                ? 'bg-white text-slate-900 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            "
            @click="activeTab = 'login'"
          >
            账号登录
          </button>
          <button
            type="button"
            class="py-2 text-sm font-medium rounded-lg transition-colors"
            :class="
              activeTab === 'register'
                ? 'bg-white text-slate-900 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            "
            @click="activeTab = 'register'"
          >
            新用户注册
          </button>
        </div>

        <el-form label-position="top" @submit.prevent="handleSubmit">
          <el-form-item label="用户名">
            <el-input
              v-model="form.username"
              placeholder="3-32 位字符"
              size="large"
              :prefix-icon="User"
              autocomplete="username"
            />
          </el-form-item>

          <el-form-item label="密码">
            <el-input
              v-model="form.password"
              type="password"
              show-password
              placeholder="至少 6 位字符"
              size="large"
              :prefix-icon="Lock"
              :autocomplete="activeTab === 'login' ? 'current-password' : 'new-password'"
            />
          </el-form-item>

          <el-form-item v-if="activeTab === 'register'" label="确认密码">
            <el-input
              v-model="form.confirmPassword"
              type="password"
              show-password
              placeholder="再次输入密码"
              size="large"
              :prefix-icon="Lock"
              autocomplete="new-password"
            />
          </el-form-item>

          <el-button
            type="primary"
            plain
            native-type="submit"
            size="large"
            class="w-full mt-2 !rounded-xl"
            :loading="submitting"
          >
            {{ activeTab === 'login' ? '登录' : '注册并登录' }}
          </el-button>
        </el-form>
      </div>
    </div>
  </div>
</template>
