/*
 * Copyright (c) 2018 SUSE LLC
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

package com.redhat.rhn.domain.contentmgmt;

import static com.suse.utils.Opt.consume;
import static java.util.Collections.unmodifiableList;
import static java.util.Optional.empty;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.channel.ClonedChannel;
import com.redhat.rhn.domain.contentmgmt.ProjectSource.Type;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.user.User;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.type.StandardBasicTypes;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 *  HibernateFactory for the {@link com.redhat.rhn.domain.contentmgmt.ContentProject} class and related classes.
 */
public class ContentProjectFactory extends HibernateFactory {

    private static final ContentProjectFactory INSTANCE = new ContentProjectFactory();
    private static Logger log = LogManager.getLogger(ContentProjectFactory.class);

    // forbid  instantiation
    private ContentProjectFactory() {
        super();
    }

    /**
     * Save the ContentFilter
     *
     * @param contentFilter the content filter
     * @return the managed {@link ContentFilter} instance
     */
    public static ContentFilter save(ContentFilter contentFilter) {
        return INSTANCE.saveObject(contentFilter);
    }

    /**
     * Save the ContentProject
     *
     * @param contentProject the ContentProject
     * @return the managed {@link ContentProject} instance
     */
    public static ContentProject save(ContentProject contentProject) {
        return INSTANCE.saveObject(contentProject);
    }

    /**
     * Save the Content Environment Difference
     *
     * @param envDiff the diff
     * @return the managed {@link ContentEnvironmentDiff} instance
     */
    public static ContentEnvironmentDiff save(ContentEnvironmentDiff envDiff) {
        return INSTANCE.saveObject(envDiff);
    }

    /**
     * Remove a Content Project
     *
     * @param contentProject the Content Project to remove
     * @return the number of object affected
     */
    public static int remove(ContentProject contentProject) {
        return INSTANCE.removeObject(contentProject);
    }

    /**
     * Remove a Content Environment Difference
     * @param envDiff the diff
     * @return the number of objects affected
     */
    public static int remove(ContentEnvironmentDiff envDiff) {
        return INSTANCE.removeObject(envDiff);
    }

    /**
     * Lookup Environment differences by project, env and channel
     * @param project the CML project
     * @param environment the CML environment
     * @param channel the channel
     * @return return a list of differences
     */
    public static List<ContentEnvironmentDiff> lookupEnvDiffByProjectEnvChannel(ContentProject project,
                                                                                ContentEnvironment environment,
                                                                                Channel channel) {
        return getSession().createQuery("""
                FROM ContentEnvironmentDiff
                 WHERE project = :project
                  AND environment = :env
                  AND channel = :channel""", ContentEnvironmentDiff.class)
                .setParameter("project", project)
                .setParameter("env", environment)
                .setParameter("channel", channel)
                .list();
    }

    /**
     * Lookup Environment differences by project and environment
     * @param project the CML project
     * @param environment the CML environment
     * @return return a list of differences
     */
    public static List<ContentEnvironmentDiff> lookupEnvDiffByProjectAndEnv(ContentProject project,
                                                                            ContentEnvironment environment) {
        return getSession().createQuery("""
                FROM ContentEnvironmentDiff
                 WHERE project = :project
                  AND environment = :env
                  ORDER BY entryType, action, entryId
                """, ContentEnvironmentDiff.class)
                .setParameter("project", project)
                .setParameter("env", environment)
                .list();
    }

    /**
     * Looks up a ContentProject by label
     *
     * @param projectLabel the label
     * @return Optional with ContentProject with given label
     */
    public static Optional<ContentProject> lookupProjectByLabel(String projectLabel) {
        return HibernateFactory.getSession()
                .createQuery("FROM ContentProject p WHERE p.label = :label",
                        ContentProject.class)
                .setParameter("label", projectLabel)
                .uniqueResultOptional();
    }

