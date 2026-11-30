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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.HashMap;
import java.util.Map;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * One step of an {@link ActionChainTemplate}. The step type decides how the JSON payload is read.
 */
@Entity
@Table(name = "suseActionChainTemplateStep")
public class ActionChainTemplateStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private ActionChainTemplate template;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "step_type", nullable = false)
    private String stepType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> payload = new HashMap<>();

    /**
     * Constructor for Hibernate.
     */
    protected ActionChainTemplateStep() {
    }

    /**
     * Create a step. Template and sort order are set when the step is added to a template.
     * @param stepTypeIn the step type label
     * @param payloadIn the payload as JSON object
     */
    public ActionChainTemplateStep(String stepTypeIn, Map<String, Object> payloadIn) {
        stepType = stepTypeIn;
        payload = new HashMap<>(payloadIn);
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
     * @return the position of the step in the template, starting with 0
     */
    public int getSortOrder() {
        return sortOrder;
    }

    void setSortOrder(int sortOrderIn) {
        sortOrder = sortOrderIn;
    }

    /**
     * @return the step type label
     */
    public String getStepType() {
        return stepType;
    }

    /**
     * @return the payload as JSON object
     */
    public Map<String, Object> getPayload() {
        return payload;
    }
}
