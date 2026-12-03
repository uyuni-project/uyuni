/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import withPageWrapper from "components/general/with-page-wrapper";
import { MessagesContainer } from "components/toastr/toastr";

import { ChangeEmailData } from "../../account/ChangeEmail/change-email.types";
import { ChangeEmailForm } from "../../account/ChangeEmail/change-email-form";

const ENDPOINT = "/rhn/manager/api/users/change-email";

type Props = {
  details: ChangeEmailData;
};

// The header and the tabs are rendered by the server
const UsersChangeEmail = ({ details }: Props) => (
  <>
    <MessagesContainer />
    <h2>{t("Change Email Address")}</h2>
    <p>{t("Please enter your new email address below.")}</p>
    <ChangeEmailForm
      details={details}
      endpoint={ENDPOINT}
      sendUid
      labelClass="col-lg-3"
      divClass="col-lg-6"
      buttonDivClass="col-lg-offset-3 offset-lg-3 col-lg-6"
    />
  </>
);

export default withPageWrapper(UsersChangeEmail);
