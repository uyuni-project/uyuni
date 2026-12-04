/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import UsersUserDetails from "./users-user-details";
import { UsersUserDetailsData } from "./users-user-details.types";

export const renderer = (id: string, details: UsersUserDetailsData, flashMessage: string | null) => {
  SpaRenderer.renderNavigationReact(
    <UsersUserDetails details={details} flashMessage={flashMessage} />,
    document.getElementById(id)
  );
};
