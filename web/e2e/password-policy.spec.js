/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { expect, test } from "@playwright/test";

import { frontendHead } from "./frontend-head.js";
import { mockFrontend } from "./mock-frontend.js";

const policy = {
  minLength: 8,
  maxLength: 32,
  digitFlag: false,
  lowerCharFlag: false,
  upperCharFlag: false,
  consecutiveCharsFlag: false,
  specialCharFlag: false,
  specialChars: null,
  restrictedOccurrenceFlag: false,
  maxCharacterOccurrence: 2,
};

// Mirrors admin/templates/password-policy.jade and the needed layout scripts.
const policyPage = `<!doctype html>
<html lang="en-US">
<head>
  ${frontendHead(`<script src="/javascript/legacy/bootstrap-webpack.js"></script>
  <script src="/javascript/spacewalk-essentials.js"></script>
  <script src="/javascript/spacewalk-checkall.js"></script>`)}
</head>
<body>
  <section id="spacewalk-content"><div id="password-policy"></div></section>
  <script>
    window.csrfToken = "mock-csrf-token";
    spaImportReactPage("admin/config/password-policy").then((module) =>
      module.renderer("password-policy", ${JSON.stringify(policy)}, ${JSON.stringify(policy)})
    );
  </script>
</body>
</html>`;

test("saving the password policy sends the selected requirement", async ({ page }) => {
  const unexpected = await mockFrontend(page, {
    pathname: "/rhn/manager/admin/config/password-policy",
    html: policyPage,
  });
  const submissions = [];
  await page.route("**/rhn/manager/api/admin/config/password-policy", async (route) => {
    submissions.push({ method: route.request().method(), body: route.request().postDataJSON() });
    // PasswordPolicyController returns ResultJson.success() after saving.
    await route.fulfill({ json: { success: true } });
  });
  await page.route("**/rhn/manager/frontend-log", async (route) => {
    await route.fulfill({ json: {} });
  });

  await page.goto("/rhn/manager/admin/config/password-policy");
  await expect(page.getByRole("heading", { name: "Server Configuration - Password Policy" })).toBeVisible();
  const requireDigits = page.getByRole("checkbox", { name: "Require Digits" });
  await expect(requireDigits).not.toBeChecked();
  await requireDigits.check();
  await page.getByRole("button", { name: "Save", exact: true }).click();

  await expect(page.getByText("Password Policy Changed")).toBeVisible();
  await expect(requireDigits).toBeChecked();
  expect(submissions).toHaveLength(1);
  expect(submissions[0]).toMatchObject({ method: "POST", body: { digitFlag: true, minLength: 8, maxLength: 32 } });
  expect(unexpected).toEqual([]);
});
