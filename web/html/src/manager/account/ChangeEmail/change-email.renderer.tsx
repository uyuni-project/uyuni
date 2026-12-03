/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import ChangeEmail from "./change-email";
import { ChangeEmailData } from "./change-email.types";

export const renderer = (id: string, details: ChangeEmailData) => {
  SpaRenderer.renderNavigationReact(<ChangeEmail details={details} />, document.getElementById(id));
};
