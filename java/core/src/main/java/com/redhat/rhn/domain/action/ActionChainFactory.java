/*
 * Copyright (c) 2025 SUSE LLC
 * Copyright (c) 2014 Red Hat, Inc.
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
package com.redhat.rhn.domain.action;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.action.server.ServerActionFactory;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import org.apache.commons.lang3.time.DateUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.ObjectNotFoundException;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;


/**
 * Creates Action Chain related objects.
 * @author Silvio Moioli {@literal <smoioli@suse.de>}
 */
public class ActionChainFactory extends HibernateFactory {

    /** Logger instance */
    private static final Logger LOG = LogManager.getLogger(ActionChainFactory.class);

    /** Singleton instance */
    private static final ActionChainFactory SINGLETON = new ActionChainFactory();

    /** Taskomatic API **/
    private static TaskomaticApi taskomaticApi = new TaskomaticApi();

    /**
     * Default constructor.
     */
    private ActionChainFactory() {
        super();
    }

    /**
     * Gets an action chain by label.
     * @param requestor the user whose chain we're looking for
     * @param label the label
     * @return the Action Chain or null if not found
     */
    public static ActionChain getActionChain(User requestor, String label) {
        LOG.debug("Looking up Action Chain with label {}", label);
        return getSession().createQuery("""
                        SELECT         chain
                        FROM           ActionChain chain
                        WHERE          chain.label = :label
                        AND            chain.user = :user
                        AND            chain.dispatched = false
                        AND NOT EXISTS (SELECT entry
                                        FROM   chain.entries entry
                                        JOIN   ServerAction action ON entry.action = action.parentAction)
                        """, ActionChain.class)
                .setParameter("user", requestor)
                .setParameter("label", label)
                .uniqueResult();
    }

    /**
     * Gets an Action Chain by id.
     * @param requestor the user whose chain we're looking for
     * @param id the id
     * @return the Action Chain
     * @throws ObjectNotFoundException if there is no such id accessible to the requestor
     */
    public static ActionChain getActionChain(User requestor, Long id)
    throws ObjectNotFoundException {
        LOG.debug("Looking up Action Chain with id {}", id);
        if (id == null) {
            return null;
        }
        ActionChain ac = getSession().createQuery("""
                SELECT         chain
                FROM           ActionChain chain
                WHERE          chain.id = :id
                AND            chain.user = :user
                AND            chain.dispatched = false
                AND NOT EXISTS (SELECT entry
                                FROM chain.entries entry
                                JOIN ServerAction action ON entry.action = action.parentAction)
                """, ActionChain.class)
                .setParameter("user", requestor)
                .setParameter("id", id)
                .uniqueResult();
        if (ac == null) {
            throw new ObjectNotFoundException(ActionChain.class,
                            "ActionChain Id " + id + " not found for User " + requestor.getLogin());
        }
        return ac;
    }

    /**
     * Returns an Action Chain given its ID
     * @param id the chain ID
     * @return an Action Chain or empty
     */
    public static Optional<ActionChain> getActionChain(long id) {
        return Optional.ofNullable(getSession().find(ActionChain.class, id));
    }

    /**
     * Gets an Action Chain Entry by id.
     * @param requestor the user whose entry we're looking for
     * @param id the action chain entry id
     * @return the Action Chain Entry
     * @throws ObjectNotFoundException if there is no such id accessible to the requestor
     */
    public static ActionChainEntry getActionChainEntry(User requestor, Long id) throws ObjectNotFoundException {
        if (id == null) {
            return null;
        }
        ActionChainEntry ace = getSession().getReference(ActionChainEntry.class, id);

        if (ace.getActionChain().getUser().getId().longValue() == requestor.getId().longValue()) {
            return ace;
        }
        throw new ObjectNotFoundException(ActionChainEntry.class,
            "ActionChainEntry Id " + id + " not found for User " + requestor.getLogin());
    }

