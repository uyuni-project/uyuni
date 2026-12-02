/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import EditAddress from "./edit-address";
import { EditAddressData } from "./edit-address.types";

export const renderer = (id: string, address: EditAddressData) => {
  SpaRenderer.renderNavigationReact(<EditAddress address={address} />, document.getElementById(id));
};
