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
package com.redhat.rhn.domain.image;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.credentials.CredentialsFactory;
import com.redhat.rhn.domain.credentials.RegistryCredentials;
import com.redhat.rhn.domain.org.Org;

import com.suse.manager.webui.services.iface.SaltApi;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;

/**
 * ImageStoreFactory
 */
public class ImageStoreFactory extends HibernateFactory {

    public static final ImageStoreType TYPE_OS_IMAGE = lookupStoreTypeByLabel("os_image").get();
    public static final ImageStoreType TYPE_REGISTRY = lookupStoreTypeByLabel("registry").get();

    public static final String DEFAULT_OS_IMAGE_STORE_LABEL = "Default OS Image Store";

    private static final Logger LOG = LogManager.getLogger(ImageStoreFactory.class);
    private static final Pattern OS_IMAGE_STORE_LABEL_PATTERN =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

    private static ImageStoreFactory instance = new ImageStoreFactory();
    public static final String USER_KEY = "username";
    public static final String PASS_KEY = "password";

    /**
     * Default constructor.
     * (public for testing reasons so that we can override it in tests)
     */
    private ImageStoreFactory() {
        super();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected Logger getLogger() {
        return LOG;
    }

    /**
     * Delete a non OS image {@link ImageStore}. OS image stores must be deleted with
     * {@link #delete(ImageStore, SaltApi)} so that their images and files are removed first.
     *
     * @param store the image store to delete
     */
    public static void delete(ImageStore store) {
        if (isDefaultOSImageStore(store)) {
            throw new IllegalArgumentException("Cannot delete the default OS Image store");
        }
        if (TYPE_OS_IMAGE.equals(store.getStoreType())) {
            throw new IllegalArgumentException(
                    "Cannot delete an OS Image store without removing its content");
        }
        instance.removeObject(store);
    }

    /**
     * Delete a {@link ImageStore}, removing the content of an OS image store first.
     *
     * @param store the image store to delete
     * @param saltApi the SaltApi used to remove the files of the store's images
     */
    public static void delete(ImageStore store, SaltApi saltApi) {
        if (isDefaultOSImageStore(store)) {
            throw new IllegalArgumentException("Cannot delete the default OS Image store");
        }
        if (TYPE_OS_IMAGE.equals(store.getStoreType())) {
            OSImageStoreContentRemover.removeContent(store, saltApi);
        }
        deleteFileTypes(store);
        instance.removeObject(store);
    }

    private static void deleteFileTypes(ImageStore store) {
        if (TYPE_OS_IMAGE.equals(store.getStoreType())) {
            ImageFileTypeFactory.listFileTypes(store).forEach(type -> getSession().remove(type));
            getSession().flush();
        }
    }

    /**
     * Save a {@link ImageStore}.
     *
     * @param store the image store to save
     */
    public static void save(ImageStore store) {
        if (isDefaultOSImageStore(store)) {
            throw new IllegalArgumentException("Cannot update the default OS Image store");
        }
        instance.saveObject(store);
    }

    /**
     * Lookup the default OS image store of an organization.
     *
     * @param org the organization
     * @return the default OS image store if it exists
     */
    public static Optional<ImageStore> lookupDefaultOSImageStore(Org org) {
        if (org == null || org.getId() == null) {
            return Optional.empty();
        }
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ImageStore> criteria = builder.createQuery(ImageStore.class);
        Root<ImageStore> root = criteria.from(ImageStore.class);
        criteria.where(builder.and(
                builder.equal(root.get("uri"), getDefaultOSImageStoreUri(org)),
                builder.equal(root.get("org"), org),
                builder.equal(root.get("storeType"), TYPE_OS_IMAGE)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Check whether a store is the default OS image store.
     * <p>
     * The default store is the OS image store whose uri is exactly the organization id followed by a
     * slash (<code>orgid/</code>). Custom OS image stores use <code>orgid-label/</code>, so their uri can
     * never match. This does not rely on the label of the store.
     * </p>
     *
     * @param store the image store
     * @return true if the store is the default OS image store
     */
    public static boolean isDefaultOSImageStore(ImageStore store) {
        return store != null &&
                TYPE_OS_IMAGE.equals(store.getStoreType()) &&
                store.getOrg() != null &&
                getDefaultOSImageStoreUri(store.getOrg()).equals(store.getUri());
    }

    private static String getDefaultOSImageStoreUri(Org org) {
        return org.getId() + "/";
    }

    /**
     * Create a custom OS image store for an organization and copy the template file types.
     * Creating a store does not clear the local directory of a previously deleted store with the same
     * label, so any files left there may become visible again.
     *
     * @param label the label of the new store, also used as part of its local path
     * @param org the organization owning the store
     * @return the created image store
     */
    public static ImageStore createOSImageStore(String label, Org org) {
        if (label == null || !OS_IMAGE_STORE_LABEL_PATTERN.matcher(label).matches()) {
            throw new IllegalArgumentException("Invalid OS image store label: " + label);
        }
        if (lookupBylabelAndOrg(label, org).isPresent()) {
            throw new IllegalArgumentException("An image store with the label " + label + " already exists");
        }

        ImageStore store = new ImageStore();
        store.setLabel(label);
        store.setStoreType(TYPE_OS_IMAGE);
        store.setUri(org.getId() + "-" + label + "/");
        store.setOrg(org);
        instance.saveObject(store);

        ImageFileTypeFactory.copyTemplateFileTypes(store);
        return store;
    }

    /**
     * Lookup ImageStoreType from given label
     * @param label the label to search for
     * @return Returns the ImageStoreType
     */
    public static Optional<ImageStoreType> lookupStoreTypeByLabel(String label) {
        return getSession()
                .createQuery("FROM ImageStoreType t WHERE t.label = :label", ImageStoreType.class)
                .setParameter("label", label)
                .uniqueResultOptional();
    }

    /**
     * Return a list of ImageStoreTypes
     * @return list of image store types
     */
    public static List<ImageStoreType> listImageStoreTypes() {
        return getSession()
                .createQuery("FROM ImageStoreType", ImageStoreType.class)
                .getResultList();
    }

    /**
     * Lookup ImageStore by label and org
     * @param label the label
     * @param org the organization
     * @return Returns the ImageStore
     */
    public static Optional<ImageStore> lookupBylabelAndOrg(String label, Org org) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.label = :label AND s.org = :org", ImageStore.class)
                .setParameter("label", label)
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * List image stores by type label and org
     * @param typeLabel the type label
     * @param org the organization
     * @return Returns the ImageStore
     */
    public static List<ImageStore> listByTypeLabelAndOrg(String typeLabel, Org org) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.storeType.label = :typeLabel AND s.org = :org",
                        ImageStore.class)
                .setParameter("typeLabel", typeLabel)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * Lookup ImageStore by id and organization
     * @param id ImageStore Id
     * @param org the organization
     * @return Returns the ImageStore with the given id if it exists inside the organization
     */
    public static Optional<ImageStore> lookupByIdAndOrg(long id, Org org) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.id = :id AND s.org = :org", ImageStore.class)
                .setParameter("id", id)
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * Lookup ImageStore by Id
     * @param id ImageStore Id
     * @return Returns the ImageStore with the given id if it exists
     */
    public static Optional<ImageStore> lookupById(long id) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.id = :id", ImageStore.class)
                .setParameter("id", id)
                .uniqueResultOptional();
    }

    /**
     * Lookup multiple ImageStores by an id list and organization
     * @param ids ImageStore Id list
     * @param org the organization
     * @return Returns a list of ImageStores with the given ids if they exist
     * inside the organization
     */
    public static List<ImageStore> lookupByIdsAndOrg(List<Long> ids, Org org) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.id IN (:ids) AND s.org = :org", ImageStore.class)
                .setParameterList("ids", ids)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * List all ImageStores of the given organization
     * @param org the organization
     * @return Returns a list of ImageStores
     */
    public static List<ImageStore> listImageStores(Org org) {
        return getSession()
                .createQuery("FROM ImageStore s WHERE s.org = :org", ImageStore.class)
                .setParameter("org", org)
                .getResultList();
    }

    /**
     * Creates a db entity for credentials if the input params contain entry for
     * username and password.
     * @param params - non-null map of gatherer parameters
     * @param ist - image store type
     * @return new Credentials instance
     */
    public static RegistryCredentials createCredentials(Map<String, String> params, ImageStoreType ist) {
        if (!ist.equals(ImageStoreFactory.TYPE_REGISTRY)) {
            return null;
        }

        String user = params.get(USER_KEY);
        String password = params.get(PASS_KEY);

        if (StringUtils.isEmpty(user)) {
            return null;
        }

        RegistryCredentials registryCredentials = CredentialsFactory.createRegistryCredentials(user, password);
        CredentialsFactory.storeCredentials(registryCredentials);

        return registryCredentials;
    }
}
