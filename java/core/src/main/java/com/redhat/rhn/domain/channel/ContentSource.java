/*
 * Copyright (c) 2009--2017 Red Hat, Inc.
 * Copyright (c) 2010--2026 SUSE LLC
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
package com.redhat.rhn.domain.channel;

import com.redhat.rhn.domain.BaseDomainHelper;
import com.redhat.rhn.domain.Identifiable;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.scc.SCCRepositoryAuth;

import com.suse.utils.persistence.EntityAssociationHelper;

import org.hibernate.type.YesNoConverter;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * ContentSourceType
 */
@Entity
@Table(name = "rhnContentSource")
public class ContentSource extends BaseDomainHelper implements Identifiable {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "chan_content_src_seq")
    @SequenceGenerator(name = "chan_content_src_seq", sequenceName = "rhn_chan_content_src_id_seq", allocationSize = 1)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "org_id")
    private Org org;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "type_id")
    private ContentSourceType type;

    @Column(name = "source_url")
    private String sourceUrl;

    @Column
    private String label;

    @Column(name = "metadata_signed")
    @Convert(converter = YesNoConverter.class)
    private boolean metadataSigned;

    @ManyToMany(cascade = {CascadeType.MERGE, CascadeType.PERSIST}, fetch = FetchType.LAZY)
    @JoinTable(name = "rhnChannelContentSource", joinColumns = @JoinColumn(name = "source_id"),
                inverseJoinColumns = @JoinColumn(name = "channel_id"))
    private Set<Channel> channels = new HashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "rhnContentSourceSsl", joinColumns = @JoinColumn(name = "content_source_id"))
    private Set<SslContentSource> sslSets = new HashSet<>();

    @OneToMany(mappedBy = "contentSource", fetch = FetchType.LAZY)
    private Set<SCCRepositoryAuth> repositoryAuths = new HashSet<>();

    @Column(name = "download_strategy_id", nullable = false)
    private int downloadStrategyId = 500;

    /**
     * Constructor
     */
    public ContentSource() {
    }

    /**
     * Copy Constructor
     * @param cs content source template
     */
    public ContentSource(ContentSource cs) {
        org = cs.getOrg();
        type = cs.getType();
        sourceUrl = cs.getSourceUrl();
        label = cs.getLabel();
        metadataSigned = cs.getMetadataSigned();
        downloadStrategyId = cs.getDownloadStrategyId();
        channels = new HashSet<>(cs.getChannels());
        sslSets = new HashSet<>(cs.getSslContentSources());
        repositoryAuths = new HashSet<>(cs.getRepositoryAuths());
    }

    /**
     * @return Returns the label.
     */
    public String getLabel() {
        return label;
    }

    /**
     * @param labelIn The label to set.
     */
    public void setLabel(String labelIn) {
        this.label = labelIn;
    }

    /**
     *
     * @return Org this content source belongs to
     */
    public Org getOrg() {
        return org;
    }

    /**
     *
     * @param orgIn Org to set
     */
    public void setOrg(Org orgIn) {
        org = orgIn;
    }

    /**
     * @return Returns the id.
     */
    @Override
    public Long getId() {
        return id;
    }

    /**
     * @param idIn The id to set.
     */
    protected void setId(Long idIn) {
        this.id = idIn;
    }

    /**
     * @return Returns metadataSigned
     */
    public boolean getMetadataSigned() {
        return this.metadataSigned;
    }

    /**
     * @param md set metadataSigned
     */
    public void setMetadataSigned(boolean md) {
        this.metadataSigned = md;
    }

    /**
     * @return Returns the type.
     */
    public ContentSourceType getType() {
        return type;
    }


    /**
     * @param typeIn The type to set.
     */
    public void setType(ContentSourceType typeIn) {
        this.type = typeIn;
    }


    /**
     * @return Returns the sourceUrl.
     */
    public String getSourceUrl() {
        return sourceUrl;
    }


    /**
     * @param sourceUrlIn The sourceUrl to set.
     */
    public void setSourceUrl(String sourceUrlIn) {
        this.sourceUrl = sourceUrlIn;
    }


    /**
     * @return Returns the download strategy id.
     */
    public int getDownloadStrategyId() {
        return downloadStrategyId;
    }


    /**
     * @param downloadStrategyIdIn The download strategy id to set.
     */
    public void setDownloadStrategyId(int downloadStrategyIdIn) {
        this.downloadStrategyId = downloadStrategyIdIn;
    }


    /**
     *
     * @param channelsIn of channels this repo is pushed to
     */
    public void setChannels(Set<Channel> channelsIn) {
        this.channels = channelsIn;
    }

    /**
     *
     * @return set of channels that this repo will be pushed to
     */
    public Set<Channel> getChannels() {
        return channels;
    }

    /**
     * Returns an unmodifiable view of SSL mappings for this content source.
     * Use add/remove/clear helper methods to mutate the association.
     * @return SSL sets for content source
     */
    public Set<SslContentSource> getSslContentSources() {
        return Collections.unmodifiableSet(sslSets);
    }

    /**
     * Reconciles SSL mappings in place to preserve Hibernate collection tracking
     * with orphanRemoval semantics.
     * @param sslSetsIn SSL sets to assign to repository
     */
    public void setSslContentSources(Set<SslContentSource> sslSetsIn) {
        EntityAssociationHelper.reconcile(this, sslSets, sslSetsIn, ContentSource::setSslContentSourceParent);
    }

    /**
     * Adds an SSL mapping and keeps the child-to-parent reference in sync.
     * @param sslContentSource SSL mapping to add
     */
    public void addSslContentSource(SslContentSource sslContentSource) {
        EntityAssociationHelper.addMember(this, sslSets, sslContentSource, ContentSource::setSslContentSourceParent);
    }

    /**
     * Removes an SSL mapping and clears the child-to-parent reference.
     * @param sslContentSource SSL mapping to remove
     */
    public void removeSslContentSource(SslContentSource sslContentSource) {
        EntityAssociationHelper.removeMember(sslSets, sslContentSource, ContentSource::setSslContentSourceParent);
    }

    /**
     * Removes all SSL mappings and clears child-to-parent references.
     */
    public void clearSslContentSources() {
        EntityAssociationHelper.clear(sslSets, ContentSource::setSslContentSourceParent);
    }

    /**
     * @return repository auth objects for this content source
     */
    public Set<SCCRepositoryAuth> getRepositoryAuths() {
        return repositoryAuths;
    }

    /**
     * @param repoAuths repository auth objects to set
     */
    public void setRepositoryAuths(Set<SCCRepositoryAuth> repoAuths) {
        repositoryAuths = repoAuths;
    }

    @Override
    public String toString() {
        return "ContentSource{" +
                "id=" + id +
                ", org=" + org +
                ", type=" + type +
                ", label='" + label + '\'' +
                ", metadataSigned=" + metadataSigned +
                '}';
    }

    private static void setSslContentSourceParent(SslContentSource sslContentSource, ContentSource contentSource) {
        sslContentSource.setContentSource(contentSource);
    }
}
