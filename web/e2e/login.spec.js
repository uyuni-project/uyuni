/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { expect, test } from "@playwright/test";

import { frontendHead } from "./frontend-head.js";
import { mockFrontend } from "./mock-frontend.js";

// Mirrors the React initialization in controllers/login/templates/login.jade.
const loginPage = `<!doctype html>
<html lang="en-US">
<head>
  ${frontendHead()}
</head>
<body>
  <div id="login"></div>
  <input type="hidden" name="csrf_token" value="mock-csrf-token">
  <script>
    const csrfToken = "mock-csrf-token";
    spaImportReactPage("login/login").then((module) => module.renderer("login", {
      theme: "uyuni", urlBounce: "/rhn/YourRhn.do", validationErrors: [],
      schemaUpgradeRequired: false, webVersion: "test", customHeader: "", customFooter: "",
      legalNote: "", loginLength: "45", passwordLength: "32",
      diskspaceSeverity: "ok", dbDiskspaceSeverity: "ok", sccForwardWarning: false
    }));
  </script>
</body>
</html>`;

test("login displays the server's authentication error", async ({ page }) => {
  const unexpected = await mockFrontend(page, { pathname: "/rhn/manager/login", html: loginPage });
  const submissions = [];
  await page.route("**/rhn/manager/api/login", async (route) => {
    submissions.push({ method: route.request().method(), body: route.request().postDataJSON() });
    // LoginController returns a localized message with HTTP 401 on failure.
    await route.fulfill({
      status: 401,
      json: { success: false, message: "Either the password or username is incorrect." },
    });
  });
  await page.route("**/rhn/manager/frontend-log", async (route) => {
    await route.fulfill({ json: {} });
  });

  await page.goto("/rhn/manager/login");
  await page.getByPlaceholder("Login").fill("example");
  await page.getByPlaceholder("Password").fill("wrong-password");
  await page.getByRole("button", { name: "Sign In" }).click();

  await expect(page.getByText("Either the password or username is incorrect.")).toBeVisible();
  await expect(page).toHaveURL("http://127.0.0.1:41739/rhn/manager/login");
  expect(submissions).toEqual([{ method: "POST", body: { login: "example", password: "wrong-password" } }]);
  expect(unexpected).toEqual([]);
});
