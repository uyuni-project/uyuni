/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { afterEach, describe, expect, jest, test } from "@jest/globals";
import { readFileSync } from "fs";
import { resolve } from "path";

type UnsavedTracker = {
  isDirty: () => boolean;
  refresh: () => boolean;
  resetBaseline: () => boolean;
  destroy: () => void;
};

type TrackerLoader = {
  initConfigFileUnsavedTracker: (options?: Record<string, unknown>) => UnsavedTracker | null;
};

const trackerSource = readFileSync(resolve(__dirname, "../../javascript/config-file-unsaved.js"), "utf8");

function loadTrackerModule(): TrackerLoader {
  const exportedModule: { exports: Partial<TrackerLoader> } = { exports: {} };
  const loader = new Function("module", "exports", trackerSource) as (
    mod: Record<string, unknown>,
    exp: Record<string, unknown>
  ) => void;
  loader(exportedModule, exportedModule.exports);
  return exportedModule.exports as TrackerLoader;
}

const { initConfigFileUnsavedTracker } = loadTrackerModule();

const activeTrackers: UnsavedTracker[] = [];

function renderConfigFileDom(options?: { editable?: boolean; contents?: string }) {
  const editable = options?.editable !== false;
  const contents = options?.contents ?? "initial content\n";

  document.body.innerHTML = `
    <div id="config-unsaved-changes-banner" class="alert alert-warning" role="alert" hidden style="display: none;">
      You have unsaved changes in this configuration file.
    </div>
    <span id="config-unsaved-changes-confirm" hidden>There are unsaved changes. Do you want to proceed?</span>
    <a id="nav-link" href="/rhn/configuration/file/ManageRevision.do">Other revisions</a>
    <a id="hash-link" href="#upload">Upload anchor</a>
    <a id="download-link" href="/rhn/configuration/file/FileDownload.do?cfid=1">Download</a>
    <form class="js-config-unsaved-form" action="/configuration/file/FileDetails.do">
      <input type="hidden" name="csrf_token" value="token1" />
      <input type="text" name="cffUid" value="root" />
      <input type="text" name="cffPermissions" value="0644" />
      <textarea id="contents" name="contents">${contents}</textarea>
      ${editable ? '<button type="submit">Update Configuration File</button>' : ""}
    </form>
    <form id="upload-form" action="/configuration/file/ManageRevisionSubmit.do">
      <button type="submit">Upload</button>
    </form>
  `;
}

function mountTracker() {
  const tracker = initConfigFileUnsavedTracker();
  if (tracker) {
    activeTrackers.push(tracker);
  }
  return tracker;
}

function setupMockSpaApp() {
  const listeners: Record<string, Array<(...args: any[]) => void>> = {};
  window.pageRenderers = {
    spaengine: {
      appInstance: {
        on: jest.fn((name: string, fn: (...args: any[]) => void) => {
          listeners[name] = listeners[name] || [];
          listeners[name].push(fn);
        }),
        off: jest.fn((name: string, fn: (...args: any[]) => void) => {
          listeners[name] = (listeners[name] || []).filter((item) => item !== fn);
        }),
      },
    },
  };
  return listeners;
}

afterEach(() => {
  activeTrackers.forEach((tracker) => tracker.destroy());
  activeTrackers.length = 0;
  document.body.innerHTML = "";
  delete window.pageRenderers;
  delete (window as unknown as Record<string, unknown>).__configFileUnsavedSpaHooked;
  jest.restoreAllMocks();
});

