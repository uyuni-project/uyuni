/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import UserDetails from "./user-details";
import { UserDetailsData } from "./user-details.types";

export const renderer = (id: string, details: UserDetailsData) => {
  SpaRenderer.renderNavigationReact(<UserDetails details={details} />, document.getElementById(id));
};