    /**
     * Looks up a ContentProject by label and organization
     *
     * @param label the label
     * @param org the org
     * @return Optional with ContentProject with given label
     */
    public static Optional<ContentProject> lookupProjectByLabelAndOrg(String label, Org org) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentProject> criteria = builder.createQuery(ContentProject.class);
        Root<ContentProject> root = criteria.from(ContentProject.class);
        criteria.where(builder.and(
                builder.equal(root.get("label"), label),
                builder.equal(root.get("org"), org)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Looks up a ContentProject by name and organization
     *
     * @param name the name
     * @param org the org
     * @return Optional with ContentProject with given name
     */
    public static Optional<ContentProject> lookupProjectByNameAndOrg(String name, Org org) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentProject> criteria = builder.createQuery(ContentProject.class);
        Root<ContentProject> root = criteria.from(ContentProject.class);
        criteria.where(builder.and(
                builder.equal(root.get("name"), name),
                builder.equal(root.get("org"), org)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * List all ContentProjects with given organization
     * @param org the organization
     * @return the ContentProjects in given organization
     */
    public static List<ContentProject> listProjects(Org org) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentProject> query = builder.createQuery(ContentProject.class);
        Root<ContentProject> root = query.from(ContentProject.class);
        query.where(builder.equal(root.get("org"), org));
        return getSession().createQuery(query).list();
    }

    /**
     * Save a Content Environment in DB
     *
     * @param contentEnvironment the content environment
     * @return the managed {@link ContentEnvironment} instance
     */
    public static ContentEnvironment save(ContentEnvironment contentEnvironment) {
        return INSTANCE.saveObject(contentEnvironment);
    }

    /**
     * Delete a {@link ContentEnvironment} from the database.
     * @param contentEnvironment Environment to be deleted.
     */
    private static void remove(ContentEnvironment contentEnvironment) {
        INSTANCE.removeObject(contentEnvironment);
    }

    /**
     * Lists all Environments of a Content Project with the respect to their ordering.
     *
     * @param project the Content Project
     * @return Environments of the Content Project
     */
    public static List<ContentEnvironment> listProjectEnvironments(ContentProject project) {
        List<ContentEnvironment> result = new LinkedList<>();
        Optional<ContentEnvironment> env = project.getFirstEnvironmentOpt();
        while (env.isPresent()) {
            result.add(env.get());
            env = env.get().getNextEnvironmentOpt();
        }
        return unmodifiableList(result);
    }

    /**
     * Look up Content Environment by label and Content Project label
     *
     * @param label the Environment label
     * @param project the Content Project
     * @return matching Environment
     */
    public static Optional<ContentEnvironment> lookupEnvironmentByLabelAndProject(String label,
            ContentProject project) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentEnvironment> criteria = builder.createQuery(ContentEnvironment.class);
        Root<ContentEnvironment> root = criteria.from(ContentEnvironment.class);
        criteria.where(builder.and(
                builder.equal(root.get("label"), label),
                builder.equal(root.get("contentProject"), project)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Insert the new environment in the path after the given environment.
     * @param newEnv new environment to be inserted
     * @param predecessor optional predecessor:
     *                    if defined -> insert after predecessor
     *                    if empty -> insert as 1st environment in the project
     * @throws ContentManagementException if projects of given environments mismatch
     */
    public static void insertEnvironment(ContentEnvironment newEnv, Optional<ContentEnvironment> predecessor)
            throws ContentManagementException {
        consume(
                predecessor,
                () -> insertFirstEnvironment(newEnv),
                (pred) -> appendEnvironment(newEnv, pred));
    }

    private static void insertFirstEnvironment(ContentEnvironment newEnv) {
        ContentProject contentProject = newEnv.getContentProject();

        ContentEnvironment oldFirstEnvironment = contentProject.getFirstEnvironment();
        if (oldFirstEnvironment != null) {
            newEnv.setNextEnvironment(oldFirstEnvironment);
            oldFirstEnvironment.setPrevEnvironment(newEnv);
            save(oldFirstEnvironment);
        }

        contentProject.setFirstEnvironment(newEnv);
        save(contentProject);
        save(newEnv);
    }

    private static void appendEnvironment(ContentEnvironment newEnv, ContentEnvironment predecessor) {
        if (!newEnv.getContentProject().equals(predecessor.getContentProject())) {
            throw new ContentManagementException("Environments from different Projects");
        }

        predecessor.getNextEnvironmentOpt().ifPresent(successor -> {
            predecessor.setNextEnvironment(newEnv);
            newEnv.setPrevEnvironment(predecessor);
            newEnv.setNextEnvironment(successor);
            successor.setPrevEnvironment(newEnv);
            save(successor);
        });
        if (!predecessor.getNextEnvironmentOpt().isPresent()) {
            predecessor.setNextEnvironment(newEnv);
            newEnv.setPrevEnvironment(predecessor);
        }
        save(newEnv);
        save(predecessor);
    }

    /**
     * Validate that an environment can be safely removed.
     *
     * @param toRemove environment to validate
     * @throws ContentManagementException if the environment cannot be removed
     */
    public static void validateEnvironmentRemovable(ContentEnvironment toRemove) {
        // Check for custom child channels that were not built by the environment to be removed
        List<Channel> channels = toRemove.getTargets().stream()
                .map(EnvironmentTarget::asSoftwareTarget).flatMap(Optional::stream)
                .map(SoftwareEnvironmentTarget::getChannel).toList();

        List<Channel> childChannels = channels.stream().filter(c -> !c.isBaseChannel()).toList();
        channels.stream().filter(Channel::isBaseChannel).findAny().ifPresent(bc -> {
            List<String> rogueChannels = ChannelFactory.listAllChildrenForChannel(bc).stream()
                    .filter(b -> !childChannels.contains(b))
                    .map(Channel::getName).collect(Collectors.toList());
            if (!rogueChannels.isEmpty()) {
                throw new ContentManagementException(LocalizationService.getInstance().getMessage(
                        "contentmanagement.non_environment_channels_found", rogueChannels));
            }
        });
    }

    /**
     * Remove an environment from the path. Take care that chain stays intact.
     * Also remove all channels belonging to this environment.
     *
     * @param toRemove environment to remove.
     */
    public static void removeEnvironment(ContentEnvironment toRemove) {
        validateEnvironmentRemovable(toRemove);

        // let's purge all the targets in the environment firstly
        new ArrayList<>(toRemove.getTargets()).stream()
                .sorted((t1, t2) -> Boolean.compare(// make sure a parent channel goes first
                        t1.asSoftwareTarget().map(t -> t.getChannel().isBaseChannel()).orElse(false),
                        t2.asSoftwareTarget().map(t -> t.getChannel().isBaseChannel()).orElse(false)))
                .forEach(ContentProjectFactory::purgeTarget);

        if (toRemove.getNextEnvironmentOpt().isPresent()) {
            ContentEnvironment next = toRemove.getNextEnvironmentOpt().get();
            if (toRemove.getPrevEnvironmentOpt().isPresent()) {
                ContentEnvironment prev = toRemove.getPrevEnvironmentOpt().get();
                prev.setNextEnvironment(next);
                next.setPrevEnvironment(prev);
                save(prev);
            }
            else {
                // First Env - change the project
                ContentProject project = toRemove.getContentProject();
                project.setFirstEnvironment(next);
                next.setPrevEnvironment(null);
                save(project);
            }
            save(next);
        }
        else if (toRemove.getPrevEnvironmentOpt().isPresent()) {
            ContentEnvironment prev = toRemove.getPrevEnvironmentOpt().get();
            prev.setNextEnvironment(null);
            save(prev);
        }
        else {
            // Only Env - change the project
            ContentProject project = toRemove.getContentProject();
            project.setFirstEnvironment(null);
            save(project);
        }
        toRemove.setPrevEnvironment(null);
        toRemove.setNextEnvironment(null);
        remove(toRemove);
    }

    /**
     * Save an Environment Target
     *
     * @param target the Environment Target
     * @return the managed {@link EnvironmentTarget} instance
     */
    public static EnvironmentTarget save(EnvironmentTarget target) {
        return INSTANCE.saveObject(target);
    }

    /**
     * Purge the Environment Target - delete it and delete its underlying resource (e.g. {@link Channel}) too.
     * Reconstructs the 'original-clone' relation in case it'd be broken by the channel deletion.
     *
     * @param target the Environment Target
     */
    public static void purgeTarget(EnvironmentTarget target) {
        boolean hasDistributions = target
                .asSoftwareTarget()
                .map(SoftwareEnvironmentTarget::getChannel)
                .map(Channel::containsDistributions)
                .orElse(false);

        if (hasDistributions) {
            log.error("The target {} is being used in an autoinstallation profile. Cannot remove.", target);
            throw new ContentManagementException(LocalizationService.getInstance().getMessage(
                    "contentmanagement.used_in_autoinstallation_profile"
            ));
        }

        // firstly fix the original/clone relations of channels
        target.asSoftwareTarget().ifPresent(swTgt -> {
            Optional<Channel> prevChannel = swTgt.getChannel().asCloned().map(ClonedChannel::getOriginal);
            List<ClonedChannel> nextChannels = lookupClonesInProject(swTgt.getChannel(),
                    swTgt.getContentEnvironment().getContentProject());
            // if both next and previous channel exist -> fix the original-clone relation
            prevChannel.ifPresent(prev -> nextChannels.forEach(next -> next.setOriginal(prev)));
        });

        // then remove the target and its channel
        target.getContentEnvironment().removeTarget(target);
        INSTANCE.removeObject(target);
        target.asSoftwareTarget().map(SoftwareEnvironmentTarget::getChannel).ifPresent(ChannelFactory::remove);
    }

    /**
     * Looks up SoftwareEnvironmentTarget with a given channel
     *
     * @param label the {@link Channel} label
     * @param user the user
     * @return Optional of {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     */
    public static Optional<SoftwareEnvironmentTarget> lookupEnvironmentTargetByChannelLabel(String label, User user) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<SoftwareEnvironmentTarget> query = builder.createQuery(SoftwareEnvironmentTarget.class);
        Root<SoftwareEnvironmentTarget> from = query.from(SoftwareEnvironmentTarget.class);
        query.where(builder.equal(from.get("channel").get("label"), label));
        return getSession().createQuery(query)
                .uniqueResultOptional()
                .filter(tgt -> ChannelFactory.isAccessibleByUser(tgt.getChannel().getLabel(), user.getId()));
    }

    /**
     * List all SoftwareEnvironmentTarget
     * @return list with all SoftwareEnvironmentTarget
     */
    public static List<SoftwareEnvironmentTarget> listSoftwareEnvironmentTarget() {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<SoftwareEnvironmentTarget> query = builder.createQuery(SoftwareEnvironmentTarget.class);
        query.from(SoftwareEnvironmentTarget.class);
        return getSession().createQuery(query).list();
    }

    /**
     * Looks up SoftwareEnvironmentTarget with given id
     *
     * @param label the {@link Channel} label
     * @return Optional of {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     */
    public static Optional<SoftwareEnvironmentTarget> lookupEnvironmentTargetByChannelLabel(String label) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<SoftwareEnvironmentTarget> query = builder.createQuery(SoftwareEnvironmentTarget.class);
        Root<SoftwareEnvironmentTarget> from = query.from(SoftwareEnvironmentTarget.class);
        query.where(builder.equal(from.get("channel").get("label"), label));
        return getSession().createQuery(query).uniqueResultOptional();
    }

    /**
     * Lists the SoftwareEnvironmentTargets of the given channels, fetching environments and projects in one query
     *
     * @param channels the channels
     * @return the targets
     */
    public static List<SoftwareEnvironmentTarget> listEnvironmentTargetsByChannels(List<Channel> channels) {
        if (channels.isEmpty()) {
            return new ArrayList<>();
        }
        return getSession().createQuery("""
                FROM SoftwareEnvironmentTarget t
                JOIN FETCH t.contentEnvironment e
                JOIN FETCH e.contentProject
                JOIN FETCH t.channel
                WHERE t.channel IN (:channels)
                """, SoftwareEnvironmentTarget.class)
                .setParameter("channels", channels)
                .list();
    }

    /**
     * Looks up SoftwareEnvironmentTarget with a given channel
     *
     * @param id the id
     * @return Optional of {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     */
    public static Optional<SoftwareEnvironmentTarget> lookupSwEnvironmentTargetById(long id) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<SoftwareEnvironmentTarget> query = builder.createQuery(SoftwareEnvironmentTarget.class);
        Root<SoftwareEnvironmentTarget> from = query.from(SoftwareEnvironmentTarget.class);
        query.where(builder.equal(from.get("id"), id));
        return getSession().createQuery(query).uniqueResultOptional();
    }

    /**
     * List the built Environments without a hotfix {@link SoftwareEnvironmentTarget}.
     *
     * @return the Environments
     */
    public static List<ContentEnvironment> listEnvironmentsWithMissingHotfixTarget() {
        return getSession().createQuery("""
                SELECT env
                  FROM ContentEnvironment env
                 WHERE env.version > 0
                   AND NOT EXISTS (SELECT 1
                                     FROM SoftwareEnvironmentTarget tgt
                                    WHERE tgt.contentEnvironment = env
                                      AND tgt.hotfix = true)
                """, ContentEnvironment.class)
                .list();
    }

    /**
     * List the hotfix channels accessible by a user, of all environments of the projects in the user
     * organization, having a channel related to an errata as a source. A channel is related if it is in
     * the same clone tree as a channel of the errata: an original or a clone, direct or indirect, of it,
     * or of one of its originals. Sources in any state are considered, also the DETACHED ones: they stay
     * in the built environments until the next build, and urgent fixes must still reach the hotfix channels.
     *
     * @param errata the errata
     * @param user the user
     * @return the hotfix channels
     */
    public static List<Channel> listHotfixChannelsRelatedToErrata(Errata errata, User user) {
        List<Long> ids = getSession().createNativeQuery("""
                WITH RECURSIVE
                  originals(id) AS (
                      SELECT ce.channel_id
                        FROM rhnChannelErrata ce
                       WHERE ce.errata_id = :errataId
                      UNION
                      SELECT cc.original_id
                        FROM rhnChannelCloned cc
                        JOIN originals ON cc.id = originals.id),
                  tree(id) AS (
                      SELECT originals.id
                        FROM originals
                       WHERE NOT EXISTS (SELECT 1 FROM rhnChannelCloned cc WHERE cc.id = originals.id)
                      UNION
                      SELECT cc.id
                        FROM rhnChannelCloned cc
                        JOIN tree ON cc.original_id = tree.id)
                SELECT DISTINCT tgt.channel_id
                  FROM suseContentProject p
                  JOIN suseContentProjectSource src ON src.project_id = p.id
                  JOIN suseContentEnvironment env ON env.project_id = p.id
                  JOIN suseContentEnvironmentTarget tgt ON tgt.env_id = env.id AND tgt.hotfix
                  JOIN suseChannelUserRoleView scur ON scur.channel_id = tgt.channel_id
                                                   AND scur.user_id = :userId
                                                   AND scur.deny_reason IS NULL
                 WHERE p.org_id = :orgId
                   AND src.channel_id IN (SELECT tree.id FROM tree)
                """, Long.class)
                .addSynchronizedEntityClass(Channel.class)
                .addSynchronizedEntityClass(SoftwareProjectSource.class)
                .addSynchronizedEntityClass(SoftwareEnvironmentTarget.class)
                .setParameter("errataId", errata.getId())
                .setParameter("userId", user.getId())
                .setParameter("orgId", user.getOrg().getId())
                .addScalar("channel_id", StandardBasicTypes.LONG)
                .getResultList();
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        return getSession().createQuery("FROM Channel WHERE id IN (:ids)", Channel.class)
                .setParameter("ids", ids)
                .list();
    }

    /**
     * Save a Project source
     *
     * @param source the project source
     * @return the managed {@link ProjectSource} instance
     */
    public static ProjectSource save(ProjectSource source) {
        return INSTANCE.saveObject(source);
    }

    /**
     * Save the Content Project history entry
     *
     * @param entry the Content Project history entry
     * @return the managed {@link ContentProjectHistoryEntry} instance
     */
    private static ContentProjectHistoryEntry save(ContentProjectHistoryEntry entry) {
        return INSTANCE.saveObject(entry);
    }

    /**
     * Add a history entry to a Content Project
     *
     * @param project Content Project
     * @param entry the history entry
     */
    public static void addHistoryEntryToProject(ContentProject project, ContentProjectHistoryEntry entry) {
        List<ContentProjectHistoryEntry> entries = project.getHistoryEntries();
        entry.setVersion(latestHistoryEntryVersion(project).orElse(0L) + 1);
        entry.setContentProject(project);
        save(entry);
        entries.add(entry);
        save(project);
    }

    private static Optional<Long> latestHistoryEntryVersion(ContentProject project) {
        return HibernateFactory.getSession()
                .createQuery(
                        "SELECT MAX(e.version) FROM ContentProjectHistoryEntry e WHERE contentProject = :project",
                        Long.class)
                .setParameter("project", project)
                .uniqueResultOptional();
    }

    /**
     * Remove a Project Source
     *
     * @param source the Source
     * @return the number of object affected
     */
    public static int remove(ProjectSource source) {
        return INSTANCE.removeObject(source);
    }

    /**
     * Look up Project Source based with given Project and Channel
     *
     * @param project the Project
     * @param sourceType the Source type
     * @param sourceLabel the Source label
     * @param user the User
     * @return Optional with matching Source
     */
    public static Optional<ProjectSource> lookupProjectSource(ContentProject project, Type sourceType,
            String sourceLabel, User user) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ProjectSource> query = builder.createQuery(sourceType.getSourceClass());
        Root<ProjectSource> root = query.from(sourceType.getSourceClass());

        Predicate sourcePredicate;
        switch (sourceType) {
            case SW_CHANNEL:
                if (!ChannelFactory.isAccessibleByUser(sourceLabel, user.getId())) {
                    return empty();
                }
                sourcePredicate = builder.equal(root.get("channel").get("label"), sourceLabel);
                break;
            default:
                throw new IllegalArgumentException("Unsupported Source type " + sourceType);
        }

        query.where(
                builder.and(
                        builder.equal(root.get("contentProject"), project),
                        sourcePredicate));
        return getSession().createQuery(query).uniqueResultOptional();
    }

    /**
     * Look up {@link ClonedChannel}s of given {@link Channel} in given {@link ContentProject}
     *
     * HACK: Normally, this method should return an Optional of ClonedChannel instead of a List, as very channel in
     * a Content Project should have at most 1 successor. However, the past versions of SUSE Manager did not keep
     * the original-clone relation consistent and channels with more clones could appear inside a Content Project.
     *
     * @param channel the channel
     * @param project the project
     * @return the successors of the channel in the project
     */
    public static List<ClonedChannel> lookupClonesInProject(Channel channel, ContentProject project) {
        Stream<Channel> clones = HibernateFactory.getSession()
                .createQuery("SELECT tgt.channel FROM SoftwareEnvironmentTarget tgt " +
                        "WHERE tgt.contentEnvironment.contentProject = :project " +
                        "AND tgt.channel.original = :channel", Channel.class)
                .setParameter("project", project)
                .setParameter("channel", channel)
                .stream();
        return clones.flatMap(c -> c.asCloned().stream()).collect(Collectors.toList());
    }

    /**
     * List filters visible to given user
     *
     * @param user the user
     * @return the filters
     */
    public static List<ContentFilter> listFilters(User user) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentFilter> criteria = builder.createQuery(ContentFilter.class);
        Root<ContentFilter> root = criteria.from(ContentFilter.class);
        criteria.where(builder.equal(root.get("org"), user.getOrg()));
        return getSession().createQuery(criteria).list();
    }

