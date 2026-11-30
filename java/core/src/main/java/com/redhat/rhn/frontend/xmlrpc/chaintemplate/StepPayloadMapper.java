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
package com.redhat.rhn.frontend.xmlrpc.chaintemplate;

import com.redhat.rhn.frontend.xmlrpc.InvalidArgsException;
import com.redhat.rhn.manager.action.chaintemplate.ApplyStatesPayload;
import com.redhat.rhn.manager.action.chaintemplate.HighstatePayload;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.Mode;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.PackageItem;
import com.redhat.rhn.manager.action.chaintemplate.RebootPayload;
import com.redhat.rhn.manager.action.chaintemplate.ScriptPayload;
import com.redhat.rhn.manager.action.chaintemplate.StepPayload;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Converts action chain template steps between API structs and {@link StepPayload}s.
 * The struct keys are documented in {@link ActionChainTemplateHandler}.
 */
public final class StepPayloadMapper {

    private static final String TYPE = "type";
    private static final String STATES = "states";
    private static final String PILLAR = "pillar";
    private static final String TRANSACTIONAL = "transactional_update";
    private static final String LABEL = "label";
    private static final String SCRIPT = "script";
    private static final String USERNAME = "username";
    private static final String GROUPNAME = "groupname";
    private static final String TIMEOUT = "timeout";
    private static final String MODE = "mode";
    private static final String PACKAGES = "packages";

    private StepPayloadMapper() {
    }

    /**
     * @param steps the steps as API structs
     * @return the payloads
     * @throws InvalidArgsException if a step is invalid
     */
    public static List<StepPayload> toPayloads(List<Map<String, Object>> steps) {
        return steps.stream().map(StepPayloadMapper::toPayload).toList();
    }

    /**
     * @param step a step as API struct
     * @return the payload
     * @throws InvalidArgsException if the step is invalid
     */
    public static StepPayload toPayload(Map<String, Object> step) {
        try {
            String type = (String) step.get(TYPE);
            if (type == null) {
                throw new InvalidArgsException("Every step needs a 'type'");
            }
            return switch (type) {
                case ApplyStatesPayload.TYPE -> new ApplyStatesPayload(stringList(step.get(STATES)),
                        map(step.get(PILLAR)), bool(step.get(TRANSACTIONAL)));
                case HighstatePayload.TYPE -> new HighstatePayload();
                case ScriptPayload.TYPE -> new ScriptPayload((String) step.get(LABEL), (String) step.get(SCRIPT),
                        (String) step.get(USERNAME), (String) step.get(GROUPNAME), number(step.get(TIMEOUT)),
                        bool(step.get(TRANSACTIONAL)));
                case RebootPayload.TYPE -> new RebootPayload();
                case PackagesPayload.TYPE -> new PackagesPayload(mode(step.get(MODE)),
                        packageItems(step.get(PACKAGES)));
                default -> throw new InvalidArgsException("Unknown step type: " + type);
            };
        }
        catch (IllegalArgumentException | ClassCastException e) {
            throw new InvalidArgsException(e.getMessage());
        }
    }

    /**
     * @param payload a payload
     * @return the payload as API struct
     */
    public static Map<String, Object> toMap(StepPayload payload) {
        Map<String, Object> result = new HashMap<>();
        result.put(TYPE, payload.stepType());
        if (payload instanceof ApplyStatesPayload p) {
            result.put(STATES, p.mods());
            result.put(PILLAR, p.pillar());
            result.put(TRANSACTIONAL, p.useTransactionalUpdate());
        }
        else if (payload instanceof ScriptPayload p) {
            result.put(LABEL, p.label());
            result.put(SCRIPT, p.contents());
            result.put(USERNAME, p.username());
            result.put(GROUPNAME, p.groupname());
            result.put(TIMEOUT, p.timeout());
            result.put(TRANSACTIONAL, p.useTransactionalUpdate());
        }
        else if (payload instanceof PackagesPayload p) {
            result.put(MODE, p.mode().name().toLowerCase(Locale.ROOT));
            result.put(PACKAGES, p.packages().stream().map(StepPayloadMapper::packageMap).toList());
        }
        // highstate and reboot steps have no parameters
        return result;
    }

    private static Map<String, Object> packageMap(PackageItem item) {
        Map<String, Object> result = new HashMap<>();
        result.put("name", item.name());
        result.put("arch", item.arch());
        if (item.epoch() != null) {
            result.put("epoch", item.epoch());
        }
        result.put("version", item.version());
        result.put("release", item.release());
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object value) {
        return value == null ? null : List.copyOf((List<String>) value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static boolean bool(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static long number(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("The timeout of a script step is required");
        }
        return ((Number) value).longValue();
    }

    private static Mode mode(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("The mode of a package step is required");
        }
        return Mode.valueOf(((String) value).toUpperCase(Locale.ROOT));
    }

    @SuppressWarnings("unchecked")
    private static List<PackageItem> packageItems(Object value) {
        if (value == null) {
            return null;
        }
        return ((List<Map<String, Object>>) value).stream()
                .map(p -> new PackageItem((String) p.get("name"), (String) p.get("arch"),
                        p.get("epoch") == null ? null : String.valueOf(p.get("epoch")),
                        (String) p.get("version"), (String) p.get("release")))
                .toList();
    }
}
