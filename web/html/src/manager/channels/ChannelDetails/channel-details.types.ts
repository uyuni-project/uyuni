/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export type ParentChannel = {
  id: number;
  name: string;
};

export type ChannelDetailsData = {
  cid: number;
  name: string;
  label: string;
  parentChannel: ParentChannel | null;
  checksumType: string | null;
  archName: string;
  summary: string;
  description: string | null;
  channelFamily: string;
  lastModified: string;
  repoLastBuild: string | null;
  autoSync: boolean;
  repoStatus: string;
  packageCount: number;
  systemsSubscribed: number;
  globallySubscribable: boolean;
  maintainerName: string | null;
  maintainerEmail: string | null;
  maintainerPhone: string | null;
  supportPolicy: string | null;
  gpgKeyUrl: string | null;
  gpgKeyId: string | null;
  gpgKeyFingerprint: string | null;
  gpgCheck: boolean;
  hasAccess: boolean;
};

/** The message flashed after the channel settings were updated */
export type ChannelUpdateMessage = {
  channelName: string;
  perUserRestriction: boolean;
};

export type ChannelDetailsModel = {
  global: "all" | "selected";
  gpgCheck: boolean;
};
