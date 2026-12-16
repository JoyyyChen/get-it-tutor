import http, { TOKEN_STORAGE_KEY, triggerUnauthorized } from '@/api/http'
import type { ApiResponse } from '@/types/auth'
import type {
  CheckpointConfirmRequest,
  CheckpointConfirmResponse,
  ExplainStreamRequest,
  QuizSubmitRequest,
  QuizSubmitResponse,
  SessionDetail,
  SessionListResponse,
  SseCallbacks
} from '@/types/session'

export async function listSessionsApi(): Promise<SessionListResponse> {
  const { data } = await http.get<ApiResponse<SessionListResponse>>('/sessions')
  return data.data
}

export async function createSessionApi(question: string): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>('/sessions', { question })
  return data.data
}

export async function getSessionApi(sessionId: number): Promise<SessionDetail> {
  const { data } = await http.get<ApiResponse<SessionDetail>>(`/sessions/${sessionId}`)
  return data.data
}

export async function resumePointSessionApi(pointId: number): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>(`/sessions/resume/${pointId}`)
  return data.data
}

export async function submitFlashbackApi(
  sessionId: number,
  decision: 'remembered' | 'forgot'
): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>(
    `/sessions/${sessionId}/flashback`,
    { decision }
  )
  return data.data
}

export async function confirmCheckpointApi(
  sessionId: number,
  payload: CheckpointConfirmRequest
): Promise<CheckpointConfirmResponse> {
  const { data } = await http.post<ApiResponse<CheckpointConfirmResponse>>(
    `/sessions/${sessionId}/checkpoint`,
    payload
  )
  return data.data
}

export async function startQuizApi(sessionId: number): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>(`/sessions/${sessionId}/quiz/start`)
  return data.data
}

export async function submitQuizApi(
  sessionId: number,
  payload: QuizSubmitRequest
): Promise<QuizSubmitResponse> {
  const { data } = await http.post<ApiResponse<QuizSubmitResponse>>(
    `/sessions/${sessionId}/quiz/submit`,
    payload
  )
  return data.data
}

export async function parkSessionApi(
  sessionId: number,
  breakpoint?: string
): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>(`/sessions/${sessionId}/park`, {
    breakpoint
  })
  return data.data
}

export async function blockSessionApi(
  sessionId: number,
  stuckReason: string,
  blockedBy: string
): Promise<SessionDetail> {
  const { data } = await http.post<ApiResponse<SessionDetail>>(`/sessions/${sessionId}/block`, {
    stuckReason,
    blockedBy
  })
  return data.data
}

/**
 * 基于 fetch + ReadableStream 的 SSE 流式读取客户端，自动携带 Authorization Bearer 并在 401 时复用登出跳转。
 */
export async function streamExplainApi(
  sessionId: number,
  payload: ExplainStreamRequest,
  callbacks: SseCallbacks,
  signal?: AbortSignal
): Promise<void> {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(`/api/sessions/${sessionId}/explain/stream`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
    signal
  })

  if (response.status === 401) {
    triggerUnauthorized()
    throw new Error('登录状态已失效，请重新登录')
  }

  if (!response.ok) {
    let errorMessage = `流式请求失败 (${response.status})`
    try {
      const errJson = (await response.json()) as ApiResponse<unknown>
      if (errJson?.message) {
        errorMessage = errJson.message
      }
    } catch {
      // ignore non-JSON error body
    }
    callbacks.onError?.(errorMessage)
    throw new Error(errorMessage)
  }

  if (!response.body) {
    const msg = '浏览器不支持流式响应读取'
    callbacks.onError?.(msg)
    throw new Error(msg)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true })
    const events = buffer.split(/\r?\n\r?\n/)
    buffer = events.pop() ?? ''

    for (const rawEvent of events) {
      dispatchSseBlock(rawEvent, callbacks)
    }
  }

  if (buffer.trim()) {
    dispatchSseBlock(buffer, callbacks)
  }
}

function dispatchSseBlock(block: string, callbacks: SseCallbacks) {
  let eventName = 'message'
  const dataLines: string[] = []

  for (const line of block.split(/\r?\n/)) {
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trim())
    }
  }

  const rawData = dataLines.join('\n')
  if (!rawData) return

  let parsed: Record<string, unknown> | null = null
  try {
    parsed = JSON.parse(rawData) as Record<string, unknown>
  } catch {
    parsed = null
  }

  if (eventName === 'meta' && parsed) {
    callbacks.onMeta?.({
      stepIndex: Number(parsed.stepIndex ?? 0),
      phase: String(parsed.phase ?? 'explain')
    })
  } else if (eventName === 'delta') {
    const text = parsed ? String(parsed.text ?? '') : rawData
    if (text) {
      callbacks.onDelta(text)
    }
  } else if (eventName === 'done' && parsed) {
    callbacks.onDone?.({
      stepIndex: Number(parsed.stepIndex ?? 0),
      messageId: Number(parsed.messageId ?? 0)
    })
  } else if (eventName === 'error') {
    const msg = parsed ? String(parsed.message ?? '讲解流异常中断') : rawData
    callbacks.onError?.(msg)
  }
}
