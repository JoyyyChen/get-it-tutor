import { guestRemainLabel } from '../src/layouts/guestRemainLabel.ts'

const now = Date.UTC(2026, 0, 1, 0, 0, 0)
const minute = 60 * 1000
const hour = 60 * minute

const cases: { name: string; expiresAt: string | null | undefined; expected: string }[] = [
  {
    name: '19h18m',
    expiresAt: new Date(now + 19 * hour + 18 * minute).toISOString(),
    expected: '还剩 19 小时'
  },
  {
    name: '60m',
    expiresAt: new Date(now + 60 * minute).toISOString(),
    expected: '还剩 1 小时'
  },
  {
    name: '59m',
    expiresAt: new Date(now + 59 * minute).toISOString(),
    expected: '不足 1 小时'
  },
  {
    name: 'expired',
    expiresAt: new Date(now - minute).toISOString(),
    expected: '即将过期'
  },
  {
    name: 'equal-now',
    expiresAt: new Date(now).toISOString(),
    expected: '即将过期'
  },
  {
    name: 'unparseable',
    expiresAt: 'not-a-time',
    expected: '即将过期'
  },
  {
    name: 'missing',
    expiresAt: undefined,
    expected: '还剩 24 小时'
  },
  {
    name: 'null',
    expiresAt: null,
    expected: '还剩 24 小时'
  }
]

let failed = 0

for (const item of cases) {
  const actual = guestRemainLabel(item.expiresAt, now)
  if (actual !== item.expected || actual.includes('分钟')) {
    console.error(`FAIL ${item.name}`)
    failed += 1
  } else {
    console.log(`ok ${item.name}`)
  }
}

if (failed > 0) {
  process.exitCode = 1
} else {
  console.log('guestRemainLabel checks passed')
}
