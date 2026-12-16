import http from './http'
import type { ApiResponse, AuthPayload, UserInfo } from '@/types/auth'

export async function registerApi(username: string, password: string): Promise<AuthPayload> {
  const { data } = await http.post<ApiResponse<AuthPayload>>('/auth/register', {
    username,
    password
  })
  return data.data
}

export async function loginApi(username: string, password: string): Promise<AuthPayload> {
  const { data } = await http.post<ApiResponse<AuthPayload>>('/auth/login', {
    username,
    password
  })
  return data.data
}

export async function guestLoginApi(): Promise<AuthPayload> {
  const { data } = await http.post<ApiResponse<AuthPayload>>('/auth/guest')
  return data.data
}

export async function fetchMeApi(): Promise<UserInfo> {
  const { data } = await http.get<ApiResponse<UserInfo>>('/auth/me')
  return data.data
}
