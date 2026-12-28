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

package com.suse.manager.webui.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.ActionFactoryTest;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.salt.build.ImageBuildAction;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.action.server.ServerActionTest;
import com.redhat.rhn.domain.image.ImageFileType;
import com.redhat.rhn.domain.image.ImageFileTypeFactory;
import com.redhat.rhn.domain.image.ImageInfo;
import com.redhat.rhn.domain.image.ImageInfoFactory;
import com.redhat.rhn.domain.image.ImageStore;
import com.redhat.rhn.domain.image.ImageStoreFactory;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.testing.ImageTestUtils;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.webui.services.TestSaltApi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.apache.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import spark.Request;

/**
 * Test for {@link ImageStoreController}.
 */
public class ImageStoreControllerTest extends BaseControllerTestCase {

    private ImageStoreController controller;

    @BeforeEach
    public void setUp() throws Exception {
        controller = new ImageStoreController(new TestSaltApi());
    }

    @Test
    public void testCreateOSImageStore() throws Exception {
        String body = "{\"label\":\"custom\",\"storeType\":\"os_image\"}";
        Request request = getPostRequestWithCsrfAndBody("/manager/api/cm/imagestores/create", body);

        String responseStr = (String) controller.create(request, response, user);
        assertNotNull(responseStr);
        assertTrue(responseStr.contains("\"success\":true"));

        ImageStore store = ImageStoreFactory.lookupBylabelAndOrg("custom", user.getOrg()).orElseThrow();
        assertEquals("custom", store.getLabel());
        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, store.getStoreType());
        assertEquals(user.getOrg().getId() + "-custom/", store.getUri());
    }

    @Test
    public void testFileTypeRoutesOnCustomStore() throws Exception {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();
        String storeId = store.getId().toString();

        Request getRequest = getRequestWithCsrf("/manager/api/cm/imagestores/:id/filetypes", storeId);
        String fileTypesJson = (String) controller.getFileTypes(getRequest, response, user);
        JsonArray fileTypes = JsonParser.parseString(fileTypesJson).getAsJsonArray();
        assertEquals(22, fileTypes.size());
        JsonObject raw = findByExtension(fileTypes, ".raw");
        assertNotNull(raw);
        assertFalse(raw.get("enabled").getAsBoolean());

        Request addRequest = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/:id/filetypes/add",
                "{\"extension\":\".test\",\"filetype\":\"image\",\"comment\":\"test\",\"enabled\":true}",
                storeId);
        String addResponse = (String) controller.addFileType(addRequest, response, user);
        assertTrue(addResponse.contains("\"success\":true"));

        ImageFileType added = ImageFileTypeFactory.lookupFileType(store, ".test").orElseThrow();
        assertTrue(added.isEnabled());
        assertEquals("image", added.getFiletype());

        Request updateRequest = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/:id/filetypes/update",
                "{\"extension\":\".test\",\"enabled\":false}",
                storeId);
        String updateResponse = (String) controller.updateFileType(updateRequest, response, user);
        assertTrue(updateResponse.contains("\"success\":true"));
        assertFalse(ImageFileTypeFactory.lookupFileType(store, ".test").orElseThrow().isEnabled());

        Request deleteRequest = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/:id/filetypes/delete",
                "{\"extension\":\".test\"}",
                storeId);
        String deleteResponse = (String) controller.deleteFileType(deleteRequest, response, user);
        assertTrue(deleteResponse.contains("\"success\":true"));
        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".test").isEmpty());
    }

    @Test
    public void testAddFileTypeDefaultsEnabled() throws Exception {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        Request addRequest = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/:id/filetypes/add",
                "{\"extension\":\".test\",\"filetype\":\"image\",\"comment\":\"test\"}",
                store.getId().toString());
        String addResponse = (String) controller.addFileType(addRequest, response, user);

        assertTrue(addResponse.contains("\"success\":true"));
        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".test").orElseThrow().isEnabled());
    }

    @Test
    public void testDeleteDefaultOSImageStoreIsRejected() throws Exception {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();

        Request request = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/delete",
                "[" + defaultStore.getId() + "]");
        String responseStr = (String) controller.delete(request, response, user);

        assertNotNull(responseStr);
        assertTrue(responseStr.contains("default_store"));
        assertTrue(ImageStoreFactory.lookupById(defaultStore.getId()).isPresent());
    }

    @Test
    public void testBulkDeleteRefusedWhenOneStoreIsBusy() throws Exception {
        ImageStore busyStore = ImageStoreFactory.createOSImageStore("busy", user.getOrg());
        ImageStore otherStore = ImageStoreFactory.createOSImageStore("other", user.getOrg());
        ImageInfo busyImage = ImageTestUtils.createImageInfo("busyimg", "1.0.0", busyStore, user);

        Server server = ServerFactoryTest.createTestServer(user);
        ImageBuildAction buildAction = (ImageBuildAction) ActionFactoryTest.createEmptyAction(
                user, ActionTypeEnum.TYPE_IMAGE_BUILD);
        ServerActionTest.createServerAction(server, buildAction, ServerAction::setStatusQueued);
        buildAction = (ImageBuildAction) ActionFactory.save(buildAction);
        busyImage.setBuildAction(buildAction);
        ImageInfoFactory.save(busyImage);
        TestUtils.flushSession();

        Request request = getPostRequestWithCsrfAndBody(
                "/manager/api/cm/imagestores/delete",
                "[" + busyStore.getId() + "," + otherStore.getId() + "]");
        String responseStr = (String) controller.delete(request, response, user);

        assertEquals(HttpStatus.SC_CONFLICT, response.status());
        assertTrue(responseStr.contains("running build or inspect action"));
        assertTrue(ImageStoreFactory.lookupById(busyStore.getId()).isPresent());
        assertTrue(ImageStoreFactory.lookupById(otherStore.getId()).isPresent());
    }

    @Test
    public void testListIncludesStoreTypeAndIsDefault() throws Exception {
        ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        Request request = getRequestWithCsrf("/manager/api/cm/imagestores");
        String responseStr = (String) controller.list(request, response, user);

        assertTrue(responseStr.contains("\"storeType\":\"os_image\""));
        assertTrue(responseStr.contains("\"isDefault\":true"));
    }

    private static JsonObject findByExtension(JsonArray fileTypes, String extension) {
        for (JsonElement element : fileTypes) {
            JsonObject fileType = element.getAsJsonObject();
            if (extension.equals(fileType.get("extension").getAsString())) {
                return fileType;
            }
        }
        return null;
    }
}
