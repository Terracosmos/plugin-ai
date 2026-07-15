# Ligoj — Plugin AI

Assistant IA intégré à Ligoj, branché sur le contexte réel de la plateforme (projets,
souscriptions, utilisateurs & droits, coûts cloud, santé des outils) via un **serveur MCP**,
en respectant strictement les droits de l'utilisateur connecté (**rights-aware**).

> Conception détaillée : `docs/ligoj-ai-design.md` (dépôt `ligoj`, branche `norman/ligoj-ai`).

## État

Squelette (feature `service:ai`). À venir :
- `AiClientFactory` — client Claude configurable (Anthropic / Bedrock / Foundry).
- `AiContextService` — outils rights-aware (projets, souscriptions, diagnose-access, coûts).
- Serveur MCP exposant ces outils.
- `AiResource` — endpoints REST (`/service/ai/chat` streamé, cartes).
- UI Vue (`ui/`) — page « Ligoj AI » (cartes + chat).

## Architecture

Backend : module Maven (parent `org.ligoj.api:plugin-parent`), `@Service` + JAX-RS.
Dépendance : `com.anthropic:anthropic-java` (SDK Messages API multi-backend).

## Build

```bash
mvn -q install    # nécessite le socle Ligoj (plugin-parent 4.3.2) dans ~/.m2
```
