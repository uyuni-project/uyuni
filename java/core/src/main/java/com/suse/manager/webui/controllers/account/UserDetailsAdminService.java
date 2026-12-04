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


package com.suse.manager.webui.controllers.account;

import com.redhat.rhn.GlobalInstanceHolder;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.common.util.validation.password.PasswordPolicyCheckFail;
import com.redhat.rhn.common.util.validation.password.PasswordValidationUtils;
import com.redhat.rhn.domain.access.AccessGroup;
import com.redhat.rhn.domain.access.AccessGroupFactory;
import com.redhat.rhn.domain.role.Role;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.ServerGroup;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.frontend.action.user.UserActionHelper;
import com.redhat.rhn.frontend.struts.Scrubber;
import com.redhat.rhn.manager.SatManager;
import com.redhat.rhn.manager.access.AccessGroupManager;
import com.redhat.rhn.manager.user.UserManager;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads and updates the details and roles of any user of the organization, like the former Struts
 * UserEditSetupAction and AdminUserEditAction
 */
public class UserDetailsAdminService {

    private static final AccessGroupManager ACCESS_GROUP_MANAGER = GlobalInstanceHolder.ACCESS_GROUP_MANAGER;

    /**
     * Get the details of a user
     * @param target the user
     * @return the details to show
     */
    public UserDetailsAdminJson getDetails(User target) {
        LocalizationService ls = LocalizationService.getInstance();
        boolean orgAdmin = target.hasPermanentRole(RoleFactory.ORG_ADMIN);
        String adminAccess = " - [ " + ls.getMessage("user.admin.access") + " ]";

        List<UserDetailsAdminJson.Role> adminRoles = target.getOrg().getRoles().stream()
                .filter(UserDetailsAdminService::isAdminRole)
                .map(role -> {
                    boolean impliedByOrgAdmin = UserFactory.IMPLIEDROLES.contains(role) && orgAdmin;
                    String name = ls.getMessage(role.getLabel()) + (impliedByOrgAdmin ? adminAccess : "");
                    return new UserDetailsAdminJson.Role(name, role.getLabel(),
                            target.hasPermanentRole(role), isRoleLocked(target, role.getLabel()));
                })
                .toList();

        List<UserDetailsAdminJson.Role> rbacRoles = ACCESS_GROUP_MANAGER.list(target.getOrg()).stream()
                .sorted(Comparator.comparing(AccessGroup::getDescription))
                .map(group -> {
                    boolean locked = isRoleLocked(target, group.getLabel());
                    String name = isDefaultGroup(group) ?
                            (ls.hasMessage(group.getLabel()) ? ls.getMessage(group.getLabel()) :
                                    group.getDescription()) : group.getLabel();
                    return new UserDetailsAdminJson.Role(name + (locked ? adminAccess : ""), group.getLabel(),
                            target.isMemberOf(group), locked);
                })
                .toList();

        Set<Role> temporaryRoles = target.getTemporaryRoles();
        return new UserDetailsAdminJson(target, userPrefixes(), adminRoles, rbacRoles,
                temporaryRoles.isEmpty() ? null : UserManager.roleNames(temporaryRoles));
    }

    /**
     * Validate the changes and store them if they are valid
     * @param loggedIn the user doing the changes
     * @param target the user to update
     * @param request the changes
     * @return the localized error messages, empty if the user was updated
     */
    public List<String> update(User loggedIn, User target, UserDetailsAdminRequest request) {
        List<String> errors = updateDetails(loggedIn, target, request);
        if (!errors.isEmpty()) {
            return errors;
        }

        try {
            updateRoles(loggedIn, target, request.getRoles());
        }
        catch (PermissionException e) {
            return List.of(LocalizationService.getInstance().getMessage("userdetails.jsp.error.lastorgadmin"));
        }

        UserManager.storeUser(target);
        return errors;
    }

