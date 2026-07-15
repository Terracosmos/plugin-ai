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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
	 * Déclaration des outils au format API Messages (tableau de {name, description, input_schema}).
	 *
	 * @return le tableau JSON des outils.
	 */
	public ArrayNode specs() {
		final ArrayNode tools = mapper.createArrayNode();
		tools.add(tool("list_projects",
				"Liste les projets visibles par l'utilisateur (nom, clé/pkey, nombre de souscriptions). "
						+ "Utile pour retrouver la clé d'un projet.",
				null, null));
		tools.add(tool("check_project_health",
				"Diagnostic d'un projet visible : pour chaque souscription, l'outil (node) associé et son "
						+ "dernier statut connu (UP / DOWN / inconnu). Paramètre: pkey.",
				"pkey", "Clé fonctionnelle du projet (pkey)."));
		tools.add(tool("refresh_subscription",
				"Re-teste EN DIRECT une souscription et renvoie son statut frais (UP/DOWN). À utiliser "
						+ "pour confirmer une panne. Paramètre: subscriptionId (entier, via check_project_health).",
				"subscriptionId", "Identifiant numérique de la souscription."));
		tools.add(tool("get_tool_status",
				"Dernier statut connu d'un outil (node), ex. 'service:prov:aws'. Paramètre: node.",
				"node", "Identifiant du node/outil, ex. service:prov:aws."));
		return tools;
	}

	/**
	 * Exécute un outil et renvoie un résultat sérialisé (JSON compact) pour le modèle.
	 *
	 * @param name  nom de l'outil.
	 * @param input arguments fournis par le modèle (peut être {@code null}).
	 * @return le résultat, ou un message d'erreur exploitable par le modèle.
	 */
	public String execute(final String name, final JsonNode input) {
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

	private ObjectNode tool(final String name, final String description, final String property,
			final String propertyDescription) {
		final ObjectNode tool = mapper.createObjectNode();
		tool.put("name", name);
		tool.put("description", description);
		final ObjectNode schema = tool.putObject("input_schema");
		schema.put("type", "object");
		final ObjectNode properties = schema.putObject("properties");
		if (property != null) {
			final ObjectNode prop = properties.putObject(property);
			prop.put("type", "string");
			prop.put("description", propertyDescription);
			schema.putArray("required").add(property);
		}
		return tool;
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

	private String stringArg(final JsonNode input, final String key) {
		if (input == null || !input.hasNonNull(key)) {
			return null;
		}
		return input.get(key).asText();
	}

	private Integer intArg(final JsonNode input, final String key) {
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
