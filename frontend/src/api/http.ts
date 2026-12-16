import axios, { AxiosError } from 'axios'
import type { ApiResponse } from '@/types/auth'

export const TOKEN_STORAGE_KEY = 'get_it_tutor_token'
export const USER_STORAGE_KEY = 'get_it_tutor_user'

let unauthorizedHandler: (() => void) | null = null

export function setUnauthorizedHandler(handler: () => void) {
  unauthorizedHandler = handler
}

export function triggerUnauthorized() {
  localStorage.removeItem(TOKEN_STORAGE_KEY)
  localStorage.removeItem(USER_STORAGE_KEY)
  if (unauthorizedHandler) {
    unauthorizedHandler()
  }
}

const http = axios.create({
  baseURL: '/api',
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json'
  }
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiResponse<unknown>>) => {
    const status = error.response?.status
    const requestUrl = error.config?.url ?? ''
    const isAuthSubmit =
      requestUrl.includes('/auth/login') || requestUrl.includes('/auth/register')

    if (status === 401 && !isAuthSubmit) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      localStorage.removeItem(USER_STORAGE_KEY)
      if (unauthorizedHandler) {
        unauthorizedHandler()
      }
    }
    return Promise.reject(error)
  }
)

export default http
