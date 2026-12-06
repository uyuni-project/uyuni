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
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.suse.manager.webui.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.channel.ChannelTestUtility;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.TestUtils;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import spark.Request;
import spark.Response;

public class PackageControllerTest extends BaseControllerTestCase {

    @Test
    public void testSelectAllFilteredChannelPackages() throws Exception {
        String prefix = TestUtils.randomString();
        Channel channel = ChannelFactoryTest.createTestChannel(user);
        Package alphaOne = PackageTest.createTestPackage(user.getOrg(), prefix + "-alpha-one");
        Package alphaTwo = PackageTest.createTestPackage(user.getOrg(), prefix + "-alpha-two");
        Package omega = PackageTest.createTestPackage(user.getOrg(), prefix + "-omega");
        Package otherChannelAlpha = PackageTest.createTestPackage(user.getOrg(), prefix + "-alpha-three");
        ChannelTestUtility.testAddPackage(channel, alphaOne);
        ChannelTestUtility.testAddPackage(channel, alphaTwo);
        ChannelTestUtility.testAddPackage(channel, omega);
        ChannelTestUtility.testAddPackage(ChannelFactoryTest.createTestChannel(user), otherChannelAlpha);
        TestUtils.flushSession();

        Request request = getRequestWithCsrfAndParams("/manager/api/packages/list/:binary/channel/:cid",
                Map.of("f", "id", "q", prefix + "-alpha"), "binary", channel.getId());

        assertEquals(Set.of(alphaOne.getId(), alphaTwo.getId()), selectAll("channelPackages", request));
    }

    @Test
    public void testSelectAllFilteredPackages() throws Exception {
        String prefix = TestUtils.randomString();
        Package alpha = PackageTest.createTestPackage(user.getOrg(), prefix + "-alpha");
        PackageTest.createTestPackage(user.getOrg(), prefix + "-omega");
        TestUtils.flushSession();

        Request request = getRequestWithCsrfAndParams("/manager/api/packages/list/:binary/:kind",
                Map.of("f", "id", "q", prefix + "-alpha"), "binary", "all");

        assertEquals(Set.of(alpha.getId()), selectAll("data", request));
    }

    private Set<Long> selectAll(String handler, Request request) throws Exception {
        Method method = PackageController.class.getDeclaredMethod(handler, Request.class, Response.class,
                User.class);
        method.setAccessible(true);
        String json = (String) method.invoke(null, request, response, user);
        return Set.copyOf(new Gson().<List<Long>>fromJson(json, new TypeToken<List<Long>>() { }.getType()));
    }
}