    /**
     * Look up filter by id
     *
     * @param id the id
     * @return the matching filter
     */
    public static Optional<ContentFilter> lookupFilterById(Long id) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentFilter> criteria = builder.createQuery(ContentFilter.class);
        Root<ContentFilter> root = criteria.from(ContentFilter.class);
        criteria.where(builder.equal(root.get("id"), id));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Looks up a ContentProject by label and organization
     *
     * @param name the name
     * @param org the org
     * @return Optional with ContentProject with given label
     */
    public static Optional<ContentFilter> lookupFilterByNameAndOrg(String name, Org org) {
        CriteriaBuilder builder = getSession().getCriteriaBuilder();
        CriteriaQuery<ContentFilter> criteria = builder.createQuery(ContentFilter.class);
        Root<ContentFilter> root = criteria.from(ContentFilter.class);
        criteria.where(builder.and(
                builder.equal(root.get("name"), name),
                builder.equal(root.get("org"), org)));
        return getSession().createQuery(criteria).uniqueResultOptional();
    }

    /**
     * Create a new {@link ContentFilter}
     *
     * @param name the filter name
     * @param rule the filter {@link ContentFilter.Rule}
     * @param entityType the entity type that the filter will deal with
     * @param criteria the {@link FilterCriteria} for filtering
     * @param user the User
     * @return the created filter
     */
    public static ContentFilter createFilter(String name, ContentFilter.Rule rule, ContentFilter.EntityType entityType,
            FilterCriteria criteria, User user) {
        ContentFilter filter;
        switch (entityType) {
            case PACKAGE:
                filter = new PackageFilter();
                break;
            case ERRATUM:
                filter = new ErrataFilter();
                break;
            case MODULE:
                filter = new ModuleFilter();
                break;
            case PTF:
                filter = new PtfFilter();
                break;
            default:
                throw new IllegalArgumentException("Incompatible type " + entityType);
        }

        filter.setName(name);
        filter.setOrg(user.getOrg());
        filter.setRule(rule);
        filter.setCriteria(criteria);
        INSTANCE.saveObject(filter);
        return filter;
    }

