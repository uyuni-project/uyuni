/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import Addresses from "./addresses";
import { AddressData } from "./addresses.types";

export const renderer = (id: string, address: AddressData, flashMessage: string | null) => {
  SpaRenderer.renderNavigationReact(
    <Addresses address={address} flashMessage={flashMessage} />,
    document.getElementById(id)
  );
};
