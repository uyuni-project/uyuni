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
package com.redhat.rhn.domain.image;

import com.redhat.rhn.common.hibernate.HibernateFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;

/**
 * Factory for {@link ImageFileType}
 */
public class ImageFileTypeFactory extends HibernateFactory {

    private static final Logger LOG = LogManager.getLogger(ImageFileTypeFactory.class);

    private static final Pattern EXTENSION_PATTERN = Pattern.compile("^\\.[A-Za-z0-9][A-Za-z0-9._+-]{0,62}$");

    private ImageFileTypeFactory() {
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
     * Return the file types of an image store ordered by their extension, disabled entries included.
     *
     * @param store the image store
     * @return the file types of the store
     */
    public static List<ImageFileType> listFileTypes(ImageStore store) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ImageFileType> criteria = builder.createQuery(ImageFileType.class);
        Root<ImageFileType> root = criteria.from(ImageFileType.class);
        criteria.where(builder.equal(root.get("store"), store));
        criteria.orderBy(builder.asc(root.get("extension")));
        return getSession().createQuery(criteria).getResultList();
    }

    /**
     * Return the template file types ordered by their extension. Template rows have no image store
     * and are used to seed the file types of a new OS image store.
     *
     * @return the template file types
     */
    public static List<ImageFileType> listTemplateFileTypes() {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ImageFileType> criteria = builder.createQuery(ImageFileType.class);
        Root<ImageFileType> root = criteria.from(ImageFileType.class);
        criteria.where(builder.isNull(root.get("store")));
        criteria.orderBy(builder.asc(root.get("extension")));
        return getSession().createQuery(criteria).getResultList();
    }

    /**
     * Return the file types enabled for an image store, keyed by their extension.
     *
     * @param store the image store
     * @return the enabled file types by extension
     */
    public static Map<String, ImageFileType> lookupEnabledFileTypes(ImageStore store) {
        Map<String, ImageFileType> typesByExtension = new LinkedHashMap<>();
        listFileTypes(store).stream()
                .filter(ImageFileType::isEnabled)
                .forEach(type -> typesByExtension.put(type.getExtension(), type));
        return typesByExtension;
    }