    /**
     * Creates a new ActionChain object.
     * @param label the label
     * @param user the user
     * @return the action chain
     */
    public static ActionChain createActionChain(String label, User user) {
        LOG.debug("Creating Action Chain with label {}", label);
        ActionChain result = new ActionChain();
        result.setLabel(label);
        result.setUser(user);

        SINGLETON.saveObject(result);
        return result;
    }

    /**
     * Looks for an action chain by label, and creates one if not found.
     * @param label the label
     * @param user the currently logged in user
     * @return the action chain
     */
    public static ActionChain getOrCreateActionChain(String label, User user) {
        ActionChain result = getActionChain(user, label);

        if (result != null) {
            return result;
        }

        return createActionChain(label, user);
    }

    /**
     * Creates a new entry in an Action Chain object, sort order will be
     * incremented.
     * @param action the action
     * @param actionChain the action chain
     * @param server the server
     * @return the action chain entry
     */
    public static ActionChainEntry queueActionChainEntry(Action action,
        ActionChain actionChain, Server server) {
        int nextSortOrder = getNextSortOrderValue(actionChain);
        return queueActionChainEntry(action, actionChain, server, nextSortOrder);
    }

    /**
     * Creates a new entry in an Action Chain object.
     * @param action the action
     * @param actionChain the action chain
     * @param server the server
     * @param sortOrder the required sort order
     * @return the action chain entry
     */
    public static ActionChainEntry queueActionChainEntry(Action action,
        ActionChain actionChain, Server server, int sortOrder) {
        LOG.debug("Queuing action {} to Action Chain {} with sort order {}", action, actionChain, sortOrder);
        ActionChainEntry result = new ActionChainEntry();

        result.setAction(action);
        result.setServer(server);
        result.setSortOrder(sortOrder);
        result.setActionChain(actionChain);
        actionChain.getEntries().add(result);
        actionChain.setModified(new Date());

        return result;
    }

    /**
     * Creates a new entry in an Action Chain object.
     * @param action the action
     * @param actionChain the action chain
     * @param serverId the server id
     * @param sortOrder the required sort order
     * @return the action chain entry
     */
    public static ActionChainEntry queueActionChainEntry(Action action,
        ActionChain actionChain, Long serverId, int sortOrder) {
        Server server = getSession().getReference(Server.class, serverId);
        return queueActionChainEntry(action, actionChain, server, sortOrder);
    }

    /**
     * Gets all action chains for a user that are not scheduled for execution.
     * @param requestor the user whose chains we're looking for
     * @return action chains
     */
    public static List<ActionChain> getActionChains(User requestor) {
        return getSession().createQuery("""
                        SELECT         chain
                        FROM           ActionChain chain
                        WHERE          chain.user = :user
                        AND            chain.dispatched = false
                        AND NOT EXISTS (SELECT entry
                                        FROM   chain.entries entry
                                        JOIN   ServerAction action ON entry.action = action.parentAction)
                        ORDER BY       chain.label ASC
                        """, ActionChain.class)
                .setParameter("user", requestor)
                .list();
    }

    /**
     * Gets all action chains, by modification date.
     * @param requestor the user whose chain we're looking for
     * @return action chains
     */
    public static List<ActionChain> getActionChainsByModificationDate(User requestor) {
        return getSession().createQuery("""
                        SELECT         chain
                        FROM           ActionChain chain
                        WHERE          chain.user = :user
                        AND            chain.dispatched = false
                        AND NOT EXISTS (SELECT entry
                                        FROM   chain.entries entry
                                        JOIN   ServerAction action ON entry.action = action.parentAction)
                        ORDER BY       chain.modified DESC
                        """, ActionChain.class)
                .setParameter("user", requestor)
                .list();
    }

