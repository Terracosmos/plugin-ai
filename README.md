# Ligoj — Plugin AI

Assistant IA intégré à Ligoj, branché sur le contexte réel de la plateforme (projets,
souscriptions, utilisateurs & droits, coûts cloud, santé des outils) via un **serveur MCP**,
en respectant strictement les droits de l'utilisateur connecté (**rights-aware**).

> Conception détaillée : `docs/ligoj-ai-design.md` (dépôt `ligoj`, branche `norman/ligoj-ai`).

## État

Squelette (feature `service:ai`). À venir :
- `AiClient` — client Claude configurable (HTTP brut, sans SDK).
- `AiContextService` — outils rights-aware (projets, souscriptions, diagnose-access, coûts).
- Serveur MCP exposant ces outils.
- `AiResource` — endpoints REST (`/service/ai/chat` streamé, cartes).
- UI Vue (`ui/`) — page « Ligoj AI » (cartes + chat).

## Architecture

Backend : module Maven (parent `org.ligoj.api:plugin-parent`), `@Service` + JAX-RS.
**Zéro dépendance externe** : l'API Messages de Claude est appelée en HTTP brut
(`java.net.http.HttpClient`, JDK) avec le Jackson déjà fourni par le socle Ligoj — un plugin
Ligoj est chargé comme un jar unique sans résolution de ses dépendances, donc embarquer un SDK
lourd casserait le chargement.

## Build

```bash
mvn -q install    # nécessite le socle Ligoj (plugin-parent 4.3.2) dans ~/.m2
```
