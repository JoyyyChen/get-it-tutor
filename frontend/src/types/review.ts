import type { PointStatus } from '@/types/session'

export type ReviewItemStatus = 'active' | 'completed'
export type ReviewOutcome = 'solid' | 'rusty' | 'forgotten' | 'blocked'

export interface ReviewBoardFilters {
  domain?: string
  keyword?: string
}

export interface ReviewBoardCard {
  cardId: number
  pointId: number
  title: string
  pointName: string
  pointStatus: PointStatus
  domains: string[]
  box: number
  intervalDays: number
  nextReviewDate: string | null
  lastReviewResult: string | null
}

export interface ReviewDomainSummary {
  domain: string
  label: string
  dueCount: number
  urgentCount: number
}

export interface ReviewPointBrief {
  pointId: number
  name: string
  status: PointStatus
  domains: string[]
  box: number | null
  nextReviewDate: string | null
  note: string | null
}

export interface UnfinishedPoints {
  count: number
  points: ReviewPointBrief[]
}

export interface ReviewBoard {
  dueTodayCount: number
  filteredDueCount: number
  urgent: ReviewBoardCard[]
  due: ReviewBoardCard[]
  byDomain: ReviewDomainSummary[]
  activeItems: ReviewItem[]
  uncardedDuePoints: ReviewPointBrief[]
  unfinishedPoints: UnfinishedPoints
}

export interface Stage2Hint {
  diagram: string
  misconception: string
}

export interface ReviewBack {
  standard: string
  causalChain: string[]
  diagram: string
  misconception: string
  reality: string
  signals: string[]
  userWords: string
  aiNote: string
}

export interface ReviewFeedback {
  passed: boolean | null
  matchedPoints: string[]
  missingPoints: string[]
  feedback: string
}

export interface ReviewItem {
  id: number
  cardId: number
  pointId: number
  pointName: string
  pointStatus: PointStatus
  domains: string[]
  title: string
  front: string
  box: number
  intervalDays: number
  nextReviewDate: string | null
  lastReviewResult: string | null
  stage: number
  status: ReviewItemStatus
  stuckReason: string | null
  stage2Hint: Stage2Hint | null
  fullBack: ReviewBack | null
  walkthrough: string | null
  feedback: ReviewFeedback | null
}

export interface StartReviewPayload {
  cardIds: number[]
}

export interface StartReviewResponse {
  items: ReviewItem[]
}

export interface SubmitReviewPayload {
  answer: string
}

export interface MarkBlockedPayload {
  stuckReason?: string
}

export interface SubmitReviewResponse {
  completed: boolean
  result: ReviewOutcome | null
  blocked: boolean
  item: ReviewItem
}

export interface ReviewLog {
  id: number
  pointId: number
  pointName: string | null
  cardId: number | null
  result: string
  via: string
  note: string | null
  boxBefore: number | null
  boxAfter: number | null
  statusBefore: string | null
  statusAfter: string | null
  stageReached: number | null
  reviewedAt: string
}

export interface ReviewLogList {
  logs: ReviewLog[]
}
