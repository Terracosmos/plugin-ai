/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * API REST du plugin AI.
 * <p>
 * Deux surfaces : lecture du contexte rights-aware (JSON) et chat streamé (SSE). La réponse du
 * modèle est <strong>ancrée</strong> sur le contexte visible par l'utilisateur courant — l'assistant
 * ne dispose d'aucune donnée que l'utilisateur ne pourrait voir lui-même dans l'UI.
 */
@Service
@Path("/service/ai")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Transactional
public class AiResource {

	@Autowired
	private AiConfiguration configuration;

	@Autowired
	private AiClientFactory clientFactory;

	@Autowired
	private AiContextService contextService;

	/**
	 * Projets visibles par l'utilisateur courant (socle du contexte assistant).
	 *
	 * @return la liste des projets visibles.
	 */
	@GET
	@Path("context/projects")
	public List<AiContextService.ProjectContext> projects() {
		return contextService.visibleProjects();
	}

	/**
	 * Chat streamé : renvoie la réponse du modèle en Server-Sent Events (SSE).
	 *
	 * @param request question de l'utilisateur (+ type de carte optionnel).
	 * @return un flux SSE de fragments de texte.
	 */
	@POST
	@Path("chat")
	@Produces(MediaType.SERVER_SENT_EVENTS)
	public Response chat(final AiChatRequest request) {
		final var client = clientFactory.newClient();
		final var params = MessageCreateParams.builder().model(configuration.getModel())
				.maxTokens(configuration.getMaxTokens()).system(buildSystemPrompt())
				.addUserMessage(request.message()).build();

		final StreamingOutput stream = output -> {
			try (var writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
					StreamResponse<RawMessageStreamEvent> streamResponse = client.messages()
							.createStreaming(params)) {
				streamResponse.stream().flatMap(event -> event.contentBlockDelta().stream())
						.flatMap(delta -> delta.delta().text().stream())
						.forEach(text -> writeEvent(writer, text.text()));
			}
		};
		return Response.ok(stream).build();
	}

	/**
	 * Construit le prompt système en injectant le contexte rights-aware de l'utilisateur.
	 */
	private String buildSystemPrompt() {
		final var projects = contextService.visibleProjects().stream()
				.map(p -> "- %s (%s), %d souscription(s)".formatted(p.name(), p.pkey(), p.subscriptions()))
				.collect(Collectors.joining("\n"));
		return """
				Tu es l'assistant intégré à Ligoj, l'outil de gestion des services et coûts cloud de la DSI.
				Réponds en français, de façon concise et actionnable.

				RÈGLES ABSOLUES :
				- Réponds UNIQUEMENT à partir du contexte fourni ci-dessous. N'invente jamais de projet, \
				coût, droit ou souscription absent du contexte.
				- Si l'information n'est pas dans le contexte, dis-le et oriente vers l'écran Ligoj concerné.
				- Ne divulgue jamais de secret, mot de passe ou clé d'API.

				CONTEXTE (projets visibles par l'utilisateur courant) :
				%s
				""".formatted(projects.isBlank() ? "(aucun projet visible)" : projects);
	}

	/**
	 * Écrit un fragment de texte au format SSE ({@code data: ...\n\n}).
	 */
	private void writeEvent(final Writer writer, final String text) {
		try {
			writer.write("data: ");
			writer.write(text.replace("\n", "\ndata: "));
			writer.write("\n\n");
			writer.flush();
		} catch (final IOException e) {
			throw new IllegalStateException("SSE write failed", e);
		}
	}
}
