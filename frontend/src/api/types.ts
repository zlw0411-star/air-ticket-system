export type UserRole = 'ADMIN' | 'AGENT' | 'PASSENGER'

export interface UserVO {
  id: number
  username: string
  realName: string
  idCard?: string
  phone?: string
  email?: string
  role: UserRole
  vipLevelId?: number
  vipCode: string
  vipName: string
  discountRate: number
  enabled: boolean
  createdAt?: string
}

export interface VipLevel {
  id: number
  code: string
  name: string
  discountRate: number
  minSpend: number
  enabled: boolean
}

export interface UserWallet {
  userId: number
  balance: number
  totalSpent: number
  version: number
  updatedAt?: string
}

export type WalletBizType =
  | 'RECHARGE'
  | 'TICKET_PAY'
  | 'RESCHEDULE_PAY'
  | 'RESCHEDULE_REFUND'
  | 'TICKET_REFUND'

export interface WalletTransaction {
  id: number
  operationId: string
  userId: number
  orderId?: number
  bizType: WalletBizType
  amount: number
  balanceAfter: number
  remark?: string
  createdAt: string
}

export interface DailyTrendPoint {
  date: string
  revenue: number
  orderCount: number
}

export interface AiFlightCard {
  flightId: number
  flightNo: string
  airline: string
  departureCity: string
  arrivalCity: string
  departureTime: string
  economyPrice: number
  vipEconomyPrice?: number
  businessPrice: number
  vipBusinessPrice?: number
  economyAvailable: number
  businessAvailable: number
}

export interface AiChatReply {
  reply: string
  mode: 'LLM_ENHANCED' | 'LOCAL_TOOL_ROUTER' | 'FALLBACK_LOCAL'
  toolsUsed: string[]
  flights?: AiFlightCard[]
}

export interface PageResult<T> {
  total: number
  records: T[]
}
