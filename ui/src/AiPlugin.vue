<script setup>
/*
 * Root shell for the "ai" plugin: capability cards (which seed a prompt) plus
 * a streaming chat panel. All data is rights-scoped server-side; the UI never
 * assumes visibility beyond what the API returns.
 */
import { ref, onMounted, nextTick, computed } from 'vue'
import { useI18nStore } from '@ligoj/host'
import service from './service.js'

const i18n = useI18nStore()
const t = (k, ...a) => i18n.t(k, ...a)

const projects = ref([])
const messages = ref([]) // { role: 'user' | 'assistant', text }
const draft = ref('')
const streaming = ref(false)
const scroller = ref(null)
let abort = null

const cards = computed(() => [
  { type: 'health-check', icon: 'mdi-heart-pulse', color: 'teal', titleKey: 'ai.card.health.title', descKey: 'ai.card.health.desc', promptKey: 'ai.card.health.prompt' },
  { type: 'diagnose-failure', icon: 'mdi-alert-circle-outline', color: 'deep-orange', titleKey: 'ai.card.failure.title', descKey: 'ai.card.failure.desc', promptKey: 'ai.card.failure.prompt' },
  { type: 'tool-status', icon: 'mdi-server-network', color: 'indigo', titleKey: 'ai.card.tools.title', descKey: 'ai.card.tools.desc', promptKey: 'ai.card.tools.prompt' },
])

onMounted(async () => {
  try {
    projects.value = await service.listProjects()
  } catch {
    projects.value = []
  }
})

async function scrollToEnd() {
  await nextTick()
  scroller.value?.scrollTo({ top: scroller.value.scrollHeight, behavior: 'smooth' })
}

function runCard(card) {
  send(t(card.promptKey), card.type)
}

async function send(message, cardType = null) {
  const text = (message ?? draft.value).trim()
  if (!text || streaming.value) return
  draft.value = ''
  messages.value.push({ role: 'user', text })
  const assistant = { role: 'assistant', text: '', steps: [] }
  messages.value.push(assistant)
  streaming.value = true
  await scrollToEnd()

  abort = new AbortController()
  try {
    await service.streamChat(
      { message: text, cardType },
      {
        signal: abort.signal,
        onStep: (label) => {
          assistant.steps.push(label)
          scrollToEnd()
        },
        onToken: (chunk) => {
          assistant.text += chunk
          scrollToEnd()
        },
      },
    )
  } catch (e) {
    if (e.name !== 'AbortError') assistant.text += `\n\n_${t('ai.error')}_`
  } finally {
    streaming.value = false
    abort = null
  }
}

function stop() {
  abort?.abort()
}

function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    send()
  }
}
</script>

