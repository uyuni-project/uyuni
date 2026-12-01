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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.Mode;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.PackageItem;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class StepPayloadMapperTest {

    private static final List<StepPayload> SAMPLES = List.of(
            new ApplyStatesPayload(List.of("a", "b"), Map.of("key", "value"), true),
            new HighstatePayload(),
            new ScriptPayload("label", "#!/bin/sh\nexit 0", "root", "root", 60, false),
            new RebootPayload(),
            new PackagesPayload(Mode.INSTALLED,
                    List.of(new PackageItem("vim", "x86_64", "1", "9.0", "1.1"))));

    private static final StepPayload LATEST = new PackagesPayload(Mode.LATEST,
            List.of(new PackageItem("vim", null, null, null, null),
                    new PackageItem("curl", "x86_64", null, null, null)));

    /**
     * Fails when a new step type is added without a sample here, and with it the mapping to check.
     */
    @Test
    public void hasSampleForEveryStepType() {
        Set<Class<?>> sampled = SAMPLES.stream().map(Object::getClass).collect(Collectors.toSet());
        Set<Class<?>> permitted = Arrays.stream(StepPayload.class.getPermittedSubclasses())
                .collect(Collectors.toSet());
        assertEquals(permitted, sampled);
    }

    @Test
    public void mapAndBackKeepsLatestPackages() {
        assertEquals(LATEST, StepPayloadMapper.toPayload(StepPayloadMapper.toMap(LATEST)));
    }

    @Test
    public void mapAndBackKeepsEveryStepType() {
        for (StepPayload payload : SAMPLES) {
            assertEquals(payload, StepPayloadMapper.toPayload(StepPayloadMapper.toMap(payload)), payload.stepType());
        }
    }

    @Test
    public void rejectsUnknownType() {
        assertThrows(IllegalArgumentException.class, () -> StepPayloadMapper.toPayload(Map.of("type", "nope")));
    }
}
