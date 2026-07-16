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
 * Clés attendues (préfixe {@code service:ai:}) :
 * <ul>
 * <li>{@code service:ai:provider} — {@code anthropic} (défaut), {@code bedrock} ou {@code foundry}.</li>
 * <li>{@code service:ai:model} — identifiant du modèle (défaut {@link #DEFAULT_MODEL}).</li>
 * <li>{@code service:ai:api-key} — secret d'authentification (chiffré en base).</li>
 * <li>{@code service:ai:base-url} — endpoint HTTP surchargé (passerelle/proxy/self-hosted). Optionnel.</li>
 * <li>{@code service:ai:max-tokens} — plafond de tokens en sortie (défaut {@link #DEFAULT_MAX_TOKENS}).</li>
 * </ul>
 */
@Component
public class AiConfiguration {

	/**
	 * Préfixe des clés de configuration du plugin.
	 */
	public static final String PREFIX = "service:ai:";

	/**
	 * Modèle par défaut (le plus capable au moment de l'écriture).
	 */
	public static final String DEFAULT_MODEL = "claude-opus-4-8";

	/**
	 * Fournisseur par défaut : appel direct à l'API Anthropic.
	 */
	public static final String DEFAULT_PROVIDER = "anthropic";

	/**
	 * Région AWS par défaut (Bedrock).
	 */
	public static final String DEFAULT_REGION = "eu-central-1";

	/**
	 * Modèle Bedrock par défaut : inference profile cross-region EU, Haiku 4.5.
	 */
	public static final String DEFAULT_BEDROCK_MODEL = "eu.anthropic.claude-haiku-4-5-20251001-v1:0";

	/**
	 * Plafond de tokens en sortie par défaut.
	 */
	public static final long DEFAULT_MAX_TOKENS = 4096L;

	@Autowired
	private ConfigurationResource configuration;

	/**
	 * @return le fournisseur configuré ({@code anthropic} / {@code bedrock} / {@code foundry}).
	 */
	public String getProvider() {
		return configuration.get(PREFIX + "provider", DEFAULT_PROVIDER);
	}

	/**
	 * @return l'identifiant du modèle à utiliser.
	 */
	public String getModel() {
		return configuration.get(PREFIX + "model", DEFAULT_MODEL);
	}

	/**
	 * @return la clé d'API (ou {@code null} si absente).
	 */
	public String getApiKey() {
		return configuration.get(PREFIX + "api-key", (String) null);
	}

	/**
	 * @return l'endpoint HTTP surchargé, ou {@code null} pour l'endpoint par défaut du fournisseur.
	 */
	public String getBaseUrl() {
		return configuration.get(PREFIX + "base-url", (String) null);
	}

	/**
	 * @return le plafond de tokens en sortie.
	 */
	public long getMaxTokens() {
		return configuration.get(PREFIX + "max-tokens", (int) DEFAULT_MAX_TOKENS);
	}

	/**
	 * @return l'identifiant du modèle Bedrock (inference profile), défaut Haiku 4.5 EU.
	 */
	public String getBedrockModel() {
		return configuration.get(PREFIX + "model", DEFAULT_BEDROCK_MODEL);
	}

	/**
	 * @return la région AWS (Bedrock).
	 */
	public String getRegion() {
		return configuration.get(PREFIX + "region", DEFAULT_REGION);
	}

	/**
	 * @return la clé d'accès AWS (ou {@code null}) — déclenche l'auth SigV4.
	 */
	public String getAwsAccessKey() {
		return configuration.get(PREFIX + "aws-access-key", (String) null);
	}

	/**
	 * @return la clé secrète AWS (ou {@code null}).
	 */
	public String getAwsSecretKey() {
		return configuration.get(PREFIX + "aws-secret-key", (String) null);
	}

	/**
	 * @return le jeton de session AWS pour des identifiants temporaires/SSO (ou {@code null}).
	 */
	public String getAwsSessionToken() {
		return configuration.get(PREFIX + "aws-session-token", (String) null);
	}
}
