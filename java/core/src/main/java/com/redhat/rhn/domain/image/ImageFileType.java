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

import java.util.Set;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * File extension of a KIWI build artefact which is allowed to be collected. Entries without an image store are
 * the read-only templates used to seed the file types of an OS image store. The filetype classifies the
 * artefact the extension identifies.
 */
@Entity
@Table(name = "suseImageFileType")
public class ImageFileType {

    /**
     * The filetypes a file type entry may classify an artefact as.
     */
    public static final Set<String> FILETYPES = Set.of("image", "kernel", "initrd", "sbom");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne
    @JoinColumn(name = "store_id")
    private ImageStore store;
    private String extension;
    private String filetype = "image";
    private String comment;
    private boolean enabled = true;

    /**
     * @return the id
     */
    public Long getId() {
        return id;
    }

    /**
     * @return the image store this entry applies to, null for a template row
     */
    public ImageStore getStore() {
        return store;
    }

    /**
     * @param storeIn the image store this entry applies to, null for a template row
     */
    public void setStore(ImageStore storeIn) {
        store = storeIn;
    }

    /**
     * @return the file extension, including the leading dot
     */
    public String getExtension() {
        return extension;
    }

    /**
     * @param extensionIn the file extension, including the leading dot
     */
    public void setExtension(String extensionIn) {
        extension = extensionIn;
    }

    /**
     * @return the kind of artefact the extension identifies, one of "image", "kernel", "initrd" or "sbom"
     */
    public String getFiletype() {
        return filetype;
    }

    /**
     * @param filetypeIn the kind of artefact the extension identifies, one of "image", "kernel", "initrd"
     *        or "sbom"
     */
    public void setFiletype(String filetypeIn) {
        filetype = filetypeIn;
    }

    /**
     * @return the description of the file type
     */
    public String getComment() {
        return comment;
    }

    /**
     * @param commentIn the description of the file type
     */
    public void setComment(String commentIn) {
        comment = commentIn;
    }

    /**
     * @return true if files with this extension are collected
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * @param enabledIn true if files with this extension should be collected
     */
    public void setEnabled(boolean enabledIn) {
        enabled = enabledIn;
    }
}
