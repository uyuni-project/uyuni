/*
 * SPDX-FileCopyrightText: 2026 Neev Rambhia <neev.rambhia20may2008@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { fireEvent, render, screen, waitFor } from "utils/test-utils";

import Network from "../utils/network";
import { FormulaSelection } from "./formula-selection";

jest.mock("../utils/network", () => ({
  get: jest.fn(),
}));

describe("FormulaSelection", () => {
  const mockData = {
    active: ["alpha"],
    selected: ["alpha"],
    formulas: [
      { name: "alpha", group: "core", description: "Alpha formula" },
      { name: "beta", group: "core", description: "Beta formula" },
      { name: "gamma", description: "Gamma formula" },
    ],
  };

  beforeEach(() => {
    jest.clearAllMocks();
    (Network.get as jest.Mock).mockResolvedValue(mockData);
    window.scrollTo = jest.fn();
    (window as any).handleSst = jest.fn();
  });

  it("updates selection, description, reset, and save via setState without direct mutation", async () => {
    const saveRequest = jest.fn().mockResolvedValue(undefined);
    const addFormulaNavBar = jest.fn();

    render(
      <FormulaSelection
        dataUrl="/rhn/manager/api/formulas/list"
        saveRequest={saveRequest}
        addFormulaNavBar={addFormulaNavBar}
      />
    );

    const betaButton = await screen.findByRole("button", { name: /Beta/i });
    const alphaButton = screen.getByRole("button", { name: /Alpha/i });

    expect(alphaButton.className).toContain("list-group-item-info");
    expect(betaButton.className).not.toContain("list-group-item-info");

    fireEvent.click(betaButton);
    expect(screen.getByRole("button", { name: /Beta/i }).className).toContain("list-group-item-info");

    const infoIcon = document.getElementById("info_button_beta");
    expect(infoIcon).not.toBeNull();
    fireEvent.click(infoIcon!);
    expect(screen.getByText("Beta formula")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: /Reset Changes/i }));
    expect(screen.getByRole("button", { name: /Beta/i }).className).not.toContain("list-group-item-info");
    expect(screen.getByRole("button", { name: /Alpha/i }).className).toContain("list-group-item-info");

    fireEvent.click(screen.getByRole("button", { name: /Remove all/i }));
    expect(screen.getByRole("button", { name: /Alpha/i }).className).not.toContain("list-group-item-info");

    fireEvent.click(screen.getByRole("button", { name: /Group_core|Core/i }));
    expect(screen.getByRole("button", { name: /Alpha/i }).className).toContain("list-group-item-info");
    expect(screen.getByRole("button", { name: /Beta/i }).className).toContain("list-group-item-info");

    fireEvent.click(screen.getByRole("button", { name: /Save/i }));
    await waitFor(() => {
      expect(saveRequest).toHaveBeenCalledWith(expect.any(Object), ["alpha", "beta"]);
    });
  });
});
