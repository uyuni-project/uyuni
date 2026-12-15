/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { BaseChannelType, ChannelTreeType, ChannelType, ChildChannelType } from "core/channels/type/channels.type";

import { ChannelProcessor } from "./channel-processor";

const base = (id: number, name: string, custom = false, isCloned = false): BaseChannelType => ({
  id,
  name,
  label: name.toLowerCase().replace(/ /g, "-"),
  archLabel: "channel-x86_64",
  custom,
  isCloned,
  recommended: false,
  subscribable: true,
  standardizedName: name.toLowerCase(),
  recommendedChildrenIds: [],
});

const child = (id: number, parentId: number, name: string): ChildChannelType => ({
  id,
  parentId,
  name,
  label: name.toLowerCase().replace(/ /g, "-"),
  archLabel: "channel-x86_64",
  custom: false,
  isCloned: false,
  recommended: false,
  subscribable: true,
  standardizedName: name.toLowerCase(),
});

const sles = base(10, "SLES 15 SP6 Pool");
const slesUpdates = child(11, 10, "SLES 15 SP6 Updates");
const slesPython = child(12, 10, "Python 3 Module 15 SP6");
const leap = base(20, "openSUSE Leap 15.6", true);
const leapUpdates = child(21, 20, "openSUSE Leap 15.6 Updates");
const leapClone = base(30, "Dev openSUSE Leap 15.6", true, true);
const alma = base(5, "AlmaLinux 9");

const tree = (): ChannelTreeType[] => [
  { base: sles, children: [slesUpdates, slesPython] },
  { base: leap, children: [leapUpdates] },
  { base: leapClone, children: [] },
  { base: alma, children: [] },
];

const allChannels: ChannelType[] = [sles, slesUpdates, slesPython, leap, leapUpdates, leapClone, alma];
const channelsMap = new Map(allChannels.map((channel): [number, ChannelType] => [channel.id, channel]));

const baseIds = (channels?: ChannelTreeType[]) => channels?.map((channel) => channel.base.id);

const processorWith = async (selectedBaseChannelId = sles.id) => {
  const processor = new ChannelProcessor();
  const requiresMap = new Map<number, Set<ChannelType> | undefined>([[slesPython.id, new Set([sles, slesUpdates])]]);
  const requiredByMap = new Map<number, Set<ChannelType> | undefined>([[sles.id, new Set([slesPython])]]);
  const channels = await processor.setChannels(tree(), channelsMap, requiresMap, requiredByMap, selectedBaseChannelId);
  return { processor, channels };
};

describe("ChannelProcessor", () => {
  test("waits for a selected base channel before producing a view", async () => {
    const processor = new ChannelProcessor();

    const channels = await processor.setChannels(tree(), channelsMap, new Map(), new Map(), undefined);

    expect(channels).toBeUndefined();
    expect(processor.getSelectedBaseChannelId()).toBeUndefined();

    const selected = await processor.setSelectedBaseChannelId(leap.id);
    expect(baseIds(selected)).toEqual([leap.id, alma.id, sles.id, leapClone.id]);
  });

  test("sorts the selected base channel first and the others by id", async () => {
    const { processor, channels } = await processorWith(leapClone.id);

    expect(baseIds(channels)).toEqual([leapClone.id, alma.id, sles.id, leap.id]);
    expect(processor.getSelectedBaseChannelId()).toBe(leapClone.id);
  });

  test("sorts again when another base channel is selected", async () => {
    const { processor } = await processorWith(sles.id);

    expect(baseIds(await processor.setSelectedBaseChannelId(alma.id))).toEqual([
      alma.id,
      sles.id,
      leap.id,
      leapClone.id,
    ]);
  });

  test("does not change the channel list it was given", async () => {
    const processor = new ChannelProcessor();
    const channels = tree();

    await processor.setChannels(channels, channelsMap, new Map(), new Map(), leap.id);
    await processor.setSearch("updates");

    expect(baseIds(channels)).toEqual([sles.id, leap.id, leapClone.id, alma.id]);
    expect(channels[0].children).toEqual([slesUpdates, slesPython]);
  });

  const filterCases: [string[], number[]][] = [
    [["vendors"], [sles.id, alma.id]],
    [["custom"], [leap.id]],
    [["clones"], [leapClone.id]],
    [
      ["vendors", "clones"],
      [sles.id, alma.id, leapClone.id],
    ],
    [[], [sles.id, alma.id, leap.id, leapClone.id]],
  ];

  test.each(filterCases)("filters base channels with %j", async (filters, expected) => {
    const { processor } = await processorWith();

    const channels = await processor.setActiveFilters(filters);

    expect(baseIds(channels)?.sort()).toEqual(expected.sort());
  });

  test("search keeps a base channel and only the children matching the search", async () => {
    const { processor } = await processorWith();

    const channels = await processor.setSearch("Updates");

    expect(baseIds(channels)).toEqual([sles.id, leap.id]);
    expect(channels?.[0].children).toEqual([slesUpdates]);
    expect(channels?.[1].children).toEqual([leapUpdates]);
  });

  test("search on a base channel name drops its children that do not match", async () => {
    const { processor } = await processorWith();

    const channels = await processor.setSearch("pool");

    expect(baseIds(channels)).toEqual([sles.id]);
    expect(channels?.[0].children).toEqual([]);
  });

  test("search and filters are combined", async () => {
    const { processor } = await processorWith();
    await processor.setActiveFilters(["custom", "clones"]);

    const channels = await processor.setSearch("leap");

    expect(baseIds(channels)).toEqual([leap.id, leapClone.id]);
  });

  test("clearing the search shows every channel again", async () => {
    const { processor } = await processorWith();
    await processor.setSearch("no channel has this name");

    const channels = await processor.setSearch("");

    expect(baseIds(channels)).toEqual([sles.id, alma.id, leap.id, leapClone.id]);
    expect(channels?.[0].children).toEqual([slesUpdates, slesPython]);
  });

  test("finds channels and labels by id", async () => {
    const { processor } = await processorWith();

    expect(processor.getChannelById(leapUpdates.id)).toBe(leapUpdates);
    expect(processor.getChannelLabelsByIds([sles.id, leapUpdates.id])).toEqual([
      "sles-15-sp6-pool",
      "opensuse-leap-15.6-updates",
    ]);
  });

  test("throws for unknown channel ids", async () => {
    const { processor } = await processorWith();

    expect(() => processor.getChannelById(999)).toThrow(TypeError);
    expect(() => processor.getChannelLabelsByIds([sles.id, 999])).toThrow("Could not find channel");
  });

  test("returns the dependencies of a channel", async () => {
    const { processor } = await processorWith();

    expect(processor.getRequires(slesPython.id)).toEqual(new Set([sles, slesUpdates]));
    expect(processor.getRequiredBy(sles.id)).toEqual(new Set([slesPython]));
    expect(processor.getDependencyData(slesPython.id)).toEqual({
      requiresNames: ["SLES 15 SP6 Pool", "SLES 15 SP6 Updates"],
      requiredByNames: [],
    });
    expect(processor.getDependencyData(sles.id)).toEqual({
      requiresNames: [],
      requiredByNames: ["Python 3 Module 15 SP6"],
    });
  });

  test("returns empty dependency data for channels without dependencies", async () => {
    const { processor } = await processorWith();

    expect(processor.getRequires(alma.id)).toBeUndefined();
    expect(processor.getDependencyData(alma.id)).toEqual({ requiresNames: [], requiredByNames: [] });
  });
});
