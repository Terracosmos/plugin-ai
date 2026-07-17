<script setup>
/*
 * Root shell for the "ai" plugin: a support copilot — capability cards that
 * seed a rights-aware prompt, plus a streaming, agentic chat. All data is
 * rights-scoped server-side; the UI never assumes visibility beyond the API.
 *
 * Visual direction: refined / premium SaaS — white-dominant, soft tinted
 * accents, thin borders, restrained motion.
 */
import { ref, onMounted, nextTick, computed } from 'vue'
import { useI18nStore } from '@ligoj/host'
import service from './service.js'
import { renderMarkdown } from './markdown.js'

const i18n = useI18nStore()
const t = (k, ...a) => i18n.t(k, ...a)

const projects = ref([])
const messages = ref([]) // { role, text, steps }
const draft = ref('')
const streaming = ref(false)
const scroller = ref(null)
let abort = null

const cards = computed(() => [
  { type: 'health-check', icon: 'mdi-heart-pulse', color: '#12b76a', titleKey: 'ai.card.health.title', descKey: 'ai.card.health.desc', promptKey: 'ai.card.health.prompt' },
  { type: 'diagnose-failure', icon: 'mdi-alert-decagram-outline', color: '#f04438', titleKey: 'ai.card.failure.title', descKey: 'ai.card.failure.desc', promptKey: 'ai.card.failure.prompt' },
  { type: 'tool-status', icon: 'mdi-server-network', color: '#5e72e4', titleKey: 'ai.card.tools.title', descKey: 'ai.card.tools.desc', promptKey: 'ai.card.tools.prompt' },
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

/*
 * Typewriter: the backend sends the answer in large chunks (non-stream model
 * calls — the fast path on Ollama); the UI drains them progressively so the
 * text still writes itself word-by-word, without adding meaningful delay.
 */
const TYPE_INTERVAL_MS = 16
const TYPE_CHARS_PER_TICK = 7 // ~440 chars/s

function drainTyped(assistant, state) {
  if (state.timer) return
  state.timer = setInterval(() => {
    if (state.queue.length) {
      assistant.text += state.queue.slice(0, TYPE_CHARS_PER_TICK)
      state.queue = state.queue.slice(TYPE_CHARS_PER_TICK)
      scrollToEnd()
    } else if (state.closed) {
      clearInterval(state.timer)
      state.timer = null
      streaming.value = false
    }
  }, TYPE_INTERVAL_MS)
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

  const typed = { queue: '', timer: null, closed: false }
  abort = new AbortController()
  try {
    await service.streamChat(
      { message: text, cardType },
      {
        signal: abort.signal,
        onStep: (label) => { assistant.steps.push(label); scrollToEnd() },
        onToken: (chunk) => { typed.queue += chunk; drainTyped(assistant, typed) },
      },
    )
  } catch (e) {
    if (e.name !== 'AbortError') typed.queue += `\n\n_${t('ai.error')}_`
  } finally {
    typed.closed = true
    abort = null
    if (!typed.timer) {
      // Nothing queued (e.g. immediate error): release the composer now.
      streaming.value = false
    }
  }
}

function stop() { abort?.abort() }

function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send() }
}
</script>

<template>
  <div class="lj-surface ai">
    <!-- Header -->
    <header class="ai__head">
      <div class="ai__mark"><v-icon size="22" color="white">mdi-robot-outline</v-icon></div>
      <div class="ai__head-text">
        <h1 class="ai__title">{{ t('ai.title') }}</h1>
        <p class="ai__subtitle">{{ t('ai.subtitle') }}</p>
      </div>
      <div class="ai__ctx">
        <v-icon size="14">mdi-folder-eye-outline</v-icon>
        <span>{{ t('ai.context', { n: projects.length }) }}</span>
      </div>
    </header>

    <!-- Diagnostic cards -->
    <div class="ai__cards">
      <button
        v-for="(c, i) in cards"
        :key="c.type"
        class="ai__card"
        :style="{ '--c': c.color, animationDelay: (0.05 * i) + 's' }"
        :disabled="streaming"
        @click="runCard(c)"
      >
        <span class="ai__card-icon"><v-icon size="20" :color="c.color">{{ c.icon }}</v-icon></span>
        <span class="ai__card-body">
          <span class="ai__card-title">{{ t(c.titleKey) }}</span>
          <span class="ai__card-desc">{{ t(c.descKey) }}</span>
        </span>
        <v-icon size="17" class="ai__card-arrow">mdi-arrow-right</v-icon>
      </button>
    </div>

    <!-- Transcript -->
    <div ref="scroller" class="ai__chat">
      <div v-if="!hasConversation" class="ai__empty">
        <div class="ai__empty-mark"><v-icon size="24" color="#5e72e4">mdi-message-text-outline</v-icon></div>
        <p>{{ t('ai.empty') }}</p>
      </div>

      <div v-for="(m, i) in messages" :key="i" class="ai__msg" :class="m.role">
        <div v-if="m.role === 'assistant'" class="ai__avatar ai__avatar--bot"><v-icon size="16" color="white">mdi-robot-outline</v-icon></div>
        <div class="ai__bubble">
          <div v-if="m.steps && m.steps.length" class="ai__steps">
            <div v-for="(s, si) in m.steps" :key="si" class="ai__step" :class="{ active: si === m.steps.length - 1 && !m.text }">
              <v-icon size="13">{{ si === m.steps.length - 1 && !m.text ? 'mdi-loading mdi-spin' : 'mdi-check-circle' }}</v-icon>
              <span>{{ s }}</span>
            </div>
          </div>
          <!-- Assistant: Markdown subset, escaped-then-rendered in markdown.js (safe v-html). -->
          <div v-if="m.text && m.role === 'assistant'" class="ai__text ai__md" v-html="renderMarkdown(m.text)"></div>
          <span v-else-if="m.text" class="ai__text">{{ m.text }}</span>
          <span v-else-if="!m.steps || !m.steps.length" class="ai__typing"><i></i><i></i><i></i></span>
        </div>
        <div v-if="m.role === 'user'" class="ai__avatar ai__avatar--me"><v-icon size="15" color="white">mdi-account</v-icon></div>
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
        <button v-if="streaming" class="ai__send ai__send--stop" @click="stop" aria-label="stop">
          <v-icon size="19" color="white">mdi-stop</v-icon>
        </button>
        <button v-else class="ai__send" :disabled="!draft.trim()" @click="() => send()" aria-label="send">
          <v-icon size="19" color="white">mdi-arrow-up</v-icon>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ai {
  --accent: #5e72e4;
  display: flex;
  flex-direction: column;
  gap: 22px;
  height: 100%;
  max-width: 860px;
  margin: 0 auto;
  padding: 30px 24px 20px;
}