    /**
     * Returns ActionChainEntryGroupDto objects corresponding to groups of
     * Action Chain entries with the same sort order and action type.
     * @param actionChain an Action Chain
     * @return a list of corresponding groups
     */
    public static List<ActionChainEntryGroup> getActionChainEntryGroups(final ActionChain actionChain) {
        return getSession().createQuery("""
                        SELECT   NEW com.redhat.rhn.domain.action.ActionChainEntryGroup(
                                            entry.sortOrder,
                                            MIN(entry.id),
                                            COUNT(entry))
                        FROM     ActionChainEntry entry
                        WHERE    entry.actionChain = :ac
                        GROUP BY entry.sortOrder
                        ORDER BY entry.sortOrder ASC
                        """, ActionChainEntryGroup.class)
                .setParameter("ac", actionChain)
                .list();
    }

    /**
     * Returns entries from a chain having a certain sort order number
     * @param actionChain the chain
     * @param sortOrder the sort order
     * @return an entry list
     */
    public static List<ActionChainEntry> getActionChainEntries(final ActionChain actionChain, final Integer sortOrder) {
        return getSession().createQuery("""
                        SELECT   entry
                        FROM     ActionChainEntry entry
                        WHERE    entry.actionChain = :ac
                        AND      entry.sortOrder = :sortOrder
                        ORDER BY entry.server.name ASC
                        """, ActionChainEntry.class)
                .setParameter("ac", actionChain)
                .setParameter("sortOrder", sortOrder)
                .list();
    }

    /**
     * Gets all action chains scheduled for given server
     * @param server the server
     * @return action chains
     */
    public static List<ActionChain> getActionChainsByServer(Server server) {
        return getSession().createQuery("""
                SELECT DISTINCT ac
                FROM            ActionChain ac
                JOIN            ActionChainEntry ace ON ace.actionChain = ac
                JOIN            Action a ON a = ace.action
                JOIN            ServerAction sa ON sa.parentAction = a
                WHERE           sa.server = :server
                AND             ac.dispatched = false
                """, ActionChain.class)
                .setParameter("server", server)
                .list();
    }

    /**
     * Get the action chain scheduled for given action
     * @param action the action
     * @return action chains or empty when the action is not part of an action chain
     */
    public static Optional<ActionChain> getActionChainsByAction(Action action) {
        return getSession().createQuery("""
                SELECT DISTINCT ac
                FROM            ActionChain ac
                JOIN            ActionChainEntry ace ON ace.actionChain = ac
                WHERE           ace.action = :action
                """, ActionChain.class)
                .setParameter("action", action)
                .uniqueResultOptional();
    }


    /**
     * Gets the next sort order value.
     * @param actionChain the action chain
     * @return the next sort order value
     */
    public static int getNextSortOrderValue(final ActionChain actionChain) {
        return getSession().createQuery("""
                        SELECT COALESCE(MAX(entry.sortOrder) + 1, 0)
                        FROM ActionChainEntry entry
                        WHERE entry.actionChain = :ac
                        """, Integer.class)
                .setParameter("ac", actionChain)
                .getSingleResult();
    }

    /**
     * Deletes an Action Chain and all associated objects.
     * @param actionChain the action chain to delete
     */
    public static void delete(ActionChain actionChain) {
        LOG.debug("Deleting Action Chain {}", actionChain);
        SINGLETON.removeObject(actionChain);
    }

    /**
     * Delete an action chain once all its actions are done. Dispatched chains (template runs) are kept
     * as history.
     * @param actionChain the action chain
     */
    public static void deleteIfDone(ActionChain actionChain) {
        if (!actionChain.isDispatched() && actionChain.isDone()) {
            delete(actionChain);
        }
    }

