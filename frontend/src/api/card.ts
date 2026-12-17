import http from '@/api/http'
import type { ApiResponse } from '@/types/auth'
import type {
  CandidateListResponse,
  CardListFilters,
  CardListResponse,
  ConfirmCardsPayload,
  ConfirmResponse,
  KnowledgeCard,
  PreviewCardsPayload,
  PreviewResponse
} from '@/types/card'

export async function listCardsApi(filters: CardListFilters = {}): Promise<CardListResponse> {
  const { data } = await http.get<ApiResponse<CardListResponse>>('/cards', {
    params: {
      keyword: filters.keyword?.trim() || undefined,
      domain: filters.domain || undefined
    }
  })
  return data.data
}

export async function getCardDetailApi(cardId: number): Promise<KnowledgeCard> {
  const { data } = await http.get<ApiResponse<KnowledgeCard>>(`/cards/${cardId}`)
  return data.data
}

export async function listCardCandidatesApi(): Promise<CandidateListResponse> {
  const { data } = await http.get<ApiResponse<CandidateListResponse>>('/cards/candidates')
  return data.data
}

export async function previewCardsApi(payload: PreviewCardsPayload): Promise<PreviewResponse> {
  const { data } = await http.post<ApiResponse<PreviewResponse>>('/cards/preview', payload)
  return data.data
}

export async function confirmCardsApi(payload: ConfirmCardsPayload): Promise<ConfirmResponse> {
  const { data } = await http.post<ApiResponse<ConfirmResponse>>('/cards/confirm', payload)
  return data.data
}
