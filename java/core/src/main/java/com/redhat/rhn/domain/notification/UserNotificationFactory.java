/*
 * Copyright (c) 2017--2025 SUSE LLC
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

package com.redhat.rhn.domain.notification;

import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.messaging.Mail;
import com.redhat.rhn.domain.access.AccessGroup;
import com.redhat.rhn.domain.notification.types.NotificationData;
import com.redhat.rhn.domain.notification.types.NotificationType;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.role.Role;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;

import com.suse.manager.utils.MailHelper;
import com.suse.manager.webui.websocket.Notification;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * NotificationMessageFactory
 */
public class UserNotificationFactory extends HibernateFactory {

    private static Logger log = LogManager.getLogger(UserNotificationFactory.class);
    private static UserNotificationFactory singleton = new UserNotificationFactory();
    private static Mail mailer;

    private UserNotificationFactory() {
        super();
        try {
            configureMailer();
        }
        catch (Exception e) {
            log.error("Unable to configure the mailer: {}", e.getMessage(), e);
        }
    }

    private static void configureMailer() {
        mailer = MailHelper.createMailFromConfig();
    }

    /**
     * For debugging set special mailer
     * @param mailerIn the mailer
     */
    public static void setMailer(Mail mailerIn) {
        mailer = mailerIn;
    }

    /**
     * Create new {@link UserNotification}.
     *
     * @param userIn the user of the notification
     * @param messageIn the message
     * @return new UserNotification
     */
    public static UserNotification create(User userIn, NotificationMessage messageIn) {
        return new UserNotification(userIn, messageIn);
    }

    /**
     * Check if the given user notification is currently disabled
     *
     * @param userNotificationIn userNotification
     * @return boolean if notification type is disabled
     */
    public static boolean isNotificationTypeDisabled(UserNotification userNotificationIn) {
        return isNotificationTypeDisabled(userNotificationIn.getMessage());
    }

    /**
     * Check if the given notification is currently disabled
     *
     * @param notificationIn the notification
     * @return boolean if notification type is disabled
     */
    public static boolean isNotificationTypeDisabled(NotificationMessage notificationIn) {
        List<String> disableNotificationsBy = ConfigDefaults.get().getNotificationsTypeDisabled();

        return disableNotificationsBy.contains(notificationIn.getType().getLabel());
    }

    /**
     * Store {@link UserNotification} to the database.
     *
     * @param userNotificationIn userNotification
     * @return the managed {@link UserNotification} instance
     */
    private static UserNotification store(UserNotification userNotificationIn) {
        return singleton.saveObject(userNotificationIn);
    }

    /**
     * Create new {@link NotificationMessage}.
     *
     * @param notification notification data
     * @return new notificationMessage
     */
    public static NotificationMessage createNotificationMessage(NotificationData notification) {
        return new NotificationMessage(notification);
    }

    /**
     * Stores a notification visible for the specified users.
     * Send email to users which have email notifications requested
     *
     * @param notificationMessageIn notification to store
     * @param users user that should see the notification
     */
    public static void storeForUsers(NotificationMessage notificationMessageIn, Set<User> users) {
        // save first the message to get the 'id' auto generated
        // because it is referenced by the UserNotification object
        NotificationMessage notificationMessage = singleton.saveObject(notificationMessageIn);
        // We want to disable out the notifications defined on parameter: java.notifications_type_disabled
        // They are still added to the SuseNotificationTable but not associated with any user
        if (!isNotificationTypeDisabled(notificationMessage)) {
            String[] receipients = users.stream()
                                        .filter(user -> !user.isDisabled())
                                        .map(user -> {
                                            UserNotificationFactory.store(
                                                new UserNotification(user, notificationMessage));
                                            return user;
                                        })
                                        .filter(user -> user.getEmailNotify() == 1)
                                        .map(User::getEmail)
                                        .toArray(String[]::new);
            if (receipients.length > 0 && mailer != null) {
                String subject = String.format("%s Notification from %s: %s",
                        MailHelper.PRODUCT_PREFIX,
                        ConfigDefaults.get().getHostname(),
                        notificationMessage.getType().getDescription());
                NotificationData data = notificationMessage.getNotificationData();
                String message = data.getSummary();
                if (!StringUtils.isBlank(data.getDetails())) {
                    message += "\n\n" + data.getDetails();
                }
                MailHelper.withMailer(mailer)
                        .sendEmail(receipients, subject, message.replaceAll("<[^>]*>", ""));
            }
        }
        // Update Notification WebSocket Sessions right now
        Notification.spreadUpdate(Notification.USER_NOTIFICATIONS);
    }

