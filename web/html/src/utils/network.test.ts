/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { showErrorToastr } from "components/toastr";

import Network from "./network";

jest.mock("components/toastr");

const URL = "/rhn/manager/api/test";

/** A jqXHR stand-in that can also be aborted */
const mockRequest = (result: unknown = { success: true }, pending = false) => {
  const promise = pending ? new Promise(() => {}) : Promise.resolve(result);
  const xhr = Object.assign(promise, { abort: jest.fn() });
  return jest.spyOn(jQuery, "ajax").mockReturnValue(xhr as any);
};

const ajaxSettings = (ajax: jest.SpyInstance, call = 0) => ajax.mock.calls[call][0];

const sentHeaders = (ajax: jest.SpyInstance) => {
  const xhr = { setRequestHeader: jest.fn() };
  ajaxSettings(ajax).beforeSend(xhr);
  return Object.fromEntries(xhr.setRequestHeader.mock.calls);
};

const xhrError = (status: number, responseJSON?: unknown) =>
  ({ status, statusText: "Error", responseText: "", responseJSON }) as unknown as JQueryXHR;

describe("network requests", () => {
  beforeEach(() => {
    global.csrfToken = "csrf-token";
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  test("get sends no body and no CSRF header", async () => {
    const ajax = mockRequest({ data: 1 });

    await expect(Network.get(URL)).resolves.toEqual({ data: 1 });

    expect(ajaxSettings(ajax)).toMatchObject({
      url: URL,
      type: "GET",
      data: undefined,
      contentType: "application/json; charset=UTF-8",
      processData: true,
    });
    expect(sentHeaders(ajax)).toEqual({});
  });

  test("get accepts another content type", () => {
    const ajax = mockRequest();

    Network.get(URL, "text/plain");

    expect(ajaxSettings(ajax).contentType).toBe("text/plain; charset=UTF-8");
  });

  const writeMethods: [string, typeof Network.post, string][] = [
    ["post", Network.post, "POST"],
    ["put", Network.put, "PUT"],
    ["del", Network.del, "DELETE"],
  ];

  test.each(writeMethods)("%s serializes objects and sends the CSRF token", (_, send, type) => {
    const ajax = mockRequest();

    send(URL, { name: "test", ids: [1, 2] });

    expect(ajaxSettings(ajax)).toMatchObject({
      url: URL,
      type,
      data: '{"name":"test","ids":[1,2]}',
      contentType: "application/json; charset=UTF-8",
    });
    expect(sentHeaders(ajax)).toEqual({ "X-CSRF-Token": "csrf-token" });
  });

  test("post serializes maps and numbers", () => {
    const ajax = mockRequest();

    Network.post(URL, { channels: new Map([["base", 1]]) });
    Network.post(URL, 42);

    expect(ajaxSettings(ajax, 0).data).toBe('{"channels":{"base":1}}');
    expect(ajaxSettings(ajax, 1).data).toBe("42");
  });

  test("post sends strings unchanged", () => {
    const ajax = mockRequest();

    Network.post(URL, "name=test", "application/x-www-form-urlencoded");

    expect(ajaxSettings(ajax)).toMatchObject({
      data: "name=test",
      contentType: "application/x-www-form-urlencoded; charset=UTF-8",
    });
  });

  test("post does not serialize data when processing is disabled", () => {
    const ajax = mockRequest();
    const data = { name: "test" };

    Network.post(URL, data, "application/json", false);

    expect(ajaxSettings(ajax)).toMatchObject({ data, processData: false });
  });

  test("post leaves multipart content type to the browser", () => {
    const ajax = mockRequest();
    const form = new FormData();
    form.append("file", "content");

    Network.post(URL, form, "multipart/form-data", false);

    expect(ajaxSettings(ajax).data).toBe(form);
    expect(ajaxSettings(ajax).contentType).toBe(false);
  });

  test("canceling a request aborts it", async () => {
    const ajax = mockRequest(undefined, true);
    const request = Network.get(URL);
    const xhr = ajax.mock.results[0].value;

    request.cancel("navigated away");

    await expect(request).rejects.toBe("navigated away");
    expect(xhr.abort).toHaveBeenCalledTimes(1);
  });
});

describe("network error messages", () => {
  beforeEach(() => {
    jest.clearAllMocks();
    jest.spyOn(Loggerhead, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  test.each([
    [401, "Session expired, please reload the page."],
    [403, "Authorization error, please reload the page or try to logout/login again."],
    [404, "Resource not found."],
    [500, "Server error, please check log files."],
    [503, "Server error, please check log files."],
    [409, "HTTP Error code 409"],
  ])("errorMessageByStatus(%i)", (status, message) => {
    expect(Network.errorMessageByStatus(status)).toEqual([message]);
  });

  test("responseErrorMessage uses the messages sent by the server", () => {
    const messages = Network.responseErrorMessage(xhrError(400, { messages: ["Invalid name", "Invalid label"] }));

    expect(messages).toEqual([
      { severity: "error", text: "Invalid name" },
      { severity: "error", text: "Invalid label" },
    ]);
  });

  test("responseErrorMessage maps server messages", () => {
    const mapper = jest.fn((status: string, message: string) => (message === "known" ? `${status}: mapped` : null));

    const messages = Network.responseErrorMessage(xhrError(400, { messages: ["known", "unknown"] }), mapper);

    expect(mapper).toHaveBeenCalledWith("400", "known");
    expect(messages.map((msg) => msg.text)).toEqual(["400: mapped", "unknown"]);
  });

  test.each([
    ["no body", undefined],
    ["no messages", { success: false }],
    ["empty messages", { messages: [] }],
    ["messages that are not a list", { messages: "Invalid name" }],
  ])("responseErrorMessage falls back to the status with %s", (_, responseJSON) => {
    expect(Network.responseErrorMessage(xhrError(404, responseJSON))).toEqual([
      { severity: "error", text: "Resource not found." },
    ]);
  });

  test("responseErrorMessage rethrows errors", () => {
    const error = new Error("network down");

    expect(() => Network.responseErrorMessage(error)).toThrow(error);
    expect(Loggerhead.error).toHaveBeenCalledWith("Error: Error: network down");
  });

  test("showResponseErrorToastr shows every message of a JSON result", () => {
    Network.showResponseErrorToastr({ success: false, messages: ["First", "Second"], data: undefined as never });

    expect(showErrorToastr).toHaveBeenCalledTimes(2);
    expect(showErrorToastr).toHaveBeenNthCalledWith(1, "First");
    expect(showErrorToastr).toHaveBeenNthCalledWith(2, "Second");
  });

  test("showResponseErrorToastr shows the status message of a failed request", () => {
    Network.showResponseErrorToastr(xhrError(403));

    expect(showErrorToastr).toHaveBeenCalledWith(
      "Authorization error, please reload the page or try to logout/login again."
    );
  });
});

describe("unwrap", () => {
  test("returns the data of a successful result", () => {
    expect(Network.unwrap({ success: true, messages: [], data: { id: 1 } })).toEqual({ id: 1 });
  });

  test("rejects with the whole result on failure", async () => {
    const result = { success: false, messages: ["Not allowed"], data: null };

    await expect(Network.unwrap(result)).rejects.toBe(result);
  });
});
