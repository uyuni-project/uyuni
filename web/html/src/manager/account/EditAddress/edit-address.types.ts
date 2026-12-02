/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export type Country = {
  label: string;
  value: string;
};

export type EditAddressModel = {
  phone: string;
  fax: string;
  address1: string;
  address2: string;
  city: string;
  state: string;
  zip: string;
  country: string;
};

export type EditAddressData = EditAddressModel & {
  countries: Country[];
};