    /**
     * Stores a notification visible for all users.
     *
     * @param notificationMessageIn notification to store
     */
    public static void storeNotificationMessageFor(NotificationMessage notificationMessageIn) {
        storeNotificationMessageFor(notificationMessageIn, Set.of(), Optional.empty());
    }

    /**
     * Stores a notification visible for users that match both the given access groups and org.
     *
     * @param notificationMessageIn notification to store
     * @param groupsIn the access groups to determine which users should see the notification.
     */
    public static void storeNotificationMessageFor(NotificationMessage notificationMessageIn,
                                                   Set<AccessGroup> groupsIn) {
        storeNotificationMessageFor(notificationMessageIn, groupsIn, Optional.empty());
    }

        /**
         * Stores a notification visible for users that match both the given access groups and org.
         *
         * @param notificationMessageIn notification to store
         * @param groupsIn the access groups to determine which users should see the notification.
         * @param org org users need to be in to see the notification.
         */
    public static void storeNotificationMessageFor(NotificationMessage notificationMessageIn,
                                                   Set<AccessGroup> groupsIn, Optional<Org> org) {
        // only users in the current Org
        // do not create notifications for non active users
        // only users with one role in the roles
        Set<User> allUsers = UserFactory.getInstance().findAllUsers(org).stream()
                .filter(user -> !user.isDisabled()).collect(Collectors.toSet());

        if (groupsIn.isEmpty()) {
            storeForUsers(notificationMessageIn, allUsers);
        }
        else {
            Set<User> validUsers = new HashSet<>();
            for (User user : allUsers) {
                Set<AccessGroup> userGroups = user.getAccessGroups();
                for (AccessGroup group : userGroups) {
                    if (groupsIn.contains(group)) {
                        validUsers.add(user);
                        break;
                    }
                }
            }
            storeForUsers(notificationMessageIn, validUsers);
        }

        // Update Notification WebSocket Sessions right now
        Notification.spreadUpdate(Notification.USER_NOTIFICATIONS);
    }

    /**
     * Stores a notification visible for users that match both the given role and org.
     *
     * @param notificationMessageIn notification to store
     * @param roleIn the role to determine which users should see the notification.
     */
    public static void storeNotificationMessageFor(NotificationMessage notificationMessageIn, Role roleIn) {
        storeNotificationMessageFor(notificationMessageIn, roleIn, Optional.empty());
    }

    /**
     * Stores a notification visible for users that match both the given role and org.
     *
     * @param notificationMessageIn notification to store
     * @param roleIn the role to determine which users should see the notification.
     * @param org org users need to be in to see the notification.
     */
    public static void storeNotificationMessageFor(NotificationMessage notificationMessageIn, Role roleIn,
                                                   Optional<Org> org) {
        // only users in the current Org
        // do not create notifications for non active users
        // only users with one role in the roles
        Set<User> allUsers = UserFactory.getInstance().findAllUsers(org).stream()
                .filter(user -> !user.isDisabled()).collect(Collectors.toSet());

        Set<User> validUsers = new HashSet<>();
        for (User user : allUsers) {
            if (user.getRoles().contains(roleIn)) {
                validUsers.add(user);
            }
        }
        storeForUsers(notificationMessageIn, validUsers);

        // Update Notification WebSocket Sessions right now
        Notification.spreadUpdate(Notification.USER_NOTIFICATIONS);
    }

    /**
     * Update {@link UserNotification} in the database, set it as read.
     *
     * @param userNotificationIn the userNotification
     * @param isReadIn           flag status to set if the message is read or not
     * @return the managed {@link UserNotification} instance
     */
    public static UserNotification updateStatus(UserNotification userNotificationIn, boolean isReadIn) {
        userNotificationIn.setRead(isReadIn);
        return singleton.saveObject(userNotificationIn);
    }

