/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export default {
  "users/change-email": () => import("./ChangeEmail/users-change-email.renderer"),
  "users/user-details": () => import("./UserDetails/users-user-details.renderer"),
};
