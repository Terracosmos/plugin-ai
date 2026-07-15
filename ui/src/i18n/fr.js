// Traductions du plugin, fusionnées dans le store i18n du host à l'installation.
// Clés À PLAT (notation pointée) : le host configure vue-i18n sans traversal de chemin.
export default {
  'nav.ai': 'Copilote support',
  'ai.title': 'Copilote de support',
  'ai.subtitle':
    'Diagnostiquez les pannes : souscription en échec, outil DOWN, service qui ne répond plus — dans la limite de vos droits.',
  'ai.context': '{n} projet(s) visible(s)',
  'ai.empty': 'Choisissez un diagnostic ci-dessus ou décrivez votre problème.',
  'ai.placeholder': 'Décrivez le problème…  (Entrée pour envoyer, Maj+Entrée pour un saut de ligne)',
  'ai.error': 'Une erreur est survenue lors de la génération de la réponse.',
  'ai.card.health.title': 'État de santé',
  'ai.card.health.desc': 'Voir quelles souscriptions sont UP ou DOWN.',
  'ai.card.health.prompt':
    'Fais un état de santé de mes projets et signale toutes les souscriptions en échec (DOWN).',
  'ai.card.failure.title': 'Diagnostiquer une panne',
  'ai.card.failure.desc': 'Trouver la cause d’une souscription en échec.',
  'ai.card.failure.prompt':
    'Une de mes souscriptions ne fonctionne plus. Aide-moi à trouver laquelle, re-teste-la en direct et explique la cause probable.',
  'ai.card.tools.title': 'Statut des outils',
  'ai.card.tools.desc': 'Vérifier l’état des outils (nodes).',
  'ai.card.tools.prompt':
    'Quels outils (nodes) que je peux voir sont actuellement DOWN, et sur quels projets ont-ils un impact ?',
}