    /**
     * Update a {@link ContentFilter}
     *
     * @param filter the filter to update
     * @param name optional with name to update
     * @param rule optional with {@link ContentFilter.Rule} to update
     * @param criteria optional with {@link FilterCriteria} to update
     * @return the updated filter
     */
    public static ContentFilter updateFilter(ContentFilter filter, Optional<String> name,
            Optional<ContentFilter.Rule> rule, Optional<FilterCriteria> criteria) {
        name.ifPresent(filter::setName);
        rule.ifPresent(filter::setRule);
        criteria.ifPresent(filter::setCriteria);
        listFilterProjectsRelation(filter).stream()
                .filter(projectFilter -> projectFilter.getState() == ContentProjectFilter.State.BUILT)
                .forEach(projectFilter -> projectFilter.setState(ContentProjectFilter.State.EDITED));
        return filter;
    }

    /**
     * Remove {@link ContentFilter}
     *
     * @param filter the filter
     * @return true if removed
     */
    public static boolean remove(ContentFilter filter) {
        return INSTANCE.removeObject(filter) != 0;
    }

    /**
     * List {@link ContentProject}s using given {@link ContentFilter}
     *
     * @param filter the Filter
     * @return list of Projects
     */
    public static List<ContentProject> listFilterProjects(ContentFilter filter) {
        return HibernateFactory.getSession()
                .createQuery("""
                             FROM ContentProject cp
                             WHERE cp.id IN (
                                     SELECT cpf.project.id FROM ContentProjectFilter cpf WHERE cpf.filter.id = :fid
                                  )
                             """, ContentProject.class)
                .setParameter("fid", filter.getId())
                .list();
    }

