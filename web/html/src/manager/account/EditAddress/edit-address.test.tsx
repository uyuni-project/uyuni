/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, type, waitFor } from "utils/test-utils";

import EditAddress from "./edit-address";
import { EditAddressData } from "./edit-address.types";

const ENDPOINT = "/rhn/manager/api/account/edit-address";

const address: EditAddressData = {
  phone: "650-555-1212",
  fax: "650-555-1213",
  address1: "444 Castro",
  address2: "#1",
  city: "Mountain View",
  state: "CA",
  zip: "94043",
  country: "US",
  countries: [
    { label: "Canada", value: "CA" },
    { label: "United States", value: "US" },
  ],
};

// Create the promise on call, so a rejection is not unhandled before the component uses it
const mockPost = (result: () => Promise<any>) =>
  jest.spyOn(Network, "post").mockImplementation(() => Utils.cancelable(result()));

describe("Edit address", () => {
  const originalLocation = window.location;

  beforeEach(() => {
    Object.defineProperty(window, "location", { value: { href: "" }, writable: true });
  });

  afterEach(() => {
    jest.restoreAllMocks();
    Object.defineProperty(window, "location", { value: originalLocation, writable: true });
  });

  test("renders every field with the current values", () => {
    render(<EditAddress address={address} />);

    expect(screen.getByLabelText<HTMLInputElement>("Phone").value).toBe("650-555-1212");
    expect(screen.getByLabelText<HTMLInputElement>("FAX").value).toBe("650-555-1213");
    expect(screen.getByLabelText<HTMLInputElement>("Address").value).toBe("444 Castro");
    expect(screen.getByDisplayValue("#1")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("City").value).toBe("Mountain View");
    expect(screen.getByLabelText<HTMLInputElement>("State/Province").value).toBe("CA");
    expect(screen.getByText("(required for US or Canada)")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("Zipcode").value).toBe("94043");
    expect(screen.getByText("United States")).not.toBeNull();
    expect(screen.getByRole("button", { name: "Update" })).not.toBeNull();
  });

  test("renders empty fields and the country placeholder for a user without address", () => {
    render(
      <EditAddress
        address={{
          ...address,
          phone: "",
          fax: "",
          address1: "",
          address2: "",
          city: "",
          state: "",
          zip: "",
          country: "",
        }}
      />
    );

    expect(screen.getByLabelText<HTMLInputElement>("Phone").value).toBe("");
    expect(screen.getByText("-- Select Country --")).not.toBeNull();
  });

  test("posts the form and goes back to the addresses page", async () => {
    const post = mockPost(() => Promise.resolve({ success: true, messages: ["Address changed"] }));
    render(<EditAddress address={address} />);

    await type(screen.getByLabelText("City"), "Berlin");
    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0][0]).toBe(ENDPOINT);
    expect(post.mock.calls[0][1]).toEqual({
      phone: "650-555-1212",
      fax: "650-555-1213",
      address1: "444 Castro",
      address2: "#1",
      city: "Berlin",
      state: "CA",
      zip: "94043",
      country: "US",
    });
    await waitFor(() => expect(window.location.href).toBe("/rhn/manager/account/addresses"));
  });

  test("shows the errors of a rejected update and stays on the page", async () => {
    mockPost(() => Promise.reject(new Error("Phone is required.")));
    const showError = jest.spyOn(Network, "showResponseErrorToastr").mockImplementation(() => {});
    render(<EditAddress address={address} />);

    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(window.location.href).toBe("");
  });
});
