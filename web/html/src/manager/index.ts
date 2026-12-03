/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

/*
How to add a new route:
All the routes exported on the files '<*folder_name*>/index.ts' will be automatically registered.
Check the file content-management/index.js for an example
*/
import "./polyfills";
import "core/spa/spa-engine";
import "core/log";
import "core/debugUtils";
import "./legacy";

import SpaRenderer from "core/spa/spa-renderer";

import { initializeTooltips } from "../components/tooltips";
import Account from "./account";
import Admin from "./admin";
import Appstreams from "./appstreams";
import Audit from "./audit";
import Channels from "./channels";
import ContentManagement from "./content-management";
import Errors from "./errors";
import Groups from "./groups";
import Header from "./header";
import Images from "./images";
import Login from "./login";
import MaintenanceWindows from "./maintenance";
import Minion from "./minion";
import Notifications from "./notifications";
import Organizations from "./organizations";
import Packages from "./packages";
import Proxy from "./proxy";
import RecurringActions from "./recurring";
import Salt from "./salt";
import ScheduleOptions from "./schedule-options";
import Shared from "./shared";
import Highstate from "./state";
import Systems from "./systems";
import ActivationKeys from "./systems/activation-key";
import Users from "./users";

const pages = {
  ...Account,
  ...ActivationKeys,
  ...Admin,
  ...Appstreams,
  ...Audit,
  ...Channels,
  ...ContentManagement,
  ...Errors,
  ...Groups,
  ...Header,
  ...Highstate,
  ...Images,
  ...Login,
  ...MaintenanceWindows,
  ...Minion,
  ...Notifications,
  ...Organizations,
  ...Packages,
  ...Proxy,
  ...RecurringActions,
  ...Salt,
  ...ScheduleOptions,
  ...Shared,
  ...Systems,
  ...Users,
};

window.spaImportReactPage = function spaImportReactPage(pageName) {
  SpaRenderer.addReactApp(pageName);

  if (!pages[pageName]) {
    throw new RangeError(
      `Found no page with name "${pageName}", did you add the renderer to \`pages\` in \`web/html/src/manager/index.ts\`?`
    );
  }
  initializeTooltips();

  return pages[pageName]();
};
