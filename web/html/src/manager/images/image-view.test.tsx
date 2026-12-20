/*
 * SPDX-FileCopyrightText: 2026 Neev Rambhia <neev.rambhia20may2008@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { fireEvent, render, screen, waitFor } from "utils/test-utils";

import { ImageViewList } from "./image-view";

const sampleImages = [
  {
    id: 1,
    name: "my-kiwi-image",
    profile: "aws-profile",
    version: "1.0.0",
    type: "kiwi",
    revision: 1,
    obsolete: false,
    statusId: 2,
    modified: "2026-12-01T10:00:00Z",
    patches: { critical: 0, noncritical: 0 },
    packages: 0,
  },
  {
    id: 2,
    name: "my-kiwi-image",
    profile: "azure-profile",
    version: "1.0.0",
    type: "kiwi",
    revision: 1,
    obsolete: false,
    statusId: 2,
    modified: "2026-12-01T10:00:00Z",
    patches: { critical: 0, noncritical: 0 },
    packages: 0,
  },
  {
    id: 3,
    name: "imported-image",
    version: "2.0.0",
    type: "kiwi",
    revision: 0,
    obsolete: false,
    statusId: 2,
    modified: "2026-12-01T10:00:00Z",
  },
];

describe("ImageViewList", () => {
  test("renders the Profile column and filters by profile name", async () => {
    render(
      <ImageViewList
        data={sampleImages}
        runtimeInfoEnabled={false}
        gotRuntimeInfo={true}
        onSelectCount={() => {}}
        onSelect={() => {}}
        onDelete={() => {}}
      />
    );

    expect(await screen.findByText("Profile")).toBeTruthy();
    expect(screen.getByText("aws-profile")).toBeTruthy();
    expect(screen.getByText("azure-profile")).toBeTruthy();

    const searchInput = screen.getByRole("textbox");
    fireEvent.change(searchInput, { target: { value: "azure-profile" } });

    expect(await screen.findByText("azure-profile")).toBeTruthy();
    await waitFor(() => {
      expect(screen.queryByText("aws-profile")).toBeNull();
    });
  });
});
