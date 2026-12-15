/*
 * Copyright (c) 2019 SUSE LLC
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

package com.redhat.rhn.manager.contentmgmt;

import static com.redhat.rhn.domain.contentmgmt.ProjectSource.State.ATTACHED;
import static com.redhat.rhn.domain.contentmgmt.ProjectSource.State.BUILT;
import static com.redhat.rhn.domain.contentmgmt.ProjectSource.State.DETACHED;
import static com.redhat.rhn.domain.contentmgmt.ProjectSource.Type.SW_CHANNEL;
import static com.redhat.rhn.domain.role.RoleFactory.ORG_ADMIN;
import static com.redhat.rhn.manager.contentmgmt.ContentManagerTestUtils.buildProjectWithEnvironments;
import static com.redhat.rhn.manager.contentmgmt.ContentManagerTestUtils.getHotfixTarget;
import static com.redhat.rhn.manager.contentmgmt.ContentManagerTestUtils.getRegularChannels;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Optional.empty;
import static java.util.Optional.of;
import static java.util.stream.Collectors.toSet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.common.validator.ValidatorException;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.channel.ChannelTestUtility;
import com.redhat.rhn.domain.channel.ClonedChannel;
import com.redhat.rhn.domain.channel.Modules;
import com.redhat.rhn.domain.contentmgmt.ContentEnvironment;
import com.redhat.rhn.domain.contentmgmt.ContentEnvironmentDiff;
import com.redhat.rhn.domain.contentmgmt.ContentFilter;
import com.redhat.rhn.domain.contentmgmt.ContentFilter.EntityType;
import com.redhat.rhn.domain.contentmgmt.ContentFilter.Rule;
import com.redhat.rhn.domain.contentmgmt.ContentManagementException;
import com.redhat.rhn.domain.contentmgmt.ContentProject;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFactory;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFilter;
import com.redhat.rhn.domain.contentmgmt.ContentProjectHistoryEntry;
import com.redhat.rhn.domain.contentmgmt.DiffAction;
import com.redhat.rhn.domain.contentmgmt.EntryType;
import com.redhat.rhn.domain.contentmgmt.EnvironmentTarget;
import com.redhat.rhn.domain.contentmgmt.EnvironmentTarget.Status;
import com.redhat.rhn.domain.contentmgmt.FilterCriteria;
import com.redhat.rhn.domain.contentmgmt.FilterCriteria.Matcher;
import com.redhat.rhn.domain.contentmgmt.PackageFilter;
import com.redhat.rhn.domain.contentmgmt.ProjectSource;
import com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget;
import com.redhat.rhn.domain.contentmgmt.SoftwareProjectSource;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactoryTest;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.InvalidChannelLabelException;
import com.redhat.rhn.manager.EntityExistsException;
import com.redhat.rhn.manager.EntityNotExistsException;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tests for ContentManager
 */
public class ContentManagerTest extends BaseTestCaseWithUser {

    private ContentManager contentManager;

    @BeforeEach
    public void setUp() throws Exception {
        contentManager = new ContentManager();
        contentManager.setModulemdApi(new MockModulemdApi());
        user.addPermanentRole(ORG_ADMIN);
    }

    /**
     * Test creating & looking up Content Project
     */
    @Test
    public void testLookupContentProject() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        assertNotNull(cp.getId());

