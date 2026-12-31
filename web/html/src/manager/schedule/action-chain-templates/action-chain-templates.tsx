/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { Button, SubmitButton } from "components/buttons";
import { DangerDialog } from "components/dialog/DangerDialog";
import { Field, Form } from "components/formik";
import { Panel } from "components/panels/Panel";
import { TopPanel } from "components/panels/TopPanel";
import { Column } from "components/table/Column";
import { Table } from "components/table/Table";
import { MessagesContainer, showErrorToastr, showSuccessToastr } from "components/toastr/toastr";

import { localizedMoment } from "utils";
import { LocalizedMoment } from "utils/datetime";
import Network, { JsonResult } from "utils/network";

import { RunResult, Targets, Template } from "./action-chain-templates.types";
import { describeStep } from "./step-model";
import TemplateEdit, { TemplateChanges } from "./template-edit";

const ENDPOINT = "/rhn/manager/api/schedule/action-chain-templates";

type View = { name: "list" } | { name: "edit"; template?: Template } | { name: "run"; template: Template };

type RunValues = {
  earliest: LocalizedMoment;
  systemIds: number[];
  groupIds: number[];
};

const RunTemplate = (props: { template: Template; targets: Targets; onDone: () => void }) => {
  const [result, setResult] = useState<RunResult | undefined>();

  const run = (values: RunValues) =>
    Network.post(`${ENDPOINT}/${props.template.id}/run`, {
      earliest: values.earliest.toISOString(),
      systemIds: values.systemIds,
      groupIds: values.groupIds,
      version: props.template.version,
    })
      .then((response: JsonResult<RunResult>) => {
        setResult(response.data);
        if (response.data.actionChainId !== undefined) {
          showSuccessToastr(t("Action chain scheduled for {count} systems", { count: response.data.scheduledSystems }));
        } else {
          showErrorToastr(t("No action chain was scheduled, all systems were skipped"));
        }
      })
      .catch(Network.showResponseErrorToastr);

  const reasonText = (reason: string) =>
    reason === "outside_maintenance_window"
      ? t("Outside of its maintenance window; see the system history")
      : t("Not a Salt minion");

  const initialValues: RunValues = { earliest: localizedMoment(), systemIds: [], groupIds: [] };

  return (
    <Panel headingLevel="h2" title={t("Run {label}", { label: props.template.label })}>
      <p>
        {t(
          "Running a template requires access to all chosen systems, including the current members of the chosen groups. To run a template regularly, create a recurring action on the system, system group or organization page."
        )}
      </p>
      <ol>
        {props.template.steps.map((step, index) => (
          <li key={index}>{describeStep(step)}</li>
        ))}
      </ol>
      {props.template.modifiedBy && <p>{t("Last modified by {user}", { user: props.template.modifiedBy })}</p>}
      <Form initialValues={initialValues} onSubmit={run} labelClass="col-md-3" divClass="col-md-6">
        {({ values, isSubmitting }) => (
          <>
            <Field name="earliest" label={t("Earliest execution")} as={Field.DateTimePicker} />
            <Field
              name="systemIds"
              label={t("Systems")}
              as={Field.Select}
              isMulti
              options={props.targets.systems.map((system) => ({ value: system.id, label: system.name }))}
              placeholder={t("Search for systems...")}
              emptyText={t("No Salt minions found")}
            />
            <Field
              name="groupIds"
              label={t("System groups")}
              as={Field.Select}
              isMulti
              options={props.targets.groups.map((group) => ({ value: group.id, label: group.name }))}
              placeholder={t("Search for system groups...")}
              emptyText={t("No system groups found")}
            />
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
                <SubmitButton
                  id="run-template"
                  className="btn-primary"
                  icon="fa-play"
                  text={t("Run")}
                  disabled={isSubmitting || (values.systemIds.length === 0 && values.groupIds.length === 0)}
                />
              </div>
            </div>
          </>
        )}
      </Form>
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
          "An action chain template is a reusable list of steps. When you run it, you choose the systems and system groups; it schedules a new action chain and the template stays unchanged."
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
          onSave={(changes) => save(view.template, changes)}
          onCancel={() => setView({ name: "list" })}
          onInvalid={(message) => showErrorToastr(message)}
        />
      )}
      {view.name === "run" && (
        <RunTemplate template={view.template} targets={targets} onDone={() => setView({ name: "list" })} />
      )}
    </TopPanel>
  );
};

export default ActionChainTemplates;
