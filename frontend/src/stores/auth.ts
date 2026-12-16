import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { fetchMeApi, guestLoginApi, loginApi, registerApi } from '@/api/auth'
import { TOKEN_STORAGE_KEY, USER_STORAGE_KEY } from '@/api/http'
import type { AuthPayload, UserInfo } from '@/types/auth'

function loadStoredUser(): UserInfo | null {
  const raw = localStorage.getItem(USER_STORAGE_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw) as UserInfo
  } catch {
    localStorage.removeItem(USER_STORAGE_KEY)
    return null
  }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(localStorage.getItem(TOKEN_STORAGE_KEY))
  const user = ref<UserInfo | null>(loadStoredUser())

  const isAuthenticated = computed(() => Boolean(token.value))
  const isGuest = computed(() => Boolean(user.value?.isGuest))

  function setAuth(payload: AuthPayload) {
    token.value = payload.token
    user.value = payload.user
    localStorage.setItem(TOKEN_STORAGE_KEY, payload.token)
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(payload.user))
  }

  function clearAuth() {
    token.value = null
    user.value = null
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    localStorage.removeItem(USER_STORAGE_KEY)
  }

  async function login(username: string, password: string) {
    const payload = await loginApi(username, password)
    setAuth(payload)
    return payload
  }

  async function register(username: string, password: string) {
    const payload = await registerApi(username, password)
    setAuth(payload)
    return payload
  }

  async function loginAsGuest() {
    const payload = await guestLoginApi()
    setAuth(payload)
    return payload
  }

  async function fetchMe() {
    const info = await fetchMeApi()
    user.value = info
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(info))
    return info
  }

  function setProfileInitialized(initialized: boolean) {
    if (!user.value) return
    user.value = {
      ...user.value,
      profileInitialized: initialized
    }
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user.value))
  }

  function logout() {
    clearAuth()
  }

  return {
    token,
    user,
    isAuthenticated,
    isGuest,
    setAuth,
    clearAuth,
    login,
    register,
    loginAsGuest,
    fetchMe,
    setProfileInitialized,
    logout
  }
})
