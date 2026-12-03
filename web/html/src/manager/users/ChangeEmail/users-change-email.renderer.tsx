/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import { ChangeEmailData } from "../../account/ChangeEmail/change-email.types";
import UsersChangeEmail from "./users-change-email";

export const renderer = (id: string, details: ChangeEmailData) => {
  SpaRenderer.renderNavigationReact(<UsersChangeEmail details={details} />, document.getElementById(id));
};
