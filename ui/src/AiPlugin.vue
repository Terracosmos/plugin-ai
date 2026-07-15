<script setup>
/*
 * Root shell for the "ai" plugin: a support copilot — capability cards that
 * seed a rights-aware prompt, plus a streaming, agentic chat. All data is
 * rights-scoped server-side; the UI never assumes visibility beyond the API.
 */
import { ref, onMounted, nextTick, computed } from 'vue'
import { useI18nStore } from '@ligoj/host'
import service from './service.js'

const i18n = useI18nStore()
const t = (k, ...a) => i18n.t(k, ...a)

const projects = ref([])
const messages = ref([]) // { role, text, steps }
const draft = ref('')
const streaming = ref(false)
const scroller = ref(null)
let abort = null

const cards = computed(() => [
  { type: 'health-check', icon: 'mdi-heart-pulse', grad: 'linear-gradient(135deg,#2dce89,#2dcecc)', titleKey: 'ai.card.health.title', descKey: 'ai.card.health.desc', promptKey: 'ai.card.health.prompt' },
  { type: 'diagnose-failure', icon: 'mdi-alert-decagram-outline', grad: 'linear-gradient(135deg,#fb6340,#e53935)', titleKey: 'ai.card.failure.title', descKey: 'ai.card.failure.desc', promptKey: 'ai.card.failure.prompt' },
  { type: 'tool-status', icon: 'mdi-server-network', grad: 'linear-gradient(135deg,#5e72e4,#825ee4)', titleKey: 'ai.card.tools.title', descKey: 'ai.card.tools.desc', promptKey: 'ai.card.tools.prompt' },
])

const hasConversation = computed(() => messages.value.length > 0)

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
        onStep: (label) => { assistant.steps.push(label); scrollToEnd() },
        onToken: (chunk) => { assistant.text += chunk; scrollToEnd() },
      },
    )
  } catch (e) {
    if (e.name !== 'AbortError') assistant.text += `\n\n_${t('ai.error')}_`
  } finally {
    streaming.value = false
    abort = null
  }
}

function stop() { abort?.abort() }

function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send() }
}
</script>

