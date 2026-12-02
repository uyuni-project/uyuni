/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export type Prefix = {
  label: string;
  value: string;
};

export type UserDetailsData = {
  login: string;
  prefix: string;
  firstNames: string;
  lastName: string;
  title: string | null;
  email: string | null;
  usePam: boolean;
  showPam: boolean;
  created: string;
  lastLoggedIn: string | null;
  prefixes: Prefix[];
};

export type UserDetailsModel = {
  prefix: string;
  firstNames: string;
  lastName: string;
  title: string;
  usePam: boolean;
  desiredpassword: string;
  desiredpasswordConfirm: string;
};