    private static List<String> updateDetails(User loggedIn, User target, UserDetailsAdminRequest request) {
        LocalizationService ls = LocalizationService.getInstance();
        request.setPrefix((String) Scrubber.scrub(request.getPrefix()));
        request.setFirstNames((String) Scrubber.scrub(request.getFirstNames()));
        request.setLastName((String) Scrubber.scrub(request.getLastName()));
        request.setTitle((String) Scrubber.scrub(request.getTitle()));
        List<String> errors = new ArrayList<>(UserDetailsService.validateNames(request));

        String password = StringUtils.defaultString(request.getDesiredpassword());
        String confirm = StringUtils.defaultString(request.getDesiredpasswordConfirm());
        if (!password.equals(confirm)) {
            errors.add(ls.getMessage("error.password_mismatch"));
        }

        if (request.isReadonly() && !target.isReadOnly()) {
            if (target.hasRole(RoleFactory.ORG_ADMIN) && target.getOrg().numActiveOrgAdmins() < 2) {
                errors.add(ls.getMessage("error.readonly_org_admin", target.getOrg().getName()));
            }
            if (target.hasRole(RoleFactory.SAT_ADMIN) && SatManager.getActiveSatAdmins().size() < 2) {
                errors.add(ls.getMessage("error.readonly_sat_admin", target.getOrg().getName()));
            }
        }

        if (!password.isEmpty()) {
            PasswordValidationUtils.validatePasswordFromConfiguration(password).stream()
                    .map(PasswordPolicyCheckFail::getLocalizedErrorMessage)
                    .forEach(errors::add);
        }

        if (!errors.isEmpty()) {
            return errors;
        }

        if (!password.isEmpty()) {
            target.setPassword(password);
        }
        target.setFirstNames(request.getFirstNames());
        target.setLastName(request.getLastName());
        target.setTitle(request.getTitle());
        String prefix = StringUtils.defaultString(request.getPrefix());
        target.setPrefix(prefix.isEmpty() ? " " : prefix);
        if (loggedIn.hasRole(RoleFactory.ORG_ADMIN)) {
            target.setUsePamAuthentication(request.isUsePam());
        }
        target.setReadOnly(request.isReadonly());
        return errors;
    }

    private static void updateRoles(User loggedIn, User target, Set<String> selected) {
        updateAdminRoles(target, selected);
        updateRbacGroups(target, selected);

        // An org admin is automatically subscribed to every server group, so drop the explicit associations
        if (target.hasRole(RoleFactory.ORG_ADMIN) && !target.getAssociatedServerGroups().isEmpty()) {
            Set<User> admins = Set.of(target);
            for (ServerGroup group : new ArrayList<>(target.getAssociatedServerGroups())) {
                GlobalInstanceHolder.SERVER_GROUP_MANAGER.dissociateAdmins((ManagedServerGroup) group, admins,
                        loggedIn);
            }
            target.getAssociatedServerGroups().clear();
        }
    }

    private static void updateAdminRoles(User target, Set<String> selected) {
        Set<String> existing = target.getPermanentRoles().stream().map(Role::getLabel).collect(Collectors.toSet());
        List<String> toAdd = new ArrayList<>();
        List<String> toRemove = new ArrayList<>();
        for (Role role : target.getOrg().getRoles()) {
            String label = role.getLabel();
            if (!isAdminRole(role) || isRoleLocked(target, label)) {
                continue;
            }
            if (selected.contains(label) && !existing.contains(label)) {
                toAdd.add(label);
            }
            else if (!selected.contains(label) && existing.contains(label)) {
                toRemove.add(label);
            }
        }
        UserManager.addRemoveUserRoles(target, toAdd, toRemove);
    }

    private static void updateRbacGroups(User target, Set<String> selected) {
        Set<AccessGroup> userGroups = target.getAccessGroups();
        Set<String> currentLabels = userGroups.stream().map(AccessGroup::getLabel).collect(Collectors.toSet());

        userGroups.removeIf(group -> !isRoleLocked(target, group.getLabel()) && !selected.contains(group.getLabel()));
        for (AccessGroup group : ACCESS_GROUP_MANAGER.list(target.getOrg())) {
            if (selected.contains(group.getLabel()) && !currentLabels.contains(group.getLabel())) {
                userGroups.add(group);
            }
        }

        if (target.hasPermanentRole(RoleFactory.ORG_ADMIN)) {
            userGroups.addAll(AccessGroupFactory.getDefaultGroups());
        }
    }

    /**
     * A role is locked when the page cannot change it: the satellite admin role and the roles implied by
     * the org admin role
     */
    private static boolean isRoleLocked(User target, String label) {
        if (RoleFactory.SAT_ADMIN.getLabel().equals(label)) {
            return true;
        }
        return target.hasPermanentRole(RoleFactory.ORG_ADMIN) &&
                UserFactory.IMPLIEDROLES.stream().anyMatch(role -> role.getLabel().equals(label));
    }

    private static boolean isAdminRole(Role role) {
        return role.equals(RoleFactory.ORG_ADMIN) || role.equals(RoleFactory.SAT_ADMIN);
    }

    private static boolean isDefaultGroup(AccessGroup group) {
        return AccessGroupFactory.getDefaultGroups().stream()
                .anyMatch(defaultGroup -> defaultGroup.getLabel().equals(group.getLabel()));
    }

    private static List<UserDetailsJson.Prefix> userPrefixes() {
        return UserActionHelper.getPrefixes().stream()
                .map(prefix -> new UserDetailsJson.Prefix(prefix.getLabel(), prefix.getValue()))
                .toList();
    }
}
