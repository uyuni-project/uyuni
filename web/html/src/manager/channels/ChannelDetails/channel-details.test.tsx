/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { showInfoToastr, showSuccessToastr } from "components/toastr/toastr";

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, waitFor } from "utils/test-utils";

import ChannelDetails from "./channel-details";
import { ChannelDetailsData } from "./channel-details.types";

jest.mock("components/toastr/toastr", () => ({
  ...jest.requireActual("components/toastr/toastr"),
  showSuccessToastr: jest.fn(),
  showInfoToastr: jest.fn(),
}));

const ENDPOINT = "/rhn/manager/api/channels/details";

const channel: ChannelDetailsData = {
  cid: 42,
  name: "Custom Channel",
  label: "custom-channel",
  parentChannel: { id: 7, name: "Base Channel" },
  checksumType: "sha256",
  archName: "x86_64",
  summary: "A custom channel",
  description: "The description",
  channelFamily: "Custom Family",
  lastModified: "2026-01-02 10:00:00 UTC",
  repoLastBuild: "2026-01-03",
  autoSync: true,
  repoStatus: "Ready",
  packageCount: 12,
  systemsSubscribed: 3,
  globallySubscribable: true,
  maintainerName: "Jane Doe",
  maintainerEmail: "jane@example.com",
  maintainerPhone: "555-1234",
  supportPolicy: "Best effort",
  gpgKeyUrl: "https://example.com/key",
  gpgKeyId: "ABCD1234",
  gpgKeyFingerprint: "AAAA BBBB",
  gpgCheck: true,
  hasAccess: true,
};

// Create the promise on call, so a rejection is not unhandled before the component uses it
const mockPost = (result: () => Promise<any>) =>
  jest.spyOn(Network, "post").mockImplementation(() => Utils.cancelable(result()));

describe("Channel details", () => {
  const originalLocation = window.location;

  beforeEach(() => {
    Object.defineProperty(window, "location", { value: { href: "" }, writable: true });
  });

  afterEach(() => {
    jest.restoreAllMocks();
    jest.clearAllMocks();
    Object.defineProperty(window, "location", { value: originalLocation, writable: true });
  });

  test("renders every field of the channel", () => {
    render(<ChannelDetails channel={channel} flashMessage={null} />);

    for (const text of [
      "Custom Channel",
      "custom-channel",
      "sha256",
      "x86_64",
      "A custom channel",
      "The description",
      "Custom Family",
      "2026-01-02 10:00:00 UTC",
      "2026-01-03",
      "Enabled",
      "Ready",
      "Jane Doe",
      "jane@example.com",
      "555-1234",
      "Best effort",
      "https://example.com/key",
      "ABCD1234",
      "AAAA BBBB",
    ]) {
      expect(screen.getByText(text)).not.toBeNull();
    }
    expect(screen.getByText("Base Channel").closest("a")?.getAttribute("href")).toBe(
      "/rhn/manager/channels/details?cid=7"
    );
    expect(screen.getByText("12").closest("a")?.getAttribute("href")).toBe("/rhn/channels/ChannelPackages.do?cid=42");
    expect(screen.getAllByText("3")).toHaveLength(2);
    expect(screen.getByRole("button", { name: "Update" })).not.toBeNull();
  });

  test("renders the placeholders of missing values", () => {
    render(
      <ChannelDetails
        channel={{
          ...channel,
          parentChannel: null,
          checksumType: null,
          description: "",
          repoLastBuild: null,
          autoSync: false,
          gpgKeyUrl: null,
          gpgKeyId: null,
          gpgKeyFingerprint: null,
        }}
        flashMessage={null}
      />
    );

    expect(screen.getAllByText("(none)")).toHaveLength(4);
    expect(screen.getAllByText("(none entered)")).toHaveLength(3);
    expect(screen.getByText("Disabled")).not.toBeNull();
  });

  test("selects the radio matching the subscription mode", () => {
    render(<ChannelDetails channel={{ ...channel, globallySubscribable: false }} flashMessage={null} />);

    const selected = screen.getByLabelText<HTMLInputElement>(
      "Only selected users within your organization may subscribe to this channel."
    );
    expect(selected.checked).toBe(true);
  });

  test("disables the settings and hides the update button without access", () => {
    render(<ChannelDetails channel={{ ...channel, hasAccess: false }} flashMessage={null} />);

    expect(
      screen.getByLabelText<HTMLInputElement>("All users within your organization may subscribe to this channel.")
        .disabled
    ).toBe(true);
    expect(screen.getByLabelText<HTMLInputElement>("Enable GPG Check").disabled).toBe(true);
    expect(screen.queryByRole("button", { name: "Update" })).toBeNull();
  });

  test("posts the settings and reloads the details page", async () => {
    const post = mockPost(() => Promise.resolve({ success: true, messages: [] }));
    render(<ChannelDetails channel={channel} flashMessage={null} />);

    await click(screen.getByLabelText("Only selected users within your organization may subscribe to this channel."));
    await click(screen.getByLabelText("Enable GPG Check"));
    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(post).toHaveBeenCalled());
    expect(post.mock.calls[0][0]).toBe(ENDPOINT);
    expect(post.mock.calls[0][1]).toEqual({ cid: 42, global: "selected", gpgCheck: false });
    await waitFor(() => expect(window.location.href).toBe("/rhn/manager/channels/details?cid=42"));
  });

  test("shows the errors of a rejected update and stays on the page", async () => {
    mockPost(() => Promise.reject(new Error("Forbidden")));
    const showError = jest.spyOn(Network, "showResponseErrorToastr").mockImplementation(() => {});
    render(<ChannelDetails channel={channel} flashMessage={null} />);

    await click(screen.getByRole("button", { name: "Update" }));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(window.location.href).toBe("");
  });

  test("shows the update message as a success toastr", () => {
    render(
      <ChannelDetails channel={channel} flashMessage={{ channelName: "Custom Channel", perUserRestriction: false }} />
    );

    expect(showSuccessToastr).toHaveBeenCalledTimes(1);
    expect(showInfoToastr).not.toHaveBeenCalled();
  });

  test("shows the per-user restriction hint after the update", () => {
    render(
      <ChannelDetails channel={channel} flashMessage={{ channelName: "Custom Channel", perUserRestriction: true }} />
    );

    expect(showSuccessToastr).toHaveBeenCalledTimes(1);
    expect(showInfoToastr).toHaveBeenCalledWith(
      "Per-User subscription restrictions may be applied in the Subscribers tab"
    );
  });
});
