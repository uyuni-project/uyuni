/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Component } from "react";

import SpaRenderer from "core/spa/spa-renderer";

import { Button, SubmitButton } from "components/buttons";
import { DEPRECATED_Select } from "components/input";
import { DEPRECATED_Check } from "components/input/check/DEPRECATED_Check";
import { Form } from "components/input/form/Form";
import { Password } from "components/input/password/Password";
import { Text } from "components/input/text/Text";
import { Messages } from "components/messages/messages";
import { TopPanel } from "components/panels/TopPanel";
import Validation from "components/validation";

import { Utils } from "utils/functions";
import Network from "utils/network";

import { ImageStoreFileTypes } from "./image-store-file-types";

// See java/core/src/main/resources/com/suse/manager/webui/templates/content_management/edit-store.jade
declare global {
  interface Window {
    storeId?: any;
  }
}

const typeMap = {
  registry: "Registry",
  os_image: "OS Image",
};

const messageMap = {
  // Nothing for now
};

type Props = Record<never, never>;

type State = {
  storeTypes: string[];
  model: any;
  messages: any;
  initLabel?: any;
  isInvalid?: boolean;
};

class CreateImageStore extends Component<Props, State> {
  defaultModel: any;

  constructor(props: Props) {
    super(props);
    this.defaultModel = {
      storeType: "registry",
      useCredentials: false,
    };

    this.state = {
      storeTypes: ["registry", "os_image"],
      model: Object.assign({}, this.defaultModel),
      messages: [],
    };

    if (this.isEdit()) {
      this.setValues(window.storeId);
    }
  }

  isEdit() {
    return window.storeId ? true : false;
  }

  setValues = (id) => {
    Network.get("/rhn/manager/api/cm/imagestores/" + id).then((res) => {
      if (res.success) {
        const data = res.data;
        this.setState({
          model: data,
          initLabel: data.label,
        });
      } else {
        window.location.href = "/rhn/manager/cm/imagestores/create";
      }
    });
  };

  isLabelUnique = (label) => {
    if (this.state.initLabel && this.state.initLabel === label) {
      return true;
    }

    return Network.get("/rhn/manager/api/cm/imagestores/find/" + label)
      .then((res) => !res.success)
      .catch(() => false);
  };

  onUpdate = (model) => {
    if (!this.isEdit()) {
      return false;
    }

    model.label = model.label.trim();
    if (model.storeType !== "os_image") {
      model.uri = model.uri?.trim();
    }
    return Network.post("/rhn/manager/api/cm/imagestores/update/" + window.storeId, model)
      .then((data) => {
        if (data.success) {
          Utils.urlBounce("/rhn/manager/cm/imagestores");
        } else {
          this.setMessages(data.messages);
        }
      })
      .catch(this.handleError);
  };

  onCreate = (model) => {
    if (this.isEdit()) {
      return false;
    }

    model.label = model.label.trim();
    if (model.storeType !== "os_image") {
      model.uri = model.uri?.trim();
    }
    return Network.post("/rhn/manager/api/cm/imagestores/create", model)
      .then((data) => {
        if (data.success) {
          Utils.urlBounce("/rhn/manager/cm/imagestores");
        } else {
          this.setMessages(data.messages);
        }
      })
      .catch(this.handleError);
  };

  setMessages = (messages) => {
    this.setState({
      messages: (
        <Messages
          items={messages.map((msg) => {
            return { severity: "error", text: messageMap[msg] ?? msg };
          })}
        />
      ),
    });
  };

  handleError = (error) => {
    const response = error?.responseJSON ?? error;
    if (response?.messages?.length) {
      this.setMessages(response.messages);
    } else {
      this.setState({ messages: <Messages items={Network.responseErrorMessage(error)} /> });
    }
  };

  onFormChange = (model) => {
    this.setState({
      model: model,
    });
  };

  onValidate = (isValid) => {
    this.setState({
      isInvalid: !isValid,
    });
  };

  clearFields = () => {
    this.setState({
      model: Object.assign({}, this.defaultModel),
    });
  };

