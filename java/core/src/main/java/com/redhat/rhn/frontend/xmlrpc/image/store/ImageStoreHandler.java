/*
 * Copyright (c) 2017 SUSE LLC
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
package com.redhat.rhn.frontend.xmlrpc.image.store;

import com.redhat.rhn.domain.image.ImageFileType;
import com.redhat.rhn.domain.image.ImageFileTypeFactory;
import com.redhat.rhn.domain.image.ImageStore;
import com.redhat.rhn.domain.image.ImageStoreFactory;
import com.redhat.rhn.domain.image.ImageStoreType;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.BaseHandler;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.frontend.xmlrpc.NoSuchImageStoreException;

import com.suse.manager.api.ReadOnly;
import com.suse.manager.webui.services.iface.SaltApi;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * ImageStoreHandler
 * @apidoc.namespace image.store
 * @apidoc.doc Provides methods to access and modify image stores.
 */
public class ImageStoreHandler extends BaseHandler {

    private final SaltApi saltApi;

    /**
     * Constructor
     * @param saltApiIn the salt API
     */
    public ImageStoreHandler(SaltApi saltApiIn) {
        saltApi = saltApiIn;
    }

    /**
     * Create a new Image Store
     * @param loggedInUser the current User
     * @param label the label
     * @param uri the uri
     * @param storeType the store type
     * @param credentials optional credentials
     * @return 1 on success
     *
     * @apidoc.doc Create a new image store. For os_image stores the label is validated and the uri and
     * credentials are ignored.
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "label")
     * @apidoc.param #param("string", "uri")
     * @apidoc.param #param("string", "storeType")
     * @apidoc.param #struct_desc("credentials", "optional")
     *   #prop("string", "username")
     *   #prop("string", "password")
     * #struct_desc_end()
     * @apidoc.returntype #return_int_success()
     */
    public int create(User loggedInUser, String label, String uri, String storeType,
            Map<String, String> credentials) {
        Optional<ImageStoreType> st = ImageStoreFactory.lookupStoreTypeByLabel(storeType);
        if (!st.isPresent()) {
            throw new InvalidParameterException("Unknown image store type: " + storeType);
        }
        if (ImageStoreFactory.TYPE_OS_IMAGE.equals(st.get())) {
            try {
                ImageStoreFactory.createOSImageStore(label, loggedInUser.getOrg());
            }
            catch (IllegalArgumentException e) {
                throw new InvalidParameterException(e.getMessage());
            }
            return 1;
        }
        if (StringUtils.isEmpty(label)) {
            throw new InvalidParameterException("Label cannot be empty.");
        }
        else if (ImageStoreFactory.lookupBylabelAndOrg(label, loggedInUser.getOrg()).isPresent()) {
            throw new InvalidParameterException("Image store already exists.");
        }
        if (StringUtils.isEmpty(uri)) {
            throw new InvalidParameterException("Uri cannot be empty.");
        }
        ImageStore imageStore = new ImageStore();
        imageStore.setLabel(label);
        imageStore.setUri(uri);
        imageStore.setStoreType(st.get());
        imageStore.setOrg(loggedInUser.getOrg());

        if (credentials != null) {
            imageStore.setCreds(ImageStoreFactory.createCredentials(credentials, st.get()));
        }
        ImageStoreFactory.save(imageStore);

        return 1;
    }

    /**
     * List available Image Store Types
     * @param loggedInUser The current user
     * @return Array of ImageStoreType objects
     *
     * @apidoc.doc List available image store types
     * @apidoc.param #session_key()
     * @apidoc.returntype #return_array_begin() $ImageStoreTypeSerializer #array_end()
     */
    @ReadOnly
    public List<ImageStoreType> listImageStoreTypes(User loggedInUser) {
        return ImageStoreFactory.listImageStoreTypes();
    }