<template>
  <div class="lj-surface ai-plugin pa-4">
    <header class="ai-head">
      <div class="ai-title">
        <v-icon size="28" color="indigo">mdi-robot-happy-outline</v-icon>
        <div>
          <h1>{{ t('ai.title') }}</h1>
          <p class="ai-sub">{{ t('ai.subtitle') }}</p>
        </div>
      </div>
      <v-chip size="small" variant="tonal" prepend-icon="mdi-folder-eye-outline">
        {{ t('ai.context', { n: projects.length }) }}
      </v-chip>
    </header>

    <!-- Capability cards — seed a rights-aware prompt -->
    <div class="ai-cards">
      <v-card
        v-for="c in cards"
        :key="c.type"
        class="ai-card"
        variant="tonal"
        :disabled="streaming"
        @click="runCard(c)"
      >
        <v-icon :color="c.color" size="30">{{ c.icon }}</v-icon>
        <div class="ai-card-body">
          <div class="ai-card-title">{{ t(c.titleKey) }}</div>
          <div class="ai-card-desc">{{ t(c.descKey) }}</div>
        </div>
        <v-icon size="18" class="ai-card-arrow">mdi-arrow-right</v-icon>
      </v-card>
    </div>

    <!-- Chat transcript -->
    <div ref="scroller" class="ai-chat">
      <div v-if="!messages.length" class="ai-empty">
        <v-icon size="40" color="grey">mdi-message-text-outline</v-icon>
        <p>{{ t('ai.empty') }}</p>
      </div>
      <div v-for="(m, i) in messages" :key="i" class="ai-msg" :class="m.role">
        <v-icon v-if="m.role === 'assistant'" size="20" color="indigo" class="ai-msg-icon">mdi-robot-outline</v-icon>
        <div class="ai-bubble">
          <!-- Agent tool activity (rights-aware), surfaced live for transparency -->
          <div v-if="m.steps && m.steps.length" class="ai-steps">
            <div v-for="(s, si) in m.steps" :key="si" class="ai-step">
              <v-icon size="13" :color="si === m.steps.length - 1 && !m.text ? 'indigo' : 'grey'">
                {{ si === m.steps.length - 1 && !m.text ? 'mdi-loading mdi-spin' : 'mdi-check' }}
              </v-icon>
              <span>{{ s }}</span>
            </div>
          </div>
          <span v-if="m.text">{{ m.text }}</span>
          <span v-else-if="!m.steps || !m.steps.length" class="ai-typing"><span></span><span></span><span></span></span>
        </div>
        <v-icon v-if="m.role === 'user'" size="20" color="grey-darken-1" class="ai-msg-icon">mdi-account</v-icon>
      </div>
    </div>

    <!-- Composer -->
    <div class="ai-composer">
      <v-textarea
        v-model="draft"
        :placeholder="t('ai.placeholder')"
        variant="solo"
        rows="1"
        auto-grow
        max-rows="6"
        hide-details
        density="comfortable"
        :disabled="streaming"
        @keydown="onKeydown"
      />
      <v-btn v-if="streaming" icon="mdi-stop" color="error" variant="tonal" @click="stop" />
      <v-btn v-else icon="mdi-send" color="indigo" :disabled="!draft.trim()" @click="() => send()" />
    </div>
  </div>
</template>

<style scoped>
.ai-plugin { display: flex; flex-direction: column; gap: 16px; height: 100%; max-width: 1000px; margin: 0 auto; }
.ai-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.ai-title { display: flex; align-items: center; gap: 12px; }
.ai-title h1 { font-size: 1.25rem; font-weight: 600; margin: 0; }
.ai-sub { margin: 0; font-size: 0.85rem; opacity: 0.7; }
.ai-cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 12px; }
.ai-card { display: flex; align-items: center; gap: 12px; padding: 14px; cursor: pointer; transition: transform 0.12s ease; }
.ai-card:hover { transform: translateY(-2px); }
.ai-card-body { flex: 1; min-width: 0; }
.ai-card-title { font-weight: 600; font-size: 0.95rem; }
.ai-card-desc { font-size: 0.8rem; opacity: 0.7; }
.ai-card-arrow { opacity: 0.5; }
.ai-chat { flex: 1; overflow-y: auto; min-height: 220px; display: flex; flex-direction: column; gap: 12px; padding: 8px 4px; }
.ai-empty { margin: auto; text-align: center; opacity: 0.55; display: flex; flex-direction: column; align-items: center; gap: 8px; }
.ai-msg { display: flex; align-items: flex-start; gap: 8px; }
.ai-msg.user { justify-content: flex-end; }
.ai-msg-icon { margin-top: 6px; }
.ai-bubble { padding: 10px 14px; border-radius: 14px; max-width: 78%; white-space: pre-wrap; line-height: 1.5; font-size: 0.92rem; }
.ai-msg.assistant .ai-bubble { background: rgba(63, 81, 181, 0.08); border-top-left-radius: 4px; }
.ai-steps { display: flex; flex-direction: column; gap: 3px; margin-bottom: 6px; }
.ai-step { display: flex; align-items: center; gap: 6px; font-size: 0.8rem; opacity: 0.75; }
.ai-msg.user .ai-bubble { background: rgba(120, 120, 120, 0.14); border-top-right-radius: 4px; }
.ai-typing { display: inline-flex; gap: 4px; }
.ai-typing span { width: 6px; height: 6px; border-radius: 50%; background: currentColor; opacity: 0.4; animation: ai-blink 1.2s infinite; }
.ai-typing span:nth-child(2) { animation-delay: 0.2s; }
.ai-typing span:nth-child(3) { animation-delay: 0.4s; }
@keyframes ai-blink { 0%, 60%, 100% { opacity: 0.25; } 30% { opacity: 0.9; } }
.ai-composer { display: flex; align-items: flex-end; gap: 8px; }
.ai-composer :deep(.v-textarea) { flex: 1; }
</style>
