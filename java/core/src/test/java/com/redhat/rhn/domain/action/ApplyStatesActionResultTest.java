/*
 * Copyright (c) 2018 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.domain.action;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.salt.ApplyStatesActionResult;
import com.redhat.rhn.domain.action.salt.StateResult;
import com.redhat.rhn.testing.BaseTestCase;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;


/**
 * ApplyStatesActionResultTest
 */
public class ApplyStatesActionResultTest extends BaseTestCase {

    /**
     * Tests getResult Method for invalid Output
     * @throws AssertionError exception if test fails
     */
    @Test
    public void testGetOptionalEmptyForMalformedOutput() throws AssertionError {
        ApplyStatesActionResult stateResult = new ApplyStatesActionResult();
        stateResult.setOutput("Gibberish".getBytes(StandardCharsets.UTF_8));
        Optional<List<StateResult>> result = stateResult.getResult();

        assertFalse(result.isPresent());
    }

    /**
     * Tests getResult Method for a failure message that is not a map of state results
     */
    @Test
    public void testGetOptionalEmptyForFailureMessage() {
        ApplyStatesActionResult stateResult = new ApplyStatesActionResult();
        stateResult.setOutput("{\"result\": false, \"retcode\": 1, \"comment\": \"failed\"}"
                .getBytes(StandardCharsets.UTF_8));

        assertFalse(stateResult.getResult().isPresent());
    }

    /**
     * Tests getResult Method for an action without output
     */
    @Test
    public void testGetEmptyListForEmptyOutput() {
        ApplyStatesActionResult stateResult = new ApplyStatesActionResult();
        stateResult.setOutput(new byte[0]);

        assertTrue(stateResult.getResult().orElseThrow().isEmpty());
    }

    /**
     * Tests getResult Method for valid Output
     * @throws AssertionError exception if test fails
     */
    @Test
    public void testResultIsPresentForValidStateRun() throws AssertionError {
        ApplyStatesActionResult stateResult = new ApplyStatesActionResult();

        String stdout  = """
                        cmd_|-date_|-date_|-run:
                            comment: Command \"date\" run
                            name: date
                            start_time: '08:17:16.063154'
                            result: true
                            duration: 36.353
                            __run_num__: 0.0
                            __sls__: manager_org_1.testchannel
                            changes:
                                pid: 1346.0
                                retcode: 0.0
                                stderr: ''
                                stdout: Wed Nov 28 08:17:16 CET 2018
                            __id__: date
                        """;

        stateResult.setOutput(stdout.getBytes(StandardCharsets.UTF_8));

        Optional<List<StateResult>> result = stateResult.getResult();

        assertTrue(result.isPresent());
    }
}
