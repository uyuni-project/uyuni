/*
 * Copyright (c) 2016--2026 SUSE LLC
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

package com.suse.manager.webui.utils.gson;

import com.suse.salt.netapi.calls.wheel.Key;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;


/**
 * JSON representation of a Salt Minion.
 * @param id the minion id
 * @param fingerprint the fingerprint obtained from a call to {@code salt.wheel.key.finger}
 * @param state the minion status, one of {@code accepted}, {@code pending}, {@code rejected} or {@code denied}.
 * @param sid the server id
 */
public record SaltMinionJson(String id, String fingerprint, String state, Long sid) {
    public static final String STATE_ACCEPTED = "accepted";
    public static final String STATE_PENDING = "pending";
    public static final String STATE_REJECTED = "rejected";
    public static final String STATE_DENIED = "denied";

    /**
     * Creates a list of {@link SaltMinionJson} objects from a {@link Key.Fingerprints}
     * instance.
     *
     * @param fp result of a {@code salt.wheel.key.finger} call
     * @param isVisible predicate to check if minion is visible
     * @param sids map of sids with minion ids as keys, used to associate minions to
     *             corresponding server records
     * @return a list of Salt minions
     */
    public static List<SaltMinionJson> fromFingerprints(Key.Fingerprints fp, Map<String, Long> sids,
                                                        Predicate<String> isVisible) {
        return Stream.of(
                fromFingerprints(fp.getMinions(), sids, STATE_ACCEPTED, isVisible),
                fromFingerprints(fp.getDeniedMinions(), sids, STATE_DENIED, isVisible),
                fromFingerprints(fp.getRejectedMinions(), sids, STATE_REJECTED, isVisible),
                fromFingerprints(fp.getUnacceptedMinions(), sids, STATE_PENDING, isVisible)
            )
            .flatMap(Function.identity())
            .collect(Collectors.toList());
    }

    private static Stream<SaltMinionJson> fromFingerprints(Map<String, String> fingerprints, Map<String, Long> sids,
                                                           String state, Predicate<String> isVisible) {
        return fingerprints.entrySet().stream()
                .filter(s -> isVisible.test(s.getKey()))
                .map(m -> new SaltMinionJson(m.getKey(), m.getValue(), state, sids.get(m.getKey())));
    }
}
