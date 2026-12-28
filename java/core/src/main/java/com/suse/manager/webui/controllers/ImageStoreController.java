/*
 * Copyright (c) 2015 SUSE LLC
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

import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.result;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.post;

import com.redhat.rhn.domain.access.AccessGroupFactory;
import com.redhat.rhn.domain.credentials.CredentialsFactory;
import com.redhat.rhn.domain.credentials.RegistryCredentials;
import com.redhat.rhn.domain.image.ImageFileTypeFactory;
import com.redhat.rhn.domain.image.ImageStore;
import com.redhat.rhn.domain.image.ImageStoreFactory;
import com.redhat.rhn.domain.image.ImageStoreType;
import com.redhat.rhn.domain.image.OSImageStoreContentRemover;
import com.redhat.rhn.domain.image.OSImageStoreUtils;
import com.redhat.rhn.domain.user.User;

import com.suse.manager.webui.errors.NotFoundException;
import com.suse.manager.webui.services.iface.SaltApi;
import com.suse.manager.webui.utils.gson.ImageStoreCreateRequest;
import com.suse.manager.webui.utils.gson.ResultJson;
import com.suse.utils.Json;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import org.apache.http.HttpStatus;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.Spark;
import spark.template.jade.JadeTemplateEngine;

/**
 * Spark controller class for image store pages and API endpoints.
 */
public class ImageStoreController {

    private static final Gson GSON = Json.GSON;
    private static Logger log = LogManager.getLogger(ImageStoreController.class);

    private final SaltApi saltApi;

    /**
     * Constructor
     *
     * @param saltApiIn the Salt API used to remove the content of deleted OS image stores
     */
    public ImageStoreController(SaltApi saltApiIn) {
        this.saltApi = saltApiIn;
    }

    /**
     * Invoked from Router. Initialize routes for Systems Views.
     *
     * @param jade the Jade engine to use to render the pages
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/cm/imagestores",
                withUserPreferences(withCsrfToken(withUser(ImageStoreController::listView))), jade);
        get("/manager/cm/imagestores/create",
                withCsrfToken(withUser(ImageStoreController::createView)), jade);
        get("/manager/cm/imagestores/edit/:id",
                withCsrfToken(withUser(ImageStoreController::updateView)), jade);

        get("/manager/api/cm/imagestores", withUser(this::list));
        get("/manager/api/cm/imagestores/type/:type",
                withUser(this::listAllWithType));
        get("/manager/api/cm/imagestores/:id", withUser(this::getSingle));
        get("/manager/api/cm/imagestores/find/:label",
                withUser(this::getSingleByLabel));
        post("/manager/api/cm/imagestores/create",
                withUser(this::create));
        post("/manager/api/cm/imagestores/update/:id",
                withUser(this::update));
        post("/manager/api/cm/imagestores/delete",
                withUser(this::delete));

        get("/manager/api/cm/imagestores/:id/filetypes", withUser(this::getFileTypes));
        post("/manager/api/cm/imagestores/:id/filetypes/add", withUser(this::addFileType));
        post("/manager/api/cm/imagestores/:id/filetypes/update", withUser(this::updateFileType));
        post("/manager/api/cm/imagestores/:id/filetypes/delete", withUser(this::deleteFileType));
    }

    /**
     * Returns a view to list image stores
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the model and view
     */
    public static ModelAndView listView(Request req, Response res, User user) {
        Map<String, Object> data = new HashMap<>();
        data.put("is_admin", user.isMemberOf(AccessGroupFactory.getImageAdmin()));
        return new ModelAndView(data, "templates/content_management/list-stores.jade");
    }

    /**
     * Returns a view to display create form
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the model and view
     */
    public static ModelAndView createView(Request req, Response res, User user) {
        Map<String, Object> data = new HashMap<>();
        data.put("is_admin", user.isMemberOf(AccessGroupFactory.getImageAdmin()));
        return new ModelAndView(data, "templates/content_management/edit-store.jade");
    }

    /**
     * Returns a view to display update form
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the model and view
     */
    public static ModelAndView updateView(Request req, Response res, User user) {
        Long storeId;
        try {
            storeId = Long.parseLong(req.params("id"));
        }
        catch (NumberFormatException e) {
            throw new NotFoundException();
        }

        Optional<ImageStore> store =
                ImageStoreFactory.lookupByIdAndOrg(storeId, user.getOrg());
        if (!store.isPresent()) {
            res.redirect("/rhn/manager/cm/imagestores/create");
        }

        Map<String, Object> data = new HashMap<>();
        data.put("store_id", storeId);
        data.put("is_admin", user.isMemberOf(AccessGroupFactory.getImageAdmin()));
        return new ModelAndView(data, "templates/content_management/edit-store.jade");
    }

