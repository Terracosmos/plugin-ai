/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.util.List;

import org.ligoj.app.model.Node;
import org.ligoj.bootstrap.core.plugin.FeaturePlugin;
import org.springframework.stereotype.Component;

/**
 * Ligoj AI — enregistrement de la feature.
 * <p>
 * Point d'entrée du plugin : déclare la feature {@code service:ai} et fait charger le nœud
 * correspondant depuis {@code csv/node.csv} à l'installation. La logique métier (contexte
 * rights-aware, appels au modèle, serveur MCP) vit dans des services/resources dédiés.
 */
@Component
public class AiPluginResource implements FeaturePlugin {

	/**
	 * Clé de la feature (namespace REST {@code /service/ai}, assets web {@code ai}).
	 */
	public static final String KEY = "service:ai";

	@Override
	public String getKey() {
		return KEY;
	}

	@Override
	public String getName() {
		return "Ligoj AI";
	}

	/**
	 * Persiste le nœud {@code service:ai} depuis {@code csv/node.csv} à l'installation.
	 */
	@Override
	public List<Class<?>> getInstalledEntities() {
		return List.of(Node.class);
	}
}