        Optional<ContentProject> fromDb = ContentManager.lookupProject("cplabel", user);
        assertEquals(cp, fromDb.get());
    }

    /**
     * Test creating & looking up nonexisting Content Project
     */
    @Test
    public void testLookupNonexistingProject() {
        assertFalse(ContentManager.lookupProject("idontexist", user).isPresent());
    }

    /**
     * Test creating & listing Content Projects
     */
    @Test
    public void testListContentProjects() {
        ContentProject cp1 = contentManager.createProject("cplabel1", "cpname1", "description1", user);
        ContentProject cp2 = contentManager.createProject("cplabel2", "cpname2", "description2", user);
        User anotherAdmin = UserTestUtils.createUser("Chuck", "rangers");
        anotherAdmin.addPermanentRole(ORG_ADMIN);
        ContentProject cp3 = contentManager.createProject("cplabel3", "cpname3", "description3", anotherAdmin);

        assertEquals(Arrays.asList(cp1, cp2), ContentManager.listProjects(user));
        assertEquals(singletonList(cp3), ContentManager.listProjects(anotherAdmin));
    }

    /**
     * Test multiple creating Content Project with same label
     */
    @Test
    public void testMultipleCreateContentProject() {
        contentManager.createProject("cplabel", "cpname", "description", user);
        try {
            contentManager.createProject("cplabel", "differentname", null, user);
            fail("An exception should have been thrown");
        }
        catch (EntityExistsException e) {
            // expected
        }
    }

    /**
     * Test updating Content Project
     */
    @Test
    public void testUpdateContentProject() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        ContentProject updated = contentManager.updateProject(cp.getLabel(), of("new name"), of("new desc"), user);

        ContentProject fromDb = ContentManager.lookupProject("cplabel", user).get();
        assertEquals(fromDb, updated);
        assertEquals("new name", fromDb.getName());
        assertEquals("new desc", fromDb.getDescription());
    }

    /**
     * Test removing Content Project
     */
    @Test
    public void testRemoveContentProject() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        contentManager.createEnvironment("cplabel", Optional.empty(), "one", "one", "one", false, user);
        contentManager.createEnvironment("cplabel", Optional.of("one"), "two", "two", "two", false, user);
        contentManager.createEnvironment("cplabel", Optional.of("two"), "three", "three", "three", false, user);
        int entitiesAffected = contentManager.removeProject(cp.getLabel(), user);
        assertEquals(1, entitiesAffected);
        TestUtils.flushAndClearSession();

        Optional<ContentProject> fromDb = ContentManager.lookupProject("cplabel", user);
        assertFalse(fromDb.isPresent());
    }

    /**
     * Tests various operations performed by a user from different organization
     */
    @Test
    public void testContentProjectCrossOrg() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);

        User anotherUser = UserTestUtils.createUser("Chuck", "rangers");
        anotherUser.addPermanentRole(ORG_ADMIN);

        assertFalse(ContentManager.lookupProject(cp.getLabel(), anotherUser).isPresent());

        try {
            contentManager.updateProject(cp.getLabel(), of("new name"), of("new desc"), anotherUser);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // no-op
        }

        try {
            contentManager.removeProject(cp.getLabel(), anotherUser);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // no-op
        }
    }

    /**
     * Tests permissions for Content Project CRUD
     */
    @Test
    public void testContentProjectPermissions() {
        User guy = UserTestUtils.createUser("Regular user", user.getOrg().getId());

        try {
            contentManager.createProject("cplabel", "cpname", "description", guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }
        try {
            contentManager.updateProject("cplabel", empty(), empty(), guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }
        try {
            contentManager.removeProject("cplabel", guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }

        ContentProject project = contentManager.createProject("cplabel", "cpname", "description", user);
        assertEquals(project, ContentManager.lookupProject("cplabel", guy).get());
    }

    /**
     * Tests creating, looking up and removing Environments in a Project
     */
    @Test
    public void testContentEnvironmentLifecycle() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);

        ContentEnvironment fst = contentManager.
                createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        ContentEnvironment snd = contentManager
                .createEnvironment(cp.getLabel(), of(fst.getLabel()), "snd", "second env", "desc2", false, user);
        assertEquals(asList(fst, snd), ContentProjectFactory.listProjectEnvironments(cp));

        ContentEnvironment mid = contentManager.
                createEnvironment(cp.getLabel(), of(fst.getLabel()), "mid", "middle env", "desc", false, user);
        assertEquals(asList(fst, mid, snd), ContentProjectFactory.listProjectEnvironments(cp));

        int numRemoved = contentManager.removeEnvironment(fst.getLabel(), cp.getLabel(), user);
        assertEquals(1, numRemoved);
        assertEquals(asList(mid, snd), ContentProjectFactory.listProjectEnvironments(cp));
        assertEquals(mid, cp.getFirstEnvironmentOpt().get());
    }

    /**
     * Test that removing a Environment also removes its targets
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testRemoveEnvironmentTargets() throws Exception {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        Channel channel = createChannelInEnvironment(env, empty());

        SoftwareEnvironmentTarget tgt = new SoftwareEnvironmentTarget(env, channel);
        ContentProjectFactory.save(tgt);
        env.addTarget(tgt);

        contentManager.removeEnvironment("fst", "cplabel", user);
        TestUtils.flushAndClearSession();

        // the target is removed
        assertFalse(HibernateFactory.getSession()
                .createQuery("""
                             from SoftwareEnvironmentTarget t
                             where t.channel = :channel
                             """, SoftwareEnvironmentTarget.class)
                .setParameter("channel", channel)
                .uniqueResultOptional()
                .isPresent());

        // channel is also removed
        assertNull(ChannelFactory.lookupById(channel.getId()));
    }

    /**
     * Test behavior when appending a Content Environment behind non-existing Content Environment
     */
    @Test
    public void testAddingEnvironmentAfterMismatchedPredecessor() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        contentManager.createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        try {
            contentManager.createEnvironment(cp.getLabel(), of("NONEXISTING"), "snd", "snd env", "desc",
                    false, user);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // expected
        }
    }

    /**
     * Tests populating newly inserted environment with content
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testPopulateNewEnvironment() throws Exception {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);

        ContentEnvironment fst = contentManager.
                createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        fst.setVersion(3L);
        Channel channel = createChannelInEnvironment(fst, empty());
        fst.addTarget(new SoftwareEnvironmentTarget(fst, channel));
        contentManager.createEnvironment(cp.getLabel(), of(fst.getLabel()), "last", "last env", "desc2", false, user);

        ContentEnvironment mid = contentManager.
                createEnvironment(cp.getLabel(), of(fst.getLabel()), "mid", "middle env", "desc", false, user);
        assertEquals(2, mid.getTargets().size()); // + hotfix
        Channel newChannel = mid.getTargets().get(0).asSoftwareTarget().get().getChannel();
        assertEquals(channel, newChannel.asCloned().map(ClonedChannel::getOriginal).get());
        assertTrue(newChannel.getLabel().startsWith("cplabel-mid-"));
        assertEquals(fst.getVersion(), mid.getVersion());
    }

    /**
     * Test updating a Content Environment
     */
    @Test
    public void testUpdateContentEnvironment() {
        ContentProject cp = contentManager.createProject("cplabel", "cpname", "description", user);
        contentManager
                .createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false , user);
        contentManager.updateEnvironment("fst", "cplabel", of("new env name"),
                of("new description"), user);
        ContentEnvironment fromDb = ContentManager
                .lookupEnvironment("fst", "cplabel", user).get();

        assertEquals("new env name", fromDb.getName());
        assertEquals("new description", fromDb.getDescription());
    }

    /**
     * Tests permissions for Environment CRUD
     */
    @Test
    public void testEnvironmentPermissions() {
        contentManager.createProject("cplabel", "cpname", "description", user);
        ContentEnvironment env =
                contentManager.createEnvironment("cplabel", empty(), "dev", "dev env", "...", false, user);

        User guy = UserTestUtils.createUser("Regular user", user.getOrg().getId());
        assertEquals(env, ContentManager.lookupEnvironment("dev", "cplabel", guy).get());
        assertEquals(singletonList(env), ContentManager.listProjectEnvironments("cplabel", guy));

        try {
            contentManager.createEnvironment("cplabel", empty(), "dev", "dev env", "...", false, guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }
        try {
            contentManager.updateEnvironment("dev", "cplabel", empty(), empty(), guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }
        try {
            contentManager.removeEnvironment("dev", "cplabel", guy);
            fail("An exception should have been thrown");
        }
        catch (PermissionException e) {
            // expected
        }
    }

    /**
     * Test attaching/detaching Project Sources, the happy path scenario
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testChangeProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        ProjectSource source = contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        ProjectSource fromDb = ContentManager.lookupProjectSource(
                "cplabel", SW_CHANNEL, channel.getLabel(), user).get();
        assertEquals(source, fromDb);
        assertEquals(channel, fromDb.asSoftwareSource().get().getChannel());
        assertEquals(singletonList(source), cp.getSources());

        source.setState(BUILT); // programmatically set to BUILT (normally this happens after building project)
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);
        ProjectSource projectSource = ContentProjectFactory.lookupProjectSource(
                cp, SW_CHANNEL, channel.getLabel(), user).get();
        assertEquals(DETACHED, projectSource.getState());
        assertEquals(singletonList(source), cp.getSources());
    }

    /**
     * Test attaching Source
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testAttachProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        assertEquals(1, cp.getSources().size());
        assertEquals(ATTACHED, cp.getSources().get(0).getState());
    }

    /**
     * Test attaching same Source multiple times
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testMultipleAttachProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        assertEquals(1, cp.getSources().size());
        assertEquals(ATTACHED, cp.getSources().get(0).getState());
    }

    /**
     * Test attaching built Source multiple times
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testAttachBuiltProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        ProjectSource src = contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        src.setState(BUILT); // programmatically set to BUILT (normally this happens after building project)

        // attach the same source
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // it should stay in BUILT state
        assertEquals(1, cp.getSources().size());
        assertEquals(BUILT, cp.getSources().get(0).getState());
    }

    /**
     * Test attaching detached Source multiple times
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testAttachDetachedProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        ProjectSource src = contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        src.setState(DETACHED); // programmatically set to DETACHED (normally this happens when detaching BUILT source))

        // attach the same source
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // it should go back to BUILT state
        assertEquals(1, cp.getSources().size());
        assertEquals(BUILT, cp.getSources().get(0).getState());
    }

    /**
     * Test attaching source to with some missing data (e.g. missing channel)
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testAttachSourceMissingEntities() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        try {
            contentManager.attachSource("cplabel", SW_CHANNEL, "notthere", empty(), user);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // expected
        }

        try {
            contentManager.attachSource("idontexist", SW_CHANNEL, channel.getLabel(), empty(), user);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // expected
        }
    }

    /**
     * Test detaching a {@link ProjectSource}
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testDetachProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        ProjectSource src = contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        src.setState(BUILT); // programmatically set to BUILT (normally this happens after building project)
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);

        assertEquals(1, cp.getSources().size());
        assertEquals(DETACHED, cp.getSources().get(0).getState());
    }

    /**
     * Test detaching a {@link ProjectSource}
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testDetachAttachedProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);

        // freshly attached, non-built source should be removed after detaching
        assertEquals(0, cp.getSources().size());
    }

    /**
     * Test detaching same Source multiple times
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testMultipleDetachingProjectSource() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);

        ProjectSource src = contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        src.setState(BUILT); // programmatically set to BUILT (normally this happens after building project)
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);

        assertEquals(1, cp.getSources().size());
        assertEquals(DETACHED, cp.getSources().get(0).getState());
    }

    /**
     * Test deleting underlying channel of a Source.
     * In this case, the Source is supposed to be deleted too.
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testDeleteSourceChannel() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        assertTrue(ContentManager.lookupProjectSource("cplabel", SW_CHANNEL, channel.getLabel(), user).isPresent());
        ChannelFactory.remove(channel);
        assertFalse(ContentManager.lookupProjectSource("cplabel", SW_CHANNEL, channel.getLabel(), user).isPresent());
    }

    /**
     * Test deleting underlying Project of a Source.
     * In this case, the Source is supposed to be deleted too.
     *
     * @throws Exception - if anything goes wrong
     */
    @Test
    public void testDeleteSourceProject() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = ChannelTestUtils.createBaseChannel(user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        assertTrue(ContentManager.lookupProjectSource("cplabel", SW_CHANNEL, channel.getLabel(), user).isPresent());
        contentManager.removeProject("cplabel", user);
        // we can't use ContentManager.lookupSource because the project does not exist
        assertTrue(HibernateFactory.getSession()
                .createQuery("FROM SoftwareProjectSource s where s.contentProject = :cp", SoftwareProjectSource.class)
                .setParameter("cp", cp)
                .list()
                .isEmpty());
    }

    @Test
    public void testCreateAndListFilter() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        List<ContentFilter> filters = ContentManager.listFilters(user);
        assertEquals(1, filters.size());
        ContentFilter fromDb = filters.get(0);
        assertInstanceOf(PackageFilter.class, fromDb);
        assertEquals(filter, fromDb);
        assertEquals(Rule.DENY, fromDb.getRule());
        assertEquals(criteria, fromDb.getCriteria());
    }

    @Test
    public void testLookupNonexistingFilter() {
        long id = -1234565L;
        // cleanup first
        try {
            contentManager.removeFilter(id, user);
        }
        catch (EntityNotExistsException e) {
            // pass
        }
        assertFalse(ContentManager.lookupFilterById(id, user).isPresent());
    }

    @Test
    public void testLookupFilter() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        ContentFilter fromDb = ContentManager.lookupFilterById(filter.getId(), user).get();
        assertEquals(filter, fromDb);
        assertEquals(Rule.DENY, fromDb.getRule());
    }

    @Test
    public void testLookupFilterNonAuthorizedUser() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        User anotherAdmin = UserTestUtils.createUser("Regular user", "rangers");
        anotherAdmin.addPermanentRole(ORG_ADMIN);
        assertFalse(ContentManager.lookupFilterById(filter.getId(), anotherAdmin).isPresent());
        assertTrue(ContentManager.listFilters(anotherAdmin).isEmpty());
    }

    @Test
    public void testUpdateFilter() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        FilterCriteria newCriteria = new FilterCriteria(Matcher.CONTAINS, "name", "bbb");
        contentManager.updateFilter(filter.getId(), of("newname"), empty(), of(newCriteria), user);
        ContentFilter fromDb = ContentManager.lookupFilterById(filter.getId(), user).get();
        assertEquals("newname", fromDb.getName());
        assertEquals(newCriteria, fromDb.getCriteria());
    }

    @Test
    public void testCreateFilterValueTooLong() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "a".repeat(129));
        assertThrows(ValidatorException.class,
                () -> contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user));
        assertTrue(ContentManager.listFilters(user).isEmpty());
    }

    @Test
    public void testUpdateFilterValueTooLong() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        FilterCriteria newCriteria = new FilterCriteria(Matcher.CONTAINS, "name", "b".repeat(129));
        assertThrows(ValidatorException.class,
                () -> contentManager.updateFilter(filter.getId(), empty(), empty(), of(newCriteria), user));
    }

    @Test
    public void testRemoveFilter() {
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        Long id = filter.getId();
        contentManager.removeFilter(id, user);
        assertFalse(ContentManager.lookupFilterById(id, user).isPresent());
    }

    @Test
    public void testAttachFilter() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        contentManager.attachFilter("cplabel", filter.getId(), user);

        ContentProject fromDb = ContentManager.lookupProject("cplabel", user).get();
        assertEquals(1, fromDb.getProjectFilters().size());
        ContentProjectFilter projectFilter = fromDb.getProjectFilters().get(0);
        assertEquals(ContentProjectFilter.State.ATTACHED, projectFilter.getState());

        // attaching a DETACHED filter should result in BUILT filter
        projectFilter.setState(ContentProjectFilter.State.DETACHED);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        fromDb = ContentManager.lookupProject("cplabel", user).get();
        assertEquals(ContentProjectFilter.State.BUILT, fromDb.getProjectFilters().get(0).getState());
    }

    @Test
    public void testDetachNoFilter() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);
        contentManager.detachFilter("cplabel", filter.getId(), user);
    }

    @Test
    public void testDetachFilter() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.detachFilter("cplabel", filter.getId(), user);
        ContentProject fromDb = ContentManager.lookupProject("cplabel", user).get();
        assertTrue(fromDb.getProjectFilters().isEmpty());
    }

    @Test
    public void testDetachBuiltFilter() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        FilterCriteria criteria = new FilterCriteria(Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.PACKAGE, criteria, user);

        contentManager.attachFilter("cplabel", filter.getId(), user);
        cp.getProjectFilters().get(0).setState(ContentProjectFilter.State.BUILT);
        contentManager.detachFilter("cplabel", filter.getId(), user);
        ContentProject fromDb = ContentManager.lookupProject("cplabel", user).get();
        assertEquals(1, fromDb.getProjectFilters().size());
        assertEquals(ContentProjectFilter.State.DETACHED, fromDb.getProjectFilters().get(0).getState());
    }

    /**
     * Test building project with no environments
     */
    @Test
    public void testBuildProjectNoEnvs() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        try {
            contentManager.buildProject("cplabel", empty(), false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // expected
        }
    }

    /**
     * Test building project with no sources assigned
     */
    @Test
    public void testBuildProjectNoSources() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        try {
            contentManager.buildProject("cplabel", empty(), false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // expected
        }
        assertEquals(Long.valueOf(0), env.getVersion());
    }

    /**
     * Test building project - complex scenario with multiple builds and changing sources
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProject() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        assertEquals(Long.valueOf(0), env.getVersion());

        // 1. build the project with a source
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        assertEquals(channel, cp.lookupSwSourceLeader().get().getChannel());
        contentManager.buildProject("cplabel", empty(), false, user);

        List<EnvironmentTarget> tgts = env.getTargets();
        assertEquals(2, tgts.size()); // + hotfix
        EnvironmentTarget target = tgts.get(0);
        Channel tgtChannel = target.asSoftwareTarget().get().getChannel();
        assertEquals(Status.GENERATING_REPODATA, target.getStatus());
        assertEquals("cplabel-fst-" + channel.getLabel(), tgtChannel.getLabel());
        assertTrue(channel.getClonedChannels().contains(tgtChannel));
        assertEquals(channel, tgtChannel.asCloned().map(ClonedChannel::getOriginal).get());
        assertEquals(channel.getPackages(), tgtChannel.getPackages());
        assertEquals(channel.getErratas(), tgtChannel.getErratas());
        assertEquals(Long.valueOf(1), env.getVersion());

        // 2. change the project source and rebuild
        Channel newChannel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, newChannel.getLabel(), empty(), user);
        assertEquals(channel, cp.lookupSwSourceLeader().get().getChannel()); // leader is the same
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(Long.valueOf(2), env.getVersion());

        tgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.asSoftwareTarget().get().getStatus()));
        assertEquals(3, tgts.size()); // + hotfix
        Set<String> tgtLabels = tgts.stream()
                .map(tgt -> tgt.asSoftwareTarget().get().getChannel().getLabel()).collect(toSet());
        TestUtils.assertContains(tgtLabels, "cplabel-fst-" + channel.getLabel());
        TestUtils.assertContains(tgtLabels, "cplabel-fst-" + newChannel.getLabel());
        Channel base = tgts.stream()
                .filter(t -> t.asSoftwareTarget().get().getChannel()
                        .getLabel().equals("cplabel-fst-" + channel.getLabel()))
                .findFirst().get().asSoftwareTarget().get().getChannel();
        Channel child = tgts.stream()
                .filter(t -> t.asSoftwareTarget().get().getChannel()
                        .getLabel().equals("cplabel-fst-" + newChannel.getLabel()))
                .findFirst().get().asSoftwareTarget().get().getChannel();
        assertNull(base.getParentChannel());
        assertEquals(base, child.getParentChannel());
        assertEquals(channel.getPackages(), tgtChannel.getPackages());
        assertEquals(channel.getErratas(), tgtChannel.getErratas());

        // 3. remove a source and rebuild
        contentManager.detachSource("cplabel", SW_CHANNEL, channel.getLabel(), user);
        assertEquals(1, cp.getActiveSources().size());

        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(Long.valueOf(3), env.getVersion());

        assertEquals(newChannel, cp.lookupSwSourceLeader().get().getChannel()); // leader is changed
        assertEquals(2, tgts.size()); // + hotfix
        SoftwareEnvironmentTarget leaderTgt = tgts.stream()
                .flatMap(t -> t.asSoftwareTarget().stream())
                .filter(t -> !t.isHotfix())
                .findFirst().get();
        assertEquals(Status.GENERATING_REPODATA, leaderTgt.getStatus());
        assertEquals("cplabel-fst-" + newChannel.getLabel(), leaderTgt.getChannel().getLabel());
        // the hotfix channel moved below the new leader
        assertEquals(leaderTgt.getChannel(), getHotfixTarget(env).orElseThrow().getChannel().getParentChannel());
        assertEquals(channel.getPackages(), tgtChannel.getPackages());
        assertEquals(channel.getErratas(), tgtChannel.getErratas());
    }

    /**
     * Test that if a matching target channel already exists, it is used when creating a new environment target.
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectExistingChannel() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        Channel alreadyExistingTgt = createChannelInEnvironment(env, of(channel.getLabel()));

        contentManager.buildProject("cplabel", empty(), false, user);
        List<EnvironmentTarget> environmentTargets = env.getTargets();
        assertEquals(2, environmentTargets.size()); // + hotfix
        assertEquals(alreadyExistingTgt, environmentTargets.get(0).asSoftwareTarget().get().getChannel());
    }

    /**
     * Test that if a matching target channel already exists in a different organization, an exception is thrown
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectExistingChannelCrossOrg() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        Org otherOrg = UserTestUtils.createOrg("testOrg2");
        Channel alreadyExistingTgt = createChannelInEnvironment(env, of(channel.getLabel()));
        alreadyExistingTgt.setOrg(otherOrg);

        try {
            contentManager.buildProject("cplabel", empty(), false, user);
            fail("An exception should have been thrown");
        }
        catch (InvalidChannelLabelException e) {
            // expected
        }
        assertEquals(Long.valueOf(0), env.getVersion());
    }

    /**
     * Test multiple users interacting with a Project
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectTwoUsers() throws Exception {
        String userInSameOrg = "userInSameOrg";
        User adminSameOrg = UserTestUtils.createUser("adminInSameOrg", user.getOrg().getId());
        adminSameOrg.addPermanentRole(ORG_ADMIN);
        User userSameOrg = UserTestUtils.createUser(userInSameOrg, user.getOrg().getId());
        Org otherOrg = UserTestUtils.createOrg("testOrg2");
        User userOtherOrg = UserTestUtils.createUser(userInSameOrg, otherOrg.getId());

        // project is created by one user
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        // ... build by another user
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, adminSameOrg);
        assertEquals(Long.valueOf(1), env.getVersion());

        ContentEnvironment envUser1 = ContentManager.lookupEnvironment("fst", "cplabel", userSameOrg).get();
        List<EnvironmentTarget> tgts = envUser1.getTargets();
        assertEquals(2, tgts.size()); // + hotfix
        Channel tgtChannel = tgts.get(0).asSoftwareTarget().get().getChannel();
        // its assets should be accessible to a regular user in the org
        assertTrue(ChannelFactory.isAccessibleByUser(tgtChannel.getLabel(), userSameOrg.getId()));
        // but not for a user in another org
        assertFalse(ChannelFactory.isAccessibleByUser(tgtChannel.getLabel(), userOtherOrg.getId()));
    }

    /**
     * Tests that the project history entry is added when a project is built
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectHistoryAdded() throws Exception {
        User adminSameOrg = UserTestUtils.createUser("adminInSameOrg", user.getOrg().getId());
        adminSameOrg.addPermanentRole(ORG_ADMIN);
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(Long.valueOf(1), env.getVersion());

        List<ContentProjectHistoryEntry> history =
                ContentManager.lookupProject("cplabel", user).get().getHistoryEntries();
        assertEquals(1, history.size());
        assertEquals(Long.valueOf(1), history.get(0).getVersion());
        assertEquals(user, history.get(0).getUser());

        contentManager.buildProject("cplabel", empty(), false, adminSameOrg);
        assertEquals(Long.valueOf(2), env.getVersion());
        history = ContentManager.lookupProject("cplabel", user).get().getHistoryEntries();
        assertEquals(2, history.size());
        assertEquals(Long.valueOf(2), history.get(1).getVersion());
        assertEquals(adminSameOrg, history.get(1).getUser());
    }

    /**
     * Test building project having modular sources
     */
    @Test
    public void testBuildProjectModularSources() throws Exception {
        Channel channel = MockModulemdApi.createModularTestChannel(user);

        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        assertEquals(Long.valueOf(0), env.getVersion());

        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        assertEquals(channel, cp.lookupSwSourceLeader().get().getChannel());
        contentManager.buildProject("cplabel", empty(), false, user);

        // When no module filter is applied, modular channels must be cloned as-is.
        // Assert that the target channel is also modular
        Channel targetChannel = env.getTargets().get(0).asSoftwareTarget().get().getChannel();
        assertTrue(targetChannel.isModular());
        assertEquals(channel.getModules().getRelativeFilename(), targetChannel.getModules().getRelativeFilename());
        assertEquals(channel.getPackageCount(), targetChannel.getPackageCount());
    }

    /**
     * Test environment differences of a project
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testDiffProject() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);

        // 1. build the project with a source
        Channel channel1 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);

        // 2. add new environments
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);
        ContentEnvironment prodEnv = contentManager.createEnvironment(
                cp.getLabel(), of("test"), "prod", "prod env", "desc", false, user);

        // 3. promote dev to test
        contentManager.promoteProject("cplabel", "dev", false, user);
        assertEquals(devEnv.getVersion(), testEnv.getVersion());
        List<EnvironmentTarget> testTgts = testEnv.getTargets();
        testTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(2, testTgts.size()); // + hotfix
        Channel tgtChannel1 = testTgts.get(0).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-test-" + channel1.getLabel(), tgtChannel1.getLabel());

        // 4. promote test to prod
        contentManager.promoteProject("cplabel", "test", false, user);
        assertEquals(devEnv.getVersion(), prodEnv.getVersion());
        List<EnvironmentTarget> prodTgts = prodEnv.getTargets();
        prodTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(2, prodTgts.size()); // + hotfix
        tgtChannel1 = prodTgts.get(0).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-prod-" + channel1.getLabel(), tgtChannel1.getLabel());

        // Use environment diff - all envs the same - no diff expected
        contentManager.diffProject(cp);
        List<ContentEnvironmentDiff> diffDev = ContentManager.listEnvironmentDifference(user, "cplabel", "dev");
        assertTrue(diffDev.isEmpty());
        List<ContentEnvironmentDiff> diffTest = ContentManager.listEnvironmentDifference(user, "cplabel", "test");
        assertTrue(diffTest.isEmpty());
        List<ContentEnvironmentDiff> diffProd = ContentManager.listEnvironmentDifference(user, "cplabel", "prod");
        assertTrue(diffProd.isEmpty());

        // Remove a package from the original channel
        Package existingPackage = channel1.getPackages().iterator().next();
        channel1.removePackage(existingPackage);
        assertFalse(channel1.getPackages().contains(existingPackage));

        // Add an errata with package to the original channel
        Errata errata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Set<Package> errataPackages = errata.getPackages();
        Package pack = errataPackages.iterator().next();
        channel1.addErrata(errata);
        channel1.addPackages(errataPackages);

        // add a package to the original channel and a filter for it to the project
        FilterCriteria criteria = new FilterCriteria(FilterCriteria.Matcher.CONTAINS, "name", "filtered-package");
        ContentFilter filter = contentManager.createFilter(
                "my-filter", Rule.DENY, ContentFilter.EntityType.PACKAGE, criteria, user);
        Package testFilteredPackage = PackageTest.createTestPackage(user.getOrg(), "filtered-package");
        channel1.addPackage(testFilteredPackage);
        ChannelFactory.save(channel1);
        contentManager.attachFilter("cplabel", filter.getId(), user);

        // Execute diff to see if all errata and packages have the expected state
        contentManager.diffProject(cp);
        diffDev = ContentManager.listEnvironmentDifference(user, "cplabel", "dev");
        assertEquals(4, diffDev.size());
        diffDev.forEach(d -> {
            if (d.getEntryType().equals(EntryType.ERRATA)) {
                assertEquals(DiffAction.ADD, d.getAction());
                assertEquals(errata.getAdvisory(), d.getEntryName());
                assertEquals(errata.getSynopsis(), d.getEntryDescription());
                assertEquals(errata.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.ADD)) {
                assertEquals(pack.getPackageName().getName(), d.getEntryName());
                assertEquals(pack.getNameEvra(), d.getEntryDescription());
                assertEquals(pack.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.DELETE)) {
                assertEquals(existingPackage.getPackageName().getName(), d.getEntryName());
                assertEquals(existingPackage.getNameEvra(), d.getEntryDescription());
                assertEquals(existingPackage.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.FILTER)) {
                assertEquals(testFilteredPackage.getPackageName().getName(), d.getEntryName());
                assertEquals(testFilteredPackage.getNameEvra(), d.getEntryDescription());
                assertEquals(testFilteredPackage.getId(), d.getEntryId());
            }
            else {
                fail("unexpected difference %s".formatted(d));
            }
        });


        // 5. build with changes
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(Long.valueOf(2), devEnv.getVersion());

        // We need to clear and reload as buildProject uses mode queries inside a doWithoutAutoFlush area
        TestUtils.flushAndClearSession();
        cp = TestUtils.reload(cp);
        devEnv = TestUtils.reload(devEnv);

        contentManager.diffProject(cp);
        diffDev = ContentManager.listEnvironmentDifference(user, "cplabel", "dev");
        assertEquals(1, diffDev.size()); // The filtered package appear only and always in devEnv
        diffTest = ContentManager.listEnvironmentDifference(user, "cplabel", "test");
        assertEquals(3, diffTest.size());
        diffTest.forEach(d -> {
            if (d.getEntryType().equals(EntryType.ERRATA)) {
                assertEquals(DiffAction.ADD, d.getAction());
                assertEquals(errata.getAdvisory(), d.getEntryName());
                assertEquals(errata.getSynopsis(), d.getEntryDescription());
                assertEquals(errata.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.ADD)) {
                assertEquals(pack.getPackageName().getName(), d.getEntryName());
                assertEquals(pack.getNameEvra(), d.getEntryDescription());
                assertEquals(pack.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.DELETE)) {
                assertEquals(existingPackage.getPackageName().getName(), d.getEntryName());
                assertEquals(existingPackage.getNameEvra(), d.getEntryDescription());
                assertEquals(existingPackage.getId(), d.getEntryId());
            }
            else {
                fail("unexpected difference %s".formatted(d));
            }
        });

        // 6. promote dev to test
        contentManager.promoteProject("cplabel", "dev", false, user);

        // We need to clear and reload as promoteProject uses mode queries inside a doWithoutAutoFlush area
        TestUtils.flushAndClearSession();
        cp = TestUtils.reload(cp);
        testEnv = TestUtils.reload(testEnv);

        assertEquals(devEnv.getVersion(), testEnv.getVersion());
        testTgts = testEnv.getTargets();
        testTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));

        contentManager.diffProject(cp);
        diffDev = ContentManager.listEnvironmentDifference(user, "cplabel", "dev");
        assertEquals(1, diffDev.size()); // The filtered package appear only and always in devEnv
        diffTest = ContentManager.listEnvironmentDifference(user, "cplabel", "test");
        assertTrue(diffTest.isEmpty());
        diffProd = ContentManager.listEnvironmentDifference(user, "cplabel", "prod");
        assertEquals(3, diffProd.size());
        diffProd.forEach(d -> {
            if (d.getEntryType().equals(EntryType.ERRATA)) {
                assertEquals(DiffAction.ADD, d.getAction());
                assertEquals(errata.getAdvisory(), d.getEntryName());
                assertEquals(errata.getSynopsis(), d.getEntryDescription());
                assertEquals(errata.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.ADD)) {
                assertEquals(pack.getPackageName().getName(), d.getEntryName());
                assertEquals(pack.getNameEvra(), d.getEntryDescription());
                assertEquals(pack.getId(), d.getEntryId());
            }
            else if (d.getAction().equals(DiffAction.DELETE)) {
                assertEquals(existingPackage.getPackageName().getName(), d.getEntryName());
                assertEquals(existingPackage.getNameEvra(), d.getEntryDescription());
                assertEquals(existingPackage.getId(), d.getEntryId());
            }
            else {
                fail("unexpected difference %s".formatted(d));
            }
        });

        // 7. last promotion test to prod
        contentManager.promoteProject("cplabel", "test", false, user);

        // We need to clear and reload as promoteProject uses mode queries inside a doWithoutAutoFlush area
        TestUtils.flushAndClearSession();
        prodEnv = TestUtils.reload(prodEnv);
        cp = TestUtils.reload(cp);

        assertEquals(devEnv.getVersion(), prodEnv.getVersion());
        prodTgts = prodEnv.getTargets();
        prodTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));

        contentManager.diffProject(cp);
        diffDev = ContentManager.listEnvironmentDifference(user, "cplabel", "dev");
        assertEquals(1, diffDev.size()); // The filtered package appear only and always in devEnv
        diffTest = ContentManager.listEnvironmentDifference(user, "cplabel", "test");
        assertTrue(diffTest.isEmpty());
        diffProd = ContentManager.listEnvironmentDifference(user, "cplabel", "prod");
        assertTrue(diffProd.isEmpty());
    }

    /**
     * Test promoting a project, complex happy-path scenario
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testPromoteProject() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);

        // 1. build the project with a source
        Channel channel1 = createPopulatedChannel();
        Channel channel2 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel2.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);

        // 2. add new environments
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);
        ContentEnvironment prodEnv = contentManager.createEnvironment(
                cp.getLabel(), of("test"), "prod", "prod env", "desc", false, user);

        // 3. promote
        contentManager.promoteProject("cplabel", "dev", false, user);
        assertEquals(devEnv.getVersion(), testEnv.getVersion());
        List<EnvironmentTarget> testTgts = testEnv.getTargets();
        testTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(3, testTgts.size()); // + hotfix
        Channel tgtChannel1 = testTgts.get(0).asSoftwareTarget().get().getChannel();
        Channel tgtChannel2 = testTgts.get(1).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-test-" + channel1.getLabel(), tgtChannel1.getLabel());
        assertEquals("cplabel-test-" + channel2.getLabel(), tgtChannel2.getLabel());

        // 3. change project sources (this shouldn't effect the next promotion and should be effective only after build)
        contentManager.detachSource("cplabel", SW_CHANNEL, channel1.getLabel(), user);

        // 4. promote further
        contentManager.promoteProject("cplabel", "test", false, user);
        assertEquals(devEnv.getVersion(), prodEnv.getVersion());
        List<EnvironmentTarget> prodTgts = prodEnv.getTargets();
        prodTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(3, prodTgts.size()); // + hotfix
        tgtChannel1 = prodTgts.get(0).asSoftwareTarget().get().getChannel();
        tgtChannel2 = prodTgts.get(1).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-prod-" + channel1.getLabel(), tgtChannel1.getLabel());
        assertEquals("cplabel-prod-" + channel2.getLabel(), tgtChannel2.getLabel());

        // 5. build with changed sources
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(Long.valueOf(2), devEnv.getVersion());
        assertEquals(2, devEnv.getTargets().size()); // + hotfix
        assertEquals(3, testEnv.getTargets().size()); // + hotfix
        assertEquals(3, prodEnv.getTargets().size()); // + hotfix
        assertNull(ChannelFactory.lookupByLabel("cplabel-dev-" + channel1.getLabel())); // channel has been deleted

        // 6. next promotion cycle
        contentManager.promoteProject("cplabel", "dev", false, user);
        assertEquals(devEnv.getVersion(), testEnv.getVersion());
        testTgts = testEnv.getTargets();
        testTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(2, testTgts.size()); // + hotfix
        Channel tgtChannel = testTgts.get(0).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-test-" + channel2.getLabel(), tgtChannel.getLabel());
        assertNull(ChannelFactory.lookupByLabel("cplabel-test-" + channel1.getLabel())); // channel has been deleted

        // 7. last promotion cycle
        contentManager.promoteProject("cplabel", "test", false, user);
        assertEquals(devEnv.getVersion(), prodEnv.getVersion());
        prodTgts = prodEnv.getTargets();
        prodTgts.forEach(t -> assertEquals(Status.GENERATING_REPODATA, t.getStatus()));
        assertEquals(2, prodTgts.size()); // + hotfix
        tgtChannel = prodTgts.get(0).asSoftwareTarget().get().getChannel();
        assertEquals("cplabel-prod-" + channel2.getLabel(), tgtChannel.getLabel());
        assertNull(ChannelFactory.lookupByLabel("cplabel-prod-" + channel1.getLabel())); // channel has been deleted
    }

    /**
     * Test creating the missing hotfix channels of built environments
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testCreateMissingHotfixChannels() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);
        ContentEnvironment prodEnv = contentManager.createEnvironment(
                cp.getLabel(), of("test"), "prod", "prod env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        contentManager.promoteProject("cplabel", "dev", false, user);
        // simulate a project built before hotfix channels were introduced
        ContentProjectFactory.purgeTarget(getHotfixTarget(testEnv).orElseThrow());
        ContentProjectFactory.purgeTarget(getHotfixTarget(devEnv).orElseThrow());

        contentManager.createMissingHotfixChannels();

        SoftwareEnvironmentTarget devHotfix = getHotfixTarget(devEnv).orElseThrow();
        assertEquals(Status.GENERATING_REPODATA, devHotfix.getStatus());
        Channel devHotfixChannel = devHotfix.getChannel();
        assertEquals("cplabel-dev-hotfix", devHotfixChannel.getLabel());
        assertEquals("cplabel-dev-Hotfix", devHotfixChannel.getName());
        assertEquals("cplabel-dev-" + channel.getLabel(), devHotfixChannel.getParentChannel().getLabel());
        assertFalse(devHotfixChannel.isCloned());

        Channel testHotfixChannel = getHotfixTarget(testEnv).orElseThrow().getChannel();
        assertEquals("cplabel-test-hotfix", testHotfixChannel.getLabel());
        assertEquals("cplabel-test-Hotfix", testHotfixChannel.getName());
        assertEquals("cplabel-test-" + channel.getLabel(), testHotfixChannel.getParentChannel().getLabel());
        assertTrue(testHotfixChannel.isCloned());
        assertEquals(devHotfixChannel, testHotfixChannel.asCloned().orElseThrow().getOriginal());

        // prod was never built
        assertTrue(prodEnv.getTargets().isEmpty());

        // running it again does not create additional hotfix channels
        contentManager.createMissingHotfixChannels();
        assertEquals(2, devEnv.getTargets().size());
        assertEquals(2, testEnv.getTargets().size());

        // building the project keeps the hotfix channel
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(devHotfix, getHotfixTarget(devEnv).orElseThrow());
        assertNotNull(ChannelFactory.lookupByLabel("cplabel-dev-hotfix"));
    }

    /**
     * Test listing the hotfix channels an errata can be cloned into
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannels() throws Exception {
        Channel source1 = createPopulatedChannel();
        Channel source2 = createPopulatedChannel();
        buildProjectWithEnvironments(contentManager, user, "cplabel1", source1, "dev", "test");
        buildProjectWithEnvironments(contentManager, user, "cplabel2", source2, "qa");

        // each errata is only compatible with the project using its channel as a source
        assertEquals(List.of("cplabel1-dev-hotfix", "cplabel1-test-hotfix"),
                listCompatibleHotfixLabels(source1));
        assertEquals(List.of("cplabel2-qa-hotfix"), listCompatibleHotfixLabels(source2));

        // an errata in a channel which is not a source of any project
        assertTrue(listCompatibleHotfixLabels(createPopulatedChannel()).isEmpty());

        assertThrows(EntityNotExistsException.class,
                () -> contentManager.listCompatibleHotfixChannels("does-not-exist", user));
    }

    /**
     * Test listing the hotfix channels for a vendor errata, which has no organization
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannelsOfVendorErrata() throws Exception {
        Channel source = createPopulatedChannel();
        Errata vendorErrata = ErrataFactoryTest.createTestErrata(null);
        source.addErrata(vendorErrata);
        ChannelFactory.save(source);
        buildProjectWithEnvironments(contentManager, user, "cplabel", source, "dev");

        List<String> labels = contentManager.listCompatibleHotfixChannels(vendorErrata.getAdvisoryName(), user)
                .stream()
                .map(Channel::getLabel)
                .toList();
        assertEquals(List.of("cplabel-dev-hotfix"), labels);

        // the projects of another organization are not returned
        User anotherAdmin = UserTestUtils.createUser("Chuck", "rangers");
        anotherAdmin.addPermanentRole(ORG_ADMIN);
        assertTrue(contentManager.listCompatibleHotfixChannels(vendorErrata.getAdvisoryName(), anotherAdmin)
                .isEmpty());
    }

    /**
     * Test that the clones and the originals of the errata channels are considered as well
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannelsWithClonedSources() throws Exception {
        Channel original = createPopulatedChannel();
        buildProjectWithEnvironments(contentManager, user, "cporig", original, "dev");
        buildProjectWithEnvironments(contentManager, user, "cpsibling", original, "dev");
        // the channels in the dev environments are clones of the common source
        Channel clone = ChannelFactory.lookupByLabel("cporig-dev-" + original.getLabel());
        Channel siblingClone = ChannelFactory.lookupByLabel("cpsibling-dev-" + original.getLabel());
        buildProjectWithEnvironments(contentManager, user, "cpclone", clone, "dev");
        buildProjectWithEnvironments(contentManager, user, "cpsiblingclone", siblingClone, "dev");
        buildProjectWithEnvironments(contentManager, user, "cpother", createPopulatedChannel(), "dev");
        List<String> expected = List.of("cpclone-dev-hotfix", "cporig-dev-hotfix", "cpsibling-dev-hotfix",
                "cpsiblingclone-dev-hotfix");

        // errata of the original: the projects using clones of it are found as well
        assertEquals(expected, listCompatibleHotfixLabels(original));

        // errata only in a clone: the projects using the original or another clone of it are found as well
        Errata cloneErrata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        clone.addErrata(cloneErrata);
        ChannelFactory.save(clone);
        assertEquals(expected, contentManager.listCompatibleHotfixChannels(cloneErrata.getAdvisoryName(), user)
                .stream()
                .map(Channel::getLabel)
                .sorted()
                .toList());
    }

    /**
     * Test that the compatible hotfix channels are grouped by project and ordered by environment
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannelLabelsByProject() throws Exception {
        Channel original = createPopulatedChannel();
        // the environments are created in the opposite order of their labels
        buildProjectWithEnvironments(contentManager, user, "cpb", original, "prod", "mid", "dev");
        buildProjectWithEnvironments(contentManager, user, "cpa", original, "dev", "test");
        buildProjectWithEnvironments(contentManager, user, "cpother", createPopulatedChannel(), "dev");

        String advisory = original.getErratas().iterator().next().getAdvisoryName();
        Map<String, List<String>> result = contentManager.listCompatibleHotfixChannelLabelsByProject(advisory, user);

        assertEquals(List.of("cpa", "cpb"), List.copyOf(result.keySet()));
        assertEquals(List.of("cpa-dev-hotfix", "cpa-test-hotfix"), result.get("cpa"));
        assertEquals(List.of("cpb-prod-hotfix", "cpb-mid-hotfix", "cpb-dev-hotfix"), result.get("cpb"));
    }

    /**
     * Test that a source which is detached, but not yet removed by a new build, is still considered:
     * urgent fixes must reach the hotfix channels until the detachment is completed
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannelsWithDetachedSource() throws Exception {
        Channel source = createPopulatedChannel();
        buildProjectWithEnvironments(contentManager, user, "cplabel", source, "dev");

        contentManager.detachSource("cplabel", SW_CHANNEL, source.getLabel(), user);

        assertEquals(DETACHED, ContentManager.lookupProjectSource("cplabel", SW_CHANNEL, source.getLabel(), user)
                .orElseThrow().getState());
        assertEquals(List.of("cplabel-dev-hotfix"), listCompatibleHotfixLabels(source));
    }

    /**
     * Test that a user who is not an organization administrator only gets the hotfix channels he can access
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListCompatibleHotfixChannelsOfNonAdminUser() throws Exception {
        Channel source = createPopulatedChannel();
        buildProjectWithEnvironments(contentManager, user, "cpaccessible", source, "dev");
        buildProjectWithEnvironments(contentManager, user, "cpdenied", source, "dev");

        // a regular user can neither subscribe nor manage this hotfix channel
        Channel denied = ChannelFactory.lookupByLabel("cpdenied-dev-hotfix");
        denied.setGloballySubscribable(false, user.getOrg());

        User regularUser = UserTestUtils.createUser("regular", user.getOrg().getId());
        assertFalse(regularUser.hasRole(ORG_ADMIN));
        assertTrue(ChannelFactory.isAccessibleByUser("cpaccessible-dev-hotfix", regularUser.getId()));
        assertFalse(ChannelFactory.isAccessibleByUser("cpdenied-dev-hotfix", regularUser.getId()));

        String advisory = source.getErratas().iterator().next().getAdvisoryName();
        assertEquals(List.of("cpaccessible-dev-hotfix"),
                contentManager.listCompatibleHotfixChannels(advisory, regularUser).stream()
                        .map(Channel::getLabel)
                        .toList());
        assertEquals(Map.of("cpaccessible", List.of("cpaccessible-dev-hotfix")),
                contentManager.listCompatibleHotfixChannelLabelsByProject(advisory, regularUser));

        // the organization administrator gets both
        assertEquals(List.of("cpaccessible-dev-hotfix", "cpdenied-dev-hotfix"), listCompatibleHotfixLabels(source));
    }

    private List<String> listCompatibleHotfixLabels(Channel channelWithErrata) {
        String advisory = channelWithErrata.getErratas().iterator().next().getAdvisoryName();
        return contentManager.listCompatibleHotfixChannels(advisory, user).stream()
                .map(Channel::getLabel)
                .sorted()
                .toList();
    }

    /**
     * Test creating the hotfix channels when building and promoting a project
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildAndPromoteCreateHotfixChannels() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        contentManager.buildProject("cplabel", empty(), false, user);
        SoftwareEnvironmentTarget devHotfix = getHotfixTarget(devEnv).orElseThrow();
        assertEquals("cplabel-dev-hotfix", devHotfix.getChannel().getLabel());
        assertEquals("cplabel-dev-" + channel.getLabel(), devHotfix.getChannel().getParentChannel().getLabel());
        assertTrue(testEnv.getTargets().isEmpty());

        contentManager.promoteProject("cplabel", "dev", false, user);
        SoftwareEnvironmentTarget testHotfix = getHotfixTarget(testEnv).orElseThrow();
        assertEquals("cplabel-test-hotfix", testHotfix.getChannel().getLabel());
        assertEquals("cplabel-test-Hotfix", testHotfix.getChannel().getName());
        assertEquals("cplabel-test-" + channel.getLabel(), testHotfix.getChannel().getParentChannel().getLabel());
        assertEquals(devHotfix.getChannel(), testHotfix.getChannel().asCloned().orElseThrow().getOriginal());

        // building and promoting again keeps the hotfix channels
        contentManager.buildProject("cplabel", empty(), false, user);
        contentManager.promoteProject("cplabel", "dev", false, user);
        assertEquals(devHotfix, getHotfixTarget(devEnv).orElseThrow());
        assertEquals(testHotfix, getHotfixTarget(testEnv).orElseThrow());
        assertEquals(2, devEnv.getTargets().size());
        assertEquals(2, testEnv.getTargets().size());

        // an unflagged hotfix channel gets flagged instead of created again
        testHotfix.setHotfix(false);
        assertEquals(testHotfix, contentManager.ensureHotfixTarget(testEnv, user));
        assertTrue(testHotfix.isHotfix());
        assertEquals(2, testEnv.getTargets().size());

        // removing the environment removes its hotfix channel too
        contentManager.removeEnvironment("test", "cplabel", user);
        assertNull(ChannelFactory.lookupByLabel("cplabel-test-hotfix"));
    }

    /**
     * Test the hotfix channels when a new first environment is inserted before a built one
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testHotfixChannelsWithUnbuiltFirstEnvironment() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "test", "test env", "desc", false, user);
        ContentEnvironment prodEnv = contentManager.createEnvironment(
                cp.getLabel(), of("test"), "prod", "prod env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        // simulate a project built before hotfix channels were introduced
        ContentProjectFactory.purgeTarget(getHotfixTarget(testEnv).orElseThrow());
        // insert a new, unbuilt first environment
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        assertTrue(devEnv.getTargets().isEmpty());

        contentManager.createMissingHotfixChannels();
        Channel testHotfixChannel = getHotfixTarget(testEnv).orElseThrow().getChannel();
        assertEquals("cplabel-test-hotfix", testHotfixChannel.getLabel());
        assertEquals("cplabel-test-Hotfix", testHotfixChannel.getName());
        assertTrue(testHotfixChannel.asCloned().isEmpty());
        assertTrue(devEnv.getTargets().isEmpty());

        // promoting the built environment works
        contentManager.promoteProject("cplabel", "test", false, user);
        assertEquals(testHotfixChannel,
                getHotfixTarget(prodEnv).orElseThrow().getChannel().asCloned().orElseThrow().getOriginal());

        // once the first environment is built and promoted, the hotfix channel becomes a clone of it
        contentManager.buildProject("cplabel", empty(), false, user);
        contentManager.promoteProject("cplabel", "dev", false, user);
        // the clone info is added by SQL, the channel needs to be reloaded
        TestUtils.flushAndClearSession();
        devEnv = ContentManager.lookupEnvironment("dev", "cplabel", user).orElseThrow();
        testEnv = ContentManager.lookupEnvironment("test", "cplabel", user).orElseThrow();
        SoftwareEnvironmentTarget testHotfix = getHotfixTarget(testEnv).orElseThrow();
        assertEquals(getHotfixTarget(devEnv).orElseThrow().getChannel(),
                testHotfix.getChannel().asCloned().orElseThrow().getOriginal());
        assertEquals(2, testEnv.getTargets().size());
    }

    /**
     * Test that a source channel with the label of the hotfix channels cannot be attached
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testAttachSourceWithHotfixLabel() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        Channel channel = createPopulatedChannel();
        channel.setLabel("hotfix");
        ChannelFactory.save(channel);

        assertThrows(ContentManagementException.class,
                () -> contentManager.attachSource("cplabel", SW_CHANNEL, "hotfix", empty(), user));
        assertTrue(cp.getSources().isEmpty());
    }

    /**
     * Test that an already attached source channel with the label of the hotfix channels is not turned into
     * a hotfix channel
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testHotfixLabelCollision() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        channel.setLabel("hotfix");
        ChannelFactory.save(channel);
        // attached before attaching such a channel was rejected
        cp.addSource(new SoftwareProjectSource(cp, channel), empty());
        ContentProjectFactory.save(cp);

        ContentManagementException e = assertThrows(ContentManagementException.class,
                () -> contentManager.buildProject("cplabel", empty(), false, user));
        assertTrue(e.getMessage().contains("collides with the hotfix channel label"));
        assertTrue(getHotfixTarget(devEnv).isEmpty());

        // startup logs the error and continues
        devEnv.setVersion(1L);
        contentManager.createMissingHotfixChannels();
        assertTrue(getHotfixTarget(devEnv).isEmpty());
        assertNull(ChannelFactory.lookupByLabel("cplabel-dev-hotfix").getParentChannel());
    }

    /**
     * Test that the scheduled diff of the hotfix channel of the first environment is skipped
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testDiffClmChannelOfFirstHotfixChannel() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        contentManager.createEnvironment(cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);

        contentManager.diffClmChannel("cplabel", "dev", "cplabel-dev-hotfix");
        assertTrue(ContentManager.listEnvironmentDifference(user, "cplabel", "dev").isEmpty());

        // other channels that are not cloned still fail
        assertThrows(ContentManagementException.class,
                () -> contentManager.diffClmChannel("cplabel", "dev", channel.getLabel()));
    }

    /**
     * Test that the diff of a hotfix channel ignores the project filters, as promoting does
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testDiffHotfixChannelWithoutFilters() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment devEnv = contentManager.createEnvironment(
                cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        ContentEnvironment testEnv = contentManager.createEnvironment(
                cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        contentManager.promoteProject("cplabel", "dev", false, user);

        // add a package to the dev hotfix channel which matches a DENY filter of the project
        Channel devHotfixChannel = getHotfixTarget(devEnv).orElseThrow().getChannel();
        Package hotfixPackage = PackageTest.createTestPackage(user.getOrg(), "filtered-package");
        devHotfixChannel.addPackage(hotfixPackage);
        ChannelFactory.save(devHotfixChannel);
        FilterCriteria criteria = new FilterCriteria(FilterCriteria.Matcher.CONTAINS, "name", "filtered-package");
        ContentFilter filter = contentManager.createFilter(
                "my-filter", Rule.DENY, ContentFilter.EntityType.PACKAGE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);

        contentManager.diffEnvironment(cp, testEnv);
        List<ContentEnvironmentDiff> diffTest = ContentManager.listEnvironmentDifference(user, "cplabel", "test");
        assertEquals(1, diffTest.size());
        assertEquals(DiffAction.ADD, diffTest.get(0).getAction());
        assertEquals(hotfixPackage.getId(), diffTest.get(0).getEntryId());

        // promoting copies the package, so no difference is left
        contentManager.promoteProject("cplabel", "dev", false, user);
        assertTrue(getHotfixTarget(testEnv).orElseThrow().getChannel().getPackages().contains(hotfixPackage));
        contentManager.diffEnvironment(cp, testEnv);
        assertTrue(ContentManager.listEnvironmentDifference(user, "cplabel", "test").isEmpty());
    }

    /**
     * Test promoting a project with no environments
     */
    @Test
    public void testPromoteEmptyProject() {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        try {
            contentManager.promoteProject("cplabel", "idontexist", false, user);
            fail("An exception should have been thrown");
        }
        catch (EntityNotExistsException e) {
            // expected
        }
    }

    /**
     * Tests promoting a project with single environment
     *
     * @throws Exception
     */
    @Test
    public void testPromoteSingleEnv() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        contentManager.createEnvironment(cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);

        Channel channel1 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);

        try {
            contentManager.promoteProject("cplabel", "dev", false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // expected
        }
    }

    /**
     * Tests promoting a project with single environment
     */
    @Test
    public void testPromoteWithNoBuild() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        contentManager.createEnvironment(cp.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        contentManager.createEnvironment(cp.getLabel(), of("dev"), "test", "test env", "desc", false, user);

        Channel channel1 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);

        try {
            contentManager.promoteProject("cplabel", "dev", false, user);
            fail("An exception should have been thrown");
        }
        catch (IllegalStateException e) {
            // expected
        }
    }

    /**
     * Test that building a Project sets the correct state of assigned Filters
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectWithFilters() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        assertEquals(Long.valueOf(0), env.getVersion());
        FilterCriteria criteria = new FilterCriteria(FilterCriteria.Matcher.CONTAINS, "name", "aaa");
        ContentFilter filter = contentManager.createFilter(
                "my-filter", Rule.DENY, ContentFilter.EntityType.PACKAGE, criteria, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // ATTACHED filters should get BUILT
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(1, cp.getProjectFilters().size());
        assertEquals(ContentProjectFilter.State.BUILT, cp.getProjectFilters().get(0).getState());

        // DETACHED filters should get removed
        contentManager.detachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertTrue(cp.getProjectFilters().isEmpty());
    }

    /**
     * Test building a Project and filtering out Package using NEVR Filters
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectWithNevrFilters() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build without filters
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(1, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getPackageCount());

        // build with filters
        Package pack = channel.getPackages().iterator().next();
        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "nevr", pack.getNameEvr());
        ContentFilter filter = contentManager.createFilter(
                "my-filter", Rule.DENY, ContentFilter.EntityType.PACKAGE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(0, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getPackageCount());
    }

    /**
     * Test building a project with AppStream filters not matching any module
     */
    @Test
    public void testBuildProjectWithUnmatchingModuleFilters() throws Exception {
        Channel channel = MockModulemdApi.createModularTestChannel(user);

        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build with unmatching filters
        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "module_stream", "postgresql:notexists");
        ContentFilter filter = contentManager.createFilter(
                "my-filter-1", Rule.ALLOW, EntityType.MODULE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        try {
            contentManager.buildProject("cplabel", empty(), false, user);
            fail("An exception must be thrown.");
        }
        catch (RuntimeException e) {
            assertInstanceOf(DependencyResolutionException.class, e.getCause());
        }
    }

    @Test
    public void testBuildProjectWithModuleFilters() throws Exception {
        Channel channel = MockModulemdApi.createModularTestChannel(user);
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build with matching filters
        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "module_stream", "postgresql:10");
        ContentFilter filter = contentManager.createFilter(
                "my-filter-2", Rule.ALLOW, EntityType.MODULE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        Channel targetChannel = env.getTargets().get(0).asSoftwareTarget().get().getChannel();

        // Only the packages from postgresql:10 should be in the target
        assertEquals(MockModulemdApi.getPackageCount("postgresql", "10"), targetChannel.getPackageCount());
        assertFalse(targetChannel.isModular());
    }

    /**
     * Test building with AppStream filters without any modular sources
     */
    @Test
    public void testBuildProjectRegularSourcesModuleFilters() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "module_stream", "postgresql:10");
        ContentFilter filter = contentManager.createFilter(
                "my-filter-1", Rule.ALLOW, EntityType.MODULE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        Channel targetChannel = env.getTargets().get(0).asSoftwareTarget().get().getChannel();

        // Nothing should be filtered
        assertEquals(1, targetChannel.getPackageCount());
        assertFalse(targetChannel.isModular());
    }

    /**
     * Test building a Project and filtering out Package using NEVRA Filters
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildProjectWithNevraFilters() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build without filters
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(1, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getPackageCount());

        // build with filters
        Package pack = channel.getPackages().iterator().next();
        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "nevra", pack.getNameEvra());
        ContentFilter filter = contentManager.createFilter(
                "my-filter", Rule.DENY, ContentFilter.EntityType.PACKAGE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(0, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getPackageCount());
    }

    @Test
    public void testBuildProjectWithErrataFilter() throws Exception {
        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment env = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        Channel channel = createPopulatedChannel();
        Errata erratum = channel.getErratas().iterator().next();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build without filters
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(1, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getErrataCount());
        assertEquals(erratum, env.getTargets().get(0).asSoftwareTarget().get()
                .getChannel().getErratas().iterator().next());

        // build with filters
        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "advisory_name", erratum.getAdvisoryName());
        ContentFilter filter = contentManager.createFilter("my-filter", Rule.DENY, EntityType.ERRATUM, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertEquals(0, env.getTargets().get(0).asSoftwareTarget().get().getChannel().getErrataCount());
    }

    /**
     * Tests building a project for which build is already in progress
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildAlreadyBuildingProject() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var env = contentManager.createEnvironment(
                project.getLabel(), empty(), "fst", "first env", "desc", false, user);
        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        contentManager.buildProject("cplabel", empty(), false, user);
        env.getTargets().iterator().next().setStatus(Status.BUILDING);
        TestUtils.flushSession();

        try {
            contentManager.buildProject("cplabel", empty(), false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // should happen
        }
    }

    /**
     * This scenario tests that the original-clone relation is maintained between CLM channels
     * during {@link ContentProject} building/promoting
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testClonedChannelLinks() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var devEnv = contentManager.createEnvironment(
                project.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        var testEnv = contentManager.createEnvironment(
                project.getLabel(), of("dev"), "test", "test env", "desc", false, user);

        // build the project with 2 channels
        var channel1 = createPopulatedChannel();
        var channel2 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel2.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        TestUtils.flushAndClearSession();

        // check that built channels have the originals set correctly
        assertEquals(Set.of(channel1, channel2), getOriginalChannels(getRegularChannels(devEnv)));

        // promote project
        contentManager.promoteProject("cplabel", "dev", false, user);
        TestUtils.flushAndClearSession();

        // check the originals of the test environment correspond to channels in the dev environment
        devEnv = ContentManager.lookupEnvironment(devEnv.getLabel(), "cplabel", user).get();
        testEnv = ContentManager.lookupEnvironment(testEnv.getLabel(), "cplabel", user).get();
        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(testEnv)));

        // delete a source && build the project
        contentManager.detachSource("cplabel", SW_CHANNEL, channel1.getLabel(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        TestUtils.flushAndClearSession();

        // check the originals of the "test" channels: one should point to a channel in the "dev" environment,
        // the other should point to the "source" channel1
        var expectedTestOriginals = getRegularChannels(devEnv);
        expectedTestOriginals.add(channel1);
        assertEquals(expectedTestOriginals, getOriginalChannels(getRegularChannels(testEnv)));

        // add the channel again && build
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        TestUtils.flushAndClearSession();

        // check the originals of the test environment correspond to channels in the dev environment again
        devEnv = ContentManager.lookupEnvironment(devEnv.getLabel(), "cplabel", user).get();
        testEnv = ContentManager.lookupEnvironment(testEnv.getLabel(), "cplabel", user).get();
        assertEquals(Set.of(channel1, channel2), getOriginalChannels(getRegularChannels(devEnv)));
        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(testEnv)));
    }

    /**
     * This scenario tests that the original-clone relation is maintained between CLM channels even after inserting
     * a new Environment in the middle and then removing it
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testClonedChannelLinksInEnvPath() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var devEnv = contentManager.createEnvironment(
                project.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        var testEnv = contentManager.createEnvironment(
                project.getLabel(), of("dev"), "test", "test env", "desc", false, user);

        // build the project with 1 channel
        var channel1 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        TestUtils.flushAndClearSession();

        // promote project
        contentManager.promoteProject("cplabel", "dev", false, user);
        TestUtils.flushAndClearSession();

        // check the originals of the test environment correspond to channels in the dev environment
        devEnv = ContentManager.lookupEnvironment(devEnv.getLabel(), "cplabel", user).get();
        testEnv = ContentManager.lookupEnvironment(testEnv.getLabel(), "cplabel", user).get();
        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(testEnv)));

        // create a new environment "in the middle"
        var middleEnv = contentManager.createEnvironment(
                project.getLabel(), of("dev"), "mid", "mid env", "desc", false, user);
        TestUtils.flushAndClearSession();
        devEnv = ContentManager.lookupEnvironment(devEnv.getLabel(), "cplabel", user).get();
        testEnv = ContentManager.lookupEnvironment(testEnv.getLabel(), "cplabel", user).get();

        // check the originals of the mid environment correspond to channels in the dev environment
        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(middleEnv)));
        // check the originals of the test environment correspond to channels in the mid environment
        assertEquals(getRegularChannels(middleEnv), getOriginalChannels(getRegularChannels(testEnv)));

        // check that after removing the middle env, the originals of the test point to dev channels again
        contentManager.removeEnvironment("mid", "cplabel", user);
        TestUtils.flushAndClearSession();
        devEnv = ContentManager.lookupEnvironment(devEnv.getLabel(), "cplabel", user).get();
        testEnv = ContentManager.lookupEnvironment(testEnv.getLabel(), "cplabel", user).get();
        // check the originals of the mid environment correspond to channels in the dev environment
        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(testEnv)));
    }

    /**
     * Similar as testClonedChannelLinks, this scenario tests that the original-clone relation
     * is maintained between CLM channels during {@link ContentProject} building/promoting.
     *
     * The difference is that the original state of the links between channel is broken (existing user data
     * from previous versions).
     * The original-clone relation should be fixed by building/promoting the project.
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testFixingClonedChannelLinks() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var devEnv = contentManager.createEnvironment(
                project.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        var testEnv = contentManager.createEnvironment(
                project.getLabel(), of("dev"), "test", "test env", "desc", false, user);

        // build the project
        var channel1 = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel1.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);

        // check that built channel has the original set correctly
        assertEquals(Set.of(channel1), getOriginalChannels(getRegularChannels(devEnv)));

        // promote project
        contentManager.promoteProject("cplabel", "dev", false, user);

        // now "break" the testEnv channel
        getRegularChannels(testEnv).forEach(chan -> chan.asCloned().get().setOriginal(channel1));
        assertEquals(Set.of(channel1), getOriginalChannels(getRegularChannels(testEnv)));

        // promote project again and check that the original of testEnv channel was fixed
        contentManager.promoteProject("cplabel", "dev", false, user);

        assertEquals(getRegularChannels(devEnv), getOriginalChannels(getRegularChannels(testEnv)));
    }

    /**
     * Similar as testClonedChannelLinks, but in this case we setup the project targets
     * with completely crafted (non-clone) channels.
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testFixingClonedChannelLinks2() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var srcChan = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, srcChan.getLabel(), empty(), user);

        // 2 environments, 1 channel in each
        var devEnv = contentManager.createEnvironment(
                project.getLabel(), empty(), "dev", "dev env", "desc", false, user);
        var testEnv = contentManager.createEnvironment(
                project.getLabel(), of("dev"), "test", "test env", "desc", false, user);

        var devChan = createChannelInEnvironment(devEnv, of(srcChan.getLabel()));
        var devTarget = new SoftwareEnvironmentTarget(devEnv, devChan);
        ContentProjectFactory.save(devTarget);
        devEnv.addTarget(devTarget);

        var testChan = createChannelInEnvironment(testEnv, of(srcChan.getLabel()));
        var testTarget = new SoftwareEnvironmentTarget(testEnv, testChan);
        ContentProjectFactory.save(testTarget);
        testEnv.addTarget(testTarget);

        // let's just check the env. channels are not cloned
        assertFalse(devChan.isCloned());
        assertFalse(testChan.isCloned());

        // let's build the project and check that the procedure fixed the channel in the dev environment
        contentManager.buildProject("cplabel", empty(), false, user);

        TestUtils.flushAndClearSession();

        devChan = ChannelFactory.lookupById(devChan.getId());
        testChan = ChannelFactory.lookupById(testChan.getId());
        assertEquals(srcChan, devChan.asCloned().map(ClonedChannel::getOriginal).get());
        assertFalse(testChan.isCloned());

        // let's promote the project and check that the procedure fixed the channel in the test environment as well
        contentManager.promoteProject("cplabel", "dev", false, user);
        TestUtils.flushAndClearSession();

        devChan = ChannelFactory.lookupById(devChan.getId());
        testChan = ChannelFactory.lookupById(testChan.getId());
        assertEquals(srcChan, devChan.asCloned().map(ClonedChannel::getOriginal).get());
        assertEquals(devChan, testChan.asCloned().map(ClonedChannel::getOriginal).get());
    }

    // extract original channels from given channels
    private Set<Channel> getOriginalChannels(Collection<Channel> channels) {
        return channels.stream()
                .map(c -> c.asCloned().orElseThrow())
                .map(ClonedChannel::getOriginal).collect(toSet());
    }

    /**
     * Tests building a project for which build is already in progress
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testPromotingBuildingProject() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var fstEnv = contentManager.createEnvironment(
                project.getLabel(), empty(), "fst", "first env", "fst", false, user);
        contentManager.createEnvironment(
                project.getLabel(), of("fst"), "snd", "second env", "snd", false, user);
        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        contentManager.buildProject("cplabel", empty(), false, user);

        // 1st promote runs ok
        contentManager.promoteProject("cplabel", "fst", false, user);

        // now we change the target from the 1st environment to BUILDING
        fstEnv.getTargets().iterator().next().setStatus(Status.BUILDING);

        // now the promote must fail
        try {
            contentManager.promoteProject("cplabel", "fst", false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // should happen
        }
    }

    /**
     * Tests building a project for which build is already in progress
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testPromotingPromotingProject() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        contentManager.createEnvironment(
                project.getLabel(), empty(), "fst", "first env", "fst", false, user);
        var sndEnv = contentManager.createEnvironment(
                project.getLabel(), of("fst"), "snd", "second env", "snd", false, user);
        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        contentManager.buildProject("cplabel", empty(), false, user);

        // 1st promote runs ok
        contentManager.promoteProject("cplabel", "fst", false, user);

        // now we change the target from the 2nd environment to BUILDING
        sndEnv.getTargets().iterator().next().setStatus(Status.BUILDING);

        // now the promote must fail
        try {
            contentManager.promoteProject("cplabel", "fst", false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // should happen
        }
    }

    /**
     * Complex scenario for testing building/promoting a project in which build/promote operations are in progress.
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBuildPromoteInProgress() throws Exception {
        var project = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(project);
        var env1 = contentManager.createEnvironment(project.getLabel(), empty(), "env1", "env 1", "1", false, user);
        var env2 = contentManager.createEnvironment(project.getLabel(), of("env1"), "env2", "env 2", "2", false, user);
        var env3 = contentManager.createEnvironment(project.getLabel(), of("env2"), "env3", "env 3", "3", false, user);
        var env4 = contentManager.createEnvironment(project.getLabel(), of("env3"), "env4", "env 4", "4", false, user);
        var env5 = contentManager.createEnvironment(project.getLabel(), of("env4"), "env5", "env 5", "5", false, user);
        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // build & promote everything possible
        contentManager.buildProject("cplabel", empty(), false, user);
        List.of(1, 2, 3, 4).forEach(i ->
                contentManager.promoteProject("cplabel", "env" + i, false, user));

        // PHASE 1: Test building
        // 1st target BUILDING -> requested build should fail
        getFirstTarget(env1).setStatus(Status.BUILDING);
        assertBuildFails("cplabel");
        getFirstTarget(env1).setStatus(Status.BUILT); // revert

        // 2nd target BUILDING -> requested build should fail
        getFirstTarget(env2).setStatus(Status.BUILDING);
        assertBuildFails("cplabel");
        getFirstTarget(env2).setStatus(Status.BUILT); // revert

        // 3rd target BUILDING -> build passes
        getFirstTarget(env3).setStatus(Status.BUILDING);
        try {
            contentManager.buildProject("cplabel", empty(), false, user);
        }
        catch (ContentManagementException e) {
            fail("No ContentManagementException expected");
        }
        getFirstTarget(env3).setStatus(Status.BUILT); // revert

        // PHASE 2: Test promoting of environment env2
        // 1st promote is OK
        try {
            contentManager.promoteProject("cplabel", "env2", false, user);
        }
        catch (ContentManagementException e) {
            fail("No ContentManagementException expected");
        }

        // env2 itself is building -> requested promote should fail
        getFirstTarget(env2).setStatus(Status.BUILDING);
        assertPromoteFails("cplabel", "env2");
        getFirstTarget(env2).setStatus(Status.BUILT); // revert

        // env3 is building -> requested promote should fail
        getFirstTarget(env3).setStatus(Status.BUILDING);
        assertPromoteFails("cplabel", "env2");
        getFirstTarget(env3).setStatus(Status.BUILT); // revert

        // env4 is building -> requested promote should fail
        getFirstTarget(env4).setStatus(Status.BUILDING);
        assertPromoteFails("cplabel", "env2");
        getFirstTarget(env4).setStatus(Status.BUILT); // revert

        // env5 is building -> requested promote should be ok
        getFirstTarget(env5).setStatus(Status.BUILDING);
        try {
            contentManager.promoteProject("cplabel", "env2", false, user);
        }
        catch (ContentManagementException e) {
            fail("No ContentManagementException expected");
        }
        getFirstTarget(env5).setStatus(Status.BUILT); // revert
    }

    /**
     * Tests that building a project with a non-modular source strips the data in the existing target
     *
     * @throws Exception
     */
    @Test
    public void testModularDataAlignmentNoModulesSource() throws Exception {
        var cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        var env = contentManager.createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        // we already have a modular target cloned from the past
        var alreadyExistingTgt = createChannelInEnvironment(env, of(channel.getLabel()));
        Modules modules = new Modules();
        modules.setRelativeFilename("srcfilename");
        modules.setChannel(alreadyExistingTgt);
        alreadyExistingTgt.setModules(modules);
        env.addTarget(new SoftwareEnvironmentTarget(env, alreadyExistingTgt));

        contentManager.buildProject("cplabel", empty(), false, user);

        // building project with unmodular source should reset the modular data in corresponding target
        assertFalse(env.getTargets().get(0).asSoftwareTarget().get().getChannel().isModular());
    }

    /**
     * Checks that building with a modular filter strips metadata of already existing target
     *
     * @throws Exception
     */
    @Test
    public void testModularFiltersStripTargetModules() throws Exception {
        var cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        var env = contentManager.createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        FilterCriteria criteria = new FilterCriteria(Matcher.EQUALS, "module_stream", "postgresql:10");
        ContentFilter filter = contentManager.createFilter(
                "my-filter-1", Rule.ALLOW, EntityType.MODULE, criteria, user);
        contentManager.attachFilter("cplabel", filter.getId(), user);

        var channel = MockModulemdApi.createModularTestChannel(user);
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);

        var alreadyExistingTgt = createChannelInEnvironment(env, of(channel.getLabel()));
        Modules modules = new Modules();
        modules.setRelativeFilename("srcfilename");
        modules.setChannel(alreadyExistingTgt);
        alreadyExistingTgt.setModules(modules);
        env.addTarget(new SoftwareEnvironmentTarget(env, alreadyExistingTgt));

        // both source and current target have modular metadata...
        contentManager.buildProject("cplabel", empty(), false, user);

        // ...but presence of a filter strips it away
        assertFalse(env.getTargets().get(0).asSoftwareTarget().get().getChannel().isModular());
    }

    /**
     * Tests consisting of multiple steps verifying that modules metadata is aligned throughout multiple builds
     * @throws Exception
     */
    @Test
    public void testModularDataAlignment() throws Exception {
        var cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        var env = contentManager.createEnvironment(cp.getLabel(), empty(), "fst", "first env", "desc", false, user);

        // verify that a non-modular source results in an non-modular target
        var channel = createPopulatedChannel();
        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertFalse(env.getTargets().get(0).asSoftwareTarget().get().getChannel().isModular());

        // verify that a modular source results in a modular target
        Modules modules = new Modules();
        modules.setRelativeFilename("srcfilename");
        modules.setChannel(channel);
        channel.setModules(modules);
        contentManager.buildProject("cplabel", empty(), false, user);
        var tgtChannel = env.getTargets().get(0).asSoftwareTarget().get().getChannel();
        assertTrue(tgtChannel.isModular());
        assertEquals("srcfilename",  tgtChannel.getModules().getRelativeFilename());

        // verify that a non-modular source strips the modular data
        HibernateFactory.getSession().remove(channel.getModules());
        channel.setModules(null);
        contentManager.buildProject("cplabel", empty(), false, user);
        assertFalse(env.getTargets().get(0).asSoftwareTarget().get().getChannel().isModular());
    }

    /**
     * Test that the modular data is propagated in the promote operation, too.
     *
     * @throws Exception
     */
    @Test
    public void testModularDataAlignmentPromote() throws Exception {
        Channel channel = MockModulemdApi.createModularTestChannel(user);

        ContentProject cp = new ContentProject("cplabel", "cpname", "cpdesc", user.getOrg());
        ContentProjectFactory.save(cp);
        ContentEnvironment fst = contentManager.createEnvironment(
                cp.getLabel(), empty(), "fst", "first env", "desc", false, user);
        ContentEnvironment snd = contentManager.createEnvironment(
                cp.getLabel(), of("fst"), "snd", "second env", "desc", false, user);

        contentManager.attachSource("cplabel", SW_CHANNEL, channel.getLabel(), empty(), user);
        contentManager.buildProject("cplabel", empty(), false, user);
        contentManager.promoteProject("cplabel", "fst", false, user);

        String relativeFilename = channel.getModules().getRelativeFilename();
        Channel fstTgt = fst.getTargets().get(0).asSoftwareTarget().get().getChannel();
        Channel sndTgt = snd.getTargets().get(0).asSoftwareTarget().get().getChannel();
        assertEquals(relativeFilename, fstTgt.getModules().getRelativeFilename());
        assertEquals(relativeFilename, sndTgt.getModules().getRelativeFilename());
    }

    @Test
    public void testChannelNameInEnvironment() {
        ContentProject cp = new ContentProject();
        cp.setLabel("sles_15_sp6");
        cp.setName("SNC SLES 15 SP6");

        String channelName = "SNC SLES 15 SP6";

        ContentEnvironment devEnv = new ContentEnvironment();
        devEnv.setName("SNC SLES 15 SP6 Dev");
        devEnv.setLabel("sles_15_sp6_dev");
        devEnv.setContentProject(cp);

        ContentEnvironment prodEnv = new ContentEnvironment();
        prodEnv.setLabel("sles_15_sp6_prod");
        prodEnv.setName("SNC SLES 15 SP6 Prod");
        prodEnv.setContentProject(cp);
        prodEnv.setPrevEnvironment(devEnv);

        String expectedFirstEnvName = cp.getLabel() + "-" + devEnv.getLabel() + "-" + channelName;
        String firstEnvName = ContentManager.channelNameInEnvironment(channelName, devEnv);
        assertEquals(expectedFirstEnvName, firstEnvName);

        String expectedSecondEnvName = cp.getLabel() + "-" + prodEnv.getLabel() + "-" + channelName;
        String secondEnvNameWithoutChangingFirstEnv = ContentManager.channelNameInEnvironment(firstEnvName, prodEnv);
        String secondEnvNameRemovingPrefixFromName = ContentManager.channelNameInEnvironment(channelName, prodEnv);
        assertEquals(expectedSecondEnvName, secondEnvNameWithoutChangingFirstEnv);
        assertEquals(expectedSecondEnvName, secondEnvNameRemovingPrefixFromName);
    }

    private void assertBuildFails(String projectLabel) {
        try {
            contentManager.buildProject(projectLabel, empty(), false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // should happen
        }
    }

    private void assertPromoteFails(String projectLabel, String envLabel) {
        try {
            contentManager.promoteProject(projectLabel, envLabel, false, user);
            fail("An exception should have been thrown");
        }
        catch (ContentManagementException e) {
            // should happen
        }
    }

    private EnvironmentTarget getFirstTarget(ContentEnvironment env) {
        return env.getTargets().iterator().next();
    }

    private Channel createPopulatedChannel() throws Exception {
        Channel channel = TestUtils.reload(ChannelFactoryTest.createTestChannel(user, false));
        channel.setChecksumType(ChannelFactory.findChecksumTypeByLabel("sha1"));
        Package pack = PackageTest.createTestPackage(user.getOrg());
        Errata errata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        ChannelTestUtility.testAddPackage(channel, pack);
        channel.addErrata(errata);
        ChannelFactory.save(channel);
        return channel;
    }

    // simulates a Channel in an Environment
    private Channel createChannelInEnvironment(ContentEnvironment env, Optional<String> label) throws Exception {
        Channel channel = createPopulatedChannel();
        String prefix = env.getContentProject().getLabel() + "-" + env.getLabel() + "-";
        channel.setLabel(prefix + label.orElse(channel.getLabel()));
        channel.setName(prefix + label.orElse(channel.getName()));
        return channel;
    }
}
