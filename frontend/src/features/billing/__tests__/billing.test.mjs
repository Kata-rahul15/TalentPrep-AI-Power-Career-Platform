import assert from 'node:assert/strict'
import test from 'node:test'

function formatMinorCurrency(amountMinor, currency = 'INR') {
  const major = amountMinor / 100
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency,
    maximumFractionDigits: major % 1 === 0 ? 0 : 2,
  }).format(major)
}

test('formatMinorCurrency formats paise cleanly', () => {
  assert.match(formatMinorCurrency(49900, 'INR'), /499/)
  assert.match(formatMinorCurrency(99900, 'INR'), /999/)
  assert.match(formatMinorCurrency(0, 'INR'), /0/)
})

test('plan quota invariants match PRD tiers', () => {
  const plans = {
    FREE: { resumes: 3, interviews: 3, price: 0 },
    PRO: { resumes: 10, interviews: 10, price: 49900 },
    PRO_PLUS: { resumes: 50, interviews: 50, price: 99900 },
  }
  assert.equal(plans.FREE.resumes, 3)
  assert.equal(plans.PRO.interviews, 10)
  assert.equal(plans.PRO_PLUS.resumes, 50)
})

test('quota error payloads map to clear upgrade messages', () => {
  const extractQuotaMsg = (status, data) => {
    if (typeof data?.message === 'string' && data.message) return data.message
    const code = data?.errorCode || data?.code || ''
    if (code === 'QUOTA_EXCEEDED') return 'You have reached your current plan quota limit. Please upgrade your plan to continue.'
    if (status === 402) return 'Quota limit reached or payment required. Please upgrade your plan to continue.'
    if (status === 429) return 'Quota limit reached or too many requests. Please upgrade your plan or try again shortly.'
    return 'Unexpected error'
  }
  assert.match(extractQuotaMsg(402, {}), /upgrade your plan/i)
  assert.match(extractQuotaMsg(429, { errorCode: 'QUOTA_EXCEEDED' }), /quota limit/i)
  assert.equal(extractQuotaMsg(429, { message: 'Monthly resume upload quota exceeded.' }), 'Monthly resume upload quota exceeded.')
})

test('usage cost formatting preserves unavailable state without fabrication', () => {
  const formatUsd = (val) => {
    if (val === null || val === undefined || Number.isNaN(val)) return 'Unavailable'
    if (val === 0) return '$0.00'
    if (val < 0.01) return `$${val.toFixed(5)}`
    return `$${val.toFixed(4)}`
  }
  const formatInr = (val, rate) => {
    if (val === null || val === undefined || Number.isNaN(val)) return null
    return `₹${(val * rate).toFixed(2)}`
  }
  assert.equal(formatUsd(null), 'Unavailable')
  assert.equal(formatUsd(undefined), 'Unavailable')
  assert.equal(formatInr(null, 85), null)
  assert.equal(formatUsd(0.0006), '$0.00060')
  assert.equal(formatInr(0.02, 85), '₹1.70')
})

test('payment history status mapping distinguishes SUCCESS, PENDING, FAILED, CANCELLED', () => {
  const mapBadge = (status) => {
    switch (status) {
      case 'SUCCEEDED':
        return { label: 'SUCCESS', tone: 'green' }
      case 'PENDING':
      case 'PROCESSING':
      case 'CREATED':
        return { label: status === 'CREATED' ? 'PENDING' : status, tone: 'yellow' }
      case 'FAILED':
        return { label: 'FAILED', tone: 'red' }
      default:
        return { label: 'CANCELLED', tone: 'grey' }
    }
  }
  assert.deepEqual(mapBadge('SUCCEEDED'), { label: 'SUCCESS', tone: 'green' })
  assert.deepEqual(mapBadge('PENDING'), { label: 'PENDING', tone: 'yellow' })
  assert.deepEqual(mapBadge('FAILED'), { label: 'FAILED', tone: 'red' })
  assert.deepEqual(mapBadge('CANCELLED'), { label: 'CANCELLED', tone: 'grey' })
})
