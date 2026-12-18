/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Channel } from "./types";
import { ChannelFilter, ChannelSorter, ParentMandatoryChildrenSelectionProvider } from "./utils";

const channel = (id: number, label: string, name: string, architecture = "x86_64", parentId: number | null = null) =>
  ({
    id,
    label,
    name,
    architecture,
    parentId,
    children: [],
    clones: [],
    hubOrg: null,
    peripheralOrg: null,
    strictOrg: false,
    synced: false,
  }) as Channel;

const withChildren = (parent: Channel, ...children: Channel[]): Channel => {
  parent.children = children;
  return parent;
};

const pool = channel(1, "sles15-sp6-pool-x86_64", "SLES15-SP6-Pool for x86_64");
const updates = channel(2, "sles15-sp6-updates-x86_64", "SLES15-SP6-Updates for x86_64", "x86_64", 1);
const python = channel(3, "sle-module-python3-x86_64", "SLE-Module-Python3 for x86_64", "x86_64", 1);
const extras = channel(4, "sle-module-extras-x86_64", "SLE-Module-Extras for x86_64", "x86_64", 1);
withChildren(pool, updates, python, extras);

const leap = channel(10, "opensuse-leap-15.6-aarch64", "openSUSE Leap 15.6 (aarch64)", "aarch64");

describe("ChannelFilter.byChannelName", () => {
  test("accepts every channel without a criteria", () => {
    expect(ChannelFilter.byChannelName(leap, undefined)).toBe(true);
    expect(ChannelFilter.byChannelName(leap, "")).toBe(true);
  });

  test("matches the channel name ignoring case", () => {
    expect(ChannelFilter.byChannelName(leap, "LEAP 15.6")).toBe(true);
    expect(ChannelFilter.byChannelName(leap, "tumbleweed")).toBe(false);
  });

  test("matches a base channel through its children", () => {
    expect(ChannelFilter.byChannelName(pool, "python3")).toBe(true);
    expect(ChannelFilter.byChannelName(pool, "extras")).toBe(true);
  });

  test("does not match a child through its siblings", () => {
    expect(ChannelFilter.byChannelName(updates, "python3")).toBe(false);
  });

  test("does not match on the label", () => {
    expect(ChannelFilter.byChannelName(pool, "sles15-sp6-pool-x86_64")).toBe(false);
  });
});

describe("ChannelFilter.byArchitecture", () => {
  test("accepts every channel without a selected architecture", () => {
    expect(ChannelFilter.byArchitecture(leap, [])).toBe(true);
  });

  test("accepts only channels of the selected architectures", () => {
    expect(ChannelFilter.byArchitecture(leap, ["aarch64"])).toBe(true);
    expect(ChannelFilter.byArchitecture(leap, ["x86_64", "s390x"])).toBe(false);
    expect(ChannelFilter.byArchitecture(pool, ["x86_64", "s390x"])).toBe(true);
  });
});

describe("ChannelSorter.byChannelLabel", () => {
  test("sorts channels by label", () => {
    const sorted = [updates, leap, pool, extras, python].sort(ChannelSorter.byChannelLabel);

    expect(sorted.map((c) => c.label)).toEqual([
      "opensuse-leap-15.6-aarch64",
      "sle-module-extras-x86_64",
      "sle-module-python3-x86_64",
      "sles15-sp6-pool-x86_64",
      "sles15-sp6-updates-x86_64",
    ]);
  });

  test("returns zero for the same label", () => {
    expect(ChannelSorter.byChannelLabel(pool, { ...pool, id: 99 })).toBe(0);
  });
});

describe("ParentMandatoryChildrenSelectionProvider", () => {
  const parentMap = new Map<number, Channel>([[pool.id, pool]]);
  // Python3 requires the pool and the updates; the updates require the pool
  const requiresMap = new Map<number, number[]>([
    [python.id, [pool.id, updates.id]],
    [updates.id, [pool.id]],
  ]);
  const requiredByMap = new Map<number, number[]>([
    [pool.id, [updates.id, python.id]],
    [updates.id, [python.id]],
  ]);

  const provider = new ParentMandatoryChildrenSelectionProvider(parentMap, requiresMap, requiredByMap);

  const ids = (channels: Channel[]) => channels.map((c) => c.id);

  test("selecting a child also selects the channels it requires", () => {
    expect(ids(provider.select(python))).toEqual([python.id, pool.id, updates.id]);
    expect(ids(provider.select(updates))).toEqual([updates.id, pool.id]);
  });

  test("selecting a channel without requirements selects only that channel", () => {
    expect(ids(provider.select(extras))).toEqual([extras.id]);
    expect(ids(provider.select(pool))).toEqual([pool.id]);
  });

  test("unselecting a channel also unselects the channels requiring it", () => {
    expect(ids(provider.unselect(pool))).toEqual([pool.id, updates.id, python.id]);
    expect(ids(provider.unselect(updates))).toEqual([updates.id, python.id]);
  });

  test("unselecting a channel nobody requires unselects only that channel", () => {
    expect(ids(provider.unselect(python))).toEqual([python.id]);
    expect(ids(provider.unselect(extras))).toEqual([extras.id]);
  });

  test("ignores requirements outside the channel tree", () => {
    const outside = new ParentMandatoryChildrenSelectionProvider(
      parentMap,
      new Map([[extras.id, [leap.id, pool.id]]]),
      new Map()
    );

    expect(ids(outside.select(extras))).toEqual([extras.id, pool.id]);
  });

  test("uses the channel itself when its parent is unknown", () => {
    const orphan = channel(20, "orphan-child-x86_64", "Orphan child", "x86_64", 404);
    const unknownParent = new ParentMandatoryChildrenSelectionProvider(
      parentMap,
      new Map([[orphan.id, [pool.id]]]),
      new Map()
    );

    expect(ids(unknownParent.select(orphan))).toEqual([orphan.id]);
  });

  test("selecting a channel of another tree does not pick channels of this tree", () => {
    expect(ids(provider.select(leap))).toEqual([leap.id]);
  });
});
