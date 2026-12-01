/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Button, SubmitButton } from "components/buttons";
import { Field, Form } from "components/formik";
import { Panel } from "components/panels/Panel";

import { Step, StepType, Targets, Template } from "./action-chain-templates.types";
import { emptyFormStep, FormStep, mixesTransactionalModes, stepTypeLabels, toFormStep, toStep } from "./step-model";

export type TemplateChanges = {
  label: string;
  steps: Step[];
  systemIds: number[];
  groupIds: number[];
};

type FormValues = {
  label: string;
  steps: FormStep[];
  systemIds: number[];
  groupIds: number[];
  newStepType: StepType;
};

type Props = {
  template?: Template;
  targets: Targets;
  onSave: (changes: TemplateChanges) => Promise<unknown>;
  onCancel: () => void;
  onInvalid: (message: string) => void;
};

const StepFields = ({ step, index }: { step: FormStep; index: number }) => {
  const name = (field: keyof FormStep) => `steps.${index}.${field}`;
  switch (step.type) {
    case "apply_states":
      return (
        <>
          <Field name={name("states")} label={t("States")} required placeholder={t("Comma separated state names")} />
          <Field
            name={name("pillar")}
            label={t("Pillar data (JSON)")}
            as={Field.TextArea}
            rows={4}
            placeholder={'{"key": "value"}'}
          />
          <Field name={name("transactional_update")} label={t("Use transactional update")} as={Field.Check} />
        </>
      );
    case "script":
      return (
        <>
          <Field name={name("label")} label={t("Label")} required />
          <Field name={name("script")} label={t("Script")} as={Field.TextArea} rows={6} required />
          <Field name={name("username")} label={t("Run as user")} required />
          <Field name={name("groupname")} label={t("Run as group")} required />
          <Field name={name("timeout")} label={t("Timeout (seconds)")} type="number" required />
          <Field name={name("transactional_update")} label={t("Use transactional update")} as={Field.Check} />
        </>
      );
    case "packages":
      return (
        <>
          <Field
            name={name("mode")}
            label={t("Action")}
            as={Field.Select}
            options={[
              { value: "installed", label: t("Install") },
              { value: "removed", label: t("Remove") },
              { value: "latest", label: t("Install or update to the latest version") },
            ]}
          />
          <Field
            name={name("packages")}
            label={t("Packages")}
            as={Field.TextArea}
            rows={4}
            required
            placeholder={
              step.mode === "latest"
                ? t("One package per line: name [architecture]")
                : t("One package per line: name architecture version release [epoch]")
            }
          />
        </>
      );
    default:
      return null;
  }
};

const TemplateEdit = (props: Props) => {
  const typeLabels = stepTypeLabels();
  const typeOptions = Object.entries(typeLabels).map(([value, label]) => ({ value, label }));
  const initialValues: FormValues = {
    label: props.template?.label ?? "",
    steps: props.template?.steps.map(toFormStep) ?? [],
    systemIds: props.template?.systemIds ?? [],
    groupIds: props.template?.groupIds ?? [],
    newStepType: "apply_states",
  };

  const onSubmit = (values: FormValues) => {
    let steps: Step[];
    try {
      steps = values.steps.map(toStep);
    } catch (error) {
      props.onInvalid((error as Error).message);
      return Promise.resolve();
    }
    return props.onSave({
      label: values.label,
      steps,
      systemIds: values.systemIds,
      groupIds: values.groupIds,
    });
  };

  return (
    <Form initialValues={initialValues} onSubmit={onSubmit} labelClass="col-md-3" divClass="col-md-6">
      {({ values, setFieldValue, isSubmitting }) => {
        const moveStep = (from: number, to: number) => {
          const steps = [...values.steps];
          const [moved] = steps.splice(from, 1);
          steps.splice(to, 0, moved);
          setFieldValue("steps", steps);
        };
        return (
          <>
            <Panel headingLevel="h2" title={t("Template")}>
              <Field name="label" label={t("Label")} required />
              <Field
                name="systemIds"
                label={t("Target systems")}
                as={Field.Select}
                isMulti
                options={props.targets.systems.map((system) => ({ value: system.id, label: system.name }))}
                placeholder={t("Search for systems...")}
                emptyText={t("No Salt minions found")}
              />
              <Field
                name="groupIds"
                label={t("Target system groups")}
                as={Field.Select}
                isMulti
                options={props.targets.groups.map((group) => ({ value: group.id, label: group.name }))}
                placeholder={t("Search for system groups...")}
                emptyText={t("No system groups found")}
              />
            </Panel>
            {mixesTransactionalModes(values.steps) && (
              <div className="alert alert-warning" role="alert">
                {t(
                  "Steps that use transactional update and steps that do not follow each other without a reboot in between. This may cause problems on transactional systems."
                )}
              </div>
            )}
            {values.steps.map((step, index) => (
              <Panel
                key={index}
                headingLevel="h3"
                title={t("Step {number}: {type}", { number: index + 1, type: typeLabels[step.type] })}
                buttons={
                  <div className="btn-group">
                    <Button
                      className="btn-default btn-sm"
                      icon="fa-arrow-up"
                      title={t("Move up")}
                      disabled={index === 0}
                      handler={() => moveStep(index, index - 1)}
                    />
                    <Button
                      className="btn-default btn-sm"
                      icon="fa-arrow-down"
                      title={t("Move down")}
                      disabled={index === values.steps.length - 1}
                      handler={() => moveStep(index, index + 1)}
                    />
                    <Button
                      className="btn-default btn-sm"
                      icon="fa-trash"
                      title={t("Remove step")}
                      handler={() =>
                        setFieldValue(
                          "steps",
                          values.steps.filter((_, other) => other !== index)
                        )
                      }
                    />
                  </div>
                }
              >
                <StepFields step={step} index={index} />
              </Panel>
            ))}
            <Panel headingLevel="h3" title={t("Add a step")}>
              <Field name="newStepType" label={t("Step type")} as={Field.Select} options={typeOptions}>
                <Button
                  className="btn-default"
                  icon="fa-plus"
                  text={t("Add")}
                  handler={() => setFieldValue("steps", [...values.steps, emptyFormStep(values.newStepType)])}
                />
              </Field>
            </Panel>
            <div className="btn-group pull-right">
              <Button className="btn-default" text={t("Cancel")} handler={props.onCancel} />
              <SubmitButton
                className="btn-primary"
                icon="fa-floppy-o"
                text={props.template ? t("Update") : t("Create")}
                disabled={isSubmitting || values.steps.length === 0}
              />
            </div>
          </>
        );
      }}
    </Form>
  );
};

export default TemplateEdit;
