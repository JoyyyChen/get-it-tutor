import http from './http'
import type { ApiResponse } from '@/types/auth'
import type {
  ProfileBaseline,
  ProfileDashboard,
  ProfileMetadata,
  SaveBaselinePayload,
  UpdateRulesPayload,
  UpdateTierPayload,
  VocabPreviewPayload,
  VocabPreviewResult
} from '@/types/profile'

export async function fetchProfileMetadataApi(): Promise<ProfileMetadata> {
  const { data } = await http.get<ApiResponse<ProfileMetadata>>('/profile/metadata')
  return data.data
}

export async function previewVocabApi(payload: VocabPreviewPayload): Promise<VocabPreviewResult> {
  const { data } = await http.post<ApiResponse<VocabPreviewResult>>('/profile/vocab-preview', payload)
  return data.data
}

export async function getDashboard(): Promise<ProfileDashboard> {
  const { data } = await http.get<ApiResponse<ProfileDashboard>>('/profile/dashboard')
  return data.data
}

export async function fetchProfileBaselineApi(): Promise<ProfileBaseline> {
  const { data } = await http.get<ApiResponse<ProfileBaseline>>('/profile/baseline')
  return data.data
}

export async function saveProfileBaselineApi(
  payload: SaveBaselinePayload
): Promise<ProfileBaseline> {
  const { data } = await http.put<ApiResponse<ProfileBaseline>>('/profile/baseline', payload)
  return data.data
}

export async function updateProfileTierApi(payload: UpdateTierPayload): Promise<ProfileBaseline> {
  const { data } = await http.patch<ApiResponse<ProfileBaseline>>('/profile/tier', payload)
  return data.data
}

export async function updateProfileRulesApi(payload: UpdateRulesPayload): Promise<ProfileBaseline> {
  const { data } = await http.put<ApiResponse<ProfileBaseline>>('/profile/rules', payload)
  return data.data
}