    /**
     * Schedules an Action Chain for execution.
     * @param actionChain the action chain to execute
     * @param date first action's minimum timestamp
     * @throws TaskomaticApiException if there was a Taskomatic error
     */
    public static void schedule(ActionChain actionChain, Date date) throws TaskomaticApiException {
        LOG.debug("Scheduling Action Chain {} to date {}", actionChain, date);
        Map<Server, Action> latest = new HashMap<>();
        int maxSortOrder = getNextSortOrderValue(actionChain);
        Date dateInOrder = new Date(date.getTime());

        for (int sortOrder = 0; sortOrder < maxSortOrder; sortOrder++) {
            for (ActionChainEntry entry : getActionChainEntries(actionChain, sortOrder)) {
                Server server = entry.getServer();
                Action action = entry.getAction();

                LOG.debug("Scheduling Action {} to server {}", action, server);
                action.setPrerequisite(latest.get(server));
                action.setEarliestAction(dateInOrder);
                ServerActionFactory.addServerToAction(server.getId(), action);

                // Increment 'earliest' time by a millisecond for each chain action in
                // order to sort them correctly for display
                dateInOrder = DateUtils.addMilliseconds(dateInOrder, 1);
                latest.put(server, action);
            }
        }

        // Trigger Action Chain execution for Minions via Taskomatic
        taskomaticApi.scheduleActionChainExecution(actionChain);
        LOG.debug("Action Chain {} scheduled to date {}", actionChain, date);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected Logger getLogger() {
        return LOG;
    }

    /**
     * Remove gaps from entries in an action chain
     *
     * @param actionChain An ActionChain from which to be removed.
     * @param removedOrder sort order of the (already) removed entry
     */
    public static void removeActionChainEntrySortGaps(ActionChain actionChain, int removedOrder) {
        Set<ActionChainEntry> entries = actionChain.getEntries();

        for (ActionChainEntry entry : entries) {
            if (entry.getSortOrder() == removedOrder) {
                return;
            }
        }

        for (ActionChainEntry entry : entries) {
            if (entry.getSortOrder() > removedOrder) {
                entry.setSortOrder(entry.getSortOrder() - 1);
            }
        }
    }

    /**
     * Remove an entry from the action chain
     *
     * @param actionChain An ActionChain from which to be removed.
     * @param entry entry to remove
     */
    public static void removeActionChainEntry(ActionChain actionChain, ActionChainEntry entry) {
        actionChain.getEntries().remove(entry);
        removeActionChainEntrySortGaps(actionChain, entry.getSortOrder());
    }

    /**
     * Set the TaskomatiApi for unit tests.
     * @param taskomaticApiIn the TaskomatiApi to set
     */
    public static void setTaskomaticApi(TaskomaticApi taskomaticApiIn) {
        ActionChainFactory.taskomaticApi = taskomaticApiIn;
    }

    /**
     * Check if an Action Chain contains any minion as target
     * @param actionChain the action chain
     * @return if the action chains contains any minion
     */
    public static boolean isActionChainTargettingMinions(final ActionChain actionChain) {
        Long cnt = getSession().createQuery("""
                        SELECT count(*)
                        FROM   ActionChain ac
                        JOIN   ActionChainEntry ace ON ace.actionChain = ac
                        JOIN   Action a ON ace.action = a
                        JOIN   ServerAction sa ON sa.parentAction = a
                        JOIN   Server s ON s = sa.server
                        JOIN   MinionServer mi ON  mi = sa.server
                        WHERE  ac = :actionChain
                        """, Long.class)
                .setParameter("actionChain", actionChain)
                .getSingleResult();
        return cnt > 0;
    }

    /**
     * Return active actions of an action chain. Always the first action of every server
     * @param actionChainIn the action chain
     * @return returns a list of actions which are still active
     */
    public static List<Action> getActiveActionsForChain(ActionChain actionChainIn) {
        return getSession().createQuery("""
                        SELECT sa.parentAction
                        FROM   ActionChainEntry entry
                        JOIN   ServerAction sa ON sa.server = entry.server AND sa.parentAction = entry.action
                        WHERE  entry.actionChain = :actionChain
                        AND    entry.sortOrder = 0
                        """, Action.class)
                .setParameter("actionChain", actionChainIn)
                .list();
    }
}