<template>
  <div class="lj-surface ai" :class="{ 'ai--chatting': hasConversation }">
    <div class="ai__glow" aria-hidden="true"></div>

    <!-- Hero -->
    <header class="ai__hero">
      <div class="ai__orb">
        <v-icon size="30" color="white">mdi-robot-outline</v-icon>
        <span class="ai__orb-ring"></span>
      </div>
      <div class="ai__intro">
        <h1 class="ai__title">{{ t('ai.title') }}</h1>
        <p class="ai__subtitle">{{ t('ai.subtitle') }}</p>
      </div>
      <div class="ai__ctx">
        <v-icon size="15">mdi-folder-eye-outline</v-icon>
        <span>{{ t('ai.context', { n: projects.length }) }}</span>
      </div>
    </header>

    <!-- Diagnostic cards -->
    <div class="ai__cards">
      <button
        v-for="(c, i) in cards"
        :key="c.type"
        class="ai__card"
        :style="{ '--grad': c.grad, animationDelay: (0.06 * i) + 's' }"
        :disabled="streaming"
        @click="runCard(c)"
      >
        <span class="ai__card-icon" :style="{ backgroundImage: c.grad }">
          <v-icon size="22" color="white">{{ c.icon }}</v-icon>
        </span>
        <span class="ai__card-body">
          <span class="ai__card-title">{{ t(c.titleKey) }}</span>
          <span class="ai__card-desc">{{ t(c.descKey) }}</span>
        </span>
        <v-icon size="18" class="ai__card-arrow">mdi-arrow-right</v-icon>
      </button>
    </div>

    <!-- Transcript -->
    <div ref="scroller" class="ai__chat">
      <div v-if="!hasConversation" class="ai__empty">
        <div class="ai__empty-orb"><v-icon size="30" color="white">mdi-message-text-outline</v-icon></div>
        <p>{{ t('ai.empty') }}</p>
      </div>

      <div v-for="(m, i) in messages" :key="i" class="ai__msg" :class="m.role">
        <div v-if="m.role === 'assistant'" class="ai__avatar ai__avatar--bot"><v-icon size="17" color="white">mdi-robot-outline</v-icon></div>
        <div class="ai__bubble">
          <div v-if="m.steps && m.steps.length" class="ai__steps">
            <div v-for="(s, si) in m.steps" :key="si" class="ai__step" :class="{ active: si === m.steps.length - 1 && !m.text }">
              <v-icon size="13">{{ si === m.steps.length - 1 && !m.text ? 'mdi-loading mdi-spin' : 'mdi-check-circle' }}</v-icon>
              <span>{{ s }}</span>
            </div>
          </div>
          <span v-if="m.text" class="ai__text">{{ m.text }}</span>
          <span v-else-if="!m.steps || !m.steps.length" class="ai__typing"><i></i><i></i><i></i></span>
        </div>
        <div v-if="m.role === 'user'" class="ai__avatar ai__avatar--me"><v-icon size="16" color="white">mdi-account</v-icon></div>
      </div>
    </div>

    <!-- Composer -->
    <div class="ai__composer">
      <div class="ai__field">
        <textarea
          v-model="draft"
          class="ai__input"
          rows="1"
          :placeholder="t('ai.placeholder')"
          :disabled="streaming"
          @keydown="onKeydown"
          @input="$event.target.style.height = 'auto'; $event.target.style.height = Math.min($event.target.scrollHeight, 160) + 'px'"
        ></textarea>
        <button v-if="streaming" class="ai__send ai__send--stop" @click="stop" :aria-label="'stop'">
          <v-icon size="20" color="white">mdi-stop</v-icon>
        </button>
        <button v-else class="ai__send" :disabled="!draft.trim()" @click="() => send()" :aria-label="'send'">
          <v-icon size="20" color="white">mdi-send</v-icon>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ai {
  --brand: linear-gradient(135deg, #5e72e4, #825ee4);
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
  max-width: 940px;
  margin: 0 auto;
  padding: 28px 24px 20px;
  overflow: hidden;
}
.ai__glow {
  position: absolute;
  top: -160px; left: 50%;
  width: 620px; height: 420px;
  transform: translateX(-50%);
  background: radial-gradient(closest-side, rgba(130, 94, 228, .28), rgba(94, 114, 228, .12) 55%, transparent 75%);
  filter: blur(20px);
  pointer-events: none;
  z-index: 0;
}
.ai > *:not(.ai__glow) { position: relative; z-index: 1; }

/* Hero */
.ai__hero {
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 16px;
}
.ai__orb {
  position: relative;
  width: 54px; height: 54px;
  border-radius: 50%;
  display: grid; place-items: center;
  background: var(--brand);
  box-shadow: 0 10px 26px -8px rgba(94, 114, 228, .6);
}
.ai__orb-ring {
  position: absolute; inset: -5px;
  border-radius: 50%;
  border: 2px solid rgba(130, 94, 228, .35);
  animation: ai-pulse 2.8s ease-out infinite;
}
@keyframes ai-pulse { 0% { transform: scale(1); opacity: .7 } 70% { transform: scale(1.25); opacity: 0 } 100% { opacity: 0 } }
.ai__title { margin: 0; font-size: 1.55rem; font-weight: 750; letter-spacing: -.02em; line-height: 1.1; color: var(--ink); }
.ai__subtitle { margin: 3px 0 0; font-size: .86rem; line-height: 1.45; color: var(--ink-3); max-width: 60ch; }
.ai__ctx {
  display: inline-flex; align-items: center; gap: 6px;
  padding: 7px 12px; border-radius: 999px;
  font-size: .78rem; font-weight: 600; white-space: nowrap;
  color: var(--ink-2);
  background: rgba(var(--v-theme-on-surface), .05);
  border: 1px solid rgba(var(--v-theme-on-surface), .08);
  backdrop-filter: blur(6px);
}

/* Cards */
.ai__cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 14px; }
.ai__card {
  --grad: var(--brand);
  position: relative;
  display: flex; align-items: center; gap: 14px; text-align: left;
  padding: 18px; cursor: pointer;
  border-radius: 22px;
  background: var(--surface);
  border: 1px solid rgba(var(--v-theme-on-surface), .09);
  box-shadow: var(--shadow);
  overflow: hidden;
  transition: transform .18s cubic-bezier(.2,.8,.2,1), box-shadow .18s, border-color .18s;
  animation: ai-rise .5s both cubic-bezier(.2,.8,.2,1);
}
.ai__card::before {
  content: ''; position: absolute; inset: 0;
  background: var(--grad); opacity: 0;
  transition: opacity .18s; z-index: 0;
}
.ai__card::after {
  content: ''; position: absolute; left: 0; top: 0; bottom: 0; width: 3px;
  background: var(--grad); opacity: .9;
}
.ai__card:hover:not(:disabled) { transform: translateY(-4px); box-shadow: var(--shadow-lg); border-color: transparent; }
.ai__card:hover:not(:disabled)::before { opacity: .06; }
.ai__card:disabled { opacity: .55; cursor: default; }
.ai__card > * { position: relative; z-index: 1; }
.ai__card-icon {
  flex: none; width: 46px; height: 46px; border-radius: 50%;
  display: grid; place-items: center;
  box-shadow: 0 8px 18px -8px rgba(0,0,0,.5);
}
.ai__card-body { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1; }
.ai__card-title { font-weight: 680; font-size: .96rem; color: var(--ink); }
.ai__card-desc { font-size: .8rem; line-height: 1.35; color: var(--ink-3); }
.ai__card-arrow { color: var(--ink-3); transition: transform .18s; }
.ai__card:hover:not(:disabled) .ai__card-arrow { transform: translateX(4px); color: var(--ink); }
@keyframes ai-rise { from { opacity: 0; transform: translateY(12px) } to { opacity: 1; transform: translateY(0) } }

