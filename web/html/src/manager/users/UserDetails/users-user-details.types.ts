/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Prefix } from "../../account/UserDetails/user-details.types";

export type Role = {
  name: string;
  value: string;
  selected: boolean;
  disabled: boolean;
};

export type UsersUserDetailsData = {
  uid: number;
  login: string;
  prefix: string;
  firstNames: string;
  lastName: string;
  title: string | null;
  email: string | null;
  usePam: boolean;
  readonly: boolean;
  created: string;
  lastLoggedIn: string | null;
  prefixes: Prefix[];
  adminRoles: Role[];
  rbacRoles: Role[];
  temporaryRoles: string | null;
};

export type UpdateResult = {
  details: UsersUserDetailsData;
  redirectUrl: string | null;
};

export type UsersUserDetailsModel = {
  prefix: string;
  firstNames: string;
  lastName: string;
  title: string;
  usePam: boolean;
  readonly: boolean;
  desiredpassword: string;
  desiredpasswordConfirm: string;
  roles: string[];
};
