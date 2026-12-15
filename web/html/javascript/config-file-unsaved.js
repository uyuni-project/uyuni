/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

/* global jQuery, t */

(function (root) {
  "use strict";

  var DEFAULT_CONFIRM_MESSAGE = "There are unsaved changes. Do you want to proceed?";
  var FORM_SELECTOR = "form.js-config-unsaved-form";
  var BANNER_ID = "config-unsaved-changes-banner";
  var CONFIRM_TEXT_ID = "config-unsaved-changes-confirm";

  function normalizeTextValue(value) {
    return String(value || "").replace(/\r\n/g, "\n");
  }

  function isTrackableElement(element) {
    if (!element || !element.tagName) {
      return false;
    }

    var tag = element.tagName.toLowerCase();
    var type = (element.type || "").toLowerCase();

    if (tag === "input") {
      if (type === "hidden" || type === "submit" || type === "button" || type === "reset" || type === "image") {
        return false;
      }
    }

    if (tag !== "input" && tag !== "textarea" && tag !== "select") {
      return false;
    }

    return Boolean(element.name || element.id);
  }

  function serializeElementValue(element) {
    var tag = element.tagName.toLowerCase();
    var type = (element.type || "").toLowerCase();

    if (type === "checkbox" || type === "radio") {
      return element.checked ? "1" : "0";
    }

    if (tag === "select" && element.multiple) {
      var selected = [];
      for (var i = 0; i < element.options.length; i += 1) {
        if (element.options[i].selected) {
          selected.push(element.options[i].value);
        }
      }
      return selected.join(",");
    }

    if (tag === "textarea") {
      return normalizeTextValue(element.value);
    }

    return String(element.value || "");
  }

  function serializeFormState(form) {
    if (!form || !form.elements) {
      return "";
    }

    var entries = [];
    for (var i = 0; i < form.elements.length; i += 1) {
      var element = form.elements[i];
      if (!isTrackableElement(element)) {
        continue;
      }

      var key = element.name || element.id;
      var value = serializeElementValue(element);
      var disabledFlag = element.disabled ? "1" : "0";
      entries.push([i, key, element.type || "", disabledFlag, value].join(":"));
    }

    return entries.join("\u001f");
  }

  function setBannerVisibility(banner, visible) {
    if (!banner) {
      return;
    }

    banner.hidden = !visible;
    if (visible) {
      banner.style.display = "";
      banner.setAttribute("data-unsaved", "true");
    } else {
      banner.style.display = "none";
      banner.removeAttribute("data-unsaved");
    }
  }

  function getConfirmMessage(doc) {
    var confirmNode = doc.getElementById(CONFIRM_TEXT_ID);
    if (confirmNode && confirmNode.textContent && confirmNode.textContent.trim()) {
      return confirmNode.textContent.trim();
    }

    if (typeof root.t === "function") {
      return root.t(DEFAULT_CONFIRM_MESSAGE);
    }

    return DEFAULT_CONFIRM_MESSAGE;
  }

  function shouldIgnoreLinkClick(event, anchor) {
    if (!anchor || event.defaultPrevented) {
      return true;
    }

    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return true;
    }

    var target = (anchor.getAttribute("target") || "").toLowerCase();
    if (target && target !== "_self") {
      return true;
    }

    if (anchor.hasAttribute("download")) {
      return true;
    }

    var rawHref = (anchor.getAttribute("href") || "").trim();
    if (!rawHref || rawHref.charAt(0) === "#" || rawHref.toLowerCase().indexOf("javascript:") === 0) {
      return true;
    }

    if (rawHref.indexOf("/rhn/configuration/file/FileDownload.do") !== -1) {
      return true;
    }

    return false;
  }

  function findClosestAnchor(target) {
    var current = target;
    while (current && current.nodeType === 1) {
      if (current.tagName && current.tagName.toLowerCase() === "a" && current.hasAttribute("href")) {
        return current;
      }
      current = current.parentElement || current.parentNode;
    }
    return null;
  }

  function isElementAttached(doc, element) {
    if (!element) {
      return false;
    }
    if (typeof element.isConnected === "boolean") {
      return element.isConnected;
    }
    return doc.body ? doc.body.contains(element) : false;
  }

  function initConfigFileUnsavedTracker(options) {
    var opts = options || {};
    var win = opts.window || root;
    var doc = opts.document || win.document;

    if (!doc) {
      return null;
    }

    var form = opts.form || doc.querySelector(FORM_SELECTOR);
    if (!form) {
      return null;
    }

    if (form.__configUnsavedTracker) {
      return form.__configUnsavedTracker;
    }

    var submitControl = form.querySelector('input[type="submit"], button[type="submit"]');
    if (!submitControl) {
      return null;
    }

    var banner = opts.banner || doc.getElementById(BANNER_ID);
    var initialState = serializeFormState(form);
    var dirty = false;
    var submitting = false;
    var destroyed = false;
    var navigationConfirmed = false;
    var spaNavigationHandler = null;
    var spaEndHandler = null;

    function refreshDirtyState() {
      if (destroyed) {
        return false;
      }
      if (!isElementAttached(doc, form)) {
        destroy();
        return false;
      }
      dirty = serializeFormState(form) !== initialState;
      setBannerVisibility(banner, dirty);
      return dirty;
    }

    function confirmNavigation() {
      if (!dirty || submitting || navigationConfirmed) {
        return true;
      }
      var confirmed = Boolean(win.confirm(getConfirmMessage(doc)));
      if (confirmed) {
        navigationConfirmed = true;
        destroy();
      }
      return confirmed;
    }

    function onFormInputOrChange() {
      refreshDirtyState();
    }

    function onAceReady() {
      if (!dirty) {
        initialState = serializeFormState(form);
      } else {
        refreshDirtyState();
      }
    }

    function onDocumentSubmit(event) {
      if (!isElementAttached(doc, form)) {
        destroy();
        return;
      }

      if (event.target === form) {
        submitting = true;
        dirty = false;
        setBannerVisibility(banner, false);
        return;
      }

      if (dirty && !submitting && !confirmNavigation()) {
        event.preventDefault();
        event.stopPropagation();
        if (typeof event.stopImmediatePropagation === "function") {
          event.stopImmediatePropagation();
        }
      }
    }

    function onDocumentClick(event) {
      if (!isElementAttached(doc, form)) {
        destroy();
        return;
      }

      if (!dirty || submitting) {
        return;
      }

      var anchor = findClosestAnchor(event.target);
      if (shouldIgnoreLinkClick(event, anchor)) {
        return;
      }

      if (!confirmNavigation()) {
        event.preventDefault();
        event.stopPropagation();
        if (typeof event.stopImmediatePropagation === "function") {
          event.stopImmediatePropagation();
        }
      }
    }

    function onBeforeUnload(event) {
      if (!isElementAttached(doc, form)) {
        destroy();
        return undefined;
      }

      if (!dirty || submitting || navigationConfirmed) {
        return undefined;
      }

      var message = getConfirmMessage(doc);
      event.preventDefault();
      event.returnValue = message;
      return message;
    }

    function getSpaApp() {
      if (win.pageRenderers && win.pageRenderers.spaengine && win.pageRenderers.spaengine.appInstance) {
        return win.pageRenderers.spaengine.appInstance;
      }
      return null;
    }

    function attachSpaHooks() {
      var appInstance = getSpaApp();
      if (!appInstance || typeof appInstance.on !== "function") {
        return;
      }

      spaNavigationHandler = function (navigation, eventFacade) {
        if (!isElementAttached(doc, form)) {
          destroy();
          return;
        }
        if (!dirty || submitting || navigationConfirmed) {
          return;
        }
        if (!confirmNavigation()) {
          if (eventFacade && typeof eventFacade.preventDefault === "function") {
            eventFacade.preventDefault();
          }
          if (navigation && typeof navigation.preventDefault === "function") {
            navigation.preventDefault();
          }
          if (navigation && navigation.event && typeof navigation.event.preventDefault === "function") {
            navigation.event.preventDefault();
          }
        }
      };

      spaEndHandler = function () {
        if (!isElementAttached(doc, form)) {
          destroy();
        }
      };

      appInstance.on("beforeNavigate", spaNavigationHandler);
      appInstance.on("endNavigate", spaEndHandler);
    }

    function detachSpaHooks() {
      var appInstance = getSpaApp();
      if (!appInstance) {
        return;
      }

      var removeListener = appInstance.off || appInstance.removeListener;
      if (typeof removeListener === "function") {
        if (spaNavigationHandler) {
          removeListener.call(appInstance, "beforeNavigate", spaNavigationHandler);
        }
        if (spaEndHandler) {
          removeListener.call(appInstance, "endNavigate", spaEndHandler);
        }
      }
      spaNavigationHandler = null;
      spaEndHandler = null;
    }

    function destroy() {
      if (destroyed) {
        return;
      }
      destroyed = true;
      delete form.__configUnsavedTracker;
      form.removeEventListener("input", onFormInputOrChange, true);
      form.removeEventListener("change", onFormInputOrChange, true);
      if (typeof win.jQuery === "function") {
        win.jQuery(form).off("input.configUnsaved change.configUnsaved");
        win.jQuery(form).off("spacewalk:ace-ready.configUnsaved");
      }
      doc.removeEventListener("submit", onDocumentSubmit, true);
      doc.removeEventListener("click", onDocumentClick, true);
      win.removeEventListener("beforeunload", onBeforeUnload);
      detachSpaHooks();
      setBannerVisibility(banner, false);
    }

    setBannerVisibility(banner, false);
    form.addEventListener("input", onFormInputOrChange, true);
    form.addEventListener("change", onFormInputOrChange, true);
    if (typeof win.jQuery === "function") {
      win.jQuery(form).on("input.configUnsaved change.configUnsaved", "input, textarea, select", onFormInputOrChange);
      win.jQuery(form).on("spacewalk:ace-ready.configUnsaved", "textarea", onAceReady);
    }
    doc.addEventListener("submit", onDocumentSubmit, true);
    doc.addEventListener("click", onDocumentClick, true);
    win.addEventListener("beforeunload", onBeforeUnload);
    attachSpaHooks();

    var tracker = {
      isDirty: function () {
        return dirty;
      },
      refresh: refreshDirtyState,
      resetBaseline: function () {
        submitting = false;
        navigationConfirmed = false;
        initialState = serializeFormState(form);
        return refreshDirtyState();
      },
      destroy: destroy,
    };

    form.__configUnsavedTracker = tracker;
    return tracker;
  }

  root.initConfigFileUnsavedTracker = initConfigFileUnsavedTracker;

  function bootTracker() {
    initConfigFileUnsavedTracker();
  }

  if (
    root.pageRenderers &&
    root.pageRenderers.spaengine &&
    typeof root.pageRenderers.spaengine.onSpaEndNavigation === "function" &&
    !root.__configFileUnsavedSpaHooked
  ) {
    root.__configFileUnsavedSpaHooked = true;
    root.pageRenderers.spaengine.onSpaEndNavigation(bootTracker);
  }

  if (typeof root.jQuery === "function") {
    root.jQuery(bootTracker);
  } else if (root.document) {
    if (root.document.readyState === "loading") {
      root.document.addEventListener("DOMContentLoaded", bootTracker);
    } else {
      bootTracker();
    }
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = {
      initConfigFileUnsavedTracker: initConfigFileUnsavedTracker,
      serializeFormState: serializeFormState,
    };
  }
})(typeof window !== "undefined" ? window : globalThis);
