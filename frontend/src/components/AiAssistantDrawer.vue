<template>
  <el-drawer v-model="visible" title="AI 航旅助手" size="430px">
    <div class="ai-meta">
      <el-tag size="small" type="primary">{{ modeLabel }}</el-tag>
      <span class="hint">实时联动航班库存、会员折扣与一键选座</span>
    </div>
    <div class="quick-prompts">
      <el-button size="small" @click="ask('帮我查北京飞上海最便宜的航班')">北京→上海最低价</el-button>
      <el-button size="small" @click="ask('查上海飞北京最早的航班')">上海→北京最早</el-button>
      <el-button size="small" @click="ask('退票和改签规则是什么？')">退改签规则</el-button>
    </div>
    <div class="chat-list">
      <div v-for="(m, idx) in messages" :key="idx" :class="['msg', m.role]">
        <div class="bubble">{{ m.text }}</div>
        <div v-if="m.flights?.length" class="ai-cards">
          <div v-for="f in m.flights" :key="f.flightId" class="ai-flight-card">
            <div class="afc-top">
              <strong>{{ f.flightNo }}</strong>
              <span class="afc-air">{{ f.airline }} · {{ f.departureTime }}</span>
            </div>
            <div class="afc-route">{{ f.departureCity }} ✈ {{ f.arrivalCity }}</div>
            <div class="afc-bottom">
              <div>
                <span v-if="f.vipEconomyPrice && f.vipEconomyPrice < f.economyPrice" class="afc-orig">¥{{ f.economyPrice }}</span>
                <span class="afc-price">¥{{ f.vipEconomyPrice ?? f.economyPrice }}</span>
                <span class="afc-seats">余 {{ f.economyAvailable }}</span>
              </div>
              <el-button size="small" type="primary" @click="goBook(f.flightId)">去选座</el-button>
            </div>
          </div>
        </div>
        <div v-if="m.tools?.length" class="tools">
          <el-tag v-for="t in m.tools" :key="t" size="small" type="info">{{ t }}</el-tag>
        </div>
      </div>
    </div>
    <div class="chat-input">
      <el-input v-model="input" placeholder="如：北京飞上海最便宜的航班..." @keyup.enter="send" />
      <el-button type="primary" :loading="loading" @click="send">发送</el-button>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import http from '../api/http'
import type { AiChatReply, AiFlightCard } from '../api/types'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()
const router = useRouter()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v)
})

const mode = ref('LOCAL_TOOL_ROUTER')
const input = ref('')
const loading = ref(false)
const messages = ref<Array<{ role: 'user' | 'assistant'; text: string; tools?: string[]; flights?: AiFlightCard[] }>>([
  { role: 'assistant', text: '你好！我是可操作式 AI 航旅助手，输入航线或条件（如“北京飞上海最便宜”），我直接给你出实时可点击的选座卡片。' }
])

const modeLabel = computed(() =>
  mode.value === 'LLM_ENHANCED' ? '大模型工具增强' : '内置实时工具路由'
)

watch(visible, async (open) => {
  if (open) {
    try {
      const st: any = await http.get('/ai/status')
      if (st?.mode) mode.value = st.mode
    } catch { /* ignore */ }
  }
})

function goBook(flightId: number) {
  visible.value = false
  router.push(`/book/${flightId}`)
}

async function ask(text: string) {
  input.value = text
  await send()
}

async function send() {
  const text = input.value.trim()
  if (!text || loading.value) return
  messages.value.push({ role: 'user', text })
  input.value = ''
  loading.value = true
  try {
    const res = (await http.post('/ai/chat', { message: text })) as unknown as AiChatReply
    mode.value = res.mode || mode.value
    messages.value.push({
      role: 'assistant',
      text: res.reply,
      tools: res.toolsUsed,
      flights: res.flights || []
    })
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.ai-meta { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; }
.hint { font-size: 12px; color: #64748b; }
.quick-prompts { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 12px; }
.chat-list { max-height: calc(100vh - 260px); overflow-y: auto; display: flex; flex-direction: column; gap: 12px; padding-right: 4px; }
.msg.user { align-self: flex-end; max-width: 85%; }
.msg.assistant { align-self: flex-start; width: 100%; }
.bubble { padding: 10px 12px; border-radius: 10px; white-space: pre-wrap; line-height: 1.5; font-size: 13px; }
.msg.user .bubble { background: #2563eb; color: #fff; }
.msg.assistant .bubble { background: #f1f5f9; color: #0f172a; }
.ai-cards { display: flex; flex-direction: column; gap: 8px; margin-top: 8px; }
.ai-flight-card {
  background: #fff;
  border: 1px solid #dbeafe;
  border-radius: 10px;
  padding: 10px 12px;
  box-shadow: 0 3px 10px rgba(37, 99, 235, 0.06);
}
.afc-top { display: flex; justify-content: space-between; font-size: 13px; color: #0f172a; }
.afc-air { font-size: 12px; color: #64748b; }
.afc-route { font-size: 13px; font-weight: 600; color: #1e293b; margin: 4px 0 6px; }
.afc-bottom { display: flex; justify-content: space-between; align-items: center; }
.afc-orig { text-decoration: line-through; color: #94a3b8; font-size: 12px; margin-right: 6px; }
.afc-price { color: #1d4ed8; font-weight: 800; font-size: 16px; margin-right: 6px; }
.afc-seats { font-size: 12px; color: #64748b; }
.tools { display: flex; gap: 4px; margin-top: 6px; flex-wrap: wrap; }
.chat-input { display: flex; gap: 8px; margin-top: 14px; }
</style>
