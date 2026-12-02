/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect } from "react";

import { productName } from "core/user-preferences";

import withPageWrapper from "components/general/with-page-wrapper";
import { TopPanel } from "components/panels/TopPanel";
import { MessagesContainer, showSuccessToastr } from "components/toastr/toastr";

import { AddressData } from "./addresses.types";

const EDIT_ADDRESS_URL = "/rhn/manager/account/edit-address";

const isBlank = (value: string | null) => !value || value.trim() === "";

type Props = {
  address: AddressData;
  flashMessage: string | null;
};

const Addresses = ({ address, flashMessage }: Props) => {
  useEffect(() => {
    if (flashMessage) {
      showSuccessToastr(flashMessage);
    }
  }, [flashMessage]);

  const isFilledIn = !isBlank(address.city) && !isBlank(address.zip);

  return (
    <TopPanel title={t("Addresses")} icon="fa-user" helpUrl="reference/users/users-menu.html">
      <MessagesContainer />
      <p>{t("Addresses associated with your {productName} account are listed below.", { productName })}</p>
      <strong>{t("Mailing Address")}</strong>
      {isFilledIn ? (
        <>
          <address>
            {address.address1}
            <br />
            {!isBlank(address.address2) && (
              <>
                {address.address2}
                <br />
              </>
            )}
            {address.city}
            {!isBlank(address.state) && `, ${address.state}`} {address.zip}
            <br />
            {t("Phone")}: {address.phone}
            <br />
            {!isBlank(address.fax) && (
              <>
                {t("Fax")}: {address.fax}
                <br />
              </>
            )}
          </address>
          <a className="btn btn-default" href={EDIT_ADDRESS_URL}>
            {t("Edit")}
          </a>
        </>
      ) : (
        <>
          <div className="alert alert-info">{t("Address not filled in")}</div>
          <a className="btn btn-default" href={EDIT_ADDRESS_URL}>
            {t("Add address")}
          </a>
        </>
      )}
    </TopPanel>
  );
};

export default withPageWrapper(Addresses);
