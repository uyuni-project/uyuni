/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ReactNode, useState } from "react";

import { AsyncButton, LinkButton } from "components/buttons";
import { FromNow, HumanDateTime } from "components/datetime";
import withPageWrapper from "components/general/with-page-wrapper";
import { Check, Form, Label, Password, Select, Text } from "components/input";
import { Panel } from "components/panels/Panel";
import { TopPanel } from "components/panels/TopPanel";
import { MessagesContainer, showSuccessToastr } from "components/toastr/toastr";

import Network, { JsonResult } from "utils/network";

import { UserDetailsData, UserDetailsModel } from "./user-details.types";

const ENDPOINT = "/rhn/manager/api/account/user-details";
const CHANGE_EMAIL_URL = "/rhn/account/ChangeEmail.do";
// Same limit as the user details form validation
const NAME_MAX_LENGTH = 128;

const toModel = (details: UserDetailsData): UserDetailsModel => ({
  prefix: details.prefix,
  firstNames: details.firstNames,
  lastName: details.lastName,
  title: details.title ?? "",
  usePam: details.usePam,
  desiredpassword: "",
  desiredpasswordConfirm: "",
});

type Props = {
  details: UserDetailsData;
};

const UserDetails = (props: Props) => {
  const [details, setDetails] = useState(props.details);
  const [model, setModel] = useState(toModel(props.details));

  const update = () =>
    Network.post(ENDPOINT, model)
      .then((response: JsonResult<UserDetailsData>) => {
        setDetails(response.data);
        setModel(toModel(response.data));
        showSuccessToastr(response.messages);
      })
      .catch(Network.showResponseErrorToastr);

  const staticRow = (label: string, value: ReactNode, id?: string) => (
    <div className="row">
      <Label name={label} className="col-lg-3" />
      <div id={id} className="col-lg-6 form-control-static">
        {value}
      </div>
    </div>
  );

  return (
    <TopPanel title={t("My Account")} icon="fa-user" helpUrl="reference/home/user-account-my-account.html">
      <MessagesContainer />
      <Panel headingLevel="h4" title={t("Personal Info")}>
        <p>
          {t(
            "Please enter your information in the form provided below. Entries marked with an asterisk (*) are <strong>required</strong>.",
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
          {details.showPam && (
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
          )}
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
                <LinkButton className="btn-tertiary" icon="fa-pencil" title={t("Edit Email")} href={CHANGE_EMAIL_URL} />
              </>
            ) : (
              <LinkButton
                className="btn-default btn-sm"
                icon="fa-plus"
                text={t("Add Email Address")}
                href={CHANGE_EMAIL_URL}
              />
            )
          )}
          {staticRow(t("Created"), <HumanDateTime value={details.created} />)}
          {staticRow(t("Last Sign In"), details.lastLoggedIn ? <FromNow value={details.lastLoggedIn} /> : t("(never)"))}
          <div className="row">
            <div className="col-sm-offset-3 offset-sm-3 col-sm-6">
              <AsyncButton
                type="submit"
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
    </TopPanel>
  );
};

export default withPageWrapper(UserDetails);
