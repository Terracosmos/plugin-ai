/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.ligoj.app.api.NodeStatus;
import org.ligoj.app.api.ToolPlugin;
import org.ligoj.app.dao.ProjectRepository;
import org.ligoj.app.dao.SubscriptionRepository;
import org.ligoj.app.model.AbstractLongTask;
import org.ligoj.app.model.Event;
import org.ligoj.app.model.EventType;
import org.ligoj.app.model.Project;
import org.ligoj.app.resource.ServicePluginLocator;
import org.ligoj.app.resource.node.EventResource;
import org.ligoj.app.resource.node.NodeResource;
import org.ligoj.app.resource.node.ParameterValueResource;
import org.ligoj.app.resource.subscription.LongTaskRunnerSubscription;
import org.ligoj.app.resource.subscription.SubscriptionResource;
import org.ligoj.bootstrap.core.security.SecurityHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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

	/**
	 * Fenêtre d'historique des events de statut renvoyée au modèle.
	 */
	private static final int MAX_EVENTS = 20;

	/**
	 * Profondeur maximale de la chaîne de causes d'une exception remontée au modèle.
	 */
	private static final int MAX_CAUSES = 5;

	/**
	 * Longueur maximale d'un message d'erreur remonté au modèle.
	 */
	private static final int MAX_ERROR_LENGTH = 300;

	private final ObjectMapper mapper = new ObjectMapper();

	@PersistenceContext
	private EntityManager em;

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

	@Autowired
	private ServicePluginLocator locator;

	@Autowired
	private EventResource eventResource;

	@Autowired
	private ParameterValueResource parameterValueResource;

	/**
	 * Déclaration des outils au format OpenAI (tableau de {type:"function", function:{name,
	 * description, parameters}}), tel qu'attendu par les serveurs d'inférence locaux (Ollama, vLLM…).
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
				"Re-teste EN DIRECT une souscription : statut frais (UP/DOWN) et, en cas d'échec, la CAUSE "
						+ "RÉELLE (chaîne d'exceptions du plugin : timeout, DNS, authentification…). L'outil clé "
						+ "pour expliquer POURQUOI c'est en panne. Paramètre: subscriptionId (entier, via "
						+ "check_project_health).",
				"subscriptionId", "Identifiant numérique de la souscription."));
		tools.add(tool("get_subscription_history",
				"Historique des changements de statut d'une souscription (transitions UP/DOWN datées) : "
						+ "répond à « depuis quand c'est en panne ? » et révèle les pannes intermittentes. "
						+ "Paramètre: subscriptionId.",
				"subscriptionId", "Identifiant numérique de la souscription."));
		tools.add(tool("get_task_status",
				"Dernière tâche longue (import, provisioning…) d'une souscription : auteur, début, fin, état "
						+ "(running/done/failed). Paramètre: subscriptionId.",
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
			case "get_subscription_history" -> json(subscriptionHistory(intArg(input, "subscriptionId")));
			case "get_task_status" -> json(taskStatus(intArg(input, "subscriptionId")));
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
		tool.put("type", "function");
		final ObjectNode function = tool.putObject("function");
		function.put("name", name);
		function.put("description", description);
		final ObjectNode schema = function.putObject("parameters");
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
		// Visibility gate first, then run the tool check ourselves: unlike the core refresh endpoint
		// (which swallows the exception and only returns DOWN), this keeps the plugin's exception —
		// the actual "why" behind a DOWN status.
		final var subscription = subscriptionResource.checkVisible(subscriptionId);
		final var node = subscription.getNode().getId();
		final var parameters = subscriptionResource.getParameters(subscriptionId);
		final var secrets = securedValues(subscriptionId, parameters);

		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("subscriptionId", subscriptionId);
		out.put("tool", node);
		var status = NodeStatus.DOWN;
		try {
			final var checked = locator.getResourceExpected(node, ToolPlugin.class)
					.checkSubscriptionStatus(subscriptionId, node, parameters);
			status = checked.getStatus() == null ? NodeStatus.DOWN : checked.getStatus();
		} catch (final Exception e) {
			// The real diagnostic: expose the sanitized cause chain to the model.
			out.put("rootCause", causeChain(e, secrets));
		}
		out.put("status", status.name());
		// Keep the Ligoj event log in sync, as the core refresh endpoint does.
		eventResource.registerEvent(subscription, EventType.STATUS, status.name());
		// Data minimization: expose only the CONFIGURED PARAMETER NAMES, never their values.
		out.put("configuredParameters", new TreeSet<>(parameters.keySet()));
		return out;
	}

	private Map<String, Object> subscriptionHistory(final Integer subscriptionId) {
		if (subscriptionId == null) {
			return Map.of("error", "subscriptionId manquant");
		}
		final var subscription = subscriptionResource.checkVisible(subscriptionId);
		// STATUS events are only registered on value change: each row is a dated transition.
		final var events = em.createQuery(
				"FROM Event WHERE subscription.id = :id AND type = :type ORDER BY id DESC", Event.class)
				.setParameter("id", subscriptionId).setParameter("type", EventType.STATUS)
				.setMaxResults(MAX_EVENTS).getResultList();
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("subscriptionId", subscriptionId);
		out.put("tool", subscription.getNode().getId());
		if (events.isEmpty()) {
			out.put("transitions", List.of());
			out.put("note", "Aucun event de statut enregistré pour cette souscription");
			return out;
		}
		final var last = events.getFirst();
		out.put("currentStatus", last.getValue());
		out.put("currentStatusSince", last.getDate() == null ? null : last.getDate().toString());
		out.put("transitions", events.stream().map(e -> {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("date", e.getDate() == null ? null : e.getDate().toString());
			m.put("status", e.getValue());
			return m;
		}).toList());
		return out;
	}

	private Map<String, Object> taskStatus(final Integer subscriptionId) {
		if (subscriptionId == null) {
			return Map.of("error", "subscriptionId manquant");
		}
		final var subscription = subscriptionResource.checkVisible(subscriptionId);
		final var node = subscription.getNode().getId();
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("subscriptionId", subscriptionId);
		out.put("tool", node);
		@SuppressWarnings("rawtypes")
		final LongTaskRunnerSubscription runner = locator.getResource(node, LongTaskRunnerSubscription.class);
		if (runner == null) {
			out.put("task", null);
			out.put("note", "Cet outil ne gère pas de tâche longue");
			return out;
		}
		final var task = (AbstractLongTask<?, ?>) runner.getTaskInternal(subscriptionId);
		if (task == null) {
			out.put("task", null);
			out.put("note", "Aucune tâche longue exécutée pour cette souscription");
			return out;
		}
		final Map<String, Object> vo = new LinkedHashMap<>();
		vo.put("type", task.getClass().getSimpleName());
		vo.put("author", task.getAuthor());
		vo.put("start", task.getStart() == null ? null : task.getStart().toInstant().toString());
		vo.put("end", task.getEnd() == null ? null : task.getEnd().toInstant().toString());
		vo.put("state", task.isFinished() ? (task.isFailed() ? "failed" : "done") : "running");
		out.put("task", vo);
		return out;
	}

	/**
	 * Valeurs des paramètres SÉCURISÉS de la souscription (celles absentes de la vue non-sécurisée),
	 * à caviarder de tout message d'erreur avant envoi au modèle.
	 */
	private Set<String> securedValues(final int subscriptionId, final Map<String, String> parameters) {
		final var visible = parameterValueResource.getNonSecuredSubscriptionParameters(subscriptionId);
		return parameters.entrySet().stream()
				.filter(entry -> !visible.containsKey(entry.getKey()))
				.map(Map.Entry::getValue)
				.filter(value -> value != null && value.length() > 3)
				.collect(Collectors.toSet());
	}

	/**
	 * Chaîne de causes d'une exception, bornée et caviardée, exploitable par le modèle.
	 */
	private List<Map<String, Object>> causeChain(final Throwable e, final Set<String> secrets) {
		final var chain = new ArrayList<Map<String, Object>>();
		var current = e;
		while (current != null && chain.size() < MAX_CAUSES) {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("type", current.getClass().getSimpleName());
			m.put("message", truncate(redact(current.getMessage(), secrets), MAX_ERROR_LENGTH));
			chain.add(m);
			current = current.getCause() == current ? null : current.getCause();
		}
		return chain;
	}

	private String redact(final String message, final Set<String> secrets) {
		var result = message == null ? "" : message;
		for (final var secret : secrets) {
			result = result.replace(secret, "•••");
		}
		return result;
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
