# Plugin AI pour Ligoj — Documentation

> Assistant IA intégré à Ligoj, **rights-aware** (respecte les droits de l'utilisateur connecté),
> multi-fournisseur (Anthropic / passerelle / Bedrock / Foundry), avec un chat **agentique streamé**.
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
│     │      · get_tool_status (statut/visibilité Ligoj, par login)  │
│     ├─ AiContextService  ← contexte projets (pour l'UI)            │
│     ├─ AiClient          ← client HTTP brut (JDK) de l'API Messages│
│     └─ AiConfiguration   ← lit la config (ConfigurationResource)   │
│  AiPluginResource   FeaturePlugin "service:ai" + node.csv          │
└────────┼───────────────────────────────────────────────────────────┘
         │  HTTP brut (java.net.http, JDK) — API Messages, tool use  
┌────────▼───────────────────────────────────────────────────────────┐
│  Modèle Claude — Anthropic direct, passerelle, Bedrock ou Foundry  │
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
│   │   ├── AiConfiguration.java   # config multi-provider (secrets via ConfigurationResource)
│   │   ├── AiClient.java          # client HTTP brut de l'API Messages (JDK HttpClient)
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
| `service:ai:provider` | `anthropic` | `anthropic` (API directe) ou `bedrock` (Amazon Bedrock) |
| `service:ai:model` | `claude-opus-4-8` (anthropic) / `eu.anthropic.claude-haiku-4-5-20251001-v1:0` (bedrock) | Identifiant du modèle / inference profile |
| `service:ai:api-key` | — | Clé Anthropic **ou** clé API Bedrock (bearer) — **chiffré** |
| `service:ai:base-url` | — | *(anthropic)* Endpoint HTTP surchargé (passerelle/proxy) |
| `service:ai:max-tokens` | `4096` | Plafond de tokens en sortie |
| `service:ai:region` | `eu-central-1` | *(bedrock)* Région AWS |
| `service:ai:aws-access-key` | — | *(bedrock, SigV4)* Clé d'accès AWS |
| `service:ai:aws-secret-key` | — | *(bedrock, SigV4)* Clé secrète AWS — **chiffré** |
| `service:ai:aws-session-token` | — | *(bedrock, SigV4)* Jeton de session (creds temporaires/SSO) — **chiffré** |

Réglage via l'écran **Système → Configuration** de Ligoj, ou par l'API
`PUT /rest/system/configuration`.

### Fournisseurs

- **`anthropic`** *(implémenté)* — appel direct à l'API Messages. Un `base-url` surchargé permet de
  viser une **passerelle d'entreprise** compatible Messages API (proxy, gateway interne).
- **`bedrock`** *(implémenté)* — Amazon Bedrock `InvokeModel` (`bedrock-runtime.<region>.amazonaws.com`),
  sans SDK AWS (SigV4 fait main, validé sur le vecteur AWS `get-vanilla`). **Deux modes d'auth**,
  choisis automatiquement :
  - **SigV4** si `aws-access-key`/`aws-secret-key` sont configurés (+ `aws-session-token` pour des
    identifiants temporaires/SSO). Service `bedrock`, région `region`.
  - **Bearer** si seule `api-key` est fournie (= clé API Bedrock).
  Le modèle est un **inference profile** cross-region (défaut Haiku 4.5 EU). Prérequis : activer
  l'accès au modèle dans la console Bedrock (Model access) pour la région visée.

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
(borné par `MAX_STEPS = 6`). Le prompt système impose l'**usage des outils** et des règles
**anti-hallucination** (ne jamais inventer projet/coût/droit, ne pas divulguer de secret).

### Outils rights-aware (`AiToolbox`)
Ce que l'agent peut appeler ; chaque outil est scopé au login courant.

| Outil | Args | Renvoie | Réutilise |
|---|---|---|---|
| `list_projects` | — | Projets visibles (nom, pkey, #souscriptions) | `ProjectRepository.findAllLight` |
| `check_project_health` | `pkey` | Statut UP/DOWN de chaque souscription d'un projet | `SubscriptionResource.getStatusByProject` |
| `refresh_subscription` | `subscriptionId` | **Re-test live** d'une souscription : statut frais + paramètres | `SubscriptionResource.refreshStatus` (gate `checkVisible`) |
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
| **Minimisation vers le LLM** | `refresh_subscription` ne renvoie que les **noms** de paramètres configurés, jamais leurs valeurs — même non-secrètes, elles ne partent pas vers l'API tierce. |
| **TLS obligatoire** | Si `service:ai:base-url` est défini, `AiClient` **refuse un endpoint non-`https://`** : la clé d'API ne peut pas transiter en clair. |
| **Anti prompt-injection** | Les résultats d'outils et les textes issus des données (noms/descriptions de projets…) sont cadrés comme **données, pas instructions** dans le prompt système ; toute consigne embarquée est ignorée. Défense en profondeur : même « injecté », l'agent ne peut pas dépasser les droits de l'utilisateur (garantis côté serveur). |
| **Erreurs sanitizées** | Les exceptions renvoyées au modèle sont bornées (type + message tronqué à 200 car.), jamais de stack/détail interne brut. |
| **Boucle bornée** | `MAX_STEPS = 6` aller-retours modèle↔outils ; message ≤ 4000 car. (`@Size`) ; `max-tokens` plafonné → pas de boucle infinie ni d'explosion de coûts. |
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
| **P0 — Copilote de support** *(fait)* | Feature, config multi-provider, **boucle d'agent + outils de diagnostic rights-aware** (`list_projects`, `check_project_health`, `refresh_subscription`, `get_tool_status`), chat streamé avec étapes d'outillage visibles, UI cartes+chat, câblage hôte, **passe de durcissement cybersécurité** (voir §6). |
| **P1 — Vrai mode « bug » (priorité)** | Passer du statut UP/DOWN à la **cause** : capter le **message d'erreur réel** du re-test (`checkStatus` du `ToolPlugin`, exceptions/stack), l'**historique des events** d'une souscription, et les **logs/tâches longues** (« pipelines »). Objectif : « pourquoi ça a planté », pas « combien de projets ». |
| **P1bis — Coûts** *(idée gardée)* | Outil `get_cloud_costs` (via `plugin-prov`) — secondaire par rapport au mode bug. |
| **P2 — Serveur MCP** | Réexposer `AiToolbox` comme **serveur MCP** standard, réutilisable par d'autres clients (IDE, Claude Desktop) au-delà de l'UI Ligoj. |
| **P3 — Actions & audit** | Actions mutantes derrière confirmation, journalisation des échanges, Guardrails. |

---

## 10. Décisions d'architecture

- **Nouveau dépôt git dédié** (comme les autres plugins), pas un module dans le monorepo.
- **Endpoint configurable d'emblée** : provider paramétrable (Anthropic/passerelle aujourd'hui,
  Bedrock/Foundry en extension) plutôt qu'un fournisseur figé.
- **Plusieurs cartes d'emblée** : accès + coûts + dépannage, pas un POC mono-usage.
- **Rights-aware non négociable** : le contexte passe par les requêtes de visibilité existantes.

---

*Document rédigé le 15/07/2026. Conception d'origine : `ligoj/docs/ligoj-ai-design.md` (branche `norman/ligoj-ai`).*
