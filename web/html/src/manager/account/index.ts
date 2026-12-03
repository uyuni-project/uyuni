/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export default {
  "account/addresses": () => import("./Addresses/addresses.renderer"),
  "account/change-email": () => import("./ChangeEmail/change-email.renderer"),
  "account/edit-address": () => import("./EditAddress/edit-address.renderer"),
  "account/user-details": () => import("./UserDetails/user-details.renderer"),
};