    /**
     * Processes a POST request to delete a list of image stores
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object delete(Request req, Response res, User user) {
        List<Long> ids;
        try {
            ids = Arrays.asList(GSON.fromJson(req.body(), Long[].class));
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        List<ImageStore> stores = ImageStoreFactory.lookupByIdsAndOrg(ids, user.getOrg());
        if (stores.size() < ids.size()) {
            return result(res, ResultJson.error("not_found"), new TypeToken<>() { });
        }

        if (stores.stream().anyMatch(ImageStoreFactory::isDefaultOSImageStore)) {
            return result(res, ResultJson.error("default_store"), new TypeToken<>() { });
        }

        // Validate all OS image stores before deleting any of them, so a busy store does not leave
        // the already processed stores deleted.
        for (ImageStore store : stores) {
            if (ImageStoreFactory.TYPE_OS_IMAGE.equals(store.getStoreType())) {
                try {
                    OSImageStoreContentRemover.assertRemovable(store);
                }
                catch (IllegalStateException e) {
                    return result(res, HttpStatus.SC_CONFLICT, ResultJson.error(e.getMessage()),
                            new TypeToken<>() { });
                }
            }
        }

        try {
            stores.forEach(store -> ImageStoreFactory.delete(store, saltApi));
        }
        catch (IllegalStateException e) {
            return result(res, HttpStatus.SC_CONFLICT, ResultJson.error(e.getMessage()), new TypeToken<>() { });
        }
        return result(res, ResultJson.success(stores.size()), new TypeToken<>() { });
    }

    /**
     * Processes a GET request to get a single image store object
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object getSingle(Request req, Response res, User user) {
        Long storeId;
        try {
            storeId = Long.parseLong(req.params("id"));
        }
        catch (NumberFormatException e) {
            throw new NotFoundException();
        }

        Optional<ImageStore> store = ImageStoreFactory.lookupByIdAndOrg(storeId,
                user.getOrg());

        return store.map(s -> {
            JsonObject json = new JsonObject();
            json.addProperty("id", s.getId());
            json.addProperty("label", s.getLabel());
            json.addProperty("uri", s.getUri());
            json.addProperty("storeType", s.getStoreType().getLabel());
            json.addProperty("isDefault", ImageStoreFactory.isDefaultOSImageStore(s));

            if (s.getCreds() != null && s.getCreds().isTypeOf(RegistryCredentials.class)) {
                RegistryCredentials dc = s.getCreds();
                json.addProperty("username", dc.getUsername());
                json.addProperty("password", dc.getPassword());
                json.addProperty("useCredentials", true);
            }
            else {
                json.addProperty("useCredentials", false);
            }

            return result(res, ResultJson.success(json), new TypeToken<>() { });
        }).orElseGet(() -> result(res, ResultJson.error("not_found"), new TypeToken<>() { }));
    }

    /**
     * Processes a GET request to get a single image store object by label
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object getSingleByLabel(Request req, Response res, User user) {
        String storeLabel = req.params("label");

        Optional<ImageStore> store = ImageStoreFactory.lookupBylabelAndOrg(storeLabel,
                user.getOrg());

        return store.map(s -> {
            String uriPrefix = "";
            if (ImageStoreFactory.TYPE_OS_IMAGE.equals(s.getStoreType())) {
                uriPrefix = OSImageStoreUtils.getOSImageStoreURI();
            }

            JsonObject json = new JsonObject();
            json.addProperty("id", s.getId());
            json.addProperty("label", s.getLabel());
            json.addProperty("uri", uriPrefix + s.getUri());
            json.addProperty("storeType", s.getStoreType().getLabel());
            json.addProperty("isDefault", ImageStoreFactory.isDefaultOSImageStore(s));

            if (s.getCreds() != null && s.getCreds().isTypeOf(RegistryCredentials.class)) {
                RegistryCredentials dc = s.getCreds();
                json.addProperty("username", dc.getUsername());
                json.addProperty("password", dc.getPassword());
                json.addProperty("useCredentials", true);
            }
            else {
                json.addProperty("useCredentials", false);
            }

            return result(res, ResultJson.success(json), new TypeToken<>() { });
        }).orElseGet(() -> result(res, ResultJson.error("not_found"), new TypeToken<>() { }));
    }

    /**
     * Processes a GET request to get a list of all image store objects of a specific type
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object listAllWithType(Request req, Response res, User user) {
        String type = req.params("type");
        List<ImageStore> imageStores = ImageStoreFactory.listByTypeLabelAndOrg(type, user.getOrg());

        return json(res, getJsonList(imageStores), new TypeToken<>() { });
    }

    /**
     * Processes a GET request to get a list of all image store objects
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object list(Request req, Response res, User user) {
        List<ImageStore> imageStores = ImageStoreFactory.listImageStores(user.getOrg());

        return json(res, getJsonList(imageStores), new TypeToken<>() { });
    }

    /**
     * Processes a POST request to update an existing image store
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object update(Request req, Response res, User user) {
        ImageStoreCreateRequest updateRequest;
        try {
            updateRequest = GSON.fromJson(req.body(), ImageStoreCreateRequest.class);
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        Long storeId = Long.parseLong(req.params("id"));
        Optional<ImageStore> store =
                ImageStoreFactory.lookupByIdAndOrg(storeId, user.getOrg());

        ResultJson result = store.map(s -> {

            if (s.getStoreType().equals(ImageStoreFactory.TYPE_OS_IMAGE)) {
                log.warn("Updating OS Image store is not allowed.");
                throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
            }

            s.setLabel(updateRequest.getLabel());
            s.setUri(updateRequest.getUri());
            s.setOrg(user.getOrg());
            setStoreCredentials(s, updateRequest);

            ImageStoreFactory.save(s);

            return ResultJson.success();
        }).orElseGet(() -> ResultJson.error("not_found"));

        return result(res, result, new TypeToken<>() { });
    }

    /**
     * Processes a POST request to create a new image store
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object create(Request req, Response res, User user) {
        ImageStoreCreateRequest createRequest;
        try {
            createRequest = GSON.fromJson(req.body(), ImageStoreCreateRequest.class);
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        Optional<ImageStoreType> storeType = ImageStoreFactory.lookupStoreTypeByLabel(createRequest.getStoreType());

        if (!storeType.isPresent()) {
            log.warn("Invalid store type: {}", createRequest.getStoreType());
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        if (storeType.get().equals(ImageStoreFactory.TYPE_OS_IMAGE)) {
            try {
                ImageStoreFactory.createOSImageStore(createRequest.getLabel(), user.getOrg());
                return result(res, ResultJson.success(), new TypeToken<>() { });
            }
            catch (IllegalArgumentException e) {
                log.warn("Cannot create OS Image store: {}", e.getMessage());
                return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error(e.getMessage()),
                        new TypeToken<>() { });
            }
        }

        ImageStore imageStore = new ImageStore();
        imageStore.setLabel(createRequest.getLabel());
        imageStore.setUri(createRequest.getUri());
        setStoreCredentials(imageStore, createRequest);
        imageStore.setStoreType(storeType.get());
        imageStore.setOrg(user.getOrg());

        try {
            ImageStoreFactory.save(imageStore);
        }
        catch (IllegalArgumentException e) {
            log.warn("Cannot create image store: {}", e.getMessage());
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error(e.getMessage()),
                    new TypeToken<>() { });
        }

        return result(res, ResultJson.success(), new TypeToken<>() { });
    }

    /**
     * Processes a GET request to list the file types of an OS image store.
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the JSON list of file types
     */
    public Object getFileTypes(Request req, Response res, User user) {
        Optional<ImageStore> store = lookupStore(req, user);
        if (store.isEmpty()) {
            return result(res, ResultJson.error("not_found"), new TypeToken<>() { });
        }
        if (!isOSImageStore(store.get())) {
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error("not_os_image_store"),
                    new TypeToken<>() { });
        }

