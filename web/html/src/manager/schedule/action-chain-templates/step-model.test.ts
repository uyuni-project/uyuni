/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Step } from "./action-chain-templates.types";
import { describeStep, emptyFormStep, mixesTransactionalModes, toFormStep, toStep } from "./step-model";

const steps: Step[] = [
  { type: "apply_states", states: ["certs", "motd"], pillar: { key: "value" }, transactional_update: true },
  { type: "highstate" },
  {
    type: "script",
    label: "my script",
    script: "#!/bin/sh\necho hello",
    username: "nobody",
    groupname: "users",
    timeout: 60,
    transactional_update: false,
  },
  { type: "reboot" },
  {
    type: "packages",
    mode: "removed",
    packages: [
      { name: "vim", arch: "x86_64", version: "9.1", release: "1.1" },
      { name: "libfoo", arch: "amd64-deb", version: "1.2-3", release: "0ubuntu1", epoch: "2" },
      { name: "curl" },
      { name: "wget", arch: "x86_64" },
      { name: "git", version: "2.4" },
    ],
  },
];

describe("Action chain template steps", () => {
  test.each(steps)("survive editing unchanged: %p", (step) => {
    expect(toStep(toFormStep(step))).toEqual(step);
  });

  test("splits state names at commas and white space", () => {
    expect(toStep({ ...emptyFormStep("apply_states"), states: "certs,  motd\nchannels" })).toEqual({
      type: "apply_states",
      states: ["certs", "motd", "channels"],
      pillar: {},
      transactional_update: false,
    });
  });

  test("rejects invalid input", () => {
    expect(() => toStep({ ...emptyFormStep("apply_states"), pillar: "{" })).toThrow("not valid JSON");
    expect(() => toStep({ ...emptyFormStep("apply_states"), pillar: "[1]" })).toThrow("must be a JSON object");
    expect(() => toStep({ ...emptyFormStep("script"), timeout: "0" })).toThrow("timeout");
    expect(() => toStep({ ...emptyFormStep("script"), timeout: "ten" })).toThrow("timeout");
    expect(() => toStep({ ...emptyFormStep("packages"), packages: "vim 9.1 1.1 extra" })).toThrow("Package line 1");
    expect(() => toStep({ ...emptyFormStep("packages"), packages: ":x86_64" })).toThrow("Package line 1");
    expect(() => toStep({ ...emptyFormStep("packages"), packages: "vim:" })).toThrow("Package line 1");
  });

  test("parses package lines with optional architecture, epoch, version and release", () => {
    const parse = (packages: string) => {
      const step = toStep({ ...emptyFormStep("packages"), mode: "installed", packages });
      return step.type === "packages" ? step.packages : [];
    };

    expect(parse("vim\ncurl:x86_64\ngit 2.4\ngit:x86_64 2.4 1.1\nlibfoo 2:1.2-3 0ubuntu1")).toEqual([
      { name: "vim" },
      { name: "curl", arch: "x86_64" },
      { name: "git", version: "2.4" },
      { name: "git", arch: "x86_64", version: "2.4", release: "1.1" },
      { name: "libfoo", epoch: "2", version: "1.2-3", release: "0ubuntu1" },
    ]);
  });

  test("converts the latest package mode with optional architectures", () => {
    const latest = { ...emptyFormStep("packages"), mode: "latest" as const, packages: "vim\ncurl:x86_64\n" };

    const step = toStep(latest);

    expect(step).toEqual({
      type: "packages",
      mode: "latest",
      packages: [{ name: "vim" }, { name: "curl", arch: "x86_64" }],
    });
    expect(toFormStep(step)).toEqual({ ...latest, packages: "vim\ncurl:x86_64" });
    expect(describeStep(step)).toBe("Install or update packages to the latest version: vim, curl");
    expect(() => toStep({ ...latest, packages: "vim 1.0" })).toThrow("expected name and optional architecture");
  });

  test("detects steps in different transactional modes without a reboot in between", () => {
    const transactional = { ...emptyFormStep("apply_states"), transactional_update: true };
    const live = { ...emptyFormStep("script"), transactional_update: false };
    const reboot = emptyFormStep("reboot");
    const highstate = emptyFormStep("highstate");

    expect(mixesTransactionalModes([transactional, live])).toBe(true);
    expect(mixesTransactionalModes([transactional, highstate, live])).toBe(true);
    expect(mixesTransactionalModes([transactional, reboot, live])).toBe(false);
    expect(mixesTransactionalModes([live, highstate, live])).toBe(false);
    expect(mixesTransactionalModes([])).toBe(false);
  });

  test("describes steps", () => {
    expect(describeStep(steps[0])).toBe("Apply states: certs, motd");
    expect(describeStep(steps[4])).toBe("Remove packages: vim, libfoo, curl, wget, git");
    expect(describeStep(steps[3])).toBe("Reboot");
  });
});
