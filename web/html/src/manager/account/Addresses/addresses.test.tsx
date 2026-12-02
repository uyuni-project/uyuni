/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { showSuccessToastr } from "components/toastr/toastr";

import { render, screen } from "utils/test-utils";

import Addresses from "./addresses";
import { AddressData } from "./addresses.types";

jest.mock("components/toastr/toastr", () => ({
  ...jest.requireActual("components/toastr/toastr"),
  showSuccessToastr: jest.fn(),
}));

const address: AddressData = {
  address1: "444 Castro",
  address2: "#1",
  city: "Mountain View",
  state: "CA",
  zip: "94043",
  phone: "650-555-1212",
  fax: "650-555-1213",
};

describe("Addresses", () => {
  test("renders a filled in address", () => {
    const { container } = render(<Addresses address={address} flashMessage={null} />);

    expect(screen.getByText("Mailing Address")).not.toBeNull();
    expect(container.querySelector("address")?.textContent).toBe(
      "444 Castro#1Mountain View, CA 94043Phone: 650-555-1212Fax: 650-555-1213"
    );
    const edit = screen.getByRole("link", { name: "Edit" });
    expect(edit.getAttribute("href")).toBe("/rhn/manager/account/edit-address");
    expect(screen.queryByText("Address not filled in")).toBeNull();
  });

  test("hides the optional address line, state and fax when blank", () => {
    const { container } = render(
      <Addresses address={{ ...address, address2: "", state: null, fax: " " }} flashMessage={null} />
    );

    const text = container.querySelector("address")?.textContent;
    expect(text).toBe("444 CastroMountain View 94043Phone: 650-555-1212");
  });

  test("shows the flash message as a success toastr", () => {
    render(<Addresses address={address} flashMessage="Address changed" />);

    expect(showSuccessToastr).toHaveBeenCalledWith("Address changed");
  });

  test.each([
    ["city", { city: "" }],
    ["zip", { zip: null }],
  ])("shows the empty state when the %s is blank", (_name, change) => {
    const { container } = render(<Addresses address={{ ...address, ...change }} flashMessage={null} />);

    expect(screen.getByText("Address not filled in")).not.toBeNull();
    expect(container.querySelector("address")).toBeNull();
    expect(screen.getByRole("link", { name: "Add address" }).getAttribute("href")).toBe(
      "/rhn/manager/account/edit-address"
    );
  });
});
