# Plugin AI pour Ligoj — Documentation

> Assistant IA intégré à Ligoj, **rights-aware** (respecte les droits de l'utilisateur connecté),
> **100 % local** (serveur d'inférence auto-hébergé OpenAI-compatible : Ollama, vLLM, LM Studio…),
> avec un chat **agentique streamé**. Aucune donnée ne quitte la plateforme.
>
> Positionnement : **copilote de support / exploitation**. Il aide à diagnostiquer les problèmes
> opérationnels — souscription en échec, outil (node) DOWN, service qui ne répond plus.
>
> Ce n'est pas un simple chatbot : c'est un **agent** qui appelle lui-même des **outils rights-aware**
> pour interroger l'état réel de la plateforme (santé des souscriptions, re-test live, statut des
> outils), avec les étapes d'outillage affichées en direct pour la transparence.
>
> Statut : **socle agentique vérifié** — backend compile (`mvn compile`, `BUILD SUCCESS` contre le
> vrai socle Ligoj, appel API en HTTP brut), UI build (`vite build`), câblage hôte en place.
> Prochaines briques : serveur MCP, outil coûts (via plugin-prov), actions.

---

## 1. Vision

Ligoj gère les services et coûts cloud d'une DSI (projets, souscriptions, utilisateurs, droits).
Le plugin AI ajoute un **assistant conversationnel** qui répond aux questions des utilisateurs
**dans la limite stricte de ce qu'ils ont le droit de voir**, en s'appuyant sur les données réelles
de la plateforme plutôt que sur des connaissances générales.

Trois diagnostics prioritaires (les « cartes » de l'UI) :

| Carte | Ce qu'elle fait |
|---|---|
| **État de santé** | Liste les souscriptions UP/DOWN de vos projets. |
| **Diagnostiquer une panne** | Trouve la souscription en échec, la re-teste en direct, explique la cause. |
| **Statut des outils** | Repère les outils (nodes) actuellement DOWN et leur impact. |

Principe directeur : **l'assistant ne voit jamais plus que l'utilisateur.** Toute donnée injectée
dans le contexte du modèle passe par les requêtes de visibilité déjà en place dans Ligoj.

---

## 2. Architecture

```
┌──────────────────────────── Navigateur ────────────────────────────┐
│  UI Vue (plugin "ai")                                               │
│  AiPlugin.vue ── cartes + chat streamé (SSE)                        │
│        │  service.js : GET /context/projects · POST /chat (stream) │
└────────┼───────────────────────────────────────────────────────────┘
         │  /rest/service/ai/*   (cookie de session, credentials: include)
┌────────▼───────────────────────────────────────────────────────────┐
│  Backend — module Maven "plugin-ai"  (Spring + JAX-RS/CXF)         │
│                                                                     │
│  AiResource   @Path("/service/ai")   BOUCLE D'AGENT (SSE)          │
│     │   modèle ⇄ outils jusqu'à la réponse finale                  │
│     ├─ AiToolbox         ← OUTILS rights-aware appelés par le modèle│
│     │      list_projects · check_project_health · refresh_subscr.  │
│     │      · get_subscription_history · get_task_status            │
│     │      · get_tool_status (statut/visibilité Ligoj, par login)  │
│     ├─ AiContextService  ← contexte projets (pour l'UI)            │
│     ├─ AiClient          ← client HTTP brut (JDK) de l'API Messages│
│     └─ AiConfiguration   ← lit la config (ConfigurationResource)   │
│  AiPluginResource   FeaturePlugin "service:ai" + node.csv          │
└────────┼───────────────────────────────────────────────────────────┘
         │  HTTP brut (java.net.http, JDK) — /v1/chat/completions, tool use
┌────────▼───────────────────────────────────────────────────────────┐
│  Serveur d'inférence LOCAL OpenAI-compatible                       │
│  Ollama (défaut, localhost:11434 ou conteneur "ollama") · vLLM ·   │
│  LM Studio · llama.cpp server · passerelle d'entreprise            │
└─────────────────────────────────────────────────────────────────────┘
```

**Pourquoi ce découpage** : c'est celui des autres plugins Ligoj (`plugin-prov`, `plugin-id`) —
un module Maven autonome (nouveau dépôt git), une feature `service:*`, une resource JAX-RS, une UI
Vue buildée en bundle et servie via `/webjars/<id>/vue/index.js`. Rien d'exotique : le plugin
s'insère dans les mécanismes existants (PluginsClassLoader, registry front, i18n store).

---

## 3. Arborescence du dépôt

```
plugin-ai/
├── pom.xml                        # module Maven, parent plugin-parent 4.3.2, ZÉRO dép externe
├── README.md
├── docs/plugin-ai.md              # ce document
├── src/main/
│   ├── java/org/ligoj/app/plugin/ai/
│   │   ├── AiPluginResource.java  # FeaturePlugin "service:ai" (+ node.csv)
│   │   ├── AiConfiguration.java   # config local-first (secrets via ConfigurationResource)
│   │   ├── AiClient.java          # client HTTP brut OpenAI-compatible (JDK HttpClient)
│   │   ├── AiToolbox.java         # OUTILS rights-aware appelés par l'agent (tool use)
│   │   ├── AiContextService.java  # contexte RIGHTS-AWARE (projets visibles, pour l'UI)
│   │   ├── AiChatRequest.java     # DTO de requête chat
│   │   └── AiResource.java        # REST : /context/projects + /chat (boucle d'agent, SSE)
│   └── resources/csv/node.csv     # déclaration du node "service:ai"
└── ui/                            # UI Vue (bundle Vite)
    ├── package.json · vite.config.js
    └── src/
        ├── index.js               # contrat plugin (id/label/component/routes/install…)
        ├── AiPlugin.vue           # shell : cartes + chat streamé
        ├── service.js             # appels REST + parseur SSE
        └── i18n/{fr,en}.js
```

Le bundle UI est généré par `npm run build` vers
`src/main/resources/META-INF/resources/webjars/ai/vue/index.js` (git-ignoré, reconstruit au build).

---

## 4. Configuration

Toutes les clés vivent dans la **configuration applicative Ligoj** (`ConfigurationResource`, table
`ligoj_system_configuration`), qui **chiffre les valeurs sensibles**. Préfixe : `service:ai:`.

| Clé | Défaut | Rôle |
|---|---|---|
| `service:ai:base-url` | `http://localhost:11434` | Endpoint du serveur d'inférence OpenAI-compatible. Conteneur : `http://ollama:11434` |
| `service:ai:model` | `qwen3:30b-instruct` | Identifiant du modèle. **Tool calling requis, et modèle NON-thinking requis** (voir « Choix du modèle ») |
| `service:ai:api-key` | — | Jeton Bearer **optionnel** (passerelle authentifiée) — **chiffré**. Inutile pour Ollama local |
| `service:ai:max-tokens` | `4096` | Plafond de tokens en sortie |
| `service:ai:reasoning-effort` | `none` | Effort de raisonnement (modèles « thinking ») : `none` = aucune génération de réflexion, tours d'agent x3-5 plus rapides, tool calling fiable. Vide = paramètre non envoyé (passerelle stricte). Honoré par Ollama en non-stream uniquement — d'où des appels non streamés |

Réglage via l'écran **Système → Configuration** de Ligoj, ou par l'API
`PUT /rest/system/configuration`. Avec un Ollama local sur le port par défaut, **aucune
configuration n'est requise** : les défauts suffisent.

### Serveur d'inférence

Le plugin parle le protocole **OpenAI chat completions** (`POST /v1/chat/completions`, tool
calling) : une seule implémentation couvre **Ollama** (défaut), **vLLM**, **LM Studio**,
**llama.cpp server** et les passerelles d'entreprise (LiteLLM…).

- **Dev (macOS)** : `brew install ollama && brew services start ollama && ollama pull qwen3:14b`.
  Docker sur macOS n'a pas accès au GPU Apple (pas de passthrough Metal) → en local, préférer
  Ollama natif.
- **Production (stack Docker Ligoj)** : couche compose optionnelle `compose-ai.yml` du dépôt hôte —
  service `ollama` sur le réseau interne + init one-shot qui pré-télécharge le modèle
  (`LIGOJ_AI_MODEL`). GPU NVIDIA via le bloc `deploy` commenté. Les postes DSI n'installent rien :
  l'inférence vit dans la stack serveur.
- **Choix du modèle — deux exigences** : bon **tool calling** (arguments `subscriptionId`, `pkey` à
  respecter) et surtout **modèle NON-thinking**. Verdict du banc d'essai du 17/07/2026 (M1 Max) :

  | Modèle | Tour d'outil (chaud) | Synthèse | Verdict |
  |---|---|---|---|
  | `qwen3:30b-instruct` *(défaut)* | ~1 s | ~2 s, français sobre | **Recommandé** — MoE non-thinking |
  | `mistral-small3.2` | ~9 s | ~19 s, propre | Correct mais dense = lent |
  | `qwen3:14b` / `qwen3:30b-a3b` (thinking) | 3-7 s | **polluée** | À éviter : privés de leur bloc `<think>`, ils « pensent à voix haute » en anglais dans la réponse finale, et aucun paramètre Ollama ne l'empêche proprement |
- **Latence — réglages serveur Ollama qui changent tout** (appliqués dans `compose-ai.yml`) :
  `OLLAMA_KEEP_ALIVE=-1` (modèle maintenu en mémoire : sans lui, ~19 s de rechargement après 5 min
  d'inactivité) et `OLLAMA_CONTEXT_LENGTH=16384` (sans lui, Ollama alloue le contexte maximal du
  modèle — 256k → 44 Go et chargement lent ; 16k suffit largement à la boucle d'agent → 19 Go,
  chargement ~3 s). Côté plugin, `reasoning-effort=none` supprime les tokens de réflexion.

---

## 5. API REST

Base : `/rest/service/ai`. Authentification : session Ligoj (cookie). Droits : appliqués côté serveur.

### `GET /service/ai/context/projects`
Projets **visibles par l'utilisateur courant**. Réponse :
```json
[ { "name": "Projet A", "pkey": "proj-a", "description": "...", "subscriptions": 3 } ]
```

### `POST /service/ai/chat` — boucle d'agent
Corps :
```json
{ "message": "Quels sont mes accès ?", "cardType": "diagnose-access" }
```
`cardType` est optionnel (`diagnose-access` | `cloud-costs` | `troubleshooting` | `null`).

Réponse : flux **Server-Sent Events** (`text/event-stream`) avec **deux types d'événements** :
- `event: step` — le modèle appelle un outil rights-aware (affiché en direct dans l'UI, ex.
  « Consultation de tes projets… »).
- *(défaut)* `data:` — un fragment de la **réponse finale**.

Côté serveur, `AiResource` exécute la boucle : le modèle décide quels outils appeler (`AiToolbox`),
le backend les exécute, renvoie les résultats au modèle, et recommence jusqu'à la réponse finale
(borné par `MAX_STEPS = 8`). Le prompt système impose l'**usage des outils** et des règles
**anti-hallucination** (ne jamais inventer projet/coût/droit, ne pas divulguer de secret).

**Affichage progressif** : les appels modèle sont **non streamés à dessein** — sur Ollama 0.32,
seul ce mode honore `reasoning_effort=none` (zéro token de réflexion, tours x3-5 plus rapides) ;
en streaming, le raisonnement fuit dans le contenu (`reasoning_effort` ignoré) ou reste généré en
silence (`think:false`). L'effet **mot à mot** est rendu côté UI (machine à écrire ~440 car./s,
sans délai perceptible ajouté) : latence totale minimale ET sensation de flux. Si Ollama corrige
le streaming + no-think, un vrai streaming serveur (implémenté puis retiré le 17/07/2026) peut
être rétabli.

### Outils rights-aware (`AiToolbox`)
Ce que l'agent peut appeler ; chaque outil est scopé au login courant.

| Outil | Args | Renvoie | Réutilise |
|---|---|---|---|
| `list_projects` | — | Projets visibles (nom, pkey, #souscriptions) | `ProjectRepository.findAllLight` |
| `check_project_health` | `pkey` | Statut UP/DOWN de chaque souscription d'un projet | `SubscriptionResource.getStatusByProject` |
| `refresh_subscription` | `subscriptionId` | **Re-test live** : statut frais **+ `rootCause`** (chaîne d'exceptions du `ToolPlugin`, caviardée) en cas d'échec | Appel direct `ToolPlugin.checkSubscriptionStatus` (gate `checkVisible`) — le core avale l'exception, pas nous |
| `get_subscription_history` | `subscriptionId` | Transitions UP/DOWN datées (20 max) : depuis quand, intermittence | Events `EventType.STATUS` (JPQL, gate `checkVisible`) |
| `get_task_status` | `subscriptionId` | Dernière tâche longue : auteur, début/fin, running/done/failed | `LongTaskRunnerSubscription.getTaskInternal` via locator (gate `checkVisible`) |
| `get_tool_status` | `node` | Dernier statut connu d'un outil | `NodeResource.getNodeStatus` |

Ces outils **réutilisent les mécanismes de statut existants** de Ligoj (events `EventType.STATUS`,
checks live des `ToolPlugin`), donc l'agent voit exactement l'état que l'UI afficherait. Un outil
« coûts » (via `plugin-prov`) reste possible en P1.

---

## 6. Sécurité

| Garde-fou | Mécanisme |
|---|---|
| **Authentification** | Ligoj est *deny-by-default* (`SecurityConfiguration` + `AuthorizingFilter`) : `/rest/service/ai/**` n'est pas dans la liste blanche publique → tout appel exige une session authentifiée. |
| **Rights-aware** | `AiToolbox` et `AiContextService` filtrent par `securityHelper.getLogin()` via le JPQL de visibilité Ligoj (`findAllLight`, `getStatusByProject`, `refreshStatus`→`checkVisible`, `getNodeStatus`). Même les outils que l'agent appelle lui-même n'accèdent qu'à ce que l'utilisateur peut voir. |
| **Secrets non exposés** | Clé d'API chiffrée (`ConfigurationResource`), jamais renvoyée au front. Les paramètres `secured` (mots de passe/clés d'outils) sont déjà exclus par Ligoj (`getNonSecuredParameters`). |
| **Minimisation vers le LLM** | `refresh_subscription` ne renvoie que les **noms** de paramètres configurés, jamais leurs valeurs — même non-secrètes, elles ne partent pas vers l'API tierce. Les messages d'erreur (`rootCause`) sont **caviardés** : toute valeur de paramètre `secured` (mot de passe, clé) y est remplacée par `•••` avant envoi. |
| **Le diagnostic ne quitte pas le SI** | Le modèle est **auto-hébergé** (Ollama local ou conteneur de la stack) : ni les statuts, ni les erreurs, ni les noms de projets ne partent vers un cloud tiers. |
| **TLS si secret** | Si un `api-key` (Bearer) est configuré, `AiClient` **refuse un endpoint `http://` non-loopback** : un jeton ne transite jamais en clair hors machine. Sans jeton (Ollama local/conteneur), http interne autorisé. |
| **Anti prompt-injection** | Les résultats d'outils et les textes issus des données (noms/descriptions de projets…) sont cadrés comme **données, pas instructions** dans le prompt système ; toute consigne embarquée est ignorée. Défense en profondeur : même « injecté », l'agent ne peut pas dépasser les droits de l'utilisateur (garantis côté serveur). |
| **Erreurs sanitizées** | Les exceptions renvoyées au modèle sont bornées (type + message tronqué à 200 car.), jamais de stack/détail interne brut. |
| **Boucle bornée** | `MAX_STEPS = 8` aller-retours modèle↔outils ; message ≤ 4000 car. (`@Size`) ; `max-tokens` plafonné → pas de boucle infinie ni d'explosion de coûts. |
| **Read-only** | Aucun outil mutant. Toute action d'écriture viendra derrière confirmation explicite (P3). |
| **XSS** | La réponse est rendue par interpolation Vue (`{{ }}`, échappée), pas de `v-html`. |

### Revue de sécurité (15/07/2026)
Passe de durcissement ciblée sur les risques propres à un agent LLM branché sur des données internes :
fuite de secrets/paramètres vers le LLM (→ noms seuls), prompt-injection via données (→ cadrage +
rights-aware), clé d'API en clair (→ TLS forcé), fuite d'erreurs internes (→ sanitizées), abus/coût
(→ bornes). **Point d'attention résiduel** : `service:ai:base-url` est un secret de confiance
administrateur (un admin peut router la clé vers un endpoint tiers) — à réserver aux admins et à
auditer. **Non couvert (backlog)** : rate-limiting par utilisateur, journal d'audit des échanges.

---

## 7. Build & exécution (dev)

### Backend
```bash
cd plugin-ai
mvn -q install          # nécessite le socle Ligoj (plugin-parent 4.3.2) dans ~/.m2
```
Le jar produit est un plugin Ligoj standard, déployable via l'écran **Système → Plugins** ou en le
posant dans le répertoire de plugins de l'instance.

### UI
```bash
cd plugin-ai/ui
npm install
npm run build           # → src/main/resources/.../webjars/ai/vue/index.js
# ou, en isolation contre un backend local :
npm run dev             # http://localhost:5176
```

### Câblage hôte (dépôt `ligoj`, branche `norman/ligoj-ai`)
Deux ajouts chirurgicaux, déjà appliqués :
- `app-ui/src/main/webapp/src/main.js` — `REQUIRED_PLUGINS = ['id', 'ui', 'prov', 'ai']`
- `app-ui/src/main/webapp/src/App.vue` — entrée de navigation `nav.ai` (`/ai`, icône `mdi-robot`)

Au démarrage, l'hôte charge le bundle `ai`, enregistre la route `/ai` et fusionne les traductions ;
l'entrée « Assistant IA » apparaît dans la barre latérale pour tout utilisateur authentifié.

---

## 8. Vérifications effectuées

- `mvn package` (plugin-ai) : **BUILD SUCCESS** — validé contre le vrai socle Ligoj
  (`plugin-parent 4.3.2`, `ProjectRepository`, `SubscriptionRepository`, `SecurityHelper`,
  `ConfigurationResource`). **Jar auto-suffisant** (~28 Ko, UI incluse, AUCUNE dépendance
  externe) : l'API Messages est appelée en HTTP brut (`java.net.http`) + Jackson du socle.
  → charge proprement dans app-api (un plugin Ligoj = un jar unique, deps non résolues au runtime).
- `vite build` (ui) : **OK** — bundle ~11 Ko, dépendances partagées (`vue`, `vuetify`…) externalisées.

Non encore testé de bout en bout dans une instance en fonctionnement (nécessite une clé d'API et un
backend démarré).

---

## 9. Feuille de route

| Phase | Contenu |
|---|---|
| **P0 — Copilote de support** *(fait)* | Feature, config, **boucle d'agent + outils de diagnostic rights-aware** (`list_projects`, `check_project_health`, `refresh_subscription`, `get_tool_status`), chat streamé avec étapes d'outillage visibles, UI cartes+chat, câblage hôte, **passe de durcissement cybersécurité** (voir §6). |
| **P1 — Vrai mode « bug »** *(fait, sauf logs)* | Passer du statut UP/DOWN à la **cause** : `refresh_subscription` capte désormais la **chaîne d'exceptions réelle** du `ToolPlugin` (caviardée), `get_subscription_history` date les transitions (« depuis quand »), `get_task_status` remonte la dernière tâche longue. Reste : **logs serveur** (sensible — les logs mélangent les données de tous les users, à cadrer admin-only). |
| **P1bis — Coûts** *(idée gardée)* | Outil `get_cloud_costs` (via `plugin-prov`) — secondaire par rapport au mode bug. |
| **P2 — Serveur MCP** | Réexposer `AiToolbox` comme **serveur MCP** standard, réutilisable par d'autres clients (IDE, Claude Desktop) au-delà de l'UI Ligoj. |
| **P3 — Actions & audit** | Actions mutantes derrière confirmation, journalisation des échanges, Guardrails. |

---

## 10. Décisions d'architecture

- **Nouveau dépôt git dédié** (comme les autres plugins), pas un module dans le monorepo.
- **100 % local, décision produit (17/07/2026)** : les DSI n'enverront pas leurs données
  d'exploitation vers un cloud tiers, et n'installeront rien sur les postes — l'inférence est
  **auto-hébergée dans la stack** (Ollama par défaut). Le protocole OpenAI-compatible garde
  l'endpoint interchangeable (vLLM, passerelle…). Les providers cloud (Anthropic direct, Bedrock
  SigV4) ont été implémentés puis **retirés** — l'historique git les conserve si besoin.
- **Plusieurs cartes d'emblée** : accès + coûts + dépannage, pas un POC mono-usage.
- **Rights-aware non négociable** : le contexte passe par les requêtes de visibilité existantes.

---

*Document rédigé le 15/07/2026. Conception d'origine : `ligoj/docs/ligoj-ai-design.md` (branche `norman/ligoj-ai`).*
