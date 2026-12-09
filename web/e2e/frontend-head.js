/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

export function frontendHead(layoutScripts = "") {
  return `<meta charset="utf-8">
  <link rel="stylesheet" href="/css/updated-uyuni.css">
  <script>
    window.preferredLocale = "en_US";
    window.docsLocale = "en";
    window.isUyuni = true;
  </script>
  <script src="/javascript/legacy/jquery.min.js"></script>
  ${layoutScripts}
  <script src="/javascript/manager/main.js"></script>`;
}
