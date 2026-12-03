/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { PackageItem, Step, StepType } from "./action-chain-templates.types";

/** A step while it is edited: all type specific fields are present, lists and numbers are text */
export type FormStep = {
  type: StepType;
  states: string;
  pillar: string;
  transactional_update: boolean;
  label: string;
  script: string;
  username: string;
  groupname: string;
  timeout: string;
  mode: "installed" | "removed" | "latest";
  packages: string;
};

export const stepTypeLabels = (): Record<StepType, string> => ({
  apply_states: t("Apply states"),
  highstate: t("Apply highstate"),
  script: t("Run a script"),
  reboot: t("Reboot"),
  packages: t("Install, update or remove packages"),
});

export const emptyFormStep = (type: StepType): FormStep => ({
  type,
  states: "",
  pillar: "",
  transactional_update: false,
  label: "",
  script: "#!/bin/sh\n",
  username: "root",
  groupname: "root",
  timeout: "600",
  mode: "installed",
  packages: "",
});

// One package per line: name[:arch] [[epoch:]version[ release]]; for the latest mode: name[:arch]
const formatPackage = (item: PackageItem) =>
  [
    item.arch ? `${item.name}:${item.arch}` : item.name,
    item.version ? `${item.epoch ? `${item.epoch}:` : ""}${item.version}` : undefined,
    item.release,
  ]
    .filter((part) => part)
    .join(" ");

const parsePackage = (line: string, index: number, mode: FormStep["mode"]): PackageItem => {
  const parts = line.trim().split(/\s+/);
  const maxParts = mode === "latest" ? 1 : 3;
  if (parts.length > maxParts) {
    throw new Error(
      mode === "latest"
        ? t("Package line {line}: expected name and optional architecture, as name[:arch]", { line: index + 1 })
        : t("Package line {line}: expected name[:arch] [[epoch:]version[ release]]", { line: index + 1 })
    );
  }
  const [nameAndArch, versionAndEpoch, release] = parts;
  const separator = nameAndArch.indexOf(":");
  const name = separator < 0 ? nameAndArch : nameAndArch.substring(0, separator);
  const arch = separator < 0 ? undefined : nameAndArch.substring(separator + 1);
  if (!name || arch === "") {
    throw new Error(t("Package line {line}: expected name[:arch] [[epoch:]version[ release]]", { line: index + 1 }));
  }
  const epochMatch = versionAndEpoch?.match(/^(\d+):(.+)$/);
  const epoch = epochMatch ? epochMatch[1] : undefined;
  const version = epochMatch ? epochMatch[2] : versionAndEpoch;

  const item: PackageItem = { name };
  if (arch) item.arch = arch;
  if (epoch) item.epoch = epoch;
  if (version) item.version = version;
  if (release) item.release = release;
  return item;
};

const splitList = (text: string) =>
  text
    .split(/[\s,]+/)
    .map((item) => item.trim())
    .filter((item) => item);

export const toFormStep = (step: Step): FormStep => {
  const formStep = emptyFormStep(step.type);
  switch (step.type) {
    case "apply_states":
      return {
        ...formStep,
        states: step.states.join(", "),
        pillar: Object.keys(step.pillar).length ? JSON.stringify(step.pillar, null, 2) : "",
        transactional_update: step.transactional_update,
      };
    case "script":
      return {
        ...formStep,
        label: step.label,
        script: step.script,
        username: step.username,
        groupname: step.groupname,
        timeout: String(step.timeout),
        transactional_update: step.transactional_update,
      };
    case "packages":
      return { ...formStep, mode: step.mode, packages: step.packages.map(formatPackage).join("\n") };
    default:
      return formStep;
  }
};

/**
 * Convert an edited step back to the API format.
 * @throws Error with a translated message if a field is invalid; the server validates the rest.
 */
export const toStep = (formStep: FormStep): Step => {
  switch (formStep.type) {
    case "apply_states": {
      let pillar = {};
      if (formStep.pillar.trim()) {
        try {
          pillar = JSON.parse(formStep.pillar);
        } catch {
          throw new Error(t("The pillar data is not valid JSON"));
        }
        if (typeof pillar !== "object" || pillar === null || Array.isArray(pillar)) {
          throw new Error(t("The pillar data must be a JSON object"));
        }
      }
      return {
        type: "apply_states",
        states: splitList(formStep.states),
        pillar,
        transactional_update: formStep.transactional_update,
      };
    }
    case "script": {
      const timeout = Number(formStep.timeout);
      if (!Number.isInteger(timeout) || timeout <= 0) {
        throw new Error(t("The timeout must be a positive number of seconds"));
      }
      return {
        type: "script",
        label: formStep.label,
        script: formStep.script,
        username: formStep.username,
        groupname: formStep.groupname,
        timeout,
        transactional_update: formStep.transactional_update,
      };
    }
    case "packages":
      return {
        type: "packages",
        mode: formStep.mode,
        packages: formStep.packages
          .split("\n")
          .filter((line) => line.trim())
          .map((line, index) => parsePackage(line, index, formStep.mode)),
      };
    default:
      return { type: formStep.type };
  }
};

/**
 * Whether steps with and without transactional update follow each other without a reboot in between.
 * Transactional systems run a chain in one mode and cannot switch on the fly, so this may cause problems there.
 */
export const mixesTransactionalModes = (steps: FormStep[]): boolean => {
  let previous: boolean | undefined;
  for (const step of steps) {
    if (step.type === "reboot") {
      previous = undefined;
    } else if (step.type === "apply_states" || step.type === "script") {
      if (previous !== undefined && previous !== step.transactional_update) {
        return true;
      }
      previous = step.transactional_update;
    }
  }
  return false;
};

const packageModeLabel = (mode: FormStep["mode"]) => {
  switch (mode) {
    case "installed":
      return t("Install packages");
    case "removed":
      return t("Remove packages");
    default:
      return t("Install or update packages to the latest version");
  }
};

/** A short description of a step for the template list */
export const describeStep = (step: Step): string => {
  const label = stepTypeLabels()[step.type];
  switch (step.type) {
    case "apply_states":
      return `${label}: ${step.states.join(", ")}`;
    case "script":
      return `${label}: ${step.label}`;
    case "packages":
      return `${packageModeLabel(step.mode)}: ${step.packages.map((item) => item.name).join(", ")}`;
    default:
      return label;
  }
};
