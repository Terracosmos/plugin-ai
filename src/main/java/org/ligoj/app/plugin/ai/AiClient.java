/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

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
 * Deux fournisseurs :
 * <ul>
 * <li>{@code anthropic} : API Anthropic directe (clé d'API + endpoint optionnel via {@code base-url}).</li>
 * <li>{@code bedrock} : Amazon Bedrock ({@code InvokeModel}), auth SigV4 (identifiants AWS, jeton de
 * session supporté) ou Bearer (clé API Bedrock). Région et inference profile configurables.</li>
 * </ul>
 */
@Component
public class AiClient {

	private static final String DEFAULT_BASE_URL = "https://api.anthropic.com";
	private static final String ANTHROPIC_VERSION = "2023-06-01";
	private static final String BEDROCK_ANTHROPIC_VERSION = "bedrock-2023-05-31";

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
		final ObjectNode body = mapper.createObjectNode();
		body.put("max_tokens", configuration.getMaxTokens());
		if (StringUtils.isNotBlank(system)) {
			body.put("system", system);
		}
		body.set("messages", messages);
		if (tools != null && !tools.isEmpty()) {
			body.set("tools", tools);
		}

		return switch (provider) {
		case "anthropic" -> callAnthropic(body);
		case "bedrock" -> callBedrock(body);
		default -> throw new ValidationJsonException(AiConfiguration.PREFIX + "provider", "provider-unknown",
				provider);
		};
	}

	/**
	 * API Anthropic directe (ou passerelle compatible via {@code base-url}).
	 */
	private JsonNode callAnthropic(final ObjectNode body) {
		final var apiKey = configuration.getApiKey();
		if (StringUtils.isBlank(apiKey)) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api-key", "NotBlank");
		}
		body.put("model", configuration.getModel());
		final var request = HttpRequest.newBuilder(URI.create(resolveBaseUrl() + "/v1/messages"))
				.header("x-api-key", apiKey).header("anthropic-version", ANTHROPIC_VERSION)
				.header("content-type", "application/json").timeout(Duration.ofSeconds(120))
				.POST(HttpRequest.BodyPublishers.ofString(writeBody(body))).build();
		return send(request);
	}

	/**
	 * Amazon Bedrock {@code InvokeModel}. Auth SigV4 si des identifiants AWS sont configurés,
	 * sinon Bearer si une clé API Bedrock ({@code api-key}) est fournie.
	 */
	private JsonNode callBedrock(final ObjectNode body) {
		body.put("anthropic_version", BEDROCK_ANTHROPIC_VERSION);
		final var region = configuration.getRegion();
		final var model = configuration.getBedrockModel();
		final var encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8);
		final var uri = URI.create(
				"https://bedrock-runtime." + region + ".amazonaws.com/model/" + encodedModel + "/invoke");
		final var payload = writeBody(body).getBytes(StandardCharsets.UTF_8);

		final var builder = HttpRequest.newBuilder(uri).header("content-type", "application/json")
				.header("accept", "application/json").timeout(Duration.ofSeconds(120))
				.POST(HttpRequest.BodyPublishers.ofByteArray(payload));

		final var accessKey = configuration.getAwsAccessKey();
		final var apiKey = configuration.getApiKey();
		if (StringUtils.isNotBlank(accessKey)) {
			// SigV4 with (temporary) AWS credentials.
			final var secretKey = configuration.getAwsSecretKey();
			if (StringUtils.isBlank(secretKey)) {
				throw new ValidationJsonException(AiConfiguration.PREFIX + "aws-secret-key", "NotBlank");
			}
			final var creds = new AwsV4Signer.Credentials(accessKey, secretKey,
					configuration.getAwsSessionToken());
			final var signed = AwsV4Signer.sign("POST", uri, "bedrock", region, payload, creds, Instant.now());
			signed.forEach(builder::header);
		} else if (StringUtils.isNotBlank(apiKey)) {
			// Bedrock API key (bearer token).
			builder.header("Authorization", "Bearer " + apiKey);
		} else {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "aws-access-key", "NotBlank");
		}
		return send(builder.build());
	}

	private JsonNode send(final HttpRequest request) {
		try {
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

	private String writeBody(final ObjectNode body) {
		try {
			return mapper.writeValueAsString(body);
		} catch (final Exception e) {
			throw new IllegalStateException("JSON serialization failed", e);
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
