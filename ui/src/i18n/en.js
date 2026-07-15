// Plugin translations, merged into the host i18n store at install time.
// FLAT keys (dotted notation): the host configures vue-i18n without path traversal.
export default {
  'nav.ai': 'Support copilot',
  'ai.title': 'Support copilot',
  'ai.subtitle':
    'Diagnose failures: failing subscription, tool DOWN, unresponsive service — within the limits of your rights.',
  'ai.context': '{n} visible project(s)',
  'ai.empty': 'Pick a diagnosis above or describe your problem.',
  'ai.placeholder': 'Describe the problem…  (Enter to send, Shift+Enter for a new line)',
  'ai.error': 'An error occurred while generating the answer.',
  'ai.card.health.title': 'Health check',
  'ai.card.health.desc': 'See which subscriptions are UP or DOWN.',
  'ai.card.health.prompt': 'Run a health check on my projects and flag every failing (DOWN) subscription.',
  'ai.card.failure.title': 'Diagnose a failure',
  'ai.card.failure.desc': 'Find the cause of a failing subscription.',
  'ai.card.failure.prompt':
    'One of my subscriptions is broken. Help me find which one, re-test it live, and explain the likely cause.',
  'ai.card.tools.title': 'Tool status',
  'ai.card.tools.desc': 'Check the state of tools (nodes).',
  'ai.card.tools.prompt': 'Which tools (nodes) I can see are currently DOWN, and which projects do they impact?',
}
