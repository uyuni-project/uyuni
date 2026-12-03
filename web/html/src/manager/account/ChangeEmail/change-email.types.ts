/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export type ChangeEmailData = {
  uid: number;
  email: string;
  // From the USER_EMAIL_LENGTH_MAX configuration
  maxEmailLength: number;
};
