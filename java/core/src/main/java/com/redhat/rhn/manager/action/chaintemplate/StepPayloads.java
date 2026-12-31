/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package com.redhat.rhn.manager.action.chaintemplate;

import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateStep;

import com.suse.utils.Json;

import com.google.gson.reflect.TypeToken;

import java.util.Map;
import java.util.Optional;

/**
 * Conversion between {@link ActionChainTemplateStep} entities and typed {@link StepPayload}s.
 */
public final class StepPayloads {

    private static final Map<String, Class<? extends StepPayload>> TYPES = Map.of(
            ApplyStatesPayload.TYPE, ApplyStatesPayload.class,
            HighstatePayload.TYPE, HighstatePayload.class,
            ScriptPayload.TYPE, ScriptPayload.class,
            RebootPayload.TYPE, RebootPayload.class,
            PackagesPayload.TYPE, PackagesPayload.class);

    private StepPayloads() {
    }

    /**
     * @param stepType a step type label
     * @return the payload class of the step type, empty if the label is unknown
     */
    public static Optional<Class<? extends StepPayload>> payloadClass(String stepType) {
        return Optional.ofNullable(TYPES.get(stepType));
    }

    /**
     * Read the payload of a stored step.
     * @param step the step
     * @return the typed payload
     * @throws IllegalArgumentException if the step type is unknown
     */
    public static StepPayload fromStep(ActionChainTemplateStep step) {
        Class<? extends StepPayload> payloadClass = payloadClass(step.getStepType())
                .orElseThrow(() -> new IllegalArgumentException("Unknown step type: " + step.getStepType()));
        return Json.GSON.fromJson(Json.GSON.toJsonTree(step.getPayload()), payloadClass);
    }

    /**
     * Create a step entity from a payload. Template and sort order are set when the step is added
     * to a template.
     * @param payload the payload
     * @return the step entity
     */
    public static ActionChainTemplateStep toStep(StepPayload payload) {
        Map<String, Object> json = Json.GSON.fromJson(Json.GSON.toJson(payload),
                new TypeToken<Map<String, Object>>() { }.getType());
        return new ActionChainTemplateStep(payload.stepType(), json);
    }
}
