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

package com.redhat.rhn.testing;

import com.redhat.rhn.common.hibernate.HibernateCommitListener;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.org.OrgFactory;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.UserForTest.UserRole;
import com.redhat.rhn.testing.building.OrgBuilder;
import com.redhat.rhn.testing.building.UserBuilder;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Injects persisted users into fields and parameters annotated with {@link UserForTest}, including inherited fields.
 * <p>
 * Fixtures are stored in the current {@link ExtensionContext.Store}. Organization names identify shared
 * organizations, and organization/user name pairs identify shared users. Conflicting role requests for the same
 * user are rejected.
 * <p>
 * Before each test, a listener is registered to track commits. After each test, the listener is removed and the
 * current transaction is rolled back and session closed. If a commit was observed, the extension deletes the
 * registered organizations that still exist and all access tokens, then commits and closes the cleanup session.
 * Discarding the store alone does not delete persisted fixtures.
 */
public class UserForTestCaseExtension extends TestCaseExtension
    implements BeforeEachCallback, AfterEachCallback, ParameterResolver {

    /** Isolates this extension's per-test fixture registry from other extensions' stored values. */
    private static final Namespace FIXTURES_NAMESPACE = Namespace.create(UserForTestCaseExtension.class);

    @Override
    public void beforeEach(ExtensionContext extensionContext) throws Exception {
        var testFixtures = extensionContext.getStore(FIXTURES_NAMESPACE).getOrComputeIfAbsent(TestFixtures.class);
        testFixtures.registerCommitListener();

        injectAnnotatedFields(extensionContext, UserForTest.class, User.class, true, true);
    }

    @Override
    public void afterEach(ExtensionContext extensionContext) throws Exception {
        var testFixtures = extensionContext.getStore(FIXTURES_NAMESPACE).getOrComputeIfAbsent(TestFixtures.class);
        testFixtures.cleanupDatabase();
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext)
        throws ParameterResolutionException {
        Parameter parameter = parameterContext.getParameter();
        return User.class.equals(parameter.getType()) && parameter.isAnnotationPresent(UserForTest.class);
    }

    @Override
    public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext)
        throws ParameterResolutionException {
        // Reject parameters when they are not in correct scope
        var executable = parameterContext.getDeclaringExecutable();
        if (executable.isAnnotationPresent(BeforeAll.class) || executable.isAnnotationPresent(AfterAll.class) ||
                executable instanceof Constructor<?>) {
            throw new ParameterResolutionException(
                "Entities parameters are only supported in test methods, @BeforeEach, and @AfterEach"
            );
        }

        var annotation = parameterContext.getParameter().getAnnotation(UserForTest.class);
        var testFixtures = extensionContext.getStore(FIXTURES_NAMESPACE).getOrComputeIfAbsent(TestFixtures.class);

        return testFixtures.getOrCreateUser(extensionContext, annotation);
    }

    @Override
    protected Object resolveFieldValue(ExtensionContext extensionContext, Annotation annotation, Field targetField) {
        if (annotation instanceof UserForTest userForTest) {
            var testFixtures = extensionContext.getStore(FIXTURES_NAMESPACE).getOrComputeIfAbsent(TestFixtures.class);
            return testFixtures.getOrCreateUser(extensionContext, userForTest);
        }

        throw new IllegalArgumentException("Unsupported annotation " + annotation.getClass().getName());
    }

    /** Holds fixture organizations and users and tracks commits for database cleanup. */
    private static class TestFixtures {
        private final Map<OrgKey, Org> orgsMap;

        private final Map<UserKey, User> usersMap;

        private final HibernateCommitListener commitListener = () -> committed = true;

        private boolean committed;

        private TestFixtures() {
            orgsMap = new HashMap<>();
            usersMap = new HashMap<>();
            committed = false;
        }

        /**
         * Reuses a user matching the annotation's organization and user name, or creates it and its organization.
         *
         * @param extensionContext the test context used to label newly created organizations
         * @param annotation the requested fixture names and role
         * @return the persisted user with the requested role
         * @throws IllegalStateException if the matching user has a different fixture role
         */
        public User getOrCreateUser(ExtensionContext extensionContext, UserForTest annotation) {
            String orgName = annotation.orgName();
            String userName = annotation.userName();
            UserRole role = annotation.role();

            Org org = orgsMap.computeIfAbsent(new OrgKey(orgName), k -> createOrg(extensionContext, orgName));
            User user = usersMap.computeIfAbsent(new UserKey(orgName, userName), k -> createUser(userName, role, org));
            if (getUserRole(user) != role) {
                throw new IllegalStateException("The user " + userName + " does not have the requested role " + role);
            }

            return user;
        }

        /** Registers the listener that records commits for this fixture registry. */
        public void registerCommitListener() {
            HibernateFactory.addCommitListener(commitListener);
        }

        /**
         * Removes the listener, rolls back the current transaction, and closes the session.
         * If a commit was observed, deletes registered organizations that still exist and all access tokens,
         * then commits and closes the cleanup session.
         */
        public void cleanupDatabase() {
            HibernateFactory.removeCommitListener(commitListener);

            TestUtils.rollbackAndCloseSession();

            if (committed) {
                // Remove all the organizations
                orgsMap.values().stream()
                    // Lookup the organization again to filter out those that were not committed
                    .flatMap(org -> Optional.ofNullable(OrgFactory.lookupById(org.getId())).stream())
                    .forEach(org -> OrgFactory.deleteOrg(org));

                // Delete all potential remaining data
                TestUtils.deleteAllAccessTokens();

                TestUtils.commitAndCloseSession();
            }
            committed = false;
        }

        private static User createUser(String userName, UserRole role, Org org) {
            UserBuilder userBuilder = new UserBuilder()
                    .withUserName(userName)
                    .withOrganization(org);

            switch (role) {
                case REGULAR:
                    userBuilder.asRegular();
                    break;
                case ORG_ADMIN:
                    userBuilder.asOrgAdmin();
                    break;
                case SAT_ADMIN:
                    userBuilder.asSatAdmin();
                    break;
                default:
                    throw new IllegalArgumentException("Unexpected UserRole " + role);
            }

            return userBuilder.build();
        }

        private static Org createOrg(ExtensionContext extensionContext, String orgName) {
            // Build a suffix Test.method to track the test which created the organization
            String suffix = Stream.concat(
                                extensionContext.getTestClass().map(Class::getSimpleName).stream(),
                                extensionContext.getTestMethod().map(Method::getName).stream()
                            ).collect(Collectors.joining("-"));

            return new OrgBuilder().withName(orgName).withSuffix(suffix).build();
        }

        private static UserRole getUserRole(User user) {
            if (user.hasPermanentRole(RoleFactory.ORG_ADMIN)) {
                return UserRole.ORG_ADMIN;
            }

            if (user.hasPermanentRole(RoleFactory.SAT_ADMIN)) {
                return UserRole.SAT_ADMIN;
            }

            return UserRole.REGULAR;
        }

        private record OrgKey(String orgName) { }

        private record UserKey(String orgName, String userName) { }
    }
}