/* Chat */
.ai__chat { flex: 1; overflow-y: auto; min-height: 200px; display: flex; flex-direction: column; gap: 14px; padding: 6px 2px; scrollbar-width: thin; }
.ai__empty { margin: auto; text-align: center; display: flex; flex-direction: column; align-items: center; gap: 14px; padding: 20px; }
.ai__empty-orb {
  width: 62px; height: 62px; border-radius: 50%; display: grid; place-items: center;
  background: var(--brand); opacity: .92;
  box-shadow: 0 16px 34px -12px rgba(94,114,228,.55);
}
.ai__empty p { margin: 0; font-size: .9rem; color: var(--ink-3); max-width: 34ch; }
.ai__msg { display: flex; align-items: flex-end; gap: 9px; animation: ai-rise .35s both; }
.ai__msg.user { justify-content: flex-end; }
.ai__avatar { flex: none; width: 32px; height: 32px; border-radius: 50%; display: grid; place-items: center; margin-bottom: 2px; }
.ai__avatar--bot { background: var(--brand); box-shadow: 0 6px 14px -6px rgba(94,114,228,.6); }
.ai__avatar--me { background: linear-gradient(135deg, #64748b, #475569); }
.ai__bubble {
  padding: 11px 16px; border-radius: 18px; max-width: 88%; width: fit-content;
  line-height: 1.55; font-size: .92rem; color: var(--ink);
  box-shadow: var(--shadow);
}
.ai__msg.assistant .ai__bubble { background: var(--surface); border: 1px solid rgba(var(--v-theme-on-surface), .08); border-bottom-left-radius: 5px; }
.ai__msg.user .ai__bubble { background: var(--brand); color: #fff; border-bottom-right-radius: 5px; box-shadow: 0 8px 20px -8px rgba(94,114,228,.55); }
.ai__text { white-space: pre-wrap; }
.ai__steps { display: flex; flex-direction: column; gap: 4px; margin-bottom: 8px; }
.ai__step { display: flex; align-items: center; gap: 7px; font-size: .8rem; color: var(--ink-3); }
.ai__step .v-icon { color: #2dce89; }
.ai__step.active { color: var(--ink-2); }
.ai__step.active .v-icon { color: #825ee4; }
.ai__typing { display: inline-flex; gap: 4px; padding: 2px 0; }
.ai__typing i { width: 7px; height: 7px; border-radius: 50%; background: var(--ink-3); animation: ai-blink 1.2s infinite; }
.ai__typing i:nth-child(2) { animation-delay: .2s; }
.ai__typing i:nth-child(3) { animation-delay: .4s; }
@keyframes ai-blink { 0%, 60%, 100% { opacity: .25; transform: translateY(0) } 30% { opacity: .95; transform: translateY(-2px) } }

/* Composer */
.ai__composer { padding-top: 4px; }
.ai__field {
  display: flex; align-items: flex-end; gap: 8px;
  padding: 8px 8px 8px 18px;
  border-radius: 22px;
  background: var(--surface);
  border: 1px solid rgba(var(--v-theme-on-surface), .12);
  box-shadow: var(--shadow);
  transition: border-color .18s, box-shadow .18s;
}
.ai__field:focus-within { border-color: rgba(130, 94, 228, .6); box-shadow: 0 0 0 4px rgba(130, 94, 228, .12); }
.ai__input {
  flex: 1; border: none; outline: none; resize: none; background: transparent;
  font: inherit; font-size: .95rem; line-height: 1.5; color: var(--ink);
  padding: 8px 0; max-height: 160px;
}
.ai__input::placeholder { color: var(--ink-3); }
.ai__send {
  flex: none; width: 44px; height: 44px; border-radius: 50%; cursor: pointer; border: none;
  display: grid; place-items: center;
  background: var(--brand);
  box-shadow: 0 8px 18px -8px rgba(94,114,228,.7);
  transition: transform .15s, opacity .15s, filter .15s;
}
.ai__send:hover:not(:disabled) { transform: scale(1.06); }
.ai__send:active:not(:disabled) { transform: scale(.96); }
.ai__send:disabled { opacity: .4; cursor: default; }
.ai__send--stop { background: linear-gradient(135deg, #ef5350, #b71c1c); box-shadow: 0 8px 18px -8px rgba(183,28,28,.6); }
</style>