    /**
     * List all configured image stores visible for the logged in user
     * @param loggedInUser The current User
     * @return Array of ImageStore Objects
     *
     * @apidoc.doc List available image stores
     * @apidoc.param #session_key()
     * @apidoc.returntype #return_array_begin() $ImageStoreSerializer #array_end()
     */
    @ReadOnly
    public List<ImageStore> listImageStores(User loggedInUser) {
        return new ArrayList<>(ImageStoreFactory.listImageStores(loggedInUser.getOrg()));
    }

    /**
     * Get Image Store Details
     * @param loggedInUser The Current User
     * @param label the Image Store Label
     * @return ImageStore Object
     *
     * @apidoc.doc Get details of an image store
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "label")
     * @apidoc.returntype $ImageStoreSerializer
     */
    @ReadOnly
    public ImageStore getDetails(User loggedInUser, String label) {
        if (StringUtils.isEmpty(label)) {
            throw new InvalidParameterException("Label cannot be empty.");
        }

        Optional<ImageStore> store = ImageStoreFactory.lookupBylabelAndOrg(label,
                loggedInUser.getOrg());
        if (!store.isPresent()) {
            throw new NoSuchImageStoreException(label);
        }
        return store.get();
    }

    /**
     * Delete an Image Store
     * @param loggedInUser the current User
     * @param label the image store label
     * @return i on success
     *
     * @apidoc.doc Delete an image store. For OS image stores this removes the store's images and the
     * profiles that target it.
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "label")
     * @apidoc.returntype #return_int_success()
     */
    public int delete(User loggedInUser, String label) {
        Optional<ImageStore> store = ImageStoreFactory.lookupBylabelAndOrg(label,
                loggedInUser.getOrg());
        if (!store.isPresent()) {
            throw new NoSuchImageStoreException(label);
        }
        if (ImageStoreFactory.isDefaultOSImageStore(store.get())) {
            throw new InvalidParameterException("Cannot delete the default OS Image store");
        }
        try {
            ImageStoreFactory.delete(store.get(), saltApi);
        }
        catch (IllegalStateException e) {
            throw new InvalidParameterException(e.getMessage());
        }
        return 1;
    }

    /**
     * Set details of an Image Store
     * @param loggedInUser the current User
     * @param label the label
     * @param details A map containing the new details
     * @return 1 on success
     *
     * @apidoc.doc Set details of an image store
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "label")
     * @apidoc.param
     *   #struct_desc("details", "image store details")
     *     #prop("string", "uri")
     *     #prop_desc("string", "username", "pass empty string to unset credentials")
     *     #prop("string", "password")
     *   #struct_end()
     * @apidoc.returntype #return_int_success()
     */
    public int setDetails(User loggedInUser, String label, Map details) {
        Set<String> validKeys = new HashSet<>();
        validKeys.add("uri");
        validKeys.add("username");
        validKeys.add("password");
        validateMap(validKeys, details);

        if (StringUtils.isEmpty(label)) {
            throw new InvalidParameterException("Label cannot be empty.");
        }
        Optional<ImageStore> optstore = ImageStoreFactory.lookupBylabelAndOrg(label,
                loggedInUser.getOrg());
        if (!optstore.isPresent()) {
            throw new NoSuchImageStoreException(label);
        }
        ImageStore store = optstore.get();

        if (ImageStoreFactory.TYPE_OS_IMAGE.equals(store.getStoreType())) {
            throw new InvalidParameterException("Cannot set details of an OS image store");
        }

        if (details.containsKey("uri")) {
            store.setUri((String) details.get("uri"));
        }
        if (details.containsKey("username")) {
            store.setCreds(ImageStoreFactory.createCredentials(details,
                    store.getStoreType()));
        }
        ImageStoreFactory.save(store);
        return 1;
    }

