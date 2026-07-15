/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.ligoj.app.dao.ProjectRepository;
import org.ligoj.app.dao.SubscriptionRepository;
import org.ligoj.app.model.Project;
import org.ligoj.bootstrap.core.security.SecurityHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.Tool;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Outils <strong>rights-aware</strong> exposés au modèle (tool use). Chaque outil s'exécute avec
 * le login de l'utilisateur courant et n'accède qu'à des données que celui-ci pourrait voir dans
 * l'UI — les requêtes passent par les mécanismes de visibilité JPQL de Ligoj.
 * <p>
 * C'est ce qui transforme l'assistant en véritable agent : il va chercher lui-même la donnée
 * (projets, souscriptions, empreinte d'accès) au lieu de se contenter d'un contexte figé.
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
	private SecurityHelper securityHelper;

	/**
	 * Déclaration des outils passée au modèle.
	 *
	 * @return la liste des {@link Tool}.
	 */
	public List<Tool> specs() {
		final var noArgs = Tool.InputSchema.builder().build();
		return List.of(
				Tool.builder().name("list_projects")
						.description("Liste les projets visibles par l'utilisateur courant "
								+ "(nom, clé, description, nombre de souscriptions).")
						.inputSchema(noArgs).build(),
				Tool.builder().name("get_project_details")
						.description("Détaille un projet visible : ses souscriptions et l'outil "
								+ "(node) associé à chacune. Paramètre: pkey (clé du projet).")
						.inputSchema(Tool.InputSchema.builder()
								.properties(Tool.InputSchema.Properties.builder()
										.putAdditionalProperty("pkey",
												JsonValue.from(Map.of("type", "string",
														"description", "Clé fonctionnelle du projet (pkey).")))
										.build())
								.required(List.of("pkey")).build())
						.build(),
				Tool.builder().name("access_footprint")
						.description("Résume l'empreinte d'accès de l'utilisateur courant : nombre de "
								+ "projets visibles et outils (nodes) qu'il peut atteindre via ses souscriptions.")
						.inputSchema(noArgs).build());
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
			case "get_project_details" -> json(getProjectDetails(stringArg(input, "pkey")));
			case "access_footprint" -> json(accessFootprint());
			default -> "{\"error\":\"unknown tool: " + name + "\"}";
			};
		} catch (final RuntimeException e) {
			return "{\"error\":\"" + e.getClass().getSimpleName() + ": " + e.getMessage() + "\"}";
		}
	}

	private List<Project> visibleProjects() {
		return projectRepository.findAllLight(securityHelper.getLogin(), "", PageRequest.of(0, MAX_PROJECTS))
				.stream().map(row -> (Project) row[0]).toList();
	}

	private List<Map<String, Object>> listProjects() {
		return visibleProjects().stream().map(p -> {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("name", p.getName());
			m.put("pkey", p.getPkey());
			m.put("description", p.getDescription());
			m.put("subscriptions", subscriptionRepository.findAllByProject(p.getId()).size());
			return m;
		}).toList();
	}

	private Map<String, Object> getProjectDetails(final String pkey) {
		final var project = visibleProjects().stream().filter(p -> p.getPkey().equals(pkey)).findFirst()
				.orElse(null);
		if (project == null) {
			return Map.of("error", "Projet introuvable ou non visible: " + pkey);
		}
		final var subscriptions = subscriptionRepository.findAllByProject(project.getId()).stream().map(s -> {
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("subscriptionId", s.getId());
			m.put("tool", s.getNode().getId());
			m.put("toolName", s.getNode().getName());
			return m;
		}).toList();
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("name", project.getName());
		out.put("pkey", project.getPkey());
		out.put("description", project.getDescription());
		out.put("subscriptions", subscriptions);
		return out;
	}

	private Map<String, Object> accessFootprint() {
		final var projects = visibleProjects();
		final var tools = new TreeSet<String>();
		for (final var p : projects) {
			subscriptionRepository.findAllByProject(p.getId())
					.forEach(s -> tools.add(s.getNode().getId()));
		}
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("login", securityHelper.getLogin());
		out.put("visibleProjects", projects.size());
		out.put("reachableTools", tools);
		return out;
	}

	private String stringArg(final JsonValue input, final String key) {
		if (input == null) {
			return null;
		}
		final Object value = input.convert(Map.class).get(key);
		return value == null ? null : value.toString();
	}

	private String json(final Object value) {
		try {
			return mapper.writeValueAsString(value);
		} catch (final Exception e) {
			return "{\"error\":\"serialization failed\"}";
		}
	}
}
