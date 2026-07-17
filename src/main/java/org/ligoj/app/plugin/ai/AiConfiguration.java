/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import org.ligoj.bootstrap.resource.system.configuration.ConfigurationResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Configuration du plugin AI, lue depuis la configuration applicative Ligoj
 * ({@link ConfigurationResource}, qui gère le chiffrement des valeurs sensibles).
 * <p>
 * Le plugin est <strong>local-first</strong> : il cible un serveur d'inférence OpenAI-compatible
 * auto-hébergé (Ollama par défaut, mais aussi vLLM, LM Studio, llama.cpp server ou une passerelle
 * d'entreprise). Aucune donnée ne part vers un fournisseur cloud.
 * <p>
 * Clés attendues (préfixe {@code service:ai:}) :
 * <ul>
 * <li>{@code service:ai:base-url} — endpoint du serveur d'inférence (défaut {@link #DEFAULT_BASE_URL},
 * un Ollama local). Ex. conteneur : {@code http://ollama:11434}.</li>
 * <li>{@code service:ai:model} — identifiant du modèle (défaut {@link #DEFAULT_MODEL}).</li>
 * <li>{@code service:ai:api-key} — jeton Bearer optionnel (passerelle d'entreprise authentifiée ;
 * chiffré en base). Inutile pour un Ollama local.</li>
 * <li>{@code service:ai:max-tokens} — plafond de tokens en sortie (défaut {@link #DEFAULT_MAX_TOKENS}).</li>
 * <li>{@code service:ai:reasoning-effort} — effort de raisonnement des modèles « thinking » type
 * Qwen3 (défaut {@code none} : aucune génération de réflexion, latence x3-5 plus faible, tool
 * calling toujours fiable — vérifié). Valeur vide pour ne pas envoyer le paramètre (passerelle
 * stricte). Ne fonctionne qu'en NON-streaming côté Ollama, d'où le choix d'appels non streamés.</li>
 * </ul>
 */
@Component
public class AiConfiguration {

	/**
	 * Préfixe des clés de configuration du plugin.
	 */
	public static final String PREFIX = "service:ai:";

	/**
	 * Endpoint par défaut : Ollama local (API OpenAI-compatible sous {@code /v1}).
	 */
	public static final String DEFAULT_BASE_URL = "http://localhost:11434";

	/**
	 * Modèle par défaut : MoE <strong>non-thinking</strong> (Qwen3 30B-A3B Instruct-2507, ~18 Go) —
	 * tours d'agent en 1-2 s, aucune « pensée à voix haute » dans les réponses. Un modèle NON-thinking
	 * est requis : les variantes thinking (qwen3:14b/30b-a3b) polluent la synthèse finale de leur
	 * raisonnement quand on tente de le désactiver.
	 */
	public static final String DEFAULT_MODEL = "qwen3:30b-instruct";

	/**
	 * Plafond de tokens en sortie par défaut.
	 */
	public static final long DEFAULT_MAX_TOKENS = 4096L;

	/**
	 * Effort de raisonnement par défaut : désactivé — la boucle d'agent privilégie la latence, et le
	 * tool calling de Qwen3 reste fiable sans bloc de réflexion (vérifié au bench). NB Ollama 0.32 :
	 * ce paramètre n'est honoré qu'en NON-streaming (en streaming il fuit le raisonnement dans le
	 * contenu), et {@code think:false} n'empêche pas la génération de réflexion — d'où des appels
	 * modèle non streamés, avec effet d'écriture progressive côté UI.
	 */
	public static final String DEFAULT_REASONING_EFFORT = "none";

	@Autowired
	private ConfigurationResource configuration;

	/**
	 * @return l'endpoint du serveur d'inférence OpenAI-compatible.
	 */
	public String getBaseUrl() {
		return configuration.get(PREFIX + "base-url", DEFAULT_BASE_URL);
	}

	/**
	 * @return l'identifiant du modèle à utiliser.
	 */
	public String getModel() {
		return configuration.get(PREFIX + "model", DEFAULT_MODEL);
	}

	/**
	 * @return le jeton Bearer optionnel (ou {@code null} si absent — cas nominal en local).
	 */
	public String getApiKey() {
		return configuration.get(PREFIX + "api-key", (String) null);
	}

	/**
	 * @return le plafond de tokens en sortie.
	 */
	public long getMaxTokens() {
		return configuration.get(PREFIX + "max-tokens", (int) DEFAULT_MAX_TOKENS);
	}

	/**
	 * @return l'effort de raisonnement ({@code none}, {@code low}…), ou vide pour omettre le paramètre.
	 */
	public String getReasoningEffort() {
		return configuration.get(PREFIX + "reasoning-effort", DEFAULT_REASONING_EFFORT);
	}
}
