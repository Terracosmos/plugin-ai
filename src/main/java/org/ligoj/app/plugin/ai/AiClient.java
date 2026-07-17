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
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Client d'un serveur d'inférence <strong>local/auto-hébergé</strong> OpenAI-compatible
 * ({@code POST /v1/chat/completions} : Ollama, vLLM, LM Studio, llama.cpp server, passerelle
 * d'entreprise), en HTTP brut ({@link HttpClient} du JDK) — sans SDK ni dépendance tierce, pour
 * rester un plugin Ligoj mono-jar auto-suffisant.
 * <p>
 * Les appels sont volontairement <strong>non streamés</strong> : sur Ollama 0.32, seul le mode
 * non-stream honore {@code reasoning_effort=none} (zéro token de réflexion → latence x3-5 plus
 * faible) ; en streaming, le raisonnement fuit dans le contenu. L'effet « mot à mot » est rendu
 * côté UI. Aucune donnée ne part vers un fournisseur cloud : l'endpoint par défaut est un Ollama
 * local.
 */
@Component
public class AiClient {

	private final ObjectMapper mapper = new ObjectMapper();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	@Autowired
	private AiConfiguration configuration;

	/**
	 * Envoie une conversation au serveur d'inférence et renvoie le message de l'assistant
	 * ({@code choices[0].message} : {@code content} + éventuels {@code tool_calls}).
	 *
	 * @param system   prompt système (peut être {@code null}).
	 * @param messages historique de la conversation (messages au format OpenAI).
	 * @param tools    déclaration des outils au format OpenAI (peut être {@code null} ou vide).
	 * @return le message de l'assistant, à réinjecter tel quel dans l'historique.
	 */
	public JsonNode createMessage(final String system, final ArrayNode messages, final ArrayNode tools) {
		final ObjectNode body = mapper.createObjectNode();
		body.put("model", configuration.getModel());
		body.put("max_tokens", configuration.getMaxTokens());
		// Latency: thinking models (Qwen3…) burn seconds of reasoning tokens per agent round.
		// "none" disables that generation entirely — only honored by Ollama in non-stream mode.
		final var reasoningEffort = configuration.getReasoningEffort();
		if (StringUtils.isNotBlank(reasoningEffort)) {
			body.put("reasoning_effort", reasoningEffort);
		}
		final ArrayNode allMessages = mapper.createArrayNode();
		if (StringUtils.isNotBlank(system)) {
			allMessages.add(mapper.createObjectNode().put("role", "system").put("content", system));
		}
		allMessages.addAll(messages);
		body.set("messages", allMessages);
		if (tools != null && !tools.isEmpty()) {
			body.set("tools", tools);
		}

		final var builder = HttpRequest.newBuilder(URI.create(resolveBaseUrl() + "/v1/chat/completions"))
				.header("content-type", "application/json").timeout(Duration.ofSeconds(300))
				.POST(HttpRequest.BodyPublishers.ofString(writeBody(body)));
		final var apiKey = configuration.getApiKey();
		if (StringUtils.isNotBlank(apiKey)) {
			builder.header("Authorization", "Bearer " + apiKey);
		}
		final var response = send(builder.build());
		final var message = response.path("choices").path(0).path("message");
		if (message instanceof MissingNode) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "api", "ai-invalid-response");
		}
		return message;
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
	 * Parse une chaîne JSON (ex. les {@code arguments} d'un tool call).
	 *
	 * @param json la chaîne JSON.
	 * @return le nœud parsé, ou un objet vide si le JSON est invalide.
	 */
	public JsonNode readTree(final String json) {
		try {
			return mapper.readTree(json);
		} catch (final Exception e) {
			return mapper.createObjectNode();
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
		final var baseUrl = StringUtils.removeEnd(
				StringUtils.defaultIfBlank(configuration.getBaseUrl(), AiConfiguration.DEFAULT_BASE_URL), "/");
		// A Bearer token must never travel in clear outside the machine: with an api-key configured,
		// plain http is only tolerated towards loopback. Keyless local/LAN endpoints (Ollama in a
		// sibling container, e.g. http://ollama:11434) are fine over http.
		final var isHttps = baseUrl.regionMatches(true, 0, "https://", 0, 8);
		final var isLoopback = baseUrl.regionMatches(true, 0, "http://localhost", 0, 16)
				|| baseUrl.regionMatches(true, 0, "http://127.0.0.1", 0, 16);
		if (!isHttps && !isLoopback && StringUtils.isNotBlank(configuration.getApiKey())) {
			throw new ValidationJsonException(AiConfiguration.PREFIX + "base-url", "https-required");
		}
		return baseUrl;
	}
}
