/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import withPageWrapper from "components/general/with-page-wrapper";
import { Panel } from "components/panels/Panel";
import { TopPanel } from "components/panels/TopPanel";
import { MessagesContainer } from "components/toastr/toastr";

import { ChangeEmailData } from "./change-email.types";
import { ChangeEmailForm } from "./change-email-form";

const ENDPOINT = "/rhn/manager/api/account/change-email";

type Props = {
  details: ChangeEmailData;
};

const ChangeEmail = ({ details }: Props) => (
  <TopPanel title={t("Change Email Address")} icon="fa-user" helpUrl="reference/home/user-account-change-email.html">
    <MessagesContainer />
    <Panel headingLevel="h3" title={t("Please enter your new email address below.")}>
      <ChangeEmailForm
        details={details}
        endpoint={ENDPOINT}
        labelClass="col-sm-3"
        divClass="col-sm-6"
        buttonDivClass="col-sm-offset-3 offset-sm-3 col-sm-6"
      />
    </Panel>
  </TopPanel>
);

export default withPageWrapper(ChangeEmail);
