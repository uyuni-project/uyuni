/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import Addresses from "./addresses";
import { AddressData } from "./addresses.types";

export const renderer = (id: string, address: AddressData) => {
  SpaRenderer.renderNavigationReact(<Addresses address={address} />, document.getElementById(id));
};
