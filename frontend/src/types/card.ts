import type { PointStatus } from '@/types/session'

export type CardAction = 'create' | 'update'

export interface CardBack {
  standard: string
  causalChain: string[]
  diagram: string
  misconception: string
  reality: string
  signals: string[]
  userWords: string
  aiNote: string
}

export interface CardBackInput {
  standard: string
  causalChain: string[]
  diagram: string
  misconception: string
  reality: string
  signals: string[]
}

export interface CardRelatedPoint {
  id: number
  name: string
  status: PointStatus
  hasCard: boolean
  cardId: number | null
  domains: string[]
}

export interface KnowledgeCard {
  id: number
  primaryPointId: number
  primaryPointName: string
  primaryPointStatus: PointStatus
  domains: string[]
  relatedPointIds: number[]
  relatedPoints: CardRelatedPoint[]
  slug: string
  title: string
  front: string
  back: CardBack
  createdAt: string
  updatedAt: string
}

export interface CardPreview {
  action: CardAction
  existingCardId: number | null
  primaryPointId: number
  primaryPointName: string
  primaryPointStatus: PointStatus
  domains: string[]
  relatedPointIds: number[]
  relatedPoints: CardRelatedPoint[]
  slug: string
  title: string
  front: string
  back: CardBack
}

export interface CardCandidate {
  id: number
  name: string
  domains: string[]
  status: PointStatus
  eligible: boolean
  ineligibleReason: string | null
  hasCard: boolean
  existingCardId: number | null
  stickingPoint: string | null
  updatedAt: string | null
}

export interface CardListResponse {
  cards: KnowledgeCard[]
}

export interface CandidateListResponse {
  candidates: CardCandidate[]
}

export interface PreviewResponse {
  cards: CardPreview[]
}

export interface ConfirmResponse {
  cards: KnowledgeCard[]
}

export interface PreviewCardsPayload {
  pointIds: number[]
  sessionId?: number | null
}

export interface ConfirmCardPayload {
  primaryPointId: number
  relatedPointIds: number[]
  slug: string
  title: string
  front: string
  back: CardBackInput
}

export interface ConfirmCardsPayload {
  cards: ConfirmCardPayload[]
}

export interface CardListFilters {
  keyword?: string
  domain?: string
}
