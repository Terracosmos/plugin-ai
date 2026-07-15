/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.util.List;

import org.ligoj.app.dao.ProjectRepository;
import org.ligoj.app.model.Project;
import org.ligoj.bootstrap.core.security.SecurityHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fournit à l'assistant un contexte <strong>rights-aware</strong> : chaque lecture est filtrée par
 * le login de l'utilisateur courant via les requêtes JPQL de visibilité déjà en place dans Ligoj.
 * L'assistant ne peut donc jamais « voir » plus que ce que l'utilisateur verrait dans l'UI.
 * <p>
 * Ce service est le socle des futurs outils MCP (list_projects, diagnose_access, get_cloud_costs…).
 */
@Service
@Transactional
public class AiContextService {

	/**
	 * Plafond de projets remontés dans le contexte (garde-fou volumétrie/tokens).
	 */
	private static final int MAX_PROJECTS = 100;

	@Autowired
	private ProjectRepository projectRepository;

	@Autowired
	private SecurityHelper securityHelper;

	/**
	 * Projet visible par l'utilisateur courant, exposé à l'assistant.
	 *
	 * @param name          nom du projet.
	 * @param pkey          clé fonctionnelle.
	 * @param description   description libre (peut être {@code null}).
	 * @param subscriptions nombre de souscriptions attachées.
	 */
	public record ProjectContext(String name, String pkey, String description, long subscriptions) {
	}

	/**
	 * Liste les projets visibles par l'utilisateur connecté (droits appliqués côté JPQL).
	 *
	 * @return les projets visibles, bornés à {@value #MAX_PROJECTS}.
	 */
	public List<ProjectContext> visibleProjects() {
		final var login = securityHelper.getLogin();
		return projectRepository.findAllLight(login, "", PageRequest.of(0, MAX_PROJECTS)).stream().map(row -> {
			final var project = (Project) row[0];
			final var subscriptions = ((Number) row[1]).longValue();
			return new ProjectContext(project.getName(), project.getPkey(), project.getDescription(), subscriptions);
		}).toList();
	}
}