/* Header */
.ai__head { display: grid; grid-template-columns: auto 1fr auto; align-items: center; gap: 15px; }
.ai__mark {
  width: 46px; height: 46px; border-radius: 13px; display: grid; place-items: center;
  background: linear-gradient(140deg, #6a7cf0, #5e72e4);
  box-shadow: 0 6px 16px -6px rgba(94, 114, 228, .5);
}
.ai__title { margin: 0; font-size: 1.4rem; font-weight: 700; letter-spacing: -.02em; line-height: 1.15; color: var(--ink); }
.ai__subtitle { margin: 2px 0 0; font-size: .85rem; line-height: 1.5; color: var(--ink-3); max-width: 62ch; }
.ai__ctx {
  display: inline-flex; align-items: center; gap: 6px; white-space: nowrap;
  padding: 6px 12px; border-radius: 999px; font-size: .77rem; font-weight: 600;
  color: var(--ink-2);
  background: rgba(var(--v-theme-on-surface), .04);
  border: 1px solid rgba(var(--v-theme-on-surface), .09);
}

/* Cards */
.ai__cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 12px; }
.ai__card {
  --c: var(--accent);
  display: flex; align-items: center; gap: 12px; text-align: left;
  padding: 16px 15px; cursor: pointer;
  border-radius: 16px;
  background: var(--surface);
  border: 1px solid rgba(var(--v-theme-on-surface), .10);
  transition: transform .16s ease, box-shadow .16s ease, border-color .16s ease;
  animation: ai-rise .45s both cubic-bezier(.2,.8,.2,1);
}
.ai__card:hover:not(:disabled) {
  transform: translateY(-3px);
  border-color: color-mix(in srgb, var(--c) 45%, transparent);
  box-shadow: 0 12px 26px -14px color-mix(in srgb, var(--c) 65%, transparent);
}
.ai__card:disabled { opacity: .55; cursor: default; }
.ai__card-icon {
  flex: none; width: 40px; height: 40px; border-radius: 50%;
  display: grid; place-items: center;
  background: color-mix(in srgb, var(--c) 13%, transparent);
}
.ai__card-body { display: flex; flex-direction: column; gap: 3px; min-width: 0; flex: 1; }
.ai__card-title {
  font-weight: 650; font-size: .92rem; color: var(--ink);
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.ai__card-desc {
  font-size: .79rem; line-height: 1.4; color: var(--ink-3);
  display: -webkit-box; -webkit-line-clamp: 2; line-clamp: 2; -webkit-box-orient: vertical;
  overflow: hidden; min-height: 2.24em;
}
.ai__card-arrow { color: var(--ink-3); opacity: .5; transition: transform .16s, opacity .16s, color .16s; }
.ai__card:hover:not(:disabled) .ai__card-arrow { transform: translateX(3px); opacity: 1; color: var(--c); }
@keyframes ai-rise { from { opacity: 0; transform: translateY(10px) } to { opacity: 1; transform: translateY(0) } }

/* Chat */
.ai__chat { flex: 1; overflow-y: auto; min-height: 160px; display: flex; flex-direction: column; gap: 14px; padding: 4px 2px; scrollbar-width: thin; }
.ai__empty { margin: auto; text-align: center; display: flex; flex-direction: column; align-items: center; gap: 12px; padding: 16px; }
.ai__empty-mark {
  width: 52px; height: 52px; border-radius: 50%; display: grid; place-items: center;
  background: rgba(94, 114, 228, .10);
}
.ai__empty p { margin: 0; font-size: .88rem; color: var(--ink-3); max-width: 32ch; line-height: 1.5; }
.ai__msg { display: flex; align-items: flex-end; gap: 9px; animation: ai-rise .3s both; }
.ai__msg.user { justify-content: flex-end; }
.ai__avatar { flex: none; width: 30px; height: 30px; border-radius: 50%; display: grid; place-items: center; margin-bottom: 2px; }
.ai__avatar--bot { background: linear-gradient(140deg, #6a7cf0, #5e72e4); }
.ai__avatar--me { background: rgba(var(--v-theme-on-surface), .18); }
.ai__bubble {
  padding: 11px 15px; border-radius: 16px; max-width: 90%; width: fit-content;
  line-height: 1.55; font-size: .92rem; color: var(--ink);
}
.ai__msg.assistant .ai__bubble {
  background: var(--surface);
  border: 1px solid rgba(var(--v-theme-on-surface), .09);
  border-bottom-left-radius: 5px;
}
.ai__msg.user .ai__bubble {
  background: var(--accent); color: #fff; border-bottom-right-radius: 5px;
}
.ai__text { white-space: pre-wrap; }

/* Rendered Markdown (assistant bubbles) — sober typography, chat-bubble scale. */
.ai__md { white-space: normal; }
.ai__md :deep(p) { margin: 0 0 7px; }
.ai__md :deep(p:last-child) { margin-bottom: 0; }
.ai__md :deep(.md-h) { font-weight: 700; margin: 12px 0 6px; color: var(--ink); }
.ai__md :deep(.md-h:first-child) { margin-top: 0; }
.ai__md :deep(.md-h1), .ai__md :deep(.md-h2) { font-size: 1.02rem; }
.ai__md :deep(.md-h3) { font-size: .97rem; }
.ai__md :deep(.md-h4) { font-size: .92rem; color: var(--ink-2); }
.ai__md :deep(ul), .ai__md :deep(ol) { margin: 0 0 7px; padding-left: 1.25em; }
.ai__md :deep(li) { margin: 3px 0; }
.ai__md :deep(code) {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: .84em;
  padding: 1px 6px; border-radius: 6px;
  background: rgba(var(--v-theme-on-surface), .06);
  border: 1px solid rgba(var(--v-theme-on-surface), .08);
}
.ai__md :deep(pre) {
  margin: 7px 0; padding: 11px 13px; border-radius: 10px; overflow-x: auto;
  background: rgba(var(--v-theme-on-surface), .05);
  border: 1px solid rgba(var(--v-theme-on-surface), .08);
}
.ai__md :deep(pre code) { padding: 0; border: none; background: none; white-space: pre; }
.ai__md :deep(hr) { border: none; border-top: 1px solid rgba(var(--v-theme-on-surface), .10); margin: 11px 0; }
.ai__md :deep(a) { color: var(--accent); text-decoration: none; }
.ai__md :deep(a:hover) { text-decoration: underline; }
.ai__steps { display: flex; flex-direction: column; gap: 4px; margin-bottom: 7px; }
.ai__step { display: flex; align-items: center; gap: 7px; font-size: .8rem; color: var(--ink-3); }
.ai__step .v-icon { color: #12b76a; }
.ai__step.active { color: var(--ink-2); }
.ai__step.active .v-icon { color: var(--accent); }
.ai__typing { display: inline-flex; gap: 4px; padding: 3px 0; }
.ai__typing i { width: 6px; height: 6px; border-radius: 50%; background: var(--ink-3); animation: ai-blink 1.2s infinite; }
.ai__typing i:nth-child(2) { animation-delay: .2s; }
.ai__typing i:nth-child(3) { animation-delay: .4s; }
@keyframes ai-blink { 0%, 60%, 100% { opacity: .25 } 30% { opacity: .9 } }

/* Composer */
.ai__field {
  display: flex; align-items: flex-end; gap: 8px;
  padding: 7px 7px 7px 18px;
  border-radius: 24px;
  background: var(--surface);
  border: 1px solid rgba(var(--v-theme-on-surface), .13);
  transition: border-color .16s, box-shadow .16s;
}
.ai__field:focus-within { border-color: color-mix(in srgb, var(--accent) 55%, transparent); box-shadow: 0 0 0 4px rgba(94, 114, 228, .10); }
.ai__input {
  flex: 1; border: none; outline: none; resize: none; background: transparent;
  font: inherit; font-size: .94rem; line-height: 1.5; color: var(--ink);
  padding: 8px 0; max-height: 160px;
}
.ai__input::placeholder { color: var(--ink-3); }
.ai__send {
  flex: none; width: 40px; height: 40px; border-radius: 50%; cursor: pointer; border: none;
  display: grid; place-items: center;
  background: var(--accent);
  transition: transform .14s, opacity .14s, background .14s;
}
.ai__send:hover:not(:disabled) { transform: scale(1.05); background: #4f61d4; }
.ai__send:active:not(:disabled) { transform: scale(.95); }
.ai__send:disabled { opacity: .35; cursor: default; }
.ai__send--stop { background: #f04438; }
.ai__send--stop:hover { background: #d92d20; }
</style>
