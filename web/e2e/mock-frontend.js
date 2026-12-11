/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { stat } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const dist = path.resolve(fileURLToPath(new URL("../html/src/dist/", import.meta.url)));
const origin = "http://127.0.0.1:41739";

// Serve the real build and a supplied page shell without contacting a server.
export async function mockFrontend(page, { pathname, html }) {
  const unexpected = [];
  await page.route("**/*", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.origin === origin && request.method() === "GET") {
      if (url.pathname === pathname) {
        await route.fulfill({ contentType: "text/html", body: html });
        return;
      }
      const file = path.resolve(dist, `.${decodeURIComponent(url.pathname)}`);
      if (file.startsWith(`${dist}${path.sep}`)) {
        try {
          if ((await stat(file)).isFile()) {
            await route.fulfill({ path: file });
            return;
          }
        } catch (error) {
          if (error.code !== "ENOENT") throw error;
        }
      }
    }
    unexpected.push(`${request.method()} ${request.url()}`);
    await route.fulfill({ status: 501, body: "Unexpected request" });
  });
  return unexpected;
}
