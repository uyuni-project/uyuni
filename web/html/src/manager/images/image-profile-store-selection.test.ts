/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { selectImageStore } from "./image-profile-store-selection";

describe("selectImageStore", () => {
  const stores = [
    { label: "custom", uri: "1-custom/", isDefault: false },
    { label: "default", uri: "1/", isDefault: true },
  ];

  test("keeps the currently selected store", () => {
    expect(selectImageStore(stores, "custom")).toBe(stores[0]);
  });

  test("prefers the default store when nothing is selected", () => {
    expect(selectImageStore(stores, undefined)).toBe(stores[1]);
  });

  test("falls back to the first store when there is no default", () => {
    const registryStores = [{ label: "registry", uri: "registry.suse.com", isDefault: false }];
    expect(selectImageStore(registryStores, undefined)).toBe(registryStores[0]);
  });

  test("returns undefined for an empty list", () => {
    expect(selectImageStore([], "custom")).toBeUndefined();
  });
});
