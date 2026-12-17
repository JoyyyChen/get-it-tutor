import type { PointStatus } from '@/types/session'

export type DomainKey = 'code' | 'dsa' | 'systems' | 'network' | 'database' | 'tooling'

export type TierLevel = 'L0' | 'L1' | 'L2' | 'L3'

export type ScaffoldCode = 'analogy' | 'diagram' | 'code_trace'

export interface DomainMeta {
  key: DomainKey
  name: string
  topics: string
  tiers: Record<TierLevel, string>
}

export interface ScaffoldMeta {
  code: ScaffoldCode
  label: string
  description: string
}

export interface BannedWordRule {
  bad: string
  good: string
  except: string
}

export interface ProfileMetadata {
  domains: DomainMeta[]
  languageOptions: string[]
  scaffoldOptions: ScaffoldMeta[]
  defaultBannedWords: BannedWordRule[]
}

export interface VocabPreviewPayload {
  tiers: Record<DomainKey, TierLevel>
}

export interface VocabPreviewResult {
  domains: Record<DomainKey, string[]>
}

export interface ProfileBaseline {
  initialized: boolean
  tiers: Record<DomainKey, TierLevel>
  languages: string[]
  scaffolds: ScaffoldCode[]
  uncheckedVocab: Partial<Record<DomainKey, string[]>>
  bannedWords: BannedWordRule[]
  boundaries: string[]
  updatedAt: string | null
}

export interface SaveBaselinePayload {
  tiers: Record<DomainKey, TierLevel>
  languages: string[]
  scaffolds: ScaffoldCode[]
  uncheckedVocab: Partial<Record<DomainKey, string[]>>
  bannedWords: BannedWordRule[]
  boundaries: string[]
}

export interface UpdateTierPayload {
  domain: DomainKey
  tier: TierLevel
}

export interface UpdateRulesPayload {
  bannedWords: BannedWordRule[]
  boundaries: string[]
}

export interface ProfileRadarAxis {
  key: DomainKey
  name: string
}

export interface ProfileRadarSeries {
  status: PointStatus
  name: string
  values: number[]
}

export interface ProfileRadar {
  axes: ProfileRadarAxis[]
  series: ProfileRadarSeries[]
  scaleMax: number
}

export interface ProfileDashboard {
  initialized: boolean
  radar: ProfileRadar
  statusCounts: Record<PointStatus, number>
  cardCount: number
  dueTodayCount: number
}
