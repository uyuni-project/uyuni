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

package com.redhat.rhn.frontend.xmlrpc.recurringaction;

import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.recurringactions.RecurringAction;
import com.redhat.rhn.domain.recurringactions.type.RecurringActionType;
import com.redhat.rhn.domain.recurringactions.type.RecurringChainTemplate;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.BaseHandler;
import com.redhat.rhn.frontend.xmlrpc.EntityNotExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.InvalidArgsException;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;

import java.util.Map;

/**
 * Handler for recurring runs of action chain templates
 *
 * @apidoc.namespace recurring.actionchaintemplate
 * @apidoc.doc Provides methods to handle recurring runs of action chain templates on minions, system groups and
 * organizations. A recurring run needs a template with at least one step and runs it with the rights of the
 * user who created the recurring action.
 */
public class RecurringChainTemplateHandler extends BaseHandler {
    private final RecurringActionHandler actionHandler = new RecurringActionHandler();
    private final ActionChainTemplateManager templateManager = new ActionChainTemplateManager();

    /**
     * Create a new recurring run of an action chain template.
     *
     * @param loggedInUser The current user
     * @param actionProps Map containing action properties
     * @return action ID or exception thrown otherwise
     *
     * @apidoc.doc Create a new recurring run of an action chain template. The members of a system group or an
     * organization are determined at each run; systems outside of their maintenance window are skipped.
     * @apidoc.param #session_key()
     * @apidoc.param
     *  #struct_begin("actionProps")
     *      #prop_desc("string", "entity_type", "the type of the target entity. One of the following:")
     *        #options()
     *          #item("minion")
     *          #item("group")
     *          #item("org")
     *        #options_end()
     *      #prop_desc("int", "entity_id", "the ID of the target entity")
     *      #prop_desc("int", "template_id", "the ID of the action chain template to run")
     *      #prop_desc("string", "name", "the name of the recurring action")
     *      #prop_desc("string", "cron_expr", "the execution frequency of the action as a cron expression")
     *  #struct_end()
     * @apidoc.returntype #param_desc("int", "id", "the ID of the newly created recurring action")
     */
    public int create(User loggedInUser, Map<String, Object> actionProps) {
        if (!actionProps.containsKey("template_id")) {
            throw new InvalidArgsException("'template_id' is required.");
        }
        if (actionProps.containsKey("test")) {
            throw new InvalidArgsException("Action chain templates have no test mode.");
        }
        ActionChainTemplate template = lookupTemplate(loggedInUser, actionProps);
        RecurringAction action = actionHandler.createAction(RecurringActionType.ActionType.CHAIN_TEMPLATE,
                actionProps, loggedInUser);
        ((RecurringChainTemplate) action.getRecurringActionType()).setTemplate(template);
        return actionHandler.save(loggedInUser, action);
    }

    /**
     * Update a recurring run of an action chain template.
     *
     * @param loggedInUser The current user
     * @param actionProps Map containing properties to update
     * @return action id or exception thrown otherwise
     *
     * @apidoc.doc Update the properties of a recurring run of an action chain template.
     * @apidoc.param #session_key()
     * @apidoc.param
     *  #struct_begin("actionProps")
     *      #prop_desc("int", "id", "the ID of the action to update")
     *      #prop_desc("int", "template_id", "the ID of the action chain template to run (optional)")
     *      #prop_desc("string", "name", "the name of the action (optional)")
     *      #prop_desc("string", "cron_expr", "the execution frequency of the action (optional)")
     *      #prop_desc("boolean", "active", "whether the action should be active (optional)")
     *  #struct_end()
     * @apidoc.returntype #param_desc("int", "id", "the ID of the updated recurring action")
     */
    public int update(User loggedInUser, Map<String, Object> actionProps) {
        if (actionProps.containsKey("test")) {
            throw new InvalidArgsException("Action chain templates have no test mode.");
        }
        RecurringAction action = actionHandler.updateAction(actionProps, loggedInUser);
        if (!(action.getRecurringActionType() instanceof RecurringChainTemplate chainTemplateType)) {
            throw new InvalidArgsException("Action is not a recurring run of an action chain template");
        }
        if (actionProps.containsKey("template_id")) {
            chainTemplateType.setTemplate(lookupTemplate(loggedInUser, actionProps));
        }
        return actionHandler.save(loggedInUser, action);
    }

    private ActionChainTemplate lookupTemplate(User user, Map<String, Object> actionProps) {
        try {
            return templateManager.lookup(user, ((Integer) actionProps.get("template_id")).longValue());
        }
        catch (LookupException e) {
            throw new EntityNotExistsFaultException(e.getMessage());
        }
    }
}
