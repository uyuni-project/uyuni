/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { clearToastr, showSuccessToastr } from "components/toastr/toastr";

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, type, waitFor } from "utils/test-utils";

import UsersChangeEmail from "../../users/ChangeEmail/users-change-email";
import ChangeEmail from "./change-email";
import { ChangeEmailData } from "./change-email.types";

jest.mock("components/toastr/toastr", () => ({
  ...jest.requireActual("components/toastr/toastr"),
  showSuccessToastr: jest.fn(),
  clearToastr: jest.fn(),
}));

const details: ChangeEmailData = { uid: 7, email: "old@example.com", maxEmailLength: 128 };

// Create the promise on call, so a rejection is not unhandled before the component uses it
const mockPost = (result: () => Promise<any>) =>
  jest.spyOn(Network, "post").mockImplementation(() => Utils.cancelable(result()));

describe("Change email", () => {
  afterEach(() => {
    jest.restoreAllMocks();
    jest.clearAllMocks();
  });

  test("renders the instructions, the email field and the button", () => {
    render(<ChangeEmail details={details} />);

    expect(screen.getByText("Change Email Address")).not.toBeNull();
    expect(screen.getByText("Please enter your new email address below.")).not.toBeNull();
    const input = screen.getByLabelText<HTMLInputElement>("Email Address");
    expect(input.value).toBe("old@example.com");
    expect(input.maxLength).toBe(128);
    expect(screen.getByRole("button", { name: "Update" })).not.toBeNull();
  });

  test("posts the new email without the user id and shows the success message", async () => {
    const post = mockPost(() => Promise.resolve({ success: true, messages: ["Email Address Updated"] }));
    render(<ChangeEmail details={details} />);

    const input = screen.getByLabelText("Email Address");
    await type(input, "new@example.com");
    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0][0]).toBe("/rhn/manager/api/account/change-email");
    expect(post.mock.calls[0][1]).toEqual({ email: "new@example.com" });
    await waitFor(() => expect(showSuccessToastr).toHaveBeenCalledWith(["Email Address Updated"]));
  });

  test("shows the errors of a rejected update", async () => {
    mockPost(() => Promise.reject(new Error("You must specify a different email")));
    const showError = jest.spyOn(Network, "showResponseErrorToastr").mockImplementation(() => {});
    render(<ChangeEmail details={details} />);

    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showSuccessToastr).not.toHaveBeenCalled();
  });

  test("clears the messages of the previous attempt before posting", async () => {
    const post = mockPost(() => Promise.resolve({ success: true, messages: ["Email Address Updated"] }));
    render(<ChangeEmail details={details} />);

    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(clearToastr).toHaveBeenCalled();
    expect((clearToastr as jest.Mock).mock.invocationCallOrder[0]).toBeLessThan(post.mock.invocationCallOrder[0]);
  });
});

describe("Change email of a user", () => {
  afterEach(() => {
    jest.restoreAllMocks();
    jest.clearAllMocks();
  });

  test("renders the heading, instructions and the field", () => {
    render(<UsersChangeEmail details={details} />);

    expect(screen.getByRole("heading", { name: "Change Email Address" })).not.toBeNull();
    expect(screen.getByText("Please enter your new email address below.")).not.toBeNull();
    expect(screen.getByLabelText<HTMLInputElement>("Email Address").value).toBe("old@example.com");
  });

  test("posts the new email together with the user id", async () => {
    const post = mockPost(() => Promise.resolve({ success: true, messages: ["Email Address Updated"] }));
    render(<UsersChangeEmail details={details} />);

    await type(screen.getByLabelText("Email Address"), "new@example.com");
    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0][0]).toBe("/rhn/manager/api/users/change-email");
    expect(post.mock.calls[0][1]).toEqual({ email: "new@example.com", uid: 7 });
    await waitFor(() => expect(showSuccessToastr).toHaveBeenCalledWith(["Email Address Updated"]));
  });
});
