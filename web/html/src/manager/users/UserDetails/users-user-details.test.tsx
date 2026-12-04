/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import * as toastr from "components/toastr/toastr";

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, type, waitFor } from "utils/test-utils";

import UsersUserDetails from "./users-user-details";
import { UsersUserDetailsData } from "./users-user-details.types";

const ENDPOINT = "/rhn/manager/api/users/user-details";

const details: UsersUserDetailsData = {
  uid: 42,
  login: "user1",
  prefix: "Mr.",
  firstNames: "Test",
  lastName: "User",
  title: "Tester",
  email: "user1@example.com",
  usePam: false,
  readonly: false,
  created: "2026-01-01T10:00:00.000Z",
  lastLoggedIn: null,
  prefixes: [
    { label: " ", value: " " },
    { label: "Mr.", value: "Mr." },
  ],
  adminRoles: [
    { name: "Organization Administrator", value: "org_admin", selected: false, disabled: false },
    { name: "Administrator", value: "satellite_admin", selected: false, disabled: true },
  ],
  rbacRoles: [
    { name: "Channel Administrator", value: "channel_admin", selected: false, disabled: false },
    { name: "Regular User - [ Admin Access ]", value: "regular_user", selected: true, disabled: true },
  ],
  temporaryRoles: null,
};

// Create the promise on call, so a rejection is not unhandled before the component uses it
const mockPost = (result: () => Promise<any>) =>
  jest.spyOn(Network, "post").mockImplementation(() => Utils.cancelable(result()));

const checkbox = (name: string) => document.querySelector<HTMLInputElement>(`input[name="${name}"]`)!;

describe("User administration details", () => {
  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("renders every field", () => {
    render(<UsersUserDetails details={details} flashMessage={null} />);

    expect(screen.getByText("user1")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("First Name").value).toBe("Test");
    expect(screen.getByLabelText<HTMLInputElement>("Last Name").value).toBe("User");
    expect(screen.getByLabelText<HTMLInputElement>("Position").value).toBe("Tester");
    expect(screen.getByLabelText<HTMLInputElement>("Use PAM").checked).toBe(false);
    expect(screen.getByText("user1@example.com")).not.toBeNull();
    expect(screen.getByText("Administrative Roles:")).not.toBeNull();
    expect(screen.getByText("Roles:")).not.toBeNull();
    expect(screen.getByText("Created:")).not.toBeNull();
    expect(screen.getByText("(never)")).not.toBeNull();
    expect(screen.queryByText(/granted temporarily/)).toBeNull();
  });

  test("renders the role checkboxes with their state", () => {
    render(<UsersUserDetails details={details} flashMessage={null} />);

    expect(checkbox("role_org_admin").checked).toBe(false);
    expect(checkbox("role_org_admin").disabled).toBe(false);
    expect(checkbox("role_satellite_admin").disabled).toBe(true);
    expect(checkbox("role_regular_user").checked).toBe(true);
    expect(checkbox("role_regular_user").disabled).toBe(true);
    expect(screen.getByText("Regular User - [ Admin Access ]")).not.toBeNull();
  });

  test("renders the temporary roles", () => {
    render(<UsersUserDetails details={{ ...details, temporaryRoles: "Channel Administrator" }} flashMessage={null} />);

    expect(screen.getByText("Roles granted temporarily due to external authentication configuration:")).not.toBeNull();
  });

  test("disables Update without an email address", () => {
    render(<UsersUserDetails details={{ ...details, email: null }} flashMessage={null} />);

    expect(screen.getByText("Add Email Address")).not.toBeNull();
    expect(screen.getByText<HTMLButtonElement>("Update").closest("button")?.disabled).toBe(true);
  });

  test("submits the changes and clears the passwords", async () => {
    const post = mockPost(() =>
      Promise.resolve({
        success: true,
        messages: ["User information updated"],
        data: {
          details: { ...details, firstNames: "Jane", readonly: true },
          redirectUrl: null,
        },
      })
    );
    render(<UsersUserDetails details={details} flashMessage={null} />);

    await type(screen.getByLabelText("First Name"), "Jane");
    await click(checkbox("role_channel_admin"));
    await click(screen.getByLabelText("Read-only API user"));
    await type(screen.getByLabelText("Password"), "secret");
    await type(screen.getByLabelText("Confirm Password"), "secret");
    await click(screen.getByText("Update"));

    expect(post).toHaveBeenCalledWith(ENDPOINT, {
      uid: 42,
      prefix: "Mr.",
      firstNames: "Jane",
      lastName: "User",
      title: "Tester",
      usePam: false,
      readonly: true,
      desiredpassword: "secret",
      desiredpasswordConfirm: "secret",
      roles: ["regular_user", "channel_admin"],
    });
    await waitFor(() => expect(screen.getByLabelText<HTMLInputElement>("Password").value).toBe(""));
    expect(screen.getByLabelText<HTMLInputElement>("First Name").value).toBe("Jane");
  });

  test("goes to the redirect page when the user lost access", async () => {
    mockPost(() =>
      Promise.resolve({
        success: true,
        messages: [],
        data: { details, redirectUrl: "/rhn/manager/account/user-details" },
      })
    );
    const location = { href: "" };
    jest.spyOn(window, "location", "get").mockReturnValue(location as unknown as Location);
    render(<UsersUserDetails details={details} flashMessage={null} />);

    await click(screen.getByText("Update"));

    await waitFor(() => expect(location.href).toBe("/rhn/manager/account/user-details"));
  });

  test("shows the error flashed by another user action", () => {
    const showError = jest.spyOn(toastr, "showErrorToastr").mockImplementation(() => []);

    render(<UsersUserDetails details={details} flashMessage="You cannot delete yourself" />);

    expect(showError).toHaveBeenCalledWith("You cannot delete yourself");
  });

  test("shows the errors of a rejected update", async () => {
    mockPost(() => Promise.reject(new Error("Passwords do not match")));
    const showError = jest.spyOn(Network, "showResponseErrorToastr").mockImplementation(() => {});
    render(<UsersUserDetails details={details} flashMessage={null} />);

    await type(screen.getByLabelText("Password"), "secret");
    await click(screen.getByText("Update"));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(screen.getByLabelText<HTMLInputElement>("Password").value).toBe("secret");
  });
});
