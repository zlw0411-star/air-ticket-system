import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useOperationsStore } from '../src/stores/operations'
import { calculateVipPricing, isValidMoneyInput, newOperationId } from '../src/utils/pricing'

describe('operations idempotency store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    sessionStorage.clear()
  })

  it('persists and restores pending recharge only for matching user', () => {
    const store = useOperationsStore()
    const opId = newOperationId()
    expect(store.setPending({
      kind: 'RECHARGE',
      operationId: opId,
      amount: '500.00',
      remark: '充值',
      createdAt: new Date().toISOString()
    }, 2)).toBe(true)

    expect(store.restoreForUser(2)).toBe(true)
    expect(store.pending?.operationId).toBe(opId)

    // 切换其他账号必须清除，防止串号重试
    expect(store.restoreForUser(3)).toBe(false)
    expect(store.pending).toBeNull()
  })

  it('rejects invalid amount or uuid', () => {
    const store = useOperationsStore()
    expect(store.setPending({
      kind: 'RECHARGE',
      operationId: 'not-a-uuid',
      amount: '100.00',
      createdAt: new Date().toISOString()
    }, 2)).toBe(false)

    expect(isValidMoneyInput('100.25')).toBe(true)
    expect(isValidMoneyInput('100.256')).toBe(false)
    expect(isValidMoneyInput('-10')).toBe(false)
  })
})

describe('VIP pricing calculation', () => {
  it('computes original, discount, and final totals accurately', () => {
    const summary = calculateVipPricing(1000, 2, 0.9)
    expect(summary.originalTotal).toBe('2000.00')
    expect(summary.discountedUnit).toBe('900.00')
    expect(summary.finalTotal).toBe('1800.00')
    expect(summary.discountAmount).toBe('200.00')
  })
})
