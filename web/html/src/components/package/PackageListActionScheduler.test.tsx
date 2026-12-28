/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { click, render, screen, type, waitFor, within } from "utils/test-utils";

import { PackageListActionScheduler } from "./PackageListActionScheduler";
import { installPackageMocks } from "./story-fixtures";

const originalHandleSst = globalThis.handleSst;
beforeAll(() => Object.assign(globalThis, { handleSst: jest.fn() }));
afterAll(() => Object.assign(globalThis, { handleSst: originalHandleSst }));

const props = {
  serverId: 1,
  selectionSet: "storybook_ptf_install",
  actionChains: [],
  icon: "fa-package",
  listDataAPI: "/storybook/packages",
  scheduleActionAPI: "/storybook/packages/scheduleAction",
  actionType: "packages.update",
  listTitle: "Packages",
  listSummary: "Select packages",
  listEmptyText: "No packages",
  listActionLabel: "Install PTFs",
  listColumns: [],
  confirmTitle: "Confirm packages",
};

let restore: () => void;
beforeEach(() => {
  restore = installPackageMocks();
});
afterEach(() => restore());

const checkboxFor = (name: string) => within(screen.getByRole("row", { name })).getByRole("checkbox");

test("distinguishes selected packages outside the current filter", async () => {
  render(<PackageListActionScheduler {...props} />);
  await screen.findByText("ptf-18134-2-1");
  const search = screen.getByPlaceholderText("Filter by package name");

  await type(search, "18102");
  await screen.findByText(/across all pages selected/i);
  expect((checkboxFor("ptf-18102-1-1") as HTMLInputElement).checked).toBe(true);

  await type(search, "18134");
  await screen.findByText("ptf-18134-2-1");
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(false);
  expect(screen.queryByText(/across all pages selected/i)).toBeNull();
  expect(screen.getByText(/0 selected in these results, 1 selected outside the current filter/i)).toBeTruthy();

  await click(screen.getByRole("button", { name: /Select all 1 item across all pages/ }));
  await screen.findByText("ptf-18134-2-1");
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(true);
  expect(screen.getByText(/1 selected in these results, 1 selected outside the current filter/i)).toBeTruthy();
  expect(screen.queryByRole("button", { name: /Select all/i })).toBeNull();

  await click(screen.getByRole("button", { name: "Install PTFs" }));
  await screen.findByText("ptf-18102-1-1.x86_64");
  expect(screen.getByText("ptf-18134-2-1.x86_64")).toBeTruthy();
});

test("preserves selection after confirmation and clears it after scheduling", async () => {
  render(<PackageListActionScheduler {...props} />);
  await screen.findByText("ptf-18134-2-1");
  await click(checkboxFor("ptf-18134-2-1"));
  await click(screen.getByRole("button", { name: "Install PTFs" }));
  await click(await screen.findByRole("button", { name: "Back to list" }));

  await screen.findByText("ptf-18134-2-1");
  expect((checkboxFor("ptf-18102-1-1") as HTMLInputElement).checked).toBe(true);
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(true);

  await click(screen.getByRole("button", { name: "Install PTFs" }));
  await click(await screen.findByRole("button", { name: "Confirm" }));
  await screen.findByText("ptf-18134-2-1");
  await waitFor(() => expect((checkboxFor("ptf-18102-1-1") as HTMLInputElement).checked).toBe(false));
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(false);
});

test("starts a fresh visit with the initial selection", async () => {
  const view = render(<PackageListActionScheduler {...props} />);
  await screen.findByText("ptf-18134-2-1");
  await click(checkboxFor("ptf-18134-2-1"));
  view.unmount();
  restore();
  restore = installPackageMocks();
  render(<PackageListActionScheduler {...props} />);

  await screen.findByText("ptf-18134-2-1");
  expect((checkboxFor("ptf-18102-1-1") as HTMLInputElement).checked).toBe(true);
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(false);
});

test("selects all available packages across pages without selecting unavailable packages", async () => {
  render(<PackageListActionScheduler {...props} />);
  await screen.findByText("ptf-18134-2-1");
  await click(screen.getByRole("button", { name: /Select all .* across all pages/ }));

  await waitFor(() => expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(true));
  expect((checkboxFor("ptf-18102-1-1") as HTMLInputElement).checked).toBe(true);
  expect((checkboxFor("ptf-18201-1-2") as HTMLInputElement).checked).toBe(false);
  expect((checkboxFor("ptf-18201-1-2") as HTMLInputElement).disabled).toBe(true);

  await click(screen.getByRole("button", { name: "Install PTFs" }));
  await click(await screen.findByRole("button", { name: "Back to list" }));
  await screen.findByText("ptf-18134-2-1");
  expect((checkboxFor("ptf-18134-2-1") as HTMLInputElement).checked).toBe(true);
});
