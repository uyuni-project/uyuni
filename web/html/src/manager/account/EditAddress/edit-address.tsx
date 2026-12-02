/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useState } from "react";

import { AsyncButton } from "components/buttons";
import withPageWrapper from "components/general/with-page-wrapper";
import { Form, Label, Select, Text } from "components/input";
import { Panel } from "components/panels/Panel";
import { TopPanel } from "components/panels/TopPanel";
import { MessagesContainer } from "components/toastr/toastr";

import Network from "utils/network";

import { EditAddressData, EditAddressModel } from "./edit-address.types";

const ENDPOINT = "/rhn/manager/api/account/edit-address";
const ADDRESSES_URL = "/rhn/manager/account/addresses";
// Same limits as the edit address form validation
const PHONE_MAX_LENGTH = 32;
const ADDRESS_MAX_LENGTH = 128;
const STATE_MAX_LENGTH = 64;
const ZIP_MAX_LENGTH = 64;
// The state is required for these countries
const STATE_REQUIRED_COUNTRIES = ["US", "CA"];

const toModel = (address: EditAddressData): EditAddressModel => ({
  phone: address.phone ?? "",
  fax: address.fax ?? "",
  address1: address.address1 ?? "",
  address2: address.address2 ?? "",
  city: address.city ?? "",
  state: address.state ?? "",
  zip: address.zip ?? "",
  country: address.country ?? "",
});

type Props = {
  address: EditAddressData;
};

const EditAddress = ({ address }: Props) => {
  const [model, setModel] = useState(toModel(address));

  const countryOptions = [{ label: t("-- Select Country --"), value: "" }, ...address.countries];

  const update = () =>
    Network.post(ENDPOINT, model)
      .then(() => {
        window.location.href = ADDRESSES_URL;
      })
      .catch(Network.showResponseErrorToastr);

  return (
    <TopPanel title={t("Addresses")} icon="fa-user">
      <MessagesContainer />
      <Panel headingLevel="h4" title={t("Mailing Address Record:")}>
        <p>
          {t(
            "Please enter your information in the form provided below.  Entries marked with an asterisk (*) are <strong>required</strong>.",
            {
              strong: (text) => <strong>{text}</strong>,
            }
          )}
        </p>
        <hr />
        <Form model={model} onChange={(newModel) => setModel({ ...newModel })}>
          <Text
            name="phone"
            label={t("Phone")}
            required
            maxLength={PHONE_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text name="fax" label={t("FAX")} maxLength={PHONE_MAX_LENGTH} labelClass="col-lg-3" divClass="col-lg-6" />
          <Text
            name="address1"
            label={t("Address")}
            required
            maxLength={ADDRESS_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text name="address2" maxLength={ADDRESS_MAX_LENGTH} divClass="col-sm-offset-3 offset-sm-3 col-lg-6" />
          <Text
            name="city"
            label={t("City")}
            required
            maxLength={ADDRESS_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text
            name="state"
            label={t("State/Province")}
            required={STATE_REQUIRED_COUNTRIES.includes(model.country)}
            hint={t("(required for US or Canada)")}
            maxLength={STATE_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <Text
            name="zip"
            label={t("Zipcode")}
            required
            maxLength={ZIP_MAX_LENGTH}
            labelClass="col-lg-3"
            divClass="col-lg-6"
          />
          <div className="row">
            <Label name={t("Country")} htmlFor="country" required className="col-lg-3" />
            <div className="col-lg-6">
              <Select
                name="country"
                options={countryOptions}
                value={model.country}
                onChange={(country) => setModel((oldModel) => ({ ...oldModel, country: country as string }))}
              />
            </div>
          </div>
          <div className="row">
            <div className="col-sm-offset-3 offset-sm-3 col-sm-6">
              <AsyncButton id="update" className="btn-primary" text={t("Update")} action={update} />
            </div>
          </div>
        </Form>
      </Panel>
    </TopPanel>
  );
};

export default withPageWrapper(EditAddress);
