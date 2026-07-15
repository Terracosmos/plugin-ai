/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import org.apache.commons.lang3.StringUtils;
import org.ligoj.bootstrap.core.validation.ValidationJsonException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

/**
 * Construit le client Anthropic à partir de la {@link AiConfiguration}.
 * <p>
 * Fournisseur {@code anthropic} : appel direct (clé d'API + endpoint optionnel). Un {@code base-url}
 * surchargé couvre les passerelles/proxies d'entreprise compatibles Messages API. Les backends
 * natifs {@code bedrock} / {@code foundry} nécessitent les artefacts dédiés
 * ({@code anthropic-java-bedrock}, {@code anthropic-java-foundry}) et un branchement ici : le point
 * de configuration est déjà en place, seule l'implémentation reste à ajouter.
 */
@Component
public class AiClientFactory {

	@Autowired
	private AiConfiguration configuration;

	/**
	 * Construit un client prêt à l'emploi selon le fournisseur configuré.
	 *
	 * @return un {@link AnthropicClient}.
	 * @throws ValidationJsonException si la configuration est incomplète ou le fournisseur non géré.
	 */
	public AnthropicClient newClient() {
		final var provider = StringUtils.lowerCase(StringUtils.defaultIfBlank(configuration.getProvider(),
				AiConfiguration.DEFAULT_PROVIDER));
		return switch (provider) {
		case "anthropic" -> newAnthropicClient();
		case "bedrock", "foundry" -> throw new ValidationJsonException(AiConfiguration.PREFIX + "provider",
				"provider-not-wired", provider);
		default -> throw new ValidationJsonException(AiConfiguration.PREFIX + "provider", "provider-unknown", provider);
		};
	}

	/**
	 * Client Anthropic direct (ou passerelle compatible via {@code base-url}).
	 */
	private AnthropicClient newAnthropicClient() {
		final var apiKey = configuration.getApiKey();
		if (StringUtils.isBlank(apiKey)) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api-key", "NotBlank");
		}
		final var builder = AnthropicOkHttpClient.builder().apiKey(apiKey);
		final var baseUrl = configuration.getBaseUrl();
		if (StringUtils.isNotBlank(baseUrl)) {
			// The API key is sent to this endpoint — refuse a non-TLS URL so it can never
			// travel in clear text (guards against a mis-set or downgraded gateway URL).
			if (!baseUrl.regionMatches(true, 0, "https://", 0, 8)) {
				throw new ValidationJsonException(AiConfiguration.PREFIX + "base-url", "https-required");
			}
			builder.baseUrl(baseUrl);
		}
		return builder.build();
	}
}