        List<JsonObject> fileTypes = ImageFileTypeFactory.listFileTypes(store.get()).stream()
                .map(type -> {
                    JsonObject json = new JsonObject();
                    json.addProperty("extension", type.getExtension());
                    json.addProperty("filetype", type.getFiletype());
                    json.addProperty("comment", type.getComment());
                    json.addProperty("enabled", type.isEnabled());
                    return json;
                })
                .collect(Collectors.toList());
        return json(res, fileTypes, new TypeToken<>() { });
    }

    /**
     * Processes a POST request to add a file type to an OS image store.
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object addFileType(Request req, Response res, User user) {
        Optional<ImageStore> store = lookupStore(req, user);
        if (store.isEmpty()) {
            return result(res, ResultJson.error("not_found"), new TypeToken<>() { });
        }
        if (!isOSImageStore(store.get())) {
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error("not_os_image_store"),
                    new TypeToken<>() { });
        }

        AddFileTypeRequest body;
        try {
            body = GSON.fromJson(req.body(), AddFileTypeRequest.class);
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }
        if (body == null) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        try {
            ImageFileTypeFactory.addFileType(store.get(), body.extension, body.filetype, body.comment,
                    body.enabled == null || body.enabled);
        }
        catch (IllegalArgumentException e) {
            log.warn("Cannot add file type: {}", e.getMessage());
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error(e.getMessage()), new TypeToken<>() { });
        }
        return result(res, ResultJson.success(), new TypeToken<>() { });
    }

    /**
     * Processes a POST request to enable or disable a file type of an OS image store.
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object updateFileType(Request req, Response res, User user) {
        Optional<ImageStore> store = lookupStore(req, user);
        if (store.isEmpty()) {
            return result(res, ResultJson.error("not_found"), new TypeToken<>() { });
        }
        if (!isOSImageStore(store.get())) {
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error("not_os_image_store"),
                    new TypeToken<>() { });
        }

        UpdateFileTypeRequest body;
        try {
            body = GSON.fromJson(req.body(), UpdateFileTypeRequest.class);
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }
        if (body == null) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }
        if (body.enabled == null) {
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error("Missing enabled field"),
                    new TypeToken<>() { });
        }

        try {
            ImageFileTypeFactory.setEnabled(store.get(), body.extension, body.enabled);
        }
        catch (IllegalArgumentException e) {
            log.warn("Cannot update file type: {}", e.getMessage());
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error(e.getMessage()), new TypeToken<>() { });
        }
        return result(res, ResultJson.success(), new TypeToken<>() { });
    }

    /**
     * Processes a POST request to remove a file type from an OS image store.
     *
     * @param req the request object
     * @param res the response object
     * @param user the authorized user
     * @return the result JSON object
     */
    public Object deleteFileType(Request req, Response res, User user) {
        Optional<ImageStore> store = lookupStore(req, user);
        if (store.isEmpty()) {
            return result(res, ResultJson.error("not_found"), new TypeToken<>() { });
        }
        if (!isOSImageStore(store.get())) {
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error("not_os_image_store"),
                    new TypeToken<>() { });
        }

        DeleteFileTypeRequest body;
        try {
            body = GSON.fromJson(req.body(), DeleteFileTypeRequest.class);
        }
        catch (JsonParseException e) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }
        if (body == null) {
            throw Spark.halt(HttpStatus.SC_BAD_REQUEST);
        }

        try {
            ImageFileTypeFactory.removeFileType(store.get(), body.extension);
        }
        catch (IllegalArgumentException e) {
            log.warn("Cannot remove file type: {}", e.getMessage());
            return result(res, HttpStatus.SC_BAD_REQUEST, ResultJson.error(e.getMessage()), new TypeToken<>() { });
        }
        return result(res, ResultJson.success(), new TypeToken<>() { });
    }

    private Optional<ImageStore> lookupStore(Request req, User user) {
        long storeId;
        try {
            storeId = Long.parseLong(req.params("id"));
        }
        catch (NumberFormatException e) {
            throw new NotFoundException();
        }
        return ImageStoreFactory.lookupByIdAndOrg(storeId, user.getOrg());
    }

    private static boolean isOSImageStore(ImageStore store) {
        return ImageStoreFactory.TYPE_OS_IMAGE.equals(store.getStoreType());
    }

    /**
     * Creates a list of JSON objects for a list of {@link ImageStore} instances
     *
     * @param imageStoreList the image store list
     * @return the list of JSON objects
     */
    private static List<JsonObject> getJsonList(List<ImageStore> imageStoreList) {
        return imageStoreList.stream().map(imageStore -> {
            String uriPrefix = ImageStoreFactory.TYPE_OS_IMAGE.equals(imageStore.getStoreType()) ?
                    OSImageStoreUtils.getOSImageStoreURI() : "";
            JsonObject json = new JsonObject();
            json.addProperty("id", imageStore.getId());
            json.addProperty("label", imageStore.getLabel());
            json.addProperty("uri", uriPrefix + imageStore.getUri());
            json.addProperty("type", imageStore.getStoreType().getLabel());
            json.addProperty("storeType", imageStore.getStoreType().getLabel());
            json.addProperty("isDefault", ImageStoreFactory.isDefaultOSImageStore(imageStore));
            return json;
        }).collect(Collectors.toList());
    }

    private static void setStoreCredentials(ImageStore store, ImageStoreCreateRequest request) {
        if (request.isUseCredentials()) {
            String username = request.getUsername();
            String password = request.getPassword();

            RegistryCredentials dc = Optional.ofNullable(store.getCreds())
                .map(existingCreds -> {
                    existingCreds.setUsername(username);
                    existingCreds.setPassword(password);
                    return existingCreds;
                })
                .orElseGet(() -> CredentialsFactory.createRegistryCredentials(username, password));

            store.setCreds(dc);
        }
        else if (store.getCreds() != null) {
            CredentialsFactory.removeCredentials(store.getCreds());
            store.setCreds(null);
        }
    }

    private static class AddFileTypeRequest {
        private String extension;
        private String filetype;
        private String comment;
        private Boolean enabled;
    }

    private static class UpdateFileTypeRequest {
        private String extension;
        private Boolean enabled;
    }

    private static class DeleteFileTypeRequest {
        private String extension;
    }
}