    /**
     * Lookup for all {@link UserNotification}.
     *
     * @param userIn the user
     * @return List of read and unread UserNotifications
     */
    public static List<UserNotification> listAllByUser(User userIn) {
        return getSession()
                .createQuery("FROM UserNotification n WHERE n.userId = :userId", UserNotification.class)
                .setParameter("userId", userIn.getId())
                .getResultList();
    }

    /**
     * Fetch the most recent {@link NotificationMessage} of a given type.
     *
     * @param messageType the type of the notification message
     * @return the latest NotificationMessage of the specified type, or null if none found
     */
    public static NotificationMessage getLastNotificationMessageByType(NotificationType messageType) {
        return getSession()
                .createQuery("FROM NotificationMessage m WHERE m.type = :type ORDER BY m.created DESC",
                        NotificationMessage.class)
                .setParameter("type", messageType)
                .setMaxResults(1)
                .getResultList()
                .stream()
                .findFirst()
                .orElse(null);
    }

    /**
     * Lookup for unread {@link UserNotification}.
     *
     * @param userIn the user
     * @return List of unread UserNotification only
     */
    public static List<UserNotification> listUnreadByUser(User userIn) {
        return getSession()
                .createQuery("FROM UserNotification n WHERE n.userId = :userId AND n.read = :read",
                        UserNotification.class)
                .setParameter("userId", userIn.getId())
                .setParameter("read", false)
                .getResultList();
    }

    /**
     * Get the count of unread messages
     *
     * @param userIn the user
     * @return the unread messages size count
     */
    public static long unreadUserNotificationsSize(User userIn) {
        return unreadUserNotificationsSize(userIn.getId());
    }

    /**
     * Get the count of unread messages
     *
     * @param userIdIn the user id
     * @return the unread messages size count
     */
    public static long unreadUserNotificationsSize(long userIdIn) {
        return getSession()
                .createQuery("SELECT COUNT(n) FROM UserNotification n WHERE n.userId = :userId AND n.read = :read",
                        Long.class)
                .setParameter("userId", userIdIn)
                .setParameter("read", false)
                .getSingleResult();
    }

    /**
     * Lookup for a single {@link UserNotification} by its message id
     *
     * @param messageIdIn the id of the message
     * @param userIn the user
     * @return the Optional wrapper for the UserNotification
     */
    public static Optional<UserNotification> lookupByUserAndMessageId(Long messageIdIn, User userIn) {
        return getSession()
                .createQuery("FROM UserNotification n WHERE n.userId = :userId AND n.messageId = :messageId",
                        UserNotification.class)
                .setParameter("userId", userIn.getId())
                .setParameter("messageId", messageIdIn)
                .uniqueResultOptional();
    }

    /**
     * Lookup for a single {@link UserNotification} by its id
     *
     * @param notificationIdIn the id of the user notification
     * @param userIn the user
     * @return the Optional wrapper for the UserNotification
     */
    public static Optional<UserNotification> lookupByUserAndId(Long notificationIdIn, User userIn) {
        return getSession().createQuery("FROM UserNotification WHERE userId = :userid AND id = :id",
                UserNotification.class)
                .setParameter("userid", userIn.getId())
                .setParameter("id", notificationIdIn)
                .uniqueResultOptional();
    }

    /**
     * List all notification messages from the database.
     *
     * @return list of all notifications from the database
     */
    public static List<NotificationMessage> listAllNotificationMessages() {
        return getSession()
                .createQuery("FROM NotificationMessage", NotificationMessage.class)
                .getResultList();
    }

    /**
     * Delete all notification messages that were created before a given date.
     *
     * @param before all notifications created before this date will be deleted
     * @return int number of deleted notification messages
     */
    public static int deleteNotificationMessagesBefore(Date before) {
        return getSession()
                .createMutationQuery("DELETE FROM NotificationMessage m WHERE m.created < :before")
                .setParameter("before", before)
                .executeUpdate();
    }

    /**
     * Deletes multiple notifications
     *
     * @param notifications the notifications to delete
     * @return int number of deleted notifications
     */
    public static int delete(Collection<UserNotification> notifications) {
        return delete(notifications, UserNotification.class);
    }

    @Override
    protected Logger getLogger() {
        return log;
    }
}
