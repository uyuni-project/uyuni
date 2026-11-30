/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { AsyncButton, Button } from "components/buttons";
import { DateTimePicker } from "components/datetime";
import { DangerDialog } from "components/dialog/DangerDialog";
import { Panel } from "components/panels/Panel";
import { TopPanel } from "components/panels/TopPanel";
import { Column } from "components/table/Column";
import { Table } from "components/table/Table";
import { MessagesContainer, showErrorToastr, showSuccessToastr } from "components/toastr/toastr";

import { localizedMoment } from "utils";
import Network, { JsonResult } from "utils/network";

import { RunResult, Targets, Template } from "./action-chain-templates.types";
import { describeStep } from "./step-model";
import TemplateEdit, { TemplateChanges } from "./template-edit";

const ENDPOINT = "/rhn/manager/api/schedule/action-chain-templates";

type View = { name: "list" } | { name: "edit"; template?: Template } | { name: "run"; template: Template };

const RunTemplate = (props: { template: Template; onDone: () => void }) => {
  const [earliest, setEarliest] = useState(localizedMoment());
  const [result, setResult] = useState<RunResult | undefined>();

  const run = () =>
    Network.post(`${ENDPOINT}/${props.template.id}/run`, { earliest: earliest.toISOString() })
      .then((response: JsonResult<RunResult>) => {
        setResult(response.data);
        if (response.data.actionChainId !== undefined) {
          showSuccessToastr(t("Action chain scheduled for {count} systems", { count: response.data.scheduledSystems }));
        } else {
          showErrorToastr(t("No action chain was scheduled, all systems were skipped"));
        }
      })
      .catch(Network.showResponseErrorToastr);

  const hasTargets = props.template.systemIds.length > 0 || props.template.groupIds.length > 0;

  const reasonText = (reason: string) =>
    reason === "outside_maintenance_window"
      ? t("Outside of its maintenance window; see the system history")
      : t("Not a Salt minion");

  return (
    <Panel headingLevel="h2" title={t("Run {label}", { label: props.template.label })}>
      {!hasTargets && (
        <p className="text-warning">
          {t("This template has no target systems or system groups. Edit the template to add targets.")}
        </p>
      )}
      <div className="form-horizontal">
        <div className="form-group">
          <label className="col-md-3 control-label">{t("Earliest execution")}</label>
          <div className="col-md-6">
            <DateTimePicker value={earliest} onChange={setEarliest} />
          </div>
        </div>
      </div>
      {result && (
        <div>
          {result.actionChainId !== undefined && (
            <p>
              {t("The action chain runs on {count} systems. Its actions are listed under", {
                count: result.scheduledSystems,
              })}{" "}
              <a href="/rhn/schedule/PendingActions.do">{t("Pending Actions")}</a>.
            </p>
          )}
          {result.skippedSystems.length > 0 && (
            <>
              <p>{t("These systems were left out:")}</p>
              <ul>
                {result.skippedSystems.map((skipped) => (
                  <li key={skipped.id}>
                    <a href={`/rhn/systems/details/History.do?sid=${skipped.id}`}>{skipped.name}</a>:{" "}
                    {reasonText(skipped.reason)}
                  </li>
                ))}
              </ul>
            </>
          )}
        </div>
      )}
      <div className="clearfix">
        <div className="btn-group pull-right">
          <Button className="btn-default" text={t("Back")} handler={props.onDone} />
          <AsyncButton
            id="run-template"
            className="btn-primary"
            icon="fa-play"
            text={t("Run")}
            action={run}
            disabled={!hasTargets}
          />
        </div>
      </div>
    </Panel>
  );
};

