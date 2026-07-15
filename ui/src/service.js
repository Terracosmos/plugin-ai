/*
 * Service layer for the "ai" plugin — thin wrappers over the plugin's REST
 * API (`/rest/service/ai/*`). Rights are enforced server-side: every call is
 * scoped to the authenticated user's visibility.
 */
import { useApi } from '@ligoj/host'

// Ligoj is served under a context base (e.g. `/ligoj/`), both in the Vite dev
// server and in the production WAR. The plugin bundle is loaded from
// `<base>/main/ai/vue/index.js`, so we derive the base from our own module URL
// (going up main/ai/vue/) rather than hardcoding it — bare `/rest/` 404s.
const APP_BASE = new URL('../../../', import.meta.url).pathname
const REST = `${APP_BASE}rest/`

/**
 * Projects visible to the current user (socle of the assistant context).
 * @returns {Promise<Array<{name:string,pkey:string,description:string,subscriptions:number}>>}
 */
async function listProjects() {
  const { get } = useApi()
  return (await get(`${REST}service/ai/context/projects`)) || []
}

/**
 * Streams a chat answer as Server-Sent Events, invoking `onToken` for each
 * text fragment. Uses `fetch` directly (not the JSON helper) to consume the
 * response body as a stream.
 *
 * SSE frames carry two kinds of events: default (answer text) and `step`
 * (a rights-aware tool the agent is calling — surfaced for transparency).
 *
 * @param {{message:string, cardType?:string}} payload
 * @param {{onToken:(t:string)=>void, onStep?:(label:string)=>void, signal?:AbortSignal}} handlers
 * @returns {Promise<void>} resolves when the stream ends.
 */
async function streamChat({ message, cardType }, { onToken, onStep, signal } = {}) {
  const response = await fetch(`${REST}service/ai/chat`, {
    method: 'POST',
    credentials: 'include',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify({ message, cardType: cardType || null }),
    signal,
  })
  if (!response.ok || !response.body) {
    throw new Error(`AI chat failed: HTTP ${response.status}`)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''

  // SSE frames are separated by a blank line; within a frame, every `data:`
  // line contributes text (joined by newline). Parse incrementally so tokens
  // reach the UI as they arrive.
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })

    let sep
    while ((sep = buffer.indexOf('\n\n')) !== -1) {
      const frame = buffer.slice(0, sep)
      buffer = buffer.slice(sep + 2)
      const lines = frame.split('\n')
      const event = lines.find((l) => l.startsWith('event:'))?.slice(6).trim()
      const text = lines
        .filter((l) => l.startsWith('data:'))
        .map((l) => l.slice(l.startsWith('data: ') ? 6 : 5))
        .join('\n')
      if (!text) continue
      if (event === 'step') onStep?.(text)
      else onToken?.(text)
    }
  }
}

export default { listProjects, streamChat }
