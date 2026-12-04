/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ReactNode, useEffect, useState } from "react";

import { productName } from "core/user-preferences";

import { AsyncButton, LinkButton } from "components/buttons";
import { FromNow, HumanDateTime } from "components/datetime";
import withPageWrapper from "components/general/with-page-wrapper";
import { Check, Form, Label, Password, Select, Text } from "components/input";
import { CheckInput } from "components/input/check/CheckInput";
import { Panel } from "components/panels/Panel";
import { MessagesContainer, showErrorToastr, showSuccessToastr } from "components/toastr/toastr";

import Network, { JsonResult } from "utils/network";

import { Role, UpdateResult, UsersUserDetailsData, UsersUserDetailsModel } from "./users-user-details.types";

const ENDPOINT = "/rhn/manager/api/users/user-details";
const CHANGE_EMAIL_URL = "/rhn/manager/users/change-email";
// Same limit as the user details form validation (userDetailsForm.xsd)
const NAME_MAX_LENGTH = 128;

const selectedRoles = (details: UsersUserDetailsData) =>
  [...details.adminRoles, ...details.rbacRoles].filter((role) => role.selected).map((role) => role.value);

const toModel = (details: UsersUserDetailsData): UsersUserDetailsModel => ({
  prefix: details.prefix,
  firstNames: details.firstNames,
  lastName: details.lastName,
  title: details.title ?? "",
  usePam: details.usePam,
  readonly: details.readonly,
  desiredpassword: "",
  desiredpasswordConfirm: "",
  roles: selectedRoles(details),
});

type Props = {
  details: UsersUserDetailsData;
  // The error of a failed deletion, deactivation or reactivation of the user
  flashMessage: string | null;
};

const UsersUserDetails = (props: Props) => {
  const [details, setDetails] = useState(props.details);
  const [model, setModel] = useState(toModel(props.details));

  useEffect(() => {
    if (props.flashMessage) {
      showErrorToastr(props.flashMessage);
    }
  }, [props.flashMessage]);

  const update = () =>
    Network.post(ENDPOINT, { uid: details.uid, ...model })
      .then((response: JsonResult<UpdateResult>) => {
        if (response.data.redirectUrl) {
          // The user can't see this page anymore
          window.location.href = response.data.redirectUrl;
          return;
        }
        setDetails(response.data.details);
        setModel(toModel(response.data.details));
        showSuccessToastr(response.messages);
      })
      .catch(Network.showResponseErrorToastr);

  const toggleRole = (value: string, checked: boolean) =>
    setModel((oldModel) => ({
      ...oldModel,
      roles: checked ? [...oldModel.roles, value] : oldModel.roles.filter((role) => role !== value),
    }));

  const staticRow = (label: string, value: ReactNode, id?: string) => (
    <div className="row">
      <Label name={label} className="col-lg-3" />
      <div id={id} className="col-lg-6 form-control-static">
        {value}
      </div>
    </div>
  );

  const roleRow = (label: string, roles: Role[]) => (
    <div className="row">
      <Label name={label} className="col-lg-3" />
      <div className="col-lg-6">
        {roles.map((role) => (
          <div className="checkbox" key={role.value}>
            <label>
              <CheckInput
                name={`role_${role.value}`}
                checked={model.roles.includes(role.value)}
                disabled={role.disabled}
                onChange={(checked) => toggleRole(role.value, checked)}
              />
              {role.name}
            </label>
          </div>
        ))}
      </div>
    </div>
  );

  return (
    <>
      <MessagesContainer />
      <Panel headingLevel="h4" title={t("User Details")}>
        <p>
          {t(
            "This user's information may be edited using the form provided below. Entries marked with an asterisk (*) are <strong>required</strong>.",
            { strong: (text) => <strong>{text}</strong> }
          )}
        </p>
        <hr />
        <Form model={model} onChange={(newModel) => setModel({ ...newModel })}>
          {staticRow(t("Username"), details.login, "loginname")}
          <div className="row">
            <Label name={t("Prefix")} htmlFor="prefix" className="col-lg-3" />
            <div className="col-lg-6">
              <Select
                name="prefix"
                options={details.prefixes}
                value={model.prefix}
                onChange={(prefix) => setModel((oldModel) => ({ ...oldModel, prefix: prefix as string }))}
              />
            </div>
          </div>
          <Text
            name="firstNames"
            label={t("First Name")}
            required
            maxLength={NAME_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text
            name="lastName"
            label={t("Last Name")}
            required
            maxLength={NAME_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text
            name="title"
            label={t("Position")}
            maxLength={NAME_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <div className="row">
            <Label name={t("Use PAM")} htmlFor="usePam" className="col-lg-3" />
            <div className="col-lg-6">
              <Check
                id="usePam"
                name="usePam"
                checked={model.usePam}
                onChange={(usePam) => setModel((oldModel) => ({ ...oldModel, usePam }))}
              />
            </div>
          </div>
          <Password
            name="desiredpassword"
            label={t("Password")}
            placeholder="••••••"
            autoComplete="new-password"
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Password
            name="desiredpasswordConfirm"
            label={t("Confirm Password")}
            placeholder="••••••"
            autoComplete="new-password"
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          {staticRow(
            t("Email"),
            details.email ? (
              <>
                {details.email}
                <LinkButton
                  className="btn-tertiary"
                  icon="fa-pencil"
                  title={t("Edit Email")}
                  href={`${CHANGE_EMAIL_URL}?uid=${details.uid}`}
                />
              </>
            ) : (
              <LinkButton
                className="btn-default btn-sm"
                icon="fa-plus"
                text={t("Add Email Address")}
                href={`${CHANGE_EMAIL_URL}?uid=${details.uid}`}
              />
            )
          )}
          {roleRow(t("Administrative Roles"), details.adminRoles)}
          {roleRow(t("Roles"), details.rbacRoles)}
          {details.temporaryRoles &&
            staticRow(
              t("Roles granted temporarily due to external authentication configuration"),
              details.temporaryRoles
            )}
          <div className="row">
            <Label name={t("Read-only API user")} htmlFor="readonly" className="col-lg-3" />
            <div className="col-lg-6">
              <Check
                id="readonly"
                name="readonly"
                checked={model.readonly}
                onChange={(readonly) => setModel((oldModel) => ({ ...oldModel, readonly }))}
              />
              <br />
              <small>
                {t(
                  "Read-only API users are forbidden from the {productName} web interface, and allowed access only to a limited subset of the public API.",
                  { productName }
                )}
              </small>
            </div>
          </div>
          {staticRow(t("Created"), <HumanDateTime value={details.created} />)}
          {staticRow(t("Last Sign In"), details.lastLoggedIn ? <FromNow value={details.lastLoggedIn} /> : t("(never)"))}
          <div className="row">
            <div className="col-lg-offset-3 offset-lg-3 col-lg-6">
              <AsyncButton
                id="update"
                className="btn-primary"
                text={t("Update")}
                disabled={!details.email}
                action={update}
              />
            </div>
          </div>
        </Form>
      </Panel>
    </>
  );
};

export default withPageWrapper(UsersUserDetails);