    /**
     * List {@link ContentProjectFilter}s using given {@link ContentFilter}
     *
     * @param filter the Filter
     * @return list of Projects
     */
    public static List<ContentProjectFilter> listFilterProjectsRelation(ContentFilter filter) {
        return HibernateFactory.getSession()
                .createQuery("FROM ContentProjectFilter cpf WHERE cpf.filter.id = :fid", ContentProjectFilter.class)
                .setParameter("fid", filter.getId())
                .list();
    }

    /**
     * Remove {@link ContentProjectFilter}
     * @param filter the filter
     */
    public static void remove(ContentProjectFilter filter) {
        INSTANCE.removeObject(filter);
    }

    /**
     * Set all BUILDING {@link EnvironmentTarget}s to FAILED state.
     *
     * @return the number of updated targets
     */
    public static int failStaleTargets() {
        return HibernateFactory.getSession()
                .createMutationQuery("""
                                     UPDATE EnvironmentTarget tgt
                                     SET tgt.status = :statusFailed
                                     WHERE tgt.status = :statusBuilding""")
                .setParameter("statusFailed", EnvironmentTarget.Status.FAILED)
                .setParameter("statusBuilding", EnvironmentTarget.Status.BUILDING)
                .executeUpdate();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected Logger getLogger() {
        return log;
    }
}
