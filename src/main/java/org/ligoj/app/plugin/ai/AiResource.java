/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.ToolResultBlockParam;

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
 * Le chat est un <strong>agent</strong> : le modèle dispose d'outils rights-aware
 * ({@link AiToolbox}) qu'il appelle lui-même pour interroger les données Ligoj de l'utilisateur.
 * La boucle exécute les outils, renvoie les résultats au modèle, et streame la réponse finale en
 * SSE. Les étapes d'outillage sont poussées comme événements {@code step} pour une UX transparente.
 */
@Service
@Path("/service/ai")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Transactional
public class AiResource {

	/**
	 * Nombre maximum d'aller-retours modèle↔outils (garde-fou anti-boucle).
	 */
	private static final int MAX_STEPS = 6;

	@Autowired
	private AiConfiguration configuration;

	@Autowired
	private AiClientFactory clientFactory;

	@Autowired
	private AiContextService contextService;

	@Autowired
	private AiToolbox toolbox;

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
	 * Chat agentique streamé (SSE).
	 *
	 * @param request question de l'utilisateur (+ type de carte optionnel).
	 * @return un flux SSE : événements {@code step} (outillage) puis texte de la réponse.
	 */
	@POST
	@Path("chat")
	@Produces(MediaType.SERVER_SENT_EVENTS)
	public Response chat(final AiChatRequest request) {
		final var client = clientFactory.newClient();
		final var tools = toolbox.specs();
		final var system = buildSystemPrompt();

		final StreamingOutput stream = output -> {
			try (var writer = new OutputStreamWriter(output, StandardCharsets.UTF_8)) {
				final List<MessageParam> history = new ArrayList<>();
				history.add(MessageParam.builder().role(MessageParam.Role.USER).content(request.message()).build());

				for (int step = 0; step < MAX_STEPS; step++) {
					final var builder = MessageCreateParams.builder().model(configuration.getModel())
							.maxTokens(configuration.getMaxTokens()).system(system).messages(history);
					tools.forEach(builder::addTool);
					final Message response = client.messages().create(builder.build());
					history.add(response.toParam());

					final var toolUses = response.content().stream().flatMap(b -> b.toolUse().stream()).toList();
					if (toolUses.isEmpty()) {
						// Réponse finale : on streame les blocs de texte.
						response.content().stream().flatMap(b -> b.text().stream())
								.forEach(t -> writeText(writer, t.text()));
						return;
					}

					// Le modèle demande des outils : on les exécute (rights-aware) et on renvoie les résultats.
					final List<ContentBlockParam> results = new ArrayList<>();
					for (final var call : toolUses) {
						writeStep(writer, stepLabel(call.name()));
						final var result = toolbox.execute(call.name(), call._input());
						results.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
								.toolUseId(call.id()).content(result).build()));
					}
					history.add(MessageParam.builder().role(MessageParam.Role.USER)
							.contentOfBlockParams(results).build());
				}
				writeText(writer, "\n\n_Limite d'étapes atteinte, réponse interrompue._");
			}
		};
		return Response.ok(stream).build();
	}

	/**
	 * Prompt système : cadre le rôle, impose l'usage des outils et les règles anti-hallucination.
	 */
	private String buildSystemPrompt() {
		return """
				Tu es l'assistant intégré à Ligoj, l'outil de gestion des services et coûts cloud de la DSI.
				Réponds en français, de façon concise et actionnable, au format Markdown.

				Tu disposes d'OUTILS pour interroger les données réelles de l'utilisateur (projets,
				souscriptions, empreinte d'accès). Ces outils respectent déjà ses droits : ils ne
				renvoient que ce qu'il a le droit de voir.

				RÈGLES ABSOLUES :
				- Utilise TOUJOURS les outils pour obtenir des faits (projets, souscriptions, accès).
				  N'invente jamais un projet, une souscription, un coût ou un droit.
				- Si un outil ne renvoie pas l'information, dis-le et oriente vers l'écran Ligoj concerné.
				- Ne divulgue jamais de secret, mot de passe ou clé d'API.
				- Cite les clés/identifiants exacts renvoyés par les outils.
				""";
	}

	/**
	 * Libellé lisible d'une étape d'outillage, poussé à l'UI.
	 */
	private String stepLabel(final String toolName) {
		return switch (toolName) {
		case "list_projects" -> "Consultation de tes projets…";
		case "get_project_details" -> "Analyse d'un projet…";
		case "access_footprint" -> "Vérification de ton empreinte d'accès…";
		default -> "Appel de l'outil " + toolName + "…";
		};
	}

	/**
	 * Événement SSE de type {@code step} (activité d'outillage).
	 */
	private void writeStep(final Writer writer, final String label) {
		write(writer, "event: step\ndata: " + label.replace("\n", " ") + "\n\n");
	}

	/**
	 * Fragment de texte de la réponse, au format SSE ({@code data: ...}).
	 */
	private void writeText(final Writer writer, final String text) {
		write(writer, "data: " + text.replace("\n", "\ndata: ") + "\n\n");
	}

	private void write(final Writer writer, final String frame) {
		try {
			writer.write(frame);
			writer.flush();
		} catch (final IOException e) {
			throw new IllegalStateException("SSE write failed", e);
		}
	}
}
