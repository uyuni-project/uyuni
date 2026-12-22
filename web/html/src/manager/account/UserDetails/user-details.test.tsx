/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, type, waitFor } from "utils/test-utils";

import UserDetails from "./user-details";
import { UserDetailsData } from "./user-details.types";

const ENDPOINT = "/rhn/manager/api/account/user-details";

const details: UserDetailsData = {
  login: "admin",
  prefix: "Mr.",
  firstNames: "John",
  lastName: "Doe",
  title: "Admin",
  email: "admin@example.com",
  usePam: false,
  showPam: true,
  created: "2026-01-01T10:00:00.000Z",
  lastLoggedIn: null,
  prefixes: [
    { label: " ", value: " " },
    { label: "Mr.", value: "Mr." },
    { label: "Ms.", value: "Ms." },
  ],
};

// Create the promise on call, so a rejection is not unhandled before the component uses it
const mockPost = (result: () => Promise<any>) =>
  jest.spyOn(Network, "post").mockImplementation(() => Utils.cancelable(result()));

describe("User details", () => {
  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("renders the user details", () => {
    render(<UserDetails details={details} />);

    expect(screen.getByText("admin")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("First Name").value).toBe("John");
    expect(screen.getByLabelText<HTMLInputElement>("Last Name").value).toBe("Doe");
    expect(screen.getByLabelText<HTMLInputElement>("Position").value).toBe("Admin");
    expect(screen.getByLabelText<HTMLInputElement>("Password").value).toBe("");
    expect(screen.getByText("admin@example.com")).not.toBeNull();
    expect(screen.getByText("(never)")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("Use PAM").checked).toBe(false);
  });

  test("hides the PAM setting from users who can't change it", () => {
    render(<UserDetails details={{ ...details, showPam: false }} />);

    expect(screen.queryByLabelText("Use PAM")).toBeNull();
  });

  test("disables Update without an email address", () => {
    render(<UserDetails details={{ ...details, email: null }} />);

    expect(screen.getByText("Add Email Address")).not.toBeNull();
    expect(screen.getByText<HTMLButtonElement>("Update").closest("button")?.disabled).toBe(true);
  });

  test("submits the changes and clears the passwords", async () => {
    const post = mockPost(() =>
      Promise.resolve({
        success: true,
        messages: ["User information updated"],
        data: { ...details, firstNames: "Jane", usePam: true },
      })
    );
    render(<UserDetails details={details} />);

    await type(screen.getByLabelText("First Name"), "Jane");
    await click(screen.getByLabelText("Use PAM"));
    await type(screen.getByLabelText("Password"), "secret");
    await type(screen.getByLabelText("Confirm Password"), "secret");
    await click(screen.getByText("Update"));

    expect(post).toHaveBeenCalledWith(ENDPOINT, {
      prefix: "Mr.",
      firstNames: "Jane",
      lastName: "Doe",
      title: "Admin",
      usePam: true,
      desiredpassword: "secret",
      desiredpasswordConfirm: "secret",
    });
    await waitFor(() => expect(screen.getByLabelText<HTMLInputElement>("Password").value).toBe(""));
    expect(screen.getByLabelText<HTMLInputElement>("First Name").value).toBe("Jane");
  });

  test("shows the errors of a rejected update", async () => {
    mockPost(() => Promise.reject(new Error("Passwords do not match")));
    const showError = jest.spyOn(Network, "showResponseErrorToastr").mockImplementation(() => {});
    render(<UserDetails details={details} />);

    await type(screen.getByLabelText("Password"), "secret");
    await click(screen.getByText("Update"));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(screen.getByLabelText<HTMLInputElement>("Password").value).toBe("secret");
  });
});
