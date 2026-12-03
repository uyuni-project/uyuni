/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import SpaRenderer from "core/spa/spa-renderer";

import ChannelDetails from "./channel-details";
import { ChannelDetailsData, ChannelUpdateMessage } from "./channel-details.types";

export const renderer = (id: string, channel: ChannelDetailsData, flashMessage: ChannelUpdateMessage | null) => {
  SpaRenderer.renderNavigationReact(
    <ChannelDetails channel={channel} flashMessage={flashMessage} />,
    document.getElementById(id)
  );
};
