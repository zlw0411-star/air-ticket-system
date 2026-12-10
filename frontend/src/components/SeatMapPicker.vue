<template>
  <div class="cabin-shell">
    <div class="cabin-header">
      <div>
        <div class="cabin-title">机舱实时选座图</div>
        <div class="cabin-sub">{{ aircraftType || '窄体客机' }} · 请为每位乘机人点击选择 {{ cabinType === 'BUSINESS' ? '商务舱' : '经济舱' }} 座位</div>
      </div>
      <div class="legend">
        <span><i class="dot free"></i>可选</span>
        <span><i class="dot mine"></i>已选</span>
        <span><i class="dot taken"></i>已占</span>
      </div>
    </div>

    <div class="nose">✈ 机头方向</div>

    <!-- 商务舱 2-2 -->
    <div class="zone-label">商务舱（1–3 排 · 2-2 宽体布局）</div>
    <div class="seat-rows" :class="{ dimmed: cabinType !== 'BUSINESS' }">
      <div v-for="row in businessRows" :key="'b' + row" class="seat-row">
        <span class="row-num">{{ row }}</span>
        <button
          v-for="col in ['A', 'C']"
          :key="row + col"
          type="button"
          :class="seatClass(row + col, 'BUSINESS')"
          :disabled="isDisabled(row + col, 'BUSINESS')"
          @click="toggleSeat(row + col)"
        >{{ seatLabel(row + col) }}</button>
        <span class="aisle">过道</span>
        <button
          v-for="col in ['D', 'F']"
          :key="row + col"
          type="button"
          :class="seatClass(row + col, 'BUSINESS')"
          :disabled="isDisabled(row + col, 'BUSINESS')"
          @click="toggleSeat(row + col)"
        >{{ seatLabel(row + col) }}</button>
      </div>
    </div>

    <!-- 经济舱 3-3 -->
    <div class="zone-label" style="margin-top: 14px;">经济舱（4–15 排 · 3-3 标准布局）</div>
    <div class="seat-rows" :class="{ dimmed: cabinType !== 'ECONOMY' }">
      <div v-for="row in economyRows" :key="'e' + row" class="seat-row">
        <span class="row-num">{{ row }}</span>
        <button
          v-for="col in ['A', 'B', 'C']"
          :key="row + col"
          type="button"
          :class="seatClass(row + col, 'ECONOMY')"
          :disabled="isDisabled(row + col, 'ECONOMY')"
          @click="toggleSeat(row + col)"
        >{{ seatLabel(row + col) }}</button>
        <span class="aisle">{{ row === 8 ? '出口' : '' }}</span>
        <button
          v-for="col in ['D', 'E', 'F']"
          :key="row + col"
          type="button"
          :class="seatClass(row + col, 'ECONOMY')"
          :disabled="isDisabled(row + col, 'ECONOMY')"
          @click="toggleSeat(row + col)"
        >{{ seatLabel(row + col) }}</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
const props = defineProps<{
  aircraftType?: string
  cabinType: string
  occupiedSeats: string[]
  selectedSeats: string[]
  maxSelectable: number
  businessRows?: number[]
  economyRows?: number[]
}>()

const emit = defineEmits<{ (e: 'update:selectedSeats', seats: string[]): void }>()

const businessRows = props.businessRows?.length ? props.businessRows : [1, 2, 3]
const economyRows = props.economyRows?.length ? props.economyRows : [4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15]

function isOccupied(seat: string) {
  return props.occupiedSeats.includes(seat)
}

function selectedIndex(seat: string) {
  return props.selectedSeats.indexOf(seat)
}

function isDisabled(seat: string, zone: string) {
  return props.cabinType !== zone || isOccupied(seat)
}

function seatClass(seat: string, zone: string) {
  if (isOccupied(seat)) return ['seat', 'taken']
  if (selectedIndex(seat) >= 0) return ['seat', 'mine']
  if (props.cabinType !== zone) return ['seat', 'locked']
  return ['seat', 'free']
}

function seatLabel(seat: string) {
  const idx = selectedIndex(seat)
  return idx >= 0 ? `P${idx + 1}` : seat
}

function toggleSeat(seat: string) {
  const next = [...props.selectedSeats]
  const idx = next.indexOf(seat)
  if (idx >= 0) {
    next.splice(idx, 1)
  } else {
    if (next.length >= props.maxSelectable) {
      next.shift()
    }
    next.push(seat)
  }
  emit('update:selectedSeats', next)
}
</script>

<style scoped>
.cabin-shell {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  padding: 16px;
}
.cabin-header { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.cabin-title { font-weight: 700; font-size: 15px; color: #0f172a; }
.cabin-sub { font-size: 12px; color: #64748b; margin-top: 2px; }
.legend { display: flex; gap: 10px; font-size: 12px; color: #475569; align-items: center; }
.dot { display: inline-block; width: 12px; height: 12px; border-radius: 3px; margin-right: 4px; vertical-align: -2px; }
.dot.free { background: #fff; border: 1px solid #94a3b8; }
.dot.mine { background: #2563eb; }
.dot.taken { background: #cbd5e1; }
.nose {
  text-align: center;
  font-size: 12px;
  font-weight: 600;
  color: #1d4ed8;
  background: linear-gradient(180deg, #dbeafe, #eff6ff);
  border-radius: 999px 999px 6px 6px;
  padding: 6px 0;
  margin-bottom: 12px;
}
.zone-label { font-size: 12px; font-weight: 600; color: #475569; margin-bottom: 6px; text-align: center; }
.seat-rows { display: flex; flex-direction: column; gap: 6px; transition: opacity 0.2s; }
.seat-rows.dimmed { opacity: 0.35; }
.seat-row { display: flex; justify-content: center; align-items: center; gap: 6px; }
.row-num { width: 20px; text-align: right; font-size: 11px; color: #94a3b8; margin-right: 4px; }
.aisle { width: 28px; text-align: center; font-size: 10px; color: #94a3b8; }
.seat {
  width: 34px;
  height: 30px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  border: 1px solid #cbd5e1;
  transition: all 0.15s ease;
}
.seat.free { background: #fff; color: #1e293b; }
.seat.free:hover { border-color: #2563eb; color: #2563eb; transform: scale(1.06); }
.seat.mine { background: #2563eb; border-color: #1d4ed8; color: #fff; box-shadow: 0 3px 10px rgba(37, 99, 235, 0.35); }
.seat.taken { background: #cbd5e1; border-color: #cbd5e1; color: #64748b; cursor: not-allowed; }
.seat.locked { background: #f1f5f9; color: #94a3b8; cursor: not-allowed; }
</style>
