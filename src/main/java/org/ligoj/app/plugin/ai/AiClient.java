/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.apache.commons.lang3.StringUtils;
import org.ligoj.bootstrap.core.validation.ValidationJsonException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Client de l'API Messages de Claude, en HTTP brut ({@link HttpClient} du JDK) — sans SDK ni
 * dépendance tierce, pour rester un plugin Ligoj mono-jar auto-suffisant.
 * <p>
 * Fournisseur {@code anthropic} : appel direct (clé d'API + endpoint optionnel via {@code base-url}).
 * Les backends {@code bedrock}/{@code foundry} restent un point d'extension (signature de requête
 * différente) — le point de configuration est déjà en place.
 */
@Component
public class AiClient {

	private static final String DEFAULT_BASE_URL = "https://api.anthropic.com";
	private static final String ANTHROPIC_VERSION = "2023-06-01";

	private final ObjectMapper mapper = new ObjectMapper();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	@Autowired
	private AiConfiguration configuration;

	/**
	 * Envoie une requête à l'API Messages et renvoie la réponse JSON parsée.
	 *
	 * @param system   prompt système (peut être {@code null}).
	 * @param messages historique de la conversation (tableau de messages).
	 * @param tools    déclaration des outils (peut être {@code null} ou vide).
	 * @return la réponse JSON de l'API.
	 */
	public JsonNode createMessage(final String system, final ArrayNode messages, final ArrayNode tools) {
		final var provider = StringUtils.lowerCase(StringUtils.defaultIfBlank(configuration.getProvider(),
				AiConfiguration.DEFAULT_PROVIDER));
		if (!"anthropic".equals(provider)) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "provider", "provider-not-wired", provider);
		}

		final var apiKey = configuration.getApiKey();
		if (StringUtils.isBlank(apiKey)) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api-key", "NotBlank");
		}
		final var baseUrl = resolveBaseUrl();

		final ObjectNode body = mapper.createObjectNode();
		body.put("model", configuration.getModel());
		body.put("max_tokens", configuration.getMaxTokens());
		if (StringUtils.isNotBlank(system)) {
			body.put("system", system);
		}
		body.set("messages", messages);
		if (tools != null && !tools.isEmpty()) {
			body.set("tools", tools);
		}

		try {
			final var request = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/messages"))
					.header("x-api-key", apiKey).header("anthropic-version", ANTHROPIC_VERSION)
					.header("content-type", "application/json").timeout(Duration.ofSeconds(120))
					.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
			final HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new ValidationJsonException(AiConfiguration.PREFIX + "api", "ai-http-error",
						response.statusCode());
			}
			return mapper.readTree(response.body());
		} catch (final java.io.IOException e) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api", "ai-io-error", e.getMessage());
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api", "ai-interrupted");
		}
	}

	/**
	 * @return un nouveau nœud objet Jackson (fabrique partagée pour les appelants).
	 */
	public ObjectNode newObject() {
		return mapper.createObjectNode();
	}

	/**
	 * @return un nouveau tableau Jackson.
	 */
	public ArrayNode newArray() {
		return mapper.createArrayNode();
	}

	private String resolveBaseUrl() {
		final var baseUrl = configuration.getBaseUrl();
		if (StringUtils.isBlank(baseUrl)) {
			return DEFAULT_BASE_URL;
		}
		// The API key is sent to this endpoint — refuse a non-TLS URL so it can never travel in clear.
		if (!baseUrl.regionMatches(true, 0, "https://", 0, 8)) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "base-url", "https-required");
		}
		return StringUtils.removeEnd(baseUrl, "/");
	}
}
