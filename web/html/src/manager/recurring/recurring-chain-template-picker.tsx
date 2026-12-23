/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { FormGroup, Label } from "components/input";

import Network, { JsonResult } from "utils/network";

import { Template } from "../schedule/action-chain-templates/action-chain-templates.types";

type Props = {
  templateId?: number;
  disabled?: boolean;
  onSelectTemplate: (templateId?: number) => void;
};

const RecurringChainTemplatePicker = ({ templateId, disabled, onSelectTemplate }: Props) => {
  const [templates, setTemplates] = useState<Template[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    Network.get("/rhn/manager/api/schedule/action-chain-templates")
      .then((response: JsonResult<Template[]>) => setTemplates(response.data))
      .catch(() => setTemplates([]))
      .finally(() => setLoading(false));
  }, []);

  return (
    <div className="form-horizontal">
      <FormGroup className="form-group">
        <Label name={t("Action Chain Template")} className="col-sm-3" htmlFor="chain-template-select" required />
        <div className="col-sm-6">
          <select
            id="chain-template-select"
            className="form-control"
            value={templateId ?? ""}
            onChange={(e) => onSelectTemplate(e.target.value ? Number(e.target.value) : undefined)}
            disabled={disabled || loading}
          >
            <option value="">{loading ? t("Loading templates...") : t("-- Select a Template --")}</option>
            {templates.map((template) => (
              <option key={template.id} value={template.id}>
                {template.label}
              </option>
            ))}
          </select>
          <span className="help-block">
            {t(
              "The template runs on the systems of the schedule target each time the schedule fires. Systems outside their maintenance window are skipped. A run fails on systems that are still executing another action chain, so choose a schedule interval longer than the template needs."
            )}
          </span>
        </div>
      </FormGroup>
    </div>
  );
};

export { RecurringChainTemplatePicker };