    /**
     * List the file types of an OS image store
     * @param loggedInUser the current User
     * @param storeLabel the image store label
     * @return the file types of the store
     *
     * @apidoc.doc List the file types of an OS image store
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "storeLabel")
     * @apidoc.returntype #return_array_begin() $ImageFileTypeSerializer #array_end()
     */
    @ReadOnly
    public List<ImageFileType> listFileTypes(User loggedInUser, String storeLabel) {
        ImageStore store = lookupOSImageStore(loggedInUser, storeLabel);
        return ImageFileTypeFactory.listFileTypes(store);
    }

    /**
     * Add a file type to an OS image store
     * @param loggedInUser the current User
     * @param storeLabel the image store label
     * @param extension the file extension, including the leading dot
     * @param filetype the kind of artefact, one of "image", "kernel", "initrd" or "sbom"
     * @param comment the description of the file type
     * @param enabled true if files with this extension should be collected
     * @return 1 on success
     *
     * @apidoc.doc Add a file type to an OS image store
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "storeLabel")
     * @apidoc.param #param("string", "extension")
     * @apidoc.param #param("string", "filetype")
     * @apidoc.param #param("string", "comment")
     * @apidoc.param #param("boolean", "enabled")
     * @apidoc.returntype #return_int_success()
     */
    public int addFileType(User loggedInUser, String storeLabel, String extension, String filetype,
            String comment, Boolean enabled) {
        ImageStore store = lookupOSImageStore(loggedInUser, storeLabel);
        try {
            ImageFileTypeFactory.addFileType(store, extension, filetype, comment,
                    enabled == null || enabled);
        }
        catch (IllegalArgumentException e) {
            throw new InvalidParameterException(e.getMessage());
        }
        return 1;
    }

    /**
     * Enable or disable a file type of an OS image store
     * @param loggedInUser the current User
     * @param storeLabel the image store label
     * @param extension the file extension, including the leading dot
     * @param enabled true if files with this extension should be collected
     * @return 1 on success
     *
     * @apidoc.doc Enable or disable a file type of an OS image store
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "storeLabel")
     * @apidoc.param #param("string", "extension")
     * @apidoc.param #param("boolean", "enabled")
     * @apidoc.returntype #return_int_success()
     */
    public int setFileTypeEnabled(User loggedInUser, String storeLabel, String extension, Boolean enabled) {
        ImageStore store = lookupOSImageStore(loggedInUser, storeLabel);
        if (enabled == null) {
            throw new InvalidParameterException("The enabled flag is required.");
        }
        try {
            ImageFileTypeFactory.setEnabled(store, extension, enabled);
        }
        catch (IllegalArgumentException e) {
            throw new InvalidParameterException(e.getMessage());
        }
        return 1;
    }

    /**
     * Remove a file type from an OS image store
     * @param loggedInUser the current User
     * @param storeLabel the image store label
     * @param extension the file extension, including the leading dot
     * @return 1 on success
     *
     * @apidoc.doc Remove a file type from an OS image store. File types cannot be removed from the
     * default OS image store.
     * @apidoc.param #session_key()
     * @apidoc.param #param("string", "storeLabel")
     * @apidoc.param #param("string", "extension")
     * @apidoc.returntype #return_int_success()
     */
    public int removeFileType(User loggedInUser, String storeLabel, String extension) {
        ImageStore store = lookupOSImageStore(loggedInUser, storeLabel);
        try {
            ImageFileTypeFactory.removeFileType(store, extension);
        }
        catch (IllegalArgumentException e) {
            throw new InvalidParameterException(e.getMessage());
        }
        return 1;
    }

    private ImageStore lookupOSImageStore(User loggedInUser, String storeLabel) {
        ImageStore store = ImageStoreFactory.lookupBylabelAndOrg(storeLabel, loggedInUser.getOrg())
                .orElseThrow(() -> new NoSuchImageStoreException(storeLabel));
        if (!ImageStoreFactory.TYPE_OS_IMAGE.equals(store.getStoreType())) {
            throw new InvalidParameterException("Store is not an OS image store: " + storeLabel);
        }
        return store;
    }
}
