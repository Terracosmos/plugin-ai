export default {
  nav: { ai: 'AI Assistant' },
  ai: {
    title: 'AI Assistant',
    subtitle: 'Ask about your projects, access and costs — within the limits of your rights.',
    context: '{n} visible project(s)',
    empty: 'Pick a card above or ask a question.',
    placeholder: 'Type your question…  (Enter to send, Shift+Enter for a new line)',
    error: 'An error occurred while generating the answer.',
    card: {
      access: {
        title: 'Access diagnosis',
        desc: 'Understand who has access to what, and why.',
        prompt: 'Diagnose my access: which projects and subscriptions can I see, and through which rights?',
      },
      costs: {
        title: 'Cost estimation',
        desc: 'Estimate and explain the cloud costs of your projects.',
        prompt: 'Give me an estimate of the cloud costs of my visible projects and the main spending items.',
      },
      trouble: {
        title: 'Troubleshooting',
        desc: 'Identify and resolve an issue on a service.',
        prompt: 'Help me diagnose an issue on one of my services: where should I start?',
      },
    },
  },
}