  renderTypeInputs(type) {
    switch (type) {
      case "registry":
        return [
          <DEPRECATED_Check
            key="useCredentials"
            name="useCredentials"
            label={t("Use credentials")}
            divClass="col-md-6 col-md-offset-3 offset-md-3"
          />,
          <Text
            key="username"
            name="username"
            label={t("Username")}
            labelClass="col-md-3"
            divClass="col-md-6"
            disabled={!this.state.model.useCredentials}
            required
          />,
          <Password
            key="password"
            name="password"
            label={t("Password")}
            labelClass="col-md-3"
            divClass="col-md-6"
            disabled={!this.state.model.useCredentials}
            required
          />,
        ];
      case "os_image":
        // No type-specific input for Kiwi image store
        return [];
      default:
        return <div>If you see this please report a bug.</div>;
    }
  }

  renderButtons() {
    const buttons = [
      <Button
        key="clear-btn"
        id="clear-btn"
        className="btn-default"
        text={t("Clear fields")}
        handler={this.clearFields}
      />,
    ];

    if (this.isEdit()) {
      buttons.unshift(
        <SubmitButton
          key="update-btn"
          id="update-btn"
          className="btn-primary me-4"
          text={t("Update")}
          disabled={this.state.isInvalid}
        />
      );
    } else {
      buttons.unshift(
        <SubmitButton
          key="create-btn"
          id="create-btn"
          className="btn-primary me-4"
          text={t("Create")}
          disabled={this.state.isInvalid}
        />
      );
    }

    return buttons;
  }

  render() {
    const isOSImage = this.state.model.storeType === "os_image";
    const isOSImageEdit = this.isEdit() && isOSImage;

    return (
      <TopPanel
        title={this.isEdit() ? t("Edit Image Store: '" + this.state.initLabel + "'") : t("Create Image Store")}
        icon="fa fa-pencil"
      >
        {this.state.messages}
        <Form
          model={this.state.model}
          className="image-store-form"
          onChange={this.onFormChange}
          onSubmit={(e) => {
            if (isOSImageEdit) {
              return undefined;
            }
            return this.isEdit() ? this.onUpdate(e) : this.onCreate(e);
          }}
          onValidate={this.onValidate}
        >
          <DEPRECATED_Select
            labelClass="col-md-3"
            divClass="col-md-6"
            label={t("Store Type")}
            name="storeType"
            required
            disabled={this.isEdit()}
            options={this.state.storeTypes.map((k) => ({ value: k, label: typeMap[k] }))}
          />
          <Text
            name="label"
            label={t("Label")}
            required
            disabled={isOSImageEdit}
            validators={
              isOSImage
                ? [Validation.matches(/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/), this.isLabelUnique]
                : this.isLabelUnique
            }
            invalidHint={
              isOSImage
                ? t(
                    "The label must start with a letter or number, may only contain letters, numbers, dots, underscores or dashes, and be at most 64 characters long."
                  )
                : t("Label is required and must be unique.")
            }
            hint={
              isOSImage && !this.isEdit() ? (
                <span>
                  {t("The store is created in the local directory")}{" "}
                  <code>{"/srv/www/os-images/<orgid>-<label>/"}</code>
                </span>
              ) : undefined
            }
            labelClass="col-md-3"
            divClass="col-md-6"
          />
          {!isOSImage && (
            <Text
              name="uri"
              label={t("Store URI")}
              required
              hint={
                <span>
                  The URI to the store's API endpoint (without scheme - use 'registry.suse.com' instead of
                  'https://registry.suse.com')
                </span>
              }
              labelClass="col-md-3"
              divClass="col-md-6"
            />
          )}
          {this.renderTypeInputs(this.state.model.storeType)}
          {!isOSImageEdit && (
            <div className="row">
              <div className="col-md-offset-3 offset-md-3 col-md-6">{this.renderButtons()}</div>
            </div>
          )}
        </Form>
        {isOSImageEdit && <ImageStoreFileTypes storeId={window.storeId} isDefault={!!this.state.model.isDefault} />}
      </TopPanel>
    );
  }
}

export const renderer = () =>
  SpaRenderer.renderNavigationReact(<CreateImageStore />, document.getElementById("image-store-edit"));
