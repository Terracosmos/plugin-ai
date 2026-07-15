# Plugin AI pour Ligoj — Documentation

> Assistant IA intégré à Ligoj, **rights-aware** (respecte les droits de l'utilisateur connecté),
> multi-fournisseur (Anthropic / passerelle / Bedrock / Foundry), avec chat **streamé**.
>
> Statut : **socle fonctionnel vérifié** — backend compile (`mvn compile`), UI build (`vite build`),
> câblage hôte en place. Prochaines briques : serveur MCP, cartes coûts/accès enrichies.

---

## 1. Vision

Ligoj gère les services et coûts cloud d'une DSI (projets, souscriptions, utilisateurs, droits).
Le plugin AI ajoute un **assistant conversationnel** qui répond aux questions des utilisateurs
**dans la limite stricte de ce qu'ils ont le droit de voir**, en s'appuyant sur les données réelles
de la plateforme plutôt que sur des connaissances générales.

Trois cas d'usage prioritaires (les « cartes » de la maquette) :

| Carte | Ce qu'elle fait |
|---|---|
| **Diagnostic d'accès** | Explique qui a accès à quoi, et via quels droits/délégations. |
| **Estimation des coûts** | Estime et détaille les coûts cloud des projets visibles. |
| **Dépannage** | Aide à diagnostiquer un problème sur un service souscrit. |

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
│  AiResource         @Path("/service/ai")   REST (JSON + SSE)       │
│     ├─ AiContextService   ← rights-aware (securityHelper.getLogin) │
│     │      projectRepository.findAllLight(login, …)  (JPQL visib.) │
│     ├─ AiClientFactory    ← construit le client selon le provider  │
│     └─ AiConfiguration    ← lit la config (ConfigurationResource)  │
│  AiPluginResource   FeaturePlugin "service:ai" + node.csv          │
└────────┼───────────────────────────────────────────────────────────┘
         │  SDK anthropic-java (Messages API, streaming)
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
├── pom.xml                        # module Maven, parent plugin-parent 4.3.2, dép anthropic-java
├── README.md
├── docs/plugin-ai.md              # ce document
├── src/main/
│   ├── java/org/ligoj/app/plugin/ai/
│   │   ├── AiPluginResource.java  # FeaturePlugin "service:ai" (+ node.csv)
│   │   ├── AiConfiguration.java   # config multi-provider (secrets via ConfigurationResource)
│   │   ├── AiClientFactory.java   # fabrique le client Claude selon le provider
│   │   ├── AiContextService.java  # contexte RIGHTS-AWARE (projets visibles)
│   │   ├── AiChatRequest.java     # DTO de requête chat
│   │   └── AiResource.java        # REST : /context/projects + /chat (SSE)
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
| `service:ai:provider` | `anthropic` | `anthropic` (direct), `bedrock`, `foundry` |
| `service:ai:model` | `claude-opus-4-8` | Identifiant du modèle |
| `service:ai:api-key` | — | Secret d'authentification (**chiffré**) |
| `service:ai:base-url` | — | Endpoint HTTP surchargé (passerelle/proxy/self-hosted) |
| `service:ai:max-tokens` | `4096` | Plafond de tokens en sortie |

Réglage via l'écran **Système → Configuration** de Ligoj, ou par l'API
`PUT /rest/system/configuration`.

### Fournisseurs

- **`anthropic`** *(implémenté)* — appel direct à l'API Messages. Un `base-url` surchargé permet de
  viser une **passerelle d'entreprise** compatible Messages API (proxy, gateway interne).
- **`bedrock` / `foundry`** *(point d'extension)* — le point de configuration est en place ;
  l'implémentation native requiert les artefacts dédiés `anthropic-java-bedrock` /
  `anthropic-java-foundry` et un branchement dans `AiClientFactory` (une seule méthode à ajouter).

---

## 5. API REST

Base : `/rest/service/ai`. Authentification : session Ligoj (cookie). Droits : appliqués côté serveur.

### `GET /service/ai/context/projects`
Projets **visibles par l'utilisateur courant**. Réponse :
```json
[ { "name": "Projet A", "pkey": "proj-a", "description": "...", "subscriptions": 3 } ]
```

### `POST /service/ai/chat`
Corps :
```json
{ "message": "Quels sont mes accès ?", "cardType": "diagnose-access" }
```
`cardType` est optionnel (`diagnose-access` | `cloud-costs` | `troubleshooting` | `null`).

Réponse : flux **Server-Sent Events** (`text/event-stream`), un fragment de texte par événement
`data:`. Le front (`service.js → streamChat`) reconstitue la réponse au fil de l'eau.

Le prompt système injecte le contexte rights-aware et impose des **règles anti-hallucination**
(répondre uniquement à partir du contexte, ne jamais inventer projet/coût/droit, ne pas divulguer
de secret).

---

## 6. Sécurité

| Garde-fou | Mécanisme |
|---|---|
| **Rights-aware** | `AiContextService` filtre par `securityHelper.getLogin()` via le JPQL de visibilité Ligoj (`ProjectRepository.findAllLight`). L'assistant hérite exactement de la visibilité de l'utilisateur. |
| **Read-only d'abord** | Le socle ne propose que de la lecture. Toute action mutante viendra plus tard, derrière confirmation explicite. |
| **Secrets** | La clé d'API est stockée chiffrée (`ConfigurationResource`), jamais renvoyée au front. |
| **Anti-hallucination** | Prompt système : réponse ancrée sur le contexte, refus d'inventer des données factuelles. |
| **Anti-injection** | Le contenu des projets est du *contexte*, pas des *instructions* : le prompt système le cadre explicitement. |
| **Volumétrie** | Contexte borné (`MAX_PROJECTS = 100`), `max-tokens` plafonné. |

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

- `mvn compile` (plugin-ai) : **OK** — validé contre le vrai socle Ligoj (`plugin-parent 4.3.2`,
  `ProjectRepository`, `SecurityHelper`, `ConfigurationResource`) et le vrai SDK
  `com.anthropic:anthropic-java:2.34.0` (streaming, modèle configurable, `contentBlockDelta`).
- `vite build` (ui) : **OK** — bundle 10 Ko, dépendances partagées (`vue`, `vuetify`…) bien externalisées.

Non encore testé de bout en bout dans une instance en fonctionnement (nécessite une clé d'API et un
backend démarré).

---

## 9. Feuille de route

| Phase | Contenu |
|---|---|
| **P0 — Socle** *(fait)* | Feature, config multi-provider, contexte rights-aware, REST chat streamé, UI cartes+chat, câblage hôte. |
| **P1 — Serveur MCP** | Exposer `visibleProjects` (+ `diagnose_access`, `get_cloud_costs`) comme **outils MCP** rights-aware, consommés par l'assistant (tool use). |
| **P2 — Cartes enrichies** | Brancher l'estimation de coûts sur `plugin-prov` (via `ServicePluginLocator`), le diagnostic d'accès sur les délégations (`DelegateNode`/`DelegateOrg`). |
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
