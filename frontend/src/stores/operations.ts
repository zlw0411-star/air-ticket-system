import { ref } from 'vue'
import { defineStore } from 'pinia'
import { isValidMoneyInput, isValidUuid } from '../utils/pricing'

const STORAGE_KEY = 'air-ticket-pending-op-v1'

export type PendingOpKind = 'RECHARGE' | 'ORDER_PAY'

export interface PendingOperation {
  kind: PendingOpKind
  operationId: string
  amount?: string
  remark?: string
  orderId?: number
  createdAt: string
}

interface StoredPendingEntry {
  version: 1
  userId: number
  pending: PendingOperation
}

function isValidEntry(value: unknown): value is StoredPendingEntry {
  if (!value || typeof value !== 'object') return false
  const entry = value as Record<string, unknown>
  if (entry.version !== 1 || !Number.isSafeInteger(entry.userId) || Number(entry.userId) <= 0) {
    return false
  }
  if (!entry.pending || typeof entry.pending !== 'object') return false
  const p = entry.pending as Record<string, unknown>
  if (p.kind !== 'RECHARGE' && p.kind !== 'ORDER_PAY') return false
  if (!isValidUuid(p.operationId)) return false
  if (p.kind === 'RECHARGE' && !isValidMoneyInput(p.amount)) return false
  if (p.kind === 'ORDER_PAY' && (!Number.isSafeInteger(p.orderId) || Number(p.orderId) <= 0)) return false
  return true
}

/**
 * 弱网/5xx 端到端幂等恢复 Store（融合 campus-card-system operations.ts 设计）。
 * 绑定当前登录 userId，避免切换账号串单；刷新后沿用原 operationId 安全重试。
 */
export const useOperationsStore = defineStore('operations', () => {
  const pending = ref<PendingOperation | null>(null)

  function setPending(op: PendingOperation, userId: number): boolean {
    const entry: StoredPendingEntry = { version: 1, userId, pending: op }
    if (!isValidEntry(entry)) return false
    try {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(entry))
    } catch {
      return false
    }
    pending.value = op
    return true
  }

  function restoreForUser(userId: number): boolean {
    try {
      const raw = sessionStorage.getItem(STORAGE_KEY)
      if (!raw) {
        pending.value = null
        return false
      }
      const parsed: unknown = JSON.parse(raw)
      if (!isValidEntry(parsed) || parsed.userId !== userId) {
        clear()
        return false
      }
      pending.value = parsed.pending
      return true
    } catch {
      clear()
      return false
    }
  }

  function clear(): void {
    pending.value = null
    try {
      sessionStorage.removeItem(STORAGE_KEY)
    } catch {
      // memory state already cleared
    }
  }

  return { pending, setPending, restoreForUser, clear }
})
