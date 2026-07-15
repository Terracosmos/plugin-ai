/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.ligoj.app.api.NodeStatus;
import org.ligoj.app.dao.ProjectRepository;
import org.ligoj.app.dao.SubscriptionRepository;
import org.ligoj.app.model.Project;
import org.ligoj.app.resource.node.NodeResource;
import org.ligoj.app.resource.subscription.SubscriptionResource;
import org.ligoj.bootstrap.core.security.SecurityHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.Tool;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Outils <strong>rights-aware</strong> de SUPPORT/EXPLOITATION exposés au modèle (tool use).
 * <p>
 * L'agent est un copilote de diagnostic : il répond à « pourquoi ma souscription est en échec ? »,
 * « quel outil est DOWN ? », « re-teste ce service » — en réutilisant les mécanismes de statut et
 * de visibilité déjà en place dans Ligoj. Chaque outil s'exécute avec le login courant et
 * n'accède qu'à ce que l'utilisateur peut voir.
 */
@Service
@Transactional
public class AiToolbox {

	private static final int MAX_PROJECTS = 200;

	private final ObjectMapper mapper = new ObjectMapper();

	@Autowired
	private ProjectRepository projectRepository;

	@Autowired
	private SubscriptionRepository subscriptionRepository;

	@Autowired
	private SubscriptionResource subscriptionResource;

	@Autowired
	private NodeResource nodeResource;

	@Autowired
	private SecurityHelper securityHelper;

	/**
	 * Déclaration des outils passée au modèle.
	 *
	 * @return la liste des {@link Tool}.
	 */
	public List<Tool> specs() {
		return List.of(
				Tool.builder().name("list_projects")
						.description("Liste les projets visibles par l'utilisateur (nom, clé/pkey, "
								+ "nombre de souscriptions). Utile pour retrouver la clé d'un projet.")
						.inputSchema(Tool.InputSchema.builder().build()).build(),
				Tool.builder().name("check_project_health")
						.description("Diagnostic d'un projet visible : pour chaque souscription, l'outil "
								+ "(node) associé et son dernier statut connu (UP / DOWN / inconnu). "
								+ "Paramètre: pkey.")
						.inputSchema(stringSchema("pkey", "Clé fonctionnelle du projet (pkey)."))
						.build(),
				Tool.builder().name("refresh_subscription")
						.description("Re-teste EN DIRECT une souscription et renvoie son statut frais "
								+ "(UP/DOWN) + ses paramètres. À utiliser pour confirmer une panne. "
								+ "Paramètre: subscriptionId (entier, obtenu via check_project_health).")
						.inputSchema(stringSchema("subscriptionId", "Identifiant numérique de la souscription."))
						.build(),
				Tool.builder().name("get_tool_status")
						.description("Dernier statut connu d'un outil (node), ex. 'service:prov:aws'. "
								+ "Paramètre: node (identifiant du node).")
						.inputSchema(stringSchema("node", "Identifiant du node/outil, ex. service:prov:aws."))
						.build());
	}

	/**
	 * Exécute un outil et renvoie un résultat sérialisé (JSON compact) pour le modèle.
	 *
	 * @param name  nom de l'outil.
	 * @param input arguments bruts fournis par le modèle.
	 * @return le résultat, ou un message d'erreur exploitable par le modèle.
	 */
	public String execute(final String name, final JsonValue input) {
		try {
			return switch (name) {
			case "list_projects" -> json(listProjects());
			case "check_project_health" -> json(checkProjectHealth(stringArg(input, "pkey")));
			case "refresh_subscription" -> json(refreshSubscription(intArg(input, "subscriptionId")));
			case "get_tool_status" -> json(toolStatus(stringArg(input, "node")));
			default -> "{\"error\":\"unknown tool: " + name + "\"}";
			};
		} catch (final RuntimeException e) {
			// Return a bounded, sanitized error to the model — never a raw stack/internal detail.
			return json(Map.of("error", e.getClass().getSimpleName(), "detail", truncate(e.getMessage(), 200)));
		}
	}

