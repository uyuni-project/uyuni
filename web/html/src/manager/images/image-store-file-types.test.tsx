/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen, type, waitFor, within } from "utils/test-utils";

import { ImageStoreFileTypes } from "./image-store-file-types";

const fileTypes = [
  { extension: ".rpm", filetype: "kernel", comment: "Kernel package", enabled: true },
  { extension: ".iso", filetype: "image", comment: "ISO image", enabled: false },
];

const mockGet = (rows = fileTypes) =>
  jest.spyOn(Network, "get").mockReturnValue(Utils.cancelable(Promise.resolve(rows)));

const mockPost = (response = { success: true, messages: [], data: null }) =>
  jest.spyOn(Network, "post").mockReturnValue(Utils.cancelable(Promise.resolve(response)));

beforeEach(() => {
  window.isAdmin = true;
});

afterEach(() => {
  jest.restoreAllMocks();
  window.isAdmin = undefined;
});

describe("ImageStoreFileTypes", () => {
  test("renders the file types of the store", async () => {
    mockGet();

    render(<ImageStoreFileTypes storeId={1} isDefault={false} />);

    const row = (await screen.findByText(".rpm")).closest("tr");
    expect(row).not.toBeNull();
    expect(within(row!).getByText("kernel")).toBeDefined();
    expect(within(row!).getByText("Kernel package")).toBeDefined();
  });

  test("toggling a file type posts the update", async () => {
    mockGet();
    const post = mockPost();

    render(<ImageStoreFileTypes storeId={1} isDefault={false} />);

    await screen.findByText(".rpm");
    const toggle = within(screen.getByTestId("file-type-enabled-.rpm")).getByText("Enabled");
    await click(toggle);

    await waitFor(() =>
      expect(post).toHaveBeenCalledWith("/rhn/manager/api/cm/imagestores/1/filetypes/update", {
        extension: ".rpm",
        enabled: false,
      })
    );
  });

  test("hides the delete action for the default store", async () => {
    mockGet();

    render(<ImageStoreFileTypes storeId={1} isDefault={true} />);

    await screen.findByText(".rpm");
    expect(screen.queryByRole("button", { name: "Delete" })).toBeNull();
  });

  test("shows the delete action for a custom store", async () => {
    mockGet();

    render(<ImageStoreFileTypes storeId={1} isDefault={false} />);

    await screen.findByText(".rpm");
    expect(screen.getAllByRole("button", { name: "Delete" })).toHaveLength(fileTypes.length);
  });

  test("adding a file type posts the add request", async () => {
    mockGet();
    const post = mockPost();

    render(<ImageStoreFileTypes storeId={1} isDefault={false} />);

    await screen.findByText(".rpm");
    await type(screen.getByLabelText(/Extension/), ".iso");
    await type(screen.getByLabelText(/Comment/), "New ISO");
    await click(screen.getByRole("button", { name: "Add" }));

    await waitFor(() =>
      expect(post).toHaveBeenCalledWith("/rhn/manager/api/cm/imagestores/1/filetypes/add", {
        extension: ".iso",
        filetype: "image",
        comment: "New ISO",
        enabled: true,
      })
    );
  });

  test("hides the edit controls for non-admins", async () => {
    window.isAdmin = false;
    mockGet();

    render(<ImageStoreFileTypes storeId={1} isDefault={false} />);

    await screen.findByText(".rpm");
    expect(screen.queryByRole("button", { name: "Delete" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Add" })).toBeNull();
  });
});
