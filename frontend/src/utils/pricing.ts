const MONEY_RE = /^(?:0|[1-9]\d{0,7})(?:\.\d{1,2})?$/
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

export function newOperationId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0
    const v = c === 'x' ? r : (r & 0x3) | 0x8
    return v.toString(16)
  })
}

export function isValidUuid(value: unknown): value is string {
  return typeof value === 'string' && UUID_RE.test(value)
}

export function isValidMoneyInput(value: unknown): boolean {
  if (typeof value !== 'string') return false
  const trimmed = value.trim()
  if (!MONEY_RE.test(trimmed)) return false
  return Number(trimmed) > 0
}

export interface PriceSummary {
  originalTotal: string
  discountedUnit: string
  finalTotal: string
  discountAmount: string
  discountRate: number
}

export function calculateVipPricing(unitPrice: number, count: number, discountRate = 1): PriceSummary {
  const safePrice = Number.isFinite(unitPrice) && unitPrice > 0 ? unitPrice : 0
  const safeCount = Math.max(0, Math.floor(count))
  const safeRate = Number.isFinite(discountRate) && discountRate > 0 && discountRate <= 1 ? discountRate : 1

  const originalTotal = Math.round(safePrice * safeCount * 100) / 100
  const discountedUnit = Math.round(safePrice * safeRate * 100) / 100
  const finalTotal = Math.round(discountedUnit * safeCount * 100) / 100
  const discountAmount = Math.max(0, Math.round((originalTotal - finalTotal) * 100) / 100)

  return {
    originalTotal: originalTotal.toFixed(2),
    discountedUnit: discountedUnit.toFixed(2),
    finalTotal: finalTotal.toFixed(2),
    discountAmount: discountAmount.toFixed(2),
    discountRate: safeRate
  }
}
