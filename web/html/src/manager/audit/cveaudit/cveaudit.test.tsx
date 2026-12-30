/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Utils } from "utils/functions";
import Network from "utils/network";
import { click, render, screen } from "utils/test-utils";

import { CVEAudit } from "./cveaudit";

const channelWarning = "Server product channels out of sync; no patch information available";

async function auditServer(patchStatus: string, scanDataSources: string[]) {
  const data = [{ id: 1, name: "server1", patchStatus, scanDataSources }];
  jest.spyOn(Network, "post").mockReturnValueOnce(Utils.cancelable(Promise.resolve({ success: true, data })));

  render(<CVEAudit />);
  await click(screen.getByRole("button", { name: "Audit Servers" }));
  await screen.findByText("server1");
}

describe("CVE audit warnings", () => {
  afterEach(() => jest.restoreAllMocks());

  test.each(["PATCHED", "NOT_AFFECTED"])("hides the channel warning when OVAL reports %s", async (status) => {
    await auditServer(status, ["OVAL"]);
    expect(screen.queryByTitle(channelWarning)).toBeNull();
  });

  test("keeps the channel warning for affected servers", async () => {
    await auditServer("AFFECTED_PATCH_UNAVAILABLE", ["OVAL"]);
    expect(screen.getByTitle(channelWarning)).toBeDefined();
  });

  test("still warns about missing OVAL data on a patched server", async () => {
    await auditServer("PATCHED", ["CHANNELS"]);
    expect(screen.getByTitle("OVAL data out of sync. Potential missed vulnerabilities")).toBeDefined();
  });

  test("keeps the warning when the OS does not support OVAL", async () => {
    await auditServer("NOT_AFFECTED", ["CHANNELS", "OVAL_UNSUPPORTED"]);
    expect(screen.getByTitle("OVAL audit not supported for this system's OS")).toBeDefined();
  });
});
