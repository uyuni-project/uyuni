/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import ActionChainTemplates from "./action-chain-templates";

export const renderer = (id: string) => {
  SpaRenderer.renderNavigationReact(<ActionChainTemplates />, document.getElementById(id));
};
