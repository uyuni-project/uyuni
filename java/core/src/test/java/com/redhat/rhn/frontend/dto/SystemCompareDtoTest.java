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

package com.redhat.rhn.frontend.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.redhat.rhn.domain.server.NetworkInterface;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerNetAddress4;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class SystemCompareDtoTest {

    @Test
    public void testCompareMarksRepeatedValuesAsSimilar() {
        SystemCompareDto dto = new SystemCompareDto(
                List.of(createServer(1L), createServer(1L), createServer(2L)), null);

        List<SystemCompareDto.Item> ids = dto.getSystemIds();

        assertEquals(List.of("1", "1", "2"), ids.stream().map(SystemCompareDto.Item::getValue).toList());
        assertEquals(List.of(true, true, false), ids.stream().map(SystemCompareDto.Item::isSimilar).toList());
    }

    @Test
    public void testCompareListMarksValuesSharedBetweenSystemsAsSimilar() {
        SystemCompareDto dto = new SystemCompareDto(List.of(
                createServer(1L, "192.0.2.1", "192.0.2.2"),
                createServer(2L, "192.0.2.1", "192.0.2.3")), null);

        List<List<SystemCompareDto.Item>> addresses = dto.getIpAddresses();

        assertEquals(2, addresses.size());
        assertEquals(Map.of("192.0.2.1", true, "192.0.2.2", false), similarByValue(addresses.get(0)));
        assertEquals(Map.of("192.0.2.1", true, "192.0.2.3", false), similarByValue(addresses.get(1)));
    }

    private static Map<String, Boolean> similarByValue(List<SystemCompareDto.Item> items) {
        return items.stream().collect(
                Collectors.toMap(SystemCompareDto.Item::getValue, SystemCompareDto.Item::isSimilar));
    }

    private static Server createServer(Long id, String... addresses) {
        Server server = new Server();
        server.setId(id);

        ArrayList<ServerNetAddress4> netAddresses = new ArrayList<>();
        for (String address : addresses) {
            netAddresses.add(new ServerNetAddress4(id, address));
        }
        NetworkInterface networkInterface = new NetworkInterface();
        networkInterface.setSa4(netAddresses);
        server.addNetworkInterface(networkInterface);
        return server;
    }
}
