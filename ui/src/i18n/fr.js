export default {
  nav: { ai: 'Copilote support' },
  ai: {
    title: 'Copilote de support',
    subtitle: 'Diagnostiquez les pannes : souscription en échec, outil DOWN, service qui ne répond plus — dans la limite de vos droits.',
    context: '{n} projet(s) visible(s)',
    empty: 'Choisissez un diagnostic ci-dessus ou décrivez votre problème.',
    placeholder: 'Décrivez le problème…  (Entrée pour envoyer, Maj+Entrée pour un saut de ligne)',
    error: 'Une erreur est survenue lors de la génération de la réponse.',
    card: {
      health: {
        title: 'État de santé',
        desc: 'Voir quelles souscriptions sont UP ou DOWN.',
        prompt: 'Fais un état de santé de mes projets et signale toutes les souscriptions en échec (DOWN).',
      },
      failure: {
        title: 'Diagnostiquer une panne',
        desc: 'Trouver la cause d’une souscription en échec.',
        prompt: "Une de mes souscriptions ne fonctionne plus. Aide-moi à trouver laquelle, re-teste-la en direct et explique la cause probable.",
      },
      tools: {
        title: 'Statut des outils',
        desc: 'Vérifier l’état des outils (nodes).',
        prompt: 'Quels outils (nodes) que je peux voir sont actuellement DOWN, et sur quels projets ont-ils un impact ?',
      },
    },
  },
}
