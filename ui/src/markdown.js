/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */

/**
 * Minimal, dependency-free Markdown renderer for the assistant chat bubbles.
 *
 * Safety: the whole source is HTML-escaped BEFORE any tag is generated, so the
 * produced HTML can only contain tags emitted by this renderer — never markup
 * coming from the model output. Links are restricted to http(s).
 *
 * Supported subset (what the system prompt allows the model to use):
 * headings (#..####), bold, italic, inline code, fenced code blocks,
 * unordered/ordered lists, horizontal rules, http(s) links.
 */

const escapeHtml = (s) => s
  .replace(/&/g, '&amp;')
  .replace(/</g, '&lt;')
  .replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;')
  .replace(/'/g, '&#39;')

const inline = (text) => text
  // Inline code first: its content should not be styled further.
  .replace(/`([^`]+)`/g, '<code>$1</code>')
  .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  .replace(/(^|[\s(])\*([^*\s][^*]*)\*/g, '$1<em>$2</em>')
  .replace(/\[([^\]]+)\]\((https?:[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>')

export function renderMarkdown(source) {
  const lines = escapeHtml(source ?? '').split(/\r?\n/)
  const html = []
  let list = null // 'ul' | 'ol'
  let inCode = false
  const closeList = () => {
    if (list) {
      html.push(`</${list}>`)
      list = null
    }
  }
  for (const raw of lines) {
    const line = raw.trimEnd()
    if (line.startsWith('```')) {
      closeList()
      html.push(inCode ? '</code></pre>' : '<pre><code>')
      inCode = !inCode
      continue
    }
    if (inCode) {
      html.push(`${raw}\n`)
      continue
    }
    const heading = /^(#{1,4})\s+(.*)$/.exec(line)
    if (heading) {
      closeList()
      html.push(`<div class="md-h md-h${heading[1].length}">${inline(heading[2])}</div>`)
      continue
    }
    if (/^(---+|\*\*\*|___)\s*$/.test(line)) {
      closeList()
      html.push('<hr>')
      continue
    }
    const ul = /^[-*]\s+(.*)$/.exec(line)
    if (ul) {
      if (list !== 'ul') {
        closeList()
        html.push('<ul>')
        list = 'ul'
      }
      html.push(`<li>${inline(ul[1])}</li>`)
      continue
    }
    const ol = /^\d+[.)]\s+(.*)$/.exec(line)
    if (ol) {
      if (list !== 'ol') {
        closeList()
        html.push('<ol>')
        list = 'ol'
      }
      html.push(`<li>${inline(ol[1])}</li>`)
      continue
    }
    closeList()
    if (line !== '') {
      html.push(`<p>${inline(line)}</p>`)
    }
  }
  if (inCode) {
    html.push('</code></pre>')
  }
  closeList()
  return html.join('')
}
