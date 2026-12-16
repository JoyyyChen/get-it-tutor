export type SessionPhase = 'flashback' | 'diagnose' | 'explain' | 'quiz'
export type SessionStatus = 'active' | 'completed' | 'parked' | 'blocked'
export type PointStatus = 'unknown' | 'in_progress' | 'learned' | 'mastered' | 'parked' | 'blocked'

export interface SessionSummary {
  id: number
  pointId: number | null
  pointName: string | null
  phase: SessionPhase
  status: SessionStatus
  question: string
  createdAt: string
  updatedAt: string
}

export interface UnfinishedPoint {
  id: number
  name: string
  domains: string[]
  status: PointStatus
  stickingPoint: string | null
  breakpoint: string | null
  stuckReason: string | null
  blockedBy: string | null
  updatedAt: string
}

export interface SessionListResponse {
  sessions: SessionSummary[]
  unfinishedPoints: UnfinishedPoint[]
}

export interface FlashbackCandidate {
  pointId: number
  pointName: string
  status: PointStatus
  box: number
  learnedAt: string | null
  stickingPoint: string | null
  keyMaterial: string[]
  userWords: string | null
  aiNote: string | null
}

export interface KnowledgePointSummary {
  id: number
  name: string
  domains: string[]
  status: PointStatus
  evidence: string | null
  stickingPoint: string | null
  userWords: string | null
  aiNote: string | null
  keyMaterial: string[]
  signals: string[]
  breakpoint: string | null
  stuckReason: string | null
  blockedBy: string | null
  box: number
  learnedAt: string | null
  nextReviewDate: string | null
}

export interface SessionMessage {
  id: number
  role: 'user' | 'assistant' | string
  content: string
  createdAt: string
}

export interface SessionDetail {
  id: number
  phase: SessionPhase
  status: SessionStatus
  question: string
  profileInitialized: boolean
  point: KnowledgePointSummary | null
  flashbackCandidate: FlashbackCandidate | null
  relatedHints: string[]
  overview: string | null
  suggestedPointName: string | null
  suggestedDomains: string[]
  stickingOptions: string[]
  selectedStickingPoint: string | null
  stepIndex: number
  estimatedSteps: number
  quizPrompt: string | null
  hintUsed: boolean
  breakpoint: string | null
  lastFeedback: string | null
  lastMatchedPoints: string[]
  lastMissingPoints: string[]
  lastQuizPassed: boolean | null
  messages: SessionMessage[]
  createdAt: string
  updatedAt: string
}

export interface DuplicateCandidate {
  pointId: number
  name: string
  status: PointStatus
  stickingPoint: string | null
  similarity: number
}

export interface CheckpointConfirmRequest {
  selectedOptions?: string[]
  customStickingPoint?: string
  pointName?: string
  domains?: string[]
  pointId?: number | null
  forceNew?: boolean
}

export interface CheckpointConfirmResponse {
  needsConfirmation: boolean
  duplicateCandidates: DuplicateCandidate[]
  session: SessionDetail
}

export interface ExplainStreamRequest {
  userInput?: string
  action?: 'continue' | 'confused' | 'rephrase'
}

export interface QuizSubmitRequest {
  answer: string
  mode?: 'transfer' | 'retell'
  hintRequested?: boolean
}

export interface QuizSubmitResponse {
  passed: boolean
  matchedPoints: string[]
  missingPoints: string[]
  feedback: string
  aiNote: string | null
  pointStatus: PointStatus
  evidence: string | null
  upgradedToMastered: boolean
  session: SessionDetail
}

export interface SseCallbacks {
  onMeta?: (meta: { stepIndex: number; phase: string }) => void
  onDelta: (text: string) => void
  onDone?: (done: { stepIndex: number; messageId: number }) => void
  onError?: (message: string) => void
}
