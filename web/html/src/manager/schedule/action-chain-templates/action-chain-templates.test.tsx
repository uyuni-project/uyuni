/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, select, waitFor } from "utils/test-utils";

import ActionChainTemplates from "./action-chain-templates";
import { Targets, Template } from "./action-chain-templates.types";

const ENDPOINT = "/rhn/manager/api/schedule/action-chain-templates";

const template: Template = {
  id: 7,
  label: "patch web servers",
  version: 3,
  steps: [{ type: "highstate" }, { type: "reboot" }],
  modified: "2026-11-30T10:00:00Z",
  modifiedBy: "admin",
};

const targets: Targets = { systems: [{ id: 1000010000, name: "web1" }], groups: [] };

const ok = (data: unknown) => Utils.cancelable(Promise.resolve({ success: true, messages: [], data }));

describe("Action chain templates page", () => {
  beforeEach(() => {
    jest.spyOn(Network, "get").mockImplementation((url: string) => ok(url.endsWith("/targets") ? targets : [template]));
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("lists the templates with their steps", async () => {
    render(<ActionChainTemplates />);

    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());
    expect(screen.getByText("1. Apply highstate")).not.toBeNull();
    expect(screen.getByText("2. Reboot")).not.toBeNull();
  });

  test("runs a template on the chosen systems", async () => {
    const post = jest
      .spyOn(Network, "post")
      .mockReturnValue(ok({ actionChainId: 12, scheduledSystems: 1, skippedSystems: [] }));
    render(<ActionChainTemplates />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    await click(screen.getByTitle("Run"));
    await select(screen.getByLabelText("Systems"), "web1");
    await click(document.getElementById("run-template") as HTMLElement);

    await waitFor(() =>
      expect(post).toHaveBeenCalledWith(`${ENDPOINT}/7/run`, {
        earliest: expect.any(String),
        systemIds: [1000010000],
        groupIds: [],
        version: 3,
      })
    );
    await waitFor(() => expect(screen.getByText("Pending Actions")).not.toBeNull());
  });

  test("cannot run a template until a target is chosen", async () => {
    const post = jest.spyOn(Network, "post");
    render(<ActionChainTemplates />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    await click(screen.getByTitle("Run"));

    expect((document.getElementById("run-template") as HTMLButtonElement).disabled).toBe(true);
    expect(post).not.toHaveBeenCalled();
  });

  test("deletes with the loaded version", async () => {
    const post = jest.spyOn(Network, "post").mockReturnValue(ok(undefined));
    render(<ActionChainTemplates />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    await click(screen.getByTitle("Delete"));
    // the confirmation dialog adds a second button with the same title
    await click(screen.getAllByTitle("Delete")[1]);

    expect(post).toHaveBeenCalledWith(`${ENDPOINT}/7/delete`, { version: 3 });
  });

  test("saves an edited template with id and version", async () => {
    const post = jest.spyOn(Network, "post").mockReturnValue(ok(template));
    render(<ActionChainTemplates />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    await click(screen.getByTitle("Edit"));
    await click(screen.getByText("Update"));

    await waitFor(() =>
      expect(post).toHaveBeenCalledWith(`${ENDPOINT}/save`, {
        id: 7,
        version: 3,
        label: "patch web servers",
        steps: [{ type: "highstate" }, { type: "reboot" }],
      })
    );
  });
});
