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

import com.redhat.rhn.domain.BaseDomainHelper;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.legacy.UserImpl;

import org.apache.commons.lang3.builder.ToStringBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A reusable action chain definition: ordered steps and the systems and groups they target.
 * Running a template creates a normal {@link com.redhat.rhn.domain.action.ActionChain}.
 */
@Entity
@Table(name = "suseActionChainTemplate")
public class ActionChainTemplate extends BaseDomainHelper {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "org_id", nullable = false)
    private Org org;

    @Column(name = "label", nullable = false)
    private String label;

    @ManyToOne(targetEntity = UserImpl.class, fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_id")
    private User creator;

    @ManyToOne(targetEntity = UserImpl.class, fetch = FetchType.LAZY)
    @JoinColumn(name = "modified_by_id")
    private User modifiedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @OneToMany(mappedBy = "template", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder")
    private List<ActionChainTemplateStep> steps = new ArrayList<>();

    @OneToMany(mappedBy = "template", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<ActionChainTemplateTarget> targets = new HashSet<>();

    /**
     * Constructor for Hibernate.
     */
    protected ActionChainTemplate() {
    }

    /**
     * Create a new template.
     * @param orgIn the organization the template belongs to
     * @param labelIn the label, unique within the organization
     * @param creatorIn the user creating the template
     */
    public ActionChainTemplate(Org orgIn, String labelIn, User creatorIn) {
        org = orgIn;
        label = labelIn;
        creator = creatorIn;
        modifiedBy = creatorIn;
    }

    /**
     * @return the id
     */
    public Long getId() {
        return id;
    }

    /**
     * @return the organization
     */
    public Org getOrg() {
        return org;
    }

    /**
     * @return the label
     */
    public String getLabel() {
        return label;
    }

    /**
     * @param labelIn the label to set
     */
    public void setLabel(String labelIn) {
        label = labelIn;
    }

    /**
     * @return the creator, null if the user was deleted
     */
    public User getCreator() {
        return creator;
    }

    /**
     * @return the user who changed the template last, null if the user was deleted
     */
    public User getModifiedBy() {
        return modifiedBy;
    }

    /**
     * @param modifiedByIn the user who changed the template last
     */
    public void setModifiedBy(User modifiedByIn) {
        modifiedBy = modifiedByIn;
    }

    /**
     * @return the version used for optimistic locking
     */
    public long getVersion() {
        return version;
    }

    /**
     * @return the steps ordered by their sort order
     */
    public List<ActionChainTemplateStep> getSteps() {
        return steps;
    }

    /**
     * Replace all steps. The sort order of the steps is their position in the given list.
     * @param stepsIn the new steps, in execution order
     */
    public void replaceSteps(List<ActionChainTemplateStep> stepsIn) {
        steps.clear();
        for (int i = 0; i < stepsIn.size(); i++) {
            ActionChainTemplateStep step = stepsIn.get(i);
            step.setTemplate(this);
            step.setSortOrder(i);
            steps.add(step);
        }
    }

    /**
     * @return the target systems and groups
     */
    public Set<ActionChainTemplateTarget> getTargets() {
        return targets;
    }

    /**
     * Replace all targets. Existing targets that are also in the new set are kept: removing and adding them
     * again would insert the new row before the old one is deleted and violate the unique index.
     * @param targetsIn the new targets
     */
    public void replaceTargets(Set<ActionChainTemplateTarget> targetsIn) {
        targets.removeIf(existing -> targetsIn.stream().noneMatch(existing::isSameTarget));
        for (ActionChainTemplateTarget target : targetsIn) {
            if (targets.stream().noneMatch(target::isSameTarget)) {
                target.setTemplate(this);
                targets.add(target);
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("id", id)
                .append("label", label)
                .toString();
    }
}
