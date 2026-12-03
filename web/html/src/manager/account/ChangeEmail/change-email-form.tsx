/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useState } from "react";

import { AsyncButton } from "components/buttons";
import { Form, Text } from "components/input";
import { clearToastr, showSuccessToastr } from "components/toastr/toastr";

import Network, { JsonResult } from "utils/network";

import { ChangeEmailData } from "./change-email.types";

type Props = {
  details: ChangeEmailData;
  endpoint: string;
  // The user id is only sent from the user administration page
  sendUid?: boolean;
  labelClass: string;
  divClass: string;
  buttonDivClass: string;
};

export const ChangeEmailForm = (props: Props) => {
  const [model, setModel] = useState({ email: props.details.email });

  const update = () => {
    const body: { email: string; uid?: number } = props.sendUid ? { ...model, uid: props.details.uid } : model;
    // Do not keep the messages of a previous attempt next to the new ones
    clearToastr();
    return Network.post(props.endpoint, body)
      .then((response: JsonResult<unknown>) => showSuccessToastr(response.messages))
      .catch(Network.showResponseErrorToastr);
  };

  return (
    <Form model={model} onChange={(newModel) => setModel({ ...newModel })}>
      <Text
        name="email"
        label={t("Email Address")}
        maxLength={props.details.maxEmailLength}
        labelClass={props.labelClass}
        divClass={props.divClass}
      />
      <div className="row">
        <div className={props.buttonDivClass}>
          <AsyncButton id="update" className="btn-primary" text={t("Update")} action={update} />
        </div>
      </div>
    </Form>
  );
};