	private List<Project> visibleProjects() {
		return projectRepository.findAllLight(securityHelper.getLogin(), "", PageRequest.of(0, MAX_PROJECTS))
				.stream().map(row -> (Project) row[0]).toList();
	}

	private Project visibleProject(final String pkey) {
		return visibleProjects().stream().filter(p -> p.getPkey().equals(pkey)).findFirst().orElse(null);
	}

	private List<Map<String, Object>> listProjects() {
		return visibleProjects().stream().map(p -> {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("name", p.getName());
			m.put("pkey", p.getPkey());
			m.put("subscriptions", subscriptionRepository.findAllByProject(p.getId()).size());
			return m;
		}).toList();
	}

	private Map<String, Object> checkProjectHealth(final String pkey) {
		final var project = visibleProject(pkey);
		if (project == null) {
			return Map.of("error", "Projet introuvable ou non visible: " + pkey);
		}
		// Last known status per subscription (from Ligoj STATUS events).
		final var statuses = subscriptionResource.getStatusByProject(project.getId());
		final var subscriptions = subscriptionRepository.findAllByProject(project.getId()).stream().map(s -> {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("subscriptionId", s.getId());
			m.put("tool", s.getNode().getId());
			m.put("toolName", s.getNode().getName());
			final var event = statuses.get(s.getId());
			m.put("status", event == null ? "unknown" : event.getValue());
			return m;
		}).toList();
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("project", project.getName());
		out.put("pkey", project.getPkey());
		out.put("subscriptions", subscriptions);
		return out;
	}

	private Map<String, Object> refreshSubscription(final Integer subscriptionId) {
		if (subscriptionId == null) {
			return Map.of("error", "subscriptionId manquant");
		}
		// refreshStatus() re-checks the tool live and enforces visibility (checkVisible).
		final var status = subscriptionResource.refreshStatus(subscriptionId);
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("subscriptionId", status.getId());
		out.put("tool", status.getNode());
		out.put("status", status.getStatus() == null ? "unknown" : status.getStatus().name());
		// Data minimization: expose only the CONFIGURED PARAMETER NAMES, never their values.
		// Ligoj already strips secured (secret) parameters; we additionally keep non-secret
		// values out of the third-party LLM request — the agent only needs to know what is set.
		final var parameters = status.getParameters();
		out.put("configuredParameters",
				parameters == null ? List.of() : new TreeSet<>(parameters.keySet()));
		return out;
	}

	private Map<String, Object> toolStatus(final String node) {
		final NodeStatus status = nodeResource.getNodeStatus(node);
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("node", node);
		out.put("status", status == null ? "unknown" : status.name());
		return out;
	}

	private Tool.InputSchema stringSchema(final String property, final String description) {
		return Tool.InputSchema.builder()
				.properties(Tool.InputSchema.Properties.builder()
						.putAdditionalProperty(property,
								JsonValue.from(Map.of("type", "string", "description", description)))
						.build())
				.required(List.of(property)).build();
	}

	private String stringArg(final JsonValue input, final String key) {
		if (input == null) {
			return null;
		}
		final Object value = input.convert(Map.class).get(key);
		return value == null ? null : value.toString();
	}

	private Integer intArg(final JsonValue input, final String key) {
		final var raw = stringArg(input, key);
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return (int) Double.parseDouble(raw.trim());
		} catch (final NumberFormatException e) {
			return null;
		}
	}

	private String truncate(final String value, final int max) {
		if (value == null) {
			return "";
		}
		return value.length() <= max ? value : value.substring(0, max) + "…";
	}

	private String json(final Object value) {
		try {
			return mapper.writeValueAsString(value);
		} catch (final Exception e) {
			return "{\"error\":\"serialization failed\"}";
		}
	}
}
