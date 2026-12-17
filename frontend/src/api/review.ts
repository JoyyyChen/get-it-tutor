import http from '@/api/http'
import type { ApiResponse } from '@/types/auth'
import type {
  MarkBlockedPayload,
  ReviewBoard,
  ReviewBoardFilters,
  ReviewItem,
  ReviewLogList,
  StartReviewPayload,
  StartReviewResponse,
  SubmitReviewPayload,
  SubmitReviewResponse
} from '@/types/review'

export async function getReviewBoardApi(filters: ReviewBoardFilters = {}): Promise<ReviewBoard> {
  const { data } = await http.get<ApiResponse<ReviewBoard>>('/reviews/board', {
    params: {
      domain: filters.domain || undefined,
      keyword: filters.keyword?.trim() || undefined
    }
  })
  return data.data
}

export async function startReviewApi(payload: StartReviewPayload): Promise<StartReviewResponse> {
  const { data } = await http.post<ApiResponse<StartReviewResponse>>('/reviews/start', payload)
  return data.data
}

export async function getReviewItemApi(itemId: number): Promise<ReviewItem> {
  const { data } = await http.get<ApiResponse<ReviewItem>>(`/reviews/items/${itemId}`)
  return data.data
}

export async function unlockReviewStageApi(itemId: number): Promise<ReviewItem> {
  const { data } = await http.post<ApiResponse<ReviewItem>>(`/reviews/items/${itemId}/unlock`)
  return data.data
}

export async function submitReviewAnswerApi(
  itemId: number,
  payload: SubmitReviewPayload
): Promise<SubmitReviewResponse> {
  const { data } = await http.post<ApiResponse<SubmitReviewResponse>>(
    `/reviews/items/${itemId}/submit`,
    payload
  )
  return data.data
}

export async function markReviewBlockedApi(
  itemId: number,
  payload: MarkBlockedPayload = {}
): Promise<SubmitReviewResponse> {
  const { data } = await http.post<ApiResponse<SubmitReviewResponse>>(
    `/reviews/items/${itemId}/mark-blocked`,
    payload
  )
  return data.data
}

export async function listReviewLogsApi(limit?: number): Promise<ReviewLogList> {
  const { data } = await http.get<ApiResponse<ReviewLogList>>('/reviews/logs', {
    params: limit == null ? {} : { limit }
  })
  return data.data
}
