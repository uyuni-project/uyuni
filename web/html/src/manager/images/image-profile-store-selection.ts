/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

/**
 * Pick the target image store for a profile. Keep the currently selected store if it is still
 * available, otherwise prefer the default store and fall back to the first one.
 */
export const selectImageStore = (stores: any[], currentLabel: any) =>
  stores.find((store) => store.label === currentLabel) ?? stores.find((store) => store.isDefault) ?? stores[0];
