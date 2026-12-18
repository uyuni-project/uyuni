/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { ChildChannelType } from "core/channels/type/channels.type";

import Network from "utils/network";
import { render, screen } from "utils/test-utils";

import { baseChannelTrees, mandatoryMap, migrationTargetProduct, reversedMandatoryMap } from "./story-fixtures";
import { MigrationScheduleRequest } from "./types";
import { MigrationUtils } from "./utils";

const [sles, clone] = baseChannelTrees;
const [basesystem, serverApplications, containers] = sles.children;

const migrationRequest = (actionChain: string | null = null): MigrationScheduleRequest => ({
  serverIds: [1000010001, 1000010002],
  targetProduct: migrationTargetProduct,
  targetChannelTree: { base: sles.base, children: [basesystem, serverApplications] },
  dryRun: false,
  allowVendorChange: true,
  earliest: null,
  actionChain,
});

describe("MigrationUtils.processChannelData", () => {
  afterEach(() => jest.restoreAllMocks());

  test("indexes every base and child channel by id", () => {
    const { channelsMap, baseChannels } = MigrationUtils.processChannelData(baseChannelTrees, [], []);

    expect(Array.from(channelsMap.keys())).toEqual([1000, 1010, 1020, 1030, 2000, 2010]);
    expect(channelsMap.get(1030)).toBe(containers);
    expect(channelsMap.get(2000)).toBe(clone.base);
    expect(baseChannels).toEqual([sles.base, clone.base]);
  });

  test("returns new trees with the same channels", () => {
    const { channelTrees } = MigrationUtils.processChannelData(baseChannelTrees, [], []);

    expect(channelTrees).toEqual(baseChannelTrees);
    expect(channelTrees[0]).not.toBe(baseChannelTrees[0]);
    expect(channelTrees[0].children).not.toBe(sles.children);
    expect(channelTrees[0].children[0]).toBe(basesystem);
  });

  test("maps the requirements to channel sets", () => {
    const { requiresMap, requiredByMap } = MigrationUtils.processChannelData(
      baseChannelTrees,
      mandatoryMap,
      reversedMandatoryMap
    );

    expect(requiresMap.get(1000)).toEqual(new Set([basesystem, serverApplications]));
    expect(requiresMap.get(1030)).toEqual(new Set([serverApplications]));
    expect(requiresMap.get(2000)).toEqual(new Set([clone.children[0]]));
    expect(requiredByMap.get(1020)).toEqual(new Set([sles.base, containers]));
    expect(requiresMap.has(1010)).toBe(false);
  });

  test("ignores required channels that are not part of the trees", () => {
    const warn = jest.spyOn(Loggerhead, "warn").mockImplementation(() => {});

    const { requiresMap } = MigrationUtils.processChannelData(baseChannelTrees, [[1000, [1010, 9999]]], []);

    expect(requiresMap.get(1000)).toEqual(new Set([basesystem]));
    expect(warn).toHaveBeenCalledWith("Cannot find channel with id 9999. Ignoring.");
  });

  test("handles empty data", () => {
    const result = MigrationUtils.processChannelData([], [], []);

    expect(result.channelTrees).toEqual([]);
    expect(result.baseChannels).toEqual([]);
    expect(result.channelsMap.size).toBe(0);
    expect(result.requiresMap.size).toBe(0);
    expect(result.requiredByMap.size).toBe(0);
  });
});

describe("MigrationUtils.getAsChannelTree", () => {
  test("builds a tree keeping the order of the children", () => {
    const children = new Set<ChildChannelType>([containers, basesystem]);

    expect(MigrationUtils.getAsChannelTree(sles.base, children)).toEqual({
      base: sles.base,
      children: [containers, basesystem],
    });
  });

  test("builds a tree without children", () => {
    expect(MigrationUtils.getAsChannelTree(clone.base, new Set())).toEqual({ base: clone.base, children: [] });
  });
});

describe("MigrationUtils.performMigration", () => {
  afterEach(() => jest.restoreAllMocks());

  test("schedules the migration and links to the action", async () => {
    const post = jest.spyOn(Network, "post").mockResolvedValue({ success: true, data: 42 } as any);
    const request = migrationRequest();

    const messages = await MigrationUtils.performMigration(request);

    expect(post).toHaveBeenCalledWith("/rhn/manager/api/systems/migration/schedule", request);
    expect(messages).toHaveLength(1);
    expect(messages[0].severity).toBe("info");

    render(<>{messages[0].text}</>);
    expect(screen.getByText(/The action has been/)).toBeDefined();
    expect(screen.getByRole("link", { name: "scheduled" }).getAttribute("href")).toBe(
      "/rhn/schedule/ActionDetails.do?aid=42"
    );
  });

  test("adds the migration to an action chain and links to it", async () => {
    jest.spyOn(Network, "post").mockResolvedValue({ success: true, data: 7 } as any);

    const messages = await MigrationUtils.performMigration(migrationRequest("Weekend maintenance"));

    render(<>{messages[0].text}</>);
    expect(screen.getByText(/Action has been successfully added to the action chain/)).toBeDefined();
    expect(screen.getByRole("link", { name: '"Weekend maintenance"' }).getAttribute("href")).toBe(
      "/rhn/schedule/ActionChain.do?id=7"
    );
  });

  test("passes request failures to the caller", async () => {
    const failure = { status: 500 };
    jest.spyOn(Network, "post").mockRejectedValue(failure);

    await expect(MigrationUtils.performMigration(migrationRequest())).rejects.toBe(failure);
  });
});
