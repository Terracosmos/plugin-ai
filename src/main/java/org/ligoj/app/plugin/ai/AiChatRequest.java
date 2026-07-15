/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps de requête du chat assistant.
 *
 * @param message  question de l'utilisateur.
 * @param cardType type de carte optionnel (ex. {@code diagnose-access}, {@code cloud-costs}) pour
 *                 contextualiser la réponse ; {@code null} pour un chat libre.
 */
public record AiChatRequest(@NotBlank @Size(max = 4000) String message, String cardType) {
}
