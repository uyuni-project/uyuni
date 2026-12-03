/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { ReactNode, useEffect, useState } from "react";

import { AsyncButton } from "components/buttons";
import withPageWrapper from "components/general/with-page-wrapper";
import { Check, Form, Label, Radio } from "components/input";
import { Panel } from "components/panels/Panel";
import { MessagesContainer, showInfoToastr, showSuccessToastr } from "components/toastr/toastr";

import Network from "utils/network";

import { ChannelDetailsData, ChannelDetailsModel, ChannelUpdateMessage } from "./channel-details.types";

const ENDPOINT = "/rhn/manager/api/channels/details";
const DETAILS_URL = "/rhn/manager/channels/details";

type RowProps = {
  label: string;
  children: ReactNode;
};

const Row = ({ label, children }: RowProps) => (
  <div className="row">
    <label className="col-lg-3 text-end">{label}</label>
    <div className="col-lg-6">{children}</div>
  </div>
);

const orNone = (value: string | null, none = t("(none)")) => (value ? value : none);

type Props = {
  channel: ChannelDetailsData;
  flashMessage: ChannelUpdateMessage | null;
};

const ChannelDetails = ({ channel, flashMessage }: Props) => {
  const [model, setModel] = useState<ChannelDetailsModel>({
    global: channel.globallySubscribable ? "all" : "selected",
    gpgCheck: channel.gpgCheck,
  });

  useEffect(() => {
    if (flashMessage) {
      // Wrapped in one element: the rich text is an array of nodes, which the toastr would show as separate messages
      showSuccessToastr(
        <span>
          {t("Channel <strong>{name}</strong> updated.", {
            name: flashMessage.channelName,
            strong: (text) => <strong>{text}</strong>,
          })}
        </span>
      );
      if (flashMessage.perUserRestriction) {
        showInfoToastr(t("Per-User subscription restrictions may be applied in the Subscribers tab"));
      }
    }
  }, [flashMessage]);

  const update = () =>
    Network.post(ENDPOINT, { cid: channel.cid, ...model })
      .then(() => {
        window.location.href = `${DETAILS_URL}?cid=${channel.cid}`;
      })
      .catch(Network.showResponseErrorToastr);

  const autoSync = channel.autoSync ? t("Enabled") : t("Disabled");

  return (
    <>
      <MessagesContainer />
      <Form model={model} onChange={(newModel) => setModel({ ...newModel })} className="form-horizontal">
        <Panel headingLevel="h2" title={t("Basic Channel Details")}>
          <Row label={t("Channel Name")}>{channel.name}</Row>
          <Row label={t("Channel Label")}>{channel.label}</Row>
          <Row label={t("Parent Channel")}>
            {channel.parentChannel ? (
              <a href={`${DETAILS_URL}?cid=${channel.parentChannel.id}`}>
                {channel.parentChannel.name} <i className="fa fa-angle-right" />
              </a>
            ) : (
              t("(none)")
            )}
          </Row>
          <Row label={t("Repository Checksum Type")}>{orNone(channel.checksumType)}</Row>
          <Row label={t("Architecture")}>{channel.archName}</Row>
          <Row label={t("Summary")}>{channel.summary}</Row>
          <Row label={t("Description")}>{orNone(channel.description)}</Row>
          <Row label={t("Channel Entitlement Name")}>{channel.channelFamily}</Row>
          <Row label={t("Last Modified")}>{channel.lastModified}</Row>
          <Row label={t("Last Repo Build")}>{orNone(channel.repoLastBuild)}</Row>
          <Row label={t("Automatic Repository Synchronization")}>{autoSync}</Row>
          <Row label={t("Repo Cache Status")}>{channel.repoStatus}</Row>
          <Row label={t("Packages")}>
            <a href={`/rhn/channels/ChannelPackages.do?cid=${channel.cid}`}>
              {channel.packageCount} <i className="fa fa-angle-right" />
            </a>
          </Row>
          <Radio
            name="global"
            label={t("Per-User Subscription Restrictions")}
            labelClass="col-lg-3"
            divClass="col-lg-6"
            items={[
              {
                label: t("All users within your organization may subscribe to this channel."),
                value: "all",
                disabled: !channel.hasAccess,
              },
              {
                label: t("Only selected users within your organization may subscribe to this channel."),
                value: "selected",
                disabled: !channel.hasAccess,
              },
            ]}
          />
          <Row label={t("Systems Subscribed")}>
            <a href={`/rhn/channels/ChannelSubscribers.do?cid=${channel.cid}`}>
              {channel.systemsSubscribed} <i className="fa fa-angle-right" />
            </a>
          </Row>
          <Row label={t("AppStreams")}>
            <a href={`/rhn/channels/AppStreams.do?cid=${channel.cid}`}>
              {channel.systemsSubscribed} <i className="fa fa-angle-right" />
            </a>
          </Row>
        </Panel>
        <Panel headingLevel="h2" title={t("Contact/Support Information")}>
          <Row label={t("Maintainer Name")}>{channel.maintainerName}</Row>
          <Row label={t("Maintainer Contact Information")}>
            <div className="input-group">
              <span className="input-group-addon input-group-text">{t("Email Address")}</span>
              <div className="form-control">{channel.maintainerEmail}</div>
            </div>
          </Row>
          <div className="row">
            <div className="col-lg-offset-3 offset-lg-3 col-lg-6">
              <div className="input-group">
                <span className="input-group-addon input-group-text">{t("Phone Number")}</span>
                <div className="form-control">{channel.maintainerPhone}</div>
              </div>
            </div>
          </div>
          <Row label={t("Support Policy")}>{channel.supportPolicy}</Row>
        </Panel>
        <Panel headingLevel="h2" title={t("Security: GPG")}>
          <Row label={t("GPG key URL")}>{orNone(channel.gpgKeyUrl, t("(none entered)"))}</Row>
          <Row label={t("GPG key ID")}>{orNone(channel.gpgKeyId, t("(none entered)"))}</Row>
          <Row label={t("GPG key Fingerprint")}>{orNone(channel.gpgKeyFingerprint, t("(none entered)"))}</Row>
          <div className="row">
            <Label name={t("Enable GPG Check")} htmlFor="gpgCheck" className="col-lg-3" />
            <div className="col-lg-6">
              <Check
                id="gpgCheck"
                name="gpgCheck"
                checked={model.gpgCheck}
                disabled={!channel.hasAccess}
                onChange={(gpgCheck) => setModel((oldModel) => ({ ...oldModel, gpgCheck }))}
              />
            </div>
          </div>
        </Panel>
        {channel.hasAccess && (
          <div className="row">
            <div className="col-lg-offset-3 offset-lg-3 col-lg-6">
              <AsyncButton id="update" className="btn-primary" text={t("Update")} action={update} />
            </div>
          </div>
        )}
      </Form>
    </>
  );
};

export default withPageWrapper(ChannelDetails);
