export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface UserInfo {
  id: number
  username: string
  isGuest: boolean
  profileInitialized: boolean
  expiresAt?: string | null
}

export interface AuthPayload {
  token: string
  user: UserInfo
}
