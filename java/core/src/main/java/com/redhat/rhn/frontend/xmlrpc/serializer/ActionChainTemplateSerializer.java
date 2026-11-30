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
package com.redhat.rhn.frontend.xmlrpc.serializer;

import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateTarget;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerGroup;
import com.redhat.rhn.frontend.xmlrpc.chaintemplate.StepPayloadMapper;
import com.redhat.rhn.manager.action.chaintemplate.StepPayloads;

import com.suse.manager.api.ApiResponseSerializer;
import com.suse.manager.api.SerializationBuilder;
import com.suse.manager.api.SerializedApiResponse;

import java.util.Objects;

/**
 * Serializer for {@link ActionChainTemplate}.
 *
 * @apidoc.doc
 * #struct_begin("action chain template")
 *   #prop("int", "id")
 *   #prop("string", "label")
 *   #prop_desc("int", "version", "pass it to update and delete to detect changes by other users")
 *   #prop_desc("string", "creator", "login of the creator, absent if the user was deleted")
 *   #prop_desc("string", "modified_by", "login of the last user who changed it, absent if deleted")
 *   #prop($date, "created")
 *   #prop($date, "modified")
 *   #prop_array_begin("steps")
 *     #struct_begin("step, see actionchaintemplate.create for the keys of each type")
 *       #prop("string", "type")
 *     #struct_end()
 *   #prop_array_end()
 *   #prop_array("system_ids", "int", "the target systems")
 *   #prop_array("group_ids", "int", "the target system groups")
 * #struct_end()
 */
public class ActionChainTemplateSerializer extends ApiResponseSerializer<ActionChainTemplate> {

    @Override
    public Class<ActionChainTemplate> getSupportedClass() {
        return ActionChainTemplate.class;
    }

    @Override
    public SerializedApiResponse serialize(ActionChainTemplate src) {
        SerializationBuilder builder = new SerializationBuilder()
                .add("id", src.getId())
                .add("label", src.getLabel())
                .add("version", src.getVersion())
                .add("created", src.getCreated())
                .add("modified", src.getModified())
                .add("steps", src.getSteps().stream()
                        .map(step -> StepPayloadMapper.toMap(StepPayloads.fromStep(step)))
                        .toList())
                .add("system_ids", src.getTargets().stream()
                        .map(ActionChainTemplateTarget::getServer).filter(Objects::nonNull)
                        .map(Server::getId).sorted().toList())
                .add("group_ids", src.getTargets().stream()
                        .map(ActionChainTemplateTarget::getGroup).filter(Objects::nonNull)
                        .map(ServerGroup::getId).sorted().toList());
        if (src.getCreator() != null) {
            builder.add("creator", src.getCreator().getLogin());
        }
        if (src.getModifiedBy() != null) {
            builder.add("modified_by", src.getModifiedBy().getLogin());
        }
        return builder.build();
    }
}
