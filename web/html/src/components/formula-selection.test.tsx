/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { fireEvent, render, screen, waitFor } from "@testing-library/react";

import { Utils } from "utils/functions";
import Network from "utils/network";

import { FormulaSelection } from "./formula-selection";

const mockData = {
  formulas: [
    { name: "timezone", group: "system", description: "Configures the system time zone." },
    { name: "users", group: "system", description: "Manages local users." },
    { name: "motd", description: "Provides a login message." },
  ],
  selected: ["timezone"],
  active: ["timezone"],
};

const originalHandleSst = globalThis.handleSst;

beforeAll(() => Object.assign(globalThis, { handleSst: jest.fn() }));
afterAll(() => Object.assign(globalThis, { handleSst: originalHandleSst }));

describe("FormulaSelection", () => {
  beforeEach(() => {
    jest.spyOn(Network, "get").mockImplementation(() =>
      Utils.cancelable(
        Promise.resolve({
          formulas: mockData.formulas.map((formula) => ({ ...formula })),
          selected: [...mockData.selected],
          active: [...mockData.active],
        })
      )
    );
    window.scrollTo = jest.fn();
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("toggles formula selection and description via setState", async () => {
    const addFormulaNavBar = jest.fn();
    const saveRequest = jest.fn().mockResolvedValue(undefined);

    const { container } = render(
      <FormulaSelection dataUrl="/api/formulas" saveRequest={saveRequest} addFormulaNavBar={addFormulaNavBar} />
    );

    const timezoneBtn = await screen.findByRole("button", { name: /Timezone/i });
    const usersBtn = screen.getByRole("button", { name: /Users/i });

    expect(timezoneBtn.className).toContain("list-group-item-info");
    expect(usersBtn.className).not.toContain("list-group-item-info");
    expect(addFormulaNavBar).toHaveBeenLastCalledWith(["timezone"]);

    // Toggle info description on timezone without changing its selection
    const infoIcon = container.querySelector("#info_button_timezone")!;
    fireEvent.click(infoIcon);
    expect(screen.getByText("Configures the system time zone.")).toBeTruthy();
    expect(timezoneBtn.className).toContain("list-group-item-info");

    // Clicking info icon again hides description
    fireEvent.click(infoIcon);
    expect(screen.queryByText("Configures the system time zone.")).toBeNull();

    // Toggle users formula selection
    fireEvent.click(usersBtn);
    expect(usersBtn.className).toContain("list-group-item-info");

    // Toggle group selects all when partially selected, then deselects all when fully selected
    const groupBtn = container.querySelector("#group_system")!;
    expect(groupBtn.className).toContain("list-group-item-info");
    fireEvent.click(groupBtn);
    expect(timezoneBtn.className).not.toContain("list-group-item-info");
    expect(usersBtn.className).not.toContain("list-group-item-info");

    // Reset changes restores initial selection
    fireEvent.click(screen.getByRole("button", { name: /Reset Changes/i }));
    expect(timezoneBtn.className).toContain("list-group-item-info");
    expect(usersBtn.className).not.toContain("list-group-item-info");

    // Remove all deselects everything
    fireEvent.click(screen.getByRole("button", { name: /Remove all/i }));
    expect(timezoneBtn.className).not.toContain("list-group-item-info");

    // Select motd and save
    const motdBtn = screen.getByRole("button", { name: /Motd/i });
    fireEvent.click(motdBtn);
    fireEvent.click(screen.getByRole("button", { name: /Save/i }));

    await waitFor(() => expect(saveRequest).toHaveBeenCalledTimes(1));
    expect(saveRequest.mock.calls[0][1]).toEqual(["motd"]);
    expect(addFormulaNavBar).toHaveBeenCalledWith(["motd"]);
  });
});
