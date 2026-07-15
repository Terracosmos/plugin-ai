// Load the sibling index.css at runtime. Vite's library build emits it as a
// separate file but does NOT add `import './index.css'` to the JS entry — so
// when the host dynamic-imports this bundle the stylesheet never loads.
// Injecting a <link> resolved against import.meta.url keeps it path-agnostic
// and carries over the loader's `?v=<digest>` cache-busting query.
if (typeof document !== 'undefined') {
  const id = 'ligoj-plugin-ai-css'
  if (!document.getElementById(id)) {
    const link = document.createElement('link')
    link.id = id
    link.rel = 'stylesheet'
    const cssUrl = new URL(/* @vite-ignore */ './index.css', import.meta.url)
    const selfQuery = new URL(import.meta.url).search
    if (selfQuery) cssUrl.search = selfQuery
    link.href = cssUrl.href
    document.head.appendChild(link)
  }
}

/*
 * Plugin "ai" — Ligoj AI assistant (rights-aware chat, access diagnosis,
 * cost estimation, troubleshooting).
 *
 * Contract consumed by the Ligoj Vue host:
 *   - id / label / component / routes / install / feature / service / meta
 *
 * Authored as source — compiled to `/webjars/ai/vue/index.js` by Vite.
 * Shared host surface is imported from `@ligoj/host` (kept external so the
 * plugin and host share the same pinia / reactive instances).
 */
import { useI18nStore } from '@ligoj/host'
import AiPlugin from './AiPlugin.vue'
import service from './service.js'
import enMessages from './i18n/en.js'
import frMessages from './i18n/fr.js'

const routes = [{ path: '/ai', name: 'ai-home', component: AiPlugin }]

const features = {
  listProjects: service.listProjects,
  streamChat: service.streamChat,
}

export default {
  id: 'ai',
  label: 'AI Assistant',
  component: AiPlugin,
  routes,
  install({ router }) {
    const i18n = useI18nStore()
    i18n.merge(enMessages, 'en')
    i18n.merge(frMessages, 'fr')
    for (const route of routes) {
      router.addRoute(route)
    }
  },
  feature(action, ...args) {
    const fn = features[action]
    if (!fn) throw new Error(`Plugin "ai" has no feature "${action}"`)
    return fn(...args)
  },
  service,
  meta: { icon: 'mdi-robot', color: 'indigo' },
}

export { service }
