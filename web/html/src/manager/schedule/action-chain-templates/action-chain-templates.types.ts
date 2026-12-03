/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

// The step format of ActionChainTemplateController, shared with the actionchaintemplate API

export type PackageItem = {
  name: string;
  /** Any architecture if missing */
  arch?: string;
  /** Needs a version */
  epoch?: string;
  /** Any version if missing; not used in the latest mode */
  version?: string;
  /** Needs a version; not used in the latest mode */
  release?: string;
};

export type Step =
  | { type: "apply_states"; states: string[]; pillar: Record<string, unknown>; transactional_update: boolean }
  | { type: "highstate" }
  | {
      type: "script";
      label: string;
      script: string;
      username: string;
      groupname: string;
      timeout: number;
      transactional_update: boolean;
    }
  | { type: "reboot" }
  | { type: "packages"; mode: "installed" | "removed" | "latest"; packages: PackageItem[] };

export type StepType = Step["type"];

export type Template = {
  id: number;
  label: string;
  version: number;
  steps: Step[];
  systemIds: number[];
  groupIds: number[];
  modified: string;
  modifiedBy?: string;
};

export type TargetOption = {
  id: number;
  name: string;
};

export type Targets = {
  systems: TargetOption[];
  groups: TargetOption[];
};

export type SkippedSystem = {
  id: number;
  name: string;
  reason: "outside_maintenance_window" | "not_a_minion";
};

export type RunResult = {
  actionChainId?: number;
  scheduledSystems: number;
  skippedSystems: SkippedSystem[];
};