describe("config-file-unsaved tracker", () => {
  test("stays clean initially and returns null on read-only forms without a submit button", () => {
    renderConfigFileDom({ editable: false });
    expect(initConfigFileUnsavedTracker()).toBeNull();

    renderConfigFileDom({ editable: true });
    const tracker = mountTracker();
    const banner = document.getElementById("config-unsaved-changes-banner") as HTMLElement;

    expect(tracker).not.toBeNull();
    expect(tracker?.isDirty()).toBe(false);
    expect(banner.hidden).toBe(true);
    expect(banner.style.display).toBe("none");
  });

  test("shows top banner on edits and clears it when reverted to initial values", () => {
    renderConfigFileDom({ contents: "line1\r\nline2\r\n" });
    const tracker = mountTracker() as UnsavedTracker;
    const banner = document.getElementById("config-unsaved-changes-banner") as HTMLElement;
    const uidInput = document.querySelector('input[name="cffUid"]') as HTMLInputElement;
    const textarea = document.getElementById("contents") as HTMLTextAreaElement;

    // CRLF vs LF normalization should not mark unmodified text dirty on Ace setup
    textarea.value = "line1\nline2\n";
    textarea.dispatchEvent(new Event("input", { bubbles: true }));
    expect(tracker.isDirty()).toBe(false);
    expect(banner.hidden).toBe(true);

    uidInput.value = "wwwrun";
    uidInput.dispatchEvent(new Event("input", { bubbles: true }));
    expect(tracker.isDirty()).toBe(true);
    expect(banner.hidden).toBe(false);
    expect(banner.style.display).toBe("");

    uidInput.value = "root";
    uidInput.dispatchEvent(new Event("input", { bubbles: true }));
    expect(tracker.isDirty()).toBe(false);
    expect(banner.hidden).toBe(true);
  });

  test("warns on beforeunload when dirty and skips warning when clean or submitting", () => {
    renderConfigFileDom();
    mountTracker();
    const form = document.querySelector("form.js-config-unsaved-form") as HTMLFormElement;
    const textarea = document.getElementById("contents") as HTMLTextAreaElement;

    const cleanEvent = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(cleanEvent);
    expect(cleanEvent.defaultPrevented).toBe(false);

    textarea.value = "modified contents";
    textarea.dispatchEvent(new Event("input", { bubbles: true }));

    const dirtyEvent = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(dirtyEvent);
    expect(dirtyEvent.defaultPrevented).toBe(true);

    form.addEventListener("submit", (event) => event.preventDefault());
    form.dispatchEvent(new Event("submit", { cancelable: true, bubbles: true }));

    const submitEvent = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(submitEvent);
    expect(submitEvent.defaultPrevented).toBe(false);
  });

  test("confirms anchor navigation while dirty and ignores download/hash/modifier clicks", () => {
    renderConfigFileDom();
    const tracker = mountTracker() as UnsavedTracker;
    const textarea = document.getElementById("contents") as HTMLTextAreaElement;
    const navLink = document.getElementById("nav-link") as HTMLAnchorElement;
    const hashLink = document.getElementById("hash-link") as HTMLAnchorElement;
    const downloadLink = document.getElementById("download-link") as HTMLAnchorElement;
    const confirmSpy = jest.spyOn(window, "confirm");

    textarea.value = "changed";
    textarea.dispatchEvent(new Event("input", { bubbles: true }));

    hashLink.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, button: 0 }));
    downloadLink.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, button: 0 }));
    navLink.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, button: 0, ctrlKey: true }));
    expect(confirmSpy).not.toHaveBeenCalled();

    confirmSpy.mockReturnValueOnce(false);
    const blockedClick = new MouseEvent("click", { bubbles: true, cancelable: true, button: 0 });
    navLink.dispatchEvent(blockedClick);
    expect(confirmSpy).toHaveBeenCalledTimes(1);
    expect(blockedClick.defaultPrevented).toBe(true);
    expect(tracker.isDirty()).toBe(true);

    confirmSpy.mockReturnValueOnce(true);
    const allowedClick = new MouseEvent("click", { bubbles: true, cancelable: true, button: 0 });
    navLink.dispatchEvent(allowedClick);
    expect(confirmSpy).toHaveBeenCalledTimes(2);
    expect(allowedClick.defaultPrevented).toBe(false);
  });

  test("blocks secondary form submission and SennaJS SPA navigation when declined", () => {
    const listeners = setupMockSpaApp();

    renderConfigFileDom();
    mountTracker();
    const textarea = document.getElementById("contents") as HTMLTextAreaElement;
    const uploadForm = document.getElementById("upload-form") as HTMLFormElement;
    const confirmSpy = jest.spyOn(window, "confirm").mockReturnValue(false);

    textarea.value = "unsaved";
    textarea.dispatchEvent(new Event("input", { bubbles: true }));

    const uploadSubmit = new Event("submit", { cancelable: true, bubbles: true });
    uploadForm.dispatchEvent(uploadSubmit);
    expect(uploadSubmit.defaultPrevented).toBe(true);

    const facade = { preventDefault: jest.fn() };
    (listeners.beforeNavigate || []).forEach((fn) => fn({ path: "/other" }, facade));
    expect(facade.preventDefault).toHaveBeenCalledTimes(1);

    confirmSpy.mockReturnValueOnce(true);
    const allowFacade = { preventDefault: jest.fn() };
    (listeners.beforeNavigate || []).forEach((fn) => fn({ path: "/other" }, allowFacade));
    expect(allowFacade.preventDefault).not.toHaveBeenCalled();
    expect(listeners.beforeNavigate || []).toHaveLength(0);
  });

  test("handles nested elements inside anchor links and cleans up when detached on endNavigate", () => {
    const listeners = setupMockSpaApp();

    renderConfigFileDom();
    const navLink = document.getElementById("nav-link") as HTMLAnchorElement;
    const nestedSpan = document.createElement("span");
    nestedSpan.textContent = "Nested";
    navLink.appendChild(nestedSpan);

    const tracker = mountTracker() as UnsavedTracker;
    const textarea = document.getElementById("contents") as HTMLTextAreaElement;
    const confirmSpy = jest.spyOn(window, "confirm").mockReturnValue(false);

    textarea.value = "edited";
    textarea.dispatchEvent(new Event("input", { bubbles: true }));

    const nestedClick = new MouseEvent("click", { bubbles: true, cancelable: true, button: 0 });
    nestedSpan.dispatchEvent(nestedClick);
    expect(confirmSpy).toHaveBeenCalledTimes(1);
    expect(nestedClick.defaultPrevented).toBe(true);

    // Simulate SPA route replacement removing the form from the DOM
    document.querySelector("form.js-config-unsaved-form")?.remove();
    (listeners.endNavigate || []).forEach((fn) => fn({ path: "/other" }));

    expect(listeners.beforeNavigate || []).toHaveLength(0);
    expect(listeners.endNavigate || []).toHaveLength(0);
    expect(tracker.refresh()).toBe(false);
  });
});
