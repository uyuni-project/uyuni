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
package com.redhat.rhn.domain.action.chaintemplate;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.org.Org;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Database access for {@link ActionChainTemplate}. All lookups are restricted to one organization.
 */
public class ActionChainTemplateFactory extends HibernateFactory {

    private static final Logger LOG = LogManager.getLogger(ActionChainTemplateFactory.class);

    private static final ActionChainTemplateFactory SINGLETON = new ActionChainTemplateFactory();

    private ActionChainTemplateFactory() {
        super();
    }

    /**
     * Look up a template by id.
     * @param org the organization of the template
     * @param id the template id
     * @return the template, empty if it does not exist in the organization
     */
    public static Optional<ActionChainTemplate> lookupById(Org org, long id) {
        return getSession().createQuery("""
                        FROM  ActionChainTemplate t
                        WHERE t.id = :id
                        AND   t.org = :org
                        """, ActionChainTemplate.class)
                .setParameter("id", id)
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * Look up a template by label.
     * @param org the organization of the template
     * @param label the template label
     * @return the template, empty if it does not exist in the organization
     */
    public static Optional<ActionChainTemplate> lookupByLabel(Org org, String label) {
        return getSession().createQuery("""
                        FROM  ActionChainTemplate t
                        WHERE t.label = :label
                        AND   t.org = :org
                        """, ActionChainTemplate.class)
                .setParameter("label", label)
                .setParameter("org", org)
                .uniqueResultOptional();
    }

    /**
     * @param org the organization
     * @return all templates of the organization, ordered by label
     */
    public static List<ActionChainTemplate> listByOrg(Org org) {
        return getSession().createQuery("""
                        FROM     ActionChainTemplate t
                        WHERE    t.org = :org
                        ORDER BY t.label
                        """, ActionChainTemplate.class)
                .setParameter("org", org)
                .list();
    }

    /**
     * Save a template with its steps and targets.
     * @param template the template
     */
    public static void save(ActionChainTemplate template) {
        SINGLETON.saveObject(template);
    }

    /**
     * Write pending changes to the database, so that generated ids and versions are available.
     */
    public static void flush() {
        getSession().flush();
    }

    /**
     * Delete a template with its steps and targets.
     * @param template the template
     */
    public static void delete(ActionChainTemplate template) {
        SINGLETON.removeObject(template);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected Logger getLogger() {
        return LOG;
    }
}
