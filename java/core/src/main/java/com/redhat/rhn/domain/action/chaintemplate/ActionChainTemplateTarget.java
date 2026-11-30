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

import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerGroup;

import java.util.Objects;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A target of an {@link ActionChainTemplate}: either one system or one system group.
 */
@Entity
@Table(name = "suseActionChainTemplateTarget")
public class ActionChainTemplateTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private ActionChainTemplate template;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "server_id")
    private Server server;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private ServerGroup group;

    /**
     * Constructor for Hibernate.
     */
    protected ActionChainTemplateTarget() {
    }

    /**
     * @param serverIn the target system
     * @return a target for one system
     */
    public static ActionChainTemplateTarget forServer(Server serverIn) {
        ActionChainTemplateTarget target = new ActionChainTemplateTarget();
        target.server = serverIn;
        return target;
    }

    /**
     * @param groupIn the target system group
     * @return a target for all members of a system group
     */
    public static ActionChainTemplateTarget forGroup(ServerGroup groupIn) {
        ActionChainTemplateTarget target = new ActionChainTemplateTarget();
        target.group = groupIn;
        return target;
    }

    /**
     * @param other another target
     * @return true if both targets refer to the same system or the same group
     */
    public boolean isSameTarget(ActionChainTemplateTarget other) {
        // compare ids: the equals methods of Server and ServerGroup compare many fields and fail on proxies
        return Objects.equals(idOf(server), idOf(other.server)) && Objects.equals(idOf(group), idOf(other.group));
    }

    private static Long idOf(Server serverIn) {
        return serverIn == null ? null : serverIn.getId();
    }

    private static Long idOf(ServerGroup groupIn) {
        return groupIn == null ? null : groupIn.getId();
    }

    /**
     * @return the id
     */
    public Long getId() {
        return id;
    }

    /**
     * @return the template
     */
    public ActionChainTemplate getTemplate() {
        return template;
    }

    void setTemplate(ActionChainTemplate templateIn) {
        template = templateIn;
    }

    /**
     * @return the target system, null for a group target
     */
    public Server getServer() {
        return server;
    }

    /**
     * @return the target group, null for a system target
     */
    public ServerGroup getGroup() {
        return group;
    }
}
