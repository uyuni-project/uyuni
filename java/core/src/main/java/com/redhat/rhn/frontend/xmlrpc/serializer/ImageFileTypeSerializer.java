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
package com.redhat.rhn.frontend.xmlrpc.serializer;

import com.redhat.rhn.domain.image.ImageFileType;

import com.suse.manager.api.ApiResponseSerializer;
import com.suse.manager.api.SerializationBuilder;
import com.suse.manager.api.SerializedApiResponse;

/**
 * ImageFileTypeSerializer
 *
 * @apidoc.doc
 * #struct_begin("image file type information")
 *   #prop_desc("string", "extension", "file extension including the leading dot")
 *   #prop_desc("string", "filetype", "kind of artefact, one of image, kernel, initrd or sbom")
 *   #prop_desc("string", "comment", "description of the file type")
 *   #prop_desc("boolean", "enabled", "true if files with this extension are collected")
 * #struct_end()
 */
public class ImageFileTypeSerializer extends ApiResponseSerializer<ImageFileType> {

    @Override
    public Class<ImageFileType> getSupportedClass() {
        return ImageFileType.class;
    }

    @Override
    public SerializedApiResponse serialize(ImageFileType src) {
        return new SerializationBuilder()
                .add("extension", src.getExtension())
                .add("filetype", src.getFiletype())
                .add("comment", src.getComment())
                .add("enabled", src.isEnabled())
                .build();
    }
}