const ActionChainTemplates = () => {
  const [templates, setTemplates] = useState<Template[]>([]);
  const [targets, setTargets] = useState<Targets>({ systems: [], groups: [] });
  const [view, setView] = useState<View>({ name: "list" });
  const [toDelete, setToDelete] = useState<Template | undefined>();

  const loadTemplates = () =>
    Network.get(ENDPOINT)
      .then((response: JsonResult<Template[]>) => setTemplates(response.data))
      .catch(Network.showResponseErrorToastr);

  useEffect(() => {
    loadTemplates();
    Network.get(`${ENDPOINT}/targets`)
      .then((response: JsonResult<Targets>) => setTargets(response.data))
      .catch(Network.showResponseErrorToastr);
  }, []);

  const save = (template: Template | undefined, changes: TemplateChanges) =>
    Network.post(`${ENDPOINT}/save`, { id: template?.id, version: template?.version, ...changes })
      .then(() => {
        showSuccessToastr(template ? t("Template updated") : t("Template created"));
        setView({ name: "list" });
        return loadTemplates();
      })
      .catch(Network.showResponseErrorToastr);

  const remove = (template: Template) =>
    Network.post(`${ENDPOINT}/${template.id}/delete`, { version: template.version })
      .then(() => {
        showSuccessToastr(t("Template deleted"));
        return loadTemplates();
      })
      .catch(Network.showResponseErrorToastr);

  const targetSummary = (template: Template) =>
    t("{systems} systems, {groups} groups", {
      systems: template.systemIds.length,
      groups: template.groupIds.length,
    });

  const createButton = view.name === "list" && (
    <div className="pull-right btn-group">
      <Button
        id="create-template"
        className="btn-primary"
        icon="fa-plus"
        text={t("Create")}
        handler={() => setView({ name: "edit" })}
      />
    </div>
  );

  return (
    <TopPanel title={t("Action Chain Templates")} icon="fa-list" button={createButton}>
      <MessagesContainer />
      <p>
        {t(
          "An action chain template is a reusable list of steps for a set of systems. Running it schedules a new action chain; the template stays unchanged. Changing, deleting and running a template requires access to all its target systems."
        )}
      </p>
      {view.name === "list" && (
        <>
          <Table
            data={templates}
            identifier={(template: Template) => template.id}
            initialSortColumnKey="label"
            emptyText={t("No action chain templates. Use Create to add one.")}
          >
            <Column columnKey="label" header={t("Label")} cell={(row: Template) => row.label} />
            <Column
              columnKey="steps"
              header={t("Steps")}
              cell={(row: Template) => (
                <ol className="list-unstyled">
                  {row.steps.map((step, index) => (
                    <li key={index}>{`${index + 1}. ${describeStep(step)}`}</li>
                  ))}
                </ol>
              )}
            />
            <Column columnKey="targets" header={t("Targets")} cell={targetSummary} />
            <Column
              columnKey="modified"
              header={t("Last Modified")}
              cell={(row: Template) =>
                `${localizedMoment(row.modified).toUserDateTimeString()}${row.modifiedBy ? ` (${row.modifiedBy})` : ""}`
              }
            />
            <Column
              columnKey="actions"
              header={t("Actions")}
              columnClass="text-right"
              headerClass="text-right"
              cell={(row: Template) => (
                <div className="btn-group">
                  <Button
                    className="btn-default btn-sm"
                    icon="fa-play"
                    title={t("Run")}
                    handler={() => setView({ name: "run", template: row })}
                  />
                  <Button
                    className="btn-default btn-sm"
                    icon="fa-edit"
                    title={t("Edit")}
                    handler={() => setView({ name: "edit", template: row })}
                  />
                  <Button
                    className="btn-default btn-sm"
                    icon="fa-trash"
                    title={t("Delete")}
                    handler={() => setToDelete(row)}
                  />
                </div>
              )}
            />
          </Table>
          <DangerDialog
            id="delete-template"
            isOpen={toDelete !== undefined}
            onClose={() => setToDelete(undefined)}
            title={t("Delete action chain template")}
            content={t("Delete the template {label}? Action chains created from it are kept.", {
              label: toDelete?.label,
            })}
            submitText={t("Delete")}
            submitIcon="fa-trash"
            item={toDelete}
            onConfirm={remove}
          />
        </>
      )}
      {view.name === "edit" && (
        <TemplateEdit
          template={view.template}
          targets={targets}
          onSave={(changes) => save(view.template, changes)}
          onCancel={() => setView({ name: "list" })}
          onInvalid={(message) => showErrorToastr(message)}
        />
      )}
      {view.name === "run" && <RunTemplate template={view.template} onDone={() => setView({ name: "list" })} />}
    </TopPanel>
  );
};

export default ActionChainTemplates;
