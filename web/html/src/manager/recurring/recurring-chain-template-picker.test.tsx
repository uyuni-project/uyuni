/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { afterEach, beforeEach, describe, expect, jest, test } from "@jest/globals";

import { Utils } from "utils/functions";
import Network from "utils/network";
import { fireEvent, render, screen, waitFor } from "utils/test-utils";

import { RecurringChainTemplatePicker } from "./recurring-chain-template-picker";

const templates = [
  { id: 7, label: "patch web servers", version: 1, steps: [], modified: "", modifiedBy: "admin" },
  { id: 8, label: "reboot all", version: 1, steps: [], modified: "", modifiedBy: "admin" },
];

describe("RecurringChainTemplatePicker", () => {
  beforeEach(() => {
    jest
      .spyOn(Network, "get")
      .mockReturnValue(Utils.cancelable(Promise.resolve({ success: true, messages: [], data: templates })));
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("lists the templates and reports the selected id", async () => {
    const onSelectTemplate = jest.fn();
    render(<RecurringChainTemplatePicker onSelectTemplate={onSelectTemplate} />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    fireEvent.change(document.getElementById("chain-template-select") as HTMLElement, { target: { value: "8" } });

    expect(onSelectTemplate).toHaveBeenCalledWith(8);
  });

  test("shows the template of an existing schedule and cannot change it when disabled", async () => {
    render(<RecurringChainTemplatePicker templateId={7} disabled onSelectTemplate={jest.fn()} />);
    await waitFor(() => expect(screen.getByText("patch web servers")).not.toBeNull());

    const select = document.getElementById("chain-template-select") as HTMLSelectElement;
    expect(select.value).toBe("7");
    expect(select.disabled).toBe(true);
  });
});
