export default {
  nav: { ai: 'Assistant IA' },
  ai: {
    title: 'Assistant IA',
    subtitle: 'Posez vos questions sur vos projets, accès et coûts — dans la limite de vos droits.',
    context: '{n} projet(s) visible(s)',
    empty: 'Choisissez une carte ci-dessus ou posez une question.',
    placeholder: 'Écrivez votre question…  (Entrée pour envoyer, Maj+Entrée pour un saut de ligne)',
    error: 'Une erreur est survenue lors de la génération de la réponse.',
    card: {
      access: {
        title: "Diagnostic d'accès",
        desc: "Comprendre qui a accès à quoi, et pourquoi.",
        prompt: "Fais un diagnostic de mes accès : quels projets et souscriptions je peux voir, et via quels droits ?",
      },
      costs: {
        title: 'Estimation des coûts',
        desc: 'Estimer et expliquer les coûts cloud de vos projets.',
        prompt: 'Donne-moi une estimation des coûts cloud de mes projets visibles et les principaux postes de dépense.',
      },
      trouble: {
        title: 'Dépannage',
        desc: 'Identifier et résoudre un problème sur un service.',
        prompt: "Aide-moi à diagnostiquer un problème sur l'un de mes services : par où commencer ?",
      },
    },
  },
}
