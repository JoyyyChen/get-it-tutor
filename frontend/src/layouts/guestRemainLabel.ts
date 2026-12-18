const HOUR_MS = 60 * 60 * 1000

export function guestRemainLabel(expiresAt: string | null | undefined, now: number): string {
  if (expiresAt == null) return '还剩 24 小时'
  const expiresMs = new Date(expiresAt).getTime()
  if (Number.isNaN(expiresMs) || expiresMs <= now) return '即将过期'
  const hours = Math.floor((expiresMs - now) / HOUR_MS)
  if (hours < 1) return '不足 1 小时'
  return `还剩 ${hours} 小时`
}