    /**
     * Lookup a file type of an image store by its extension.
     *
     * @param store the image store
     * @param extension the file extension, including the leading dot
     * @return the file type if it exists in the store
     */
    public static Optional<ImageFileType> lookupFileType(ImageStore store, String extension) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ImageFileType> criteria = builder.createQuery(ImageFileType.class);
        Root<ImageFileType> root = criteria.from(ImageFileType.class);
        criteria.where(builder.and(
                builder.equal(root.get("store"), store),
                builder.equal(root.get("extension"), extension)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Keep only the files which are the image itself (file named exactly as the basename, which is an
     * uncompressed PXE/KIS image) or which have an extension enabled for the image store, mapped to the
     * filetype of the matched extension. When several extensions match, the longest one wins, whether it
     * is enabled or disabled: disabling an extension keeps its files excluded even if a shorter matching
     * extension is enabled.
     *
     * @param paths file paths or file names
     * @param basename the basename of the image
     * @param store the image store owning the build
     * @return the allowed subset of the given paths mapped to their filetype, in the original order
     */
    public static Map<String, String> filterAllowedFiles(List<String> paths, String basename, ImageStore store) {
        Map<String, ImageFileType> typesByExtension = new LinkedHashMap<>();
        listFileTypes(store).forEach(type -> typesByExtension.put(type.getExtension(), type));

        Map<String, String> allowedFiles = new LinkedHashMap<>();
        for (String path : paths) {
            String fileName = Path.of(path).getFileName().toString();
            if (fileName.equals(basename)) {
                allowedFiles.put(path, "image");
            }
            else {
                typesByExtension.entrySet().stream()
                        .filter(entry -> fileName.endsWith(entry.getKey()))
                        .max(Comparator.comparingInt(entry -> entry.getKey().length()))
                        .filter(entry -> entry.getValue().isEnabled())
                        .ifPresent(entry -> allowedFiles.put(path, entry.getValue().getFiletype()));
            }
        }
        return allowedFiles;
    }

    /**
     * Copy every file type of one image store to another store, preserving extension, filetype, comment
     * and enabled state. Disabled file types are copied as well.
     *
     * @param from the image store to copy from
     * @param to the image store to copy to
     */
    public static void copyFileTypes(ImageStore from, ImageStore to) {
        copyFileTypes(listFileTypes(from), to);
    }

    /**
     * Copy the template file types to an image store, preserving extension, filetype, comment and
     * enabled state. Disabled file types are copied as well.
     *
     * @param to the image store to copy the template file types to
     */
    public static void copyTemplateFileTypes(ImageStore to) {
        copyFileTypes(listTemplateFileTypes(), to);
    }

    private static void copyFileTypes(List<ImageFileType> types, ImageStore to) {
        for (ImageFileType type : types) {
            ImageFileType copy = new ImageFileType();
            copy.setStore(to);
            copy.setExtension(type.getExtension());
            copy.setFiletype(type.getFiletype());
            copy.setComment(type.getComment());
            copy.setEnabled(type.isEnabled());
            getSession().persist(copy);
        }
    }

    /**
     * Add a file type to an image store.
     *
     * @param store the OS image store
     * @param extension the file extension, including the leading dot
     * @param filetype the kind of artefact, one of {@link ImageFileType#FILETYPES}
     * @param comment the description of the file type
     * @param enabled true if files with this extension should be collected
     * @return the persisted file type
     */
    public static ImageFileType addFileType(ImageStore store, String extension, String filetype, String comment,
            boolean enabled) {
        if (extension == null || !EXTENSION_PATTERN.matcher(extension).matches()) {
            throw new IllegalArgumentException("Invalid file extension: " + extension);
        }
        if (filetype == null || !ImageFileType.FILETYPES.contains(filetype)) {
            throw new IllegalArgumentException("Invalid filetype: " + filetype);
        }
        if (store == null || store.getStoreType() == null ||
                !store.getStoreType().equals(ImageStoreFactory.TYPE_OS_IMAGE)) {
            throw new IllegalArgumentException("File types can only be added to an OS image store");
        }
        if (lookupFileType(store, extension).isPresent()) {
            throw new IllegalArgumentException(
                    "The file extension " + extension + " already exists in the image store");
        }

        ImageFileType type = new ImageFileType();
        type.setStore(store);
        type.setExtension(extension);
        type.setFiletype(filetype);
        type.setComment(comment);
        type.setEnabled(enabled);
        getSession().persist(type);
        return type;
    }

    /**
     * Enable or disable a file type of an image store.
     *
     * @param store the image store
     * @param extension the file extension, including the leading dot
     * @param enabled true if files with this extension should be collected
     */
    public static void setEnabled(ImageStore store, String extension, boolean enabled) {
        ImageFileType type = lookupFileType(store, extension)
                .orElseThrow(() -> new IllegalArgumentException(
                        "The file extension " + extension + " does not exist in the image store"));
        type.setEnabled(enabled);
        getSession().flush();
    }

    /**
     * Remove a file type from an image store. File types cannot be removed from the default OS image
     * store.
     *
     * @param store the image store
     * @param extension the file extension, including the leading dot
     */
    public static void removeFileType(ImageStore store, String extension) {
        if (ImageStoreFactory.isDefaultOSImageStore(store)) {
            throw new IllegalArgumentException(
                    "Cannot remove a file type from the default OS Image store");
        }
        ImageFileType type = lookupFileType(store, extension)
                .orElseThrow(() -> new IllegalArgumentException(
                        "The file extension " + extension + " does not exist in the image store"));
        getSession().remove(type);
    }
}
