/*
 * SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import ReactModal from "react-modal";

import Network from "utils/network";
import { click, fireEvent, render, screen, within } from "utils/test-utils";

import Snapshots from "./snapshots";

jest.mock("utils/network", () => ({
  __esModule: true,
  default: {
    get: jest.fn(),
    post: jest.fn(),
    responseErrorMessage: jest.fn(),
  },
}));

const get = Network.get as jest.Mock;
const post = Network.post as jest.Mock;

const renderSnapshots = (canManageSnapshots = true) => {
  const { container } = render(<Snapshots serverId="100" canManageSnapshots={canManageSnapshots} />);
  ReactModal.setAppElement(container);
};

beforeEach(() => {
  jest.clearAllMocks();
  get.mockResolvedValue({
    snapshots: [
      { number: 20, active: true, default: false, description: "Active snapshot" },
      { number: 21, active: false, default: true, description: "Next boot snapshot" },
      { number: 19, active: false, default: false, description: "Before maintenance" },
    ],
  });
  post.mockResolvedValue({ actionId: 42 });
});

test("schedules creation with the entered description and links to the action", async () => {
  renderSnapshots();

  await click(await screen.findByRole("button", { name: "Create Snapshot" }));
  fireEvent.change(screen.getByLabelText("Description"), { target: { value: "Before upgrades" } });
  await click(within(screen.getByRole("dialog")).getByRole("button", { name: "Create" }));

  expect(post).toHaveBeenCalledWith("/rhn/manager/systems/details/snapshots/create/100", {
    description: "Before upgrades",
  });
  expect((await screen.findByRole("link", { name: "View action details" })).getAttribute("href")).toBe(
    "/rhn/systems/details/history/Event.do?sid=100&aid=42"
  );
});

test("requires confirmation and only offers deletion on unprotected snapshots", async () => {
  renderSnapshots();

  const removeButton = await screen.findByRole("button", { name: "Delete snapshot 19" });
  expect(screen.queryByRole("button", { name: "Delete snapshot 20" })).toBeNull();
  expect(screen.queryByRole("button", { name: "Delete snapshot 21" })).toBeNull();
  await click(removeButton);
  expect(post).not.toHaveBeenCalled();
  await click(within(screen.getByRole("dialog")).getByRole("button", { name: "Cancel" }));
  expect(post).not.toHaveBeenCalled();

  await click(removeButton);
  await click(within(screen.getByRole("dialog")).getByRole("button", { name: "Delete" }));
  expect(post).toHaveBeenCalledWith("/rhn/manager/systems/details/snapshots/delete/100", { number: 19 });
});

test("shows the inventory to users without snapshot write access", async () => {
  renderSnapshots(false);

  await screen.findByText("Before maintenance");
  expect(screen.queryByRole("button", { name: "Create Snapshot" })).toBeNull();
  expect(screen.queryByRole("button", { name: "Delete snapshot 19" })).toBeNull();
});
