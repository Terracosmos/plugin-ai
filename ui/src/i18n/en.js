export default {
  nav: { ai: 'Support copilot' },
  ai: {
    title: 'Support copilot',
    subtitle: 'Diagnose failures: failing subscription, tool DOWN, unresponsive service — within the limits of your rights.',
    context: '{n} visible project(s)',
    empty: 'Pick a diagnosis above or describe your problem.',
    placeholder: 'Describe the problem…  (Enter to send, Shift+Enter for a new line)',
    error: 'An error occurred while generating the answer.',
    card: {
      health: {
        title: 'Health check',
        desc: 'See which subscriptions are UP or DOWN.',
        prompt: 'Run a health check on my projects and flag every failing (DOWN) subscription.',
      },
      failure: {
        title: 'Diagnose a failure',
        desc: 'Find the cause of a failing subscription.',
        prompt: 'One of my subscriptions is broken. Help me find which one, re-test it live, and explain the likely cause.',
      },
      tools: {
        title: 'Tool status',
        desc: 'Check the state of tools (nodes).',
        prompt: 'Which tools (nodes) I can see are currently DOWN, and which projects do they impact?',
      },
    },
  },
}
