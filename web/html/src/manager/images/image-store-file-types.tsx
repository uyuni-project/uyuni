/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { Button, SubmitButton } from "components/buttons";
import { DEPRECATED_Check, DEPRECATED_Select, Form, Text } from "components/input";
import { type MessageType, Messages, Utils as MessagesUtils } from "components/messages/messages";
import { Column } from "components/table/Column";
import { Table } from "components/table/Table";
import { Toggler } from "components/toggler";

import Network from "utils/network";

type Props = {
  storeId: number | string;
  isDefault: boolean;
};

type FileType = {
  extension: string;
  filetype: string;
  comment: string;
  enabled: boolean;
};

type AddFileTypeModel = {
  extension: string;
  filetype: string;
  comment: string;
  enabled: boolean;
};

const fileTypeOptions = ["image", "kernel", "initrd", "sbom"].map((value) => ({ value, label: value }));

const messageMap = {
  not_found: t("Image store cannot be found."),
  not_os_image_store: t("The image store is not an OS image store."),
};

const emptyModel = (): AddFileTypeModel => ({
  extension: "",
  filetype: "image",
  comment: "",
  enabled: true,
});

const toErrorMessages = (response: any): MessageType[] => {
  if (response?.messages?.length) {
    return response.messages.map((msg) => ({ severity: "error", text: messageMap[msg] ?? msg }));
  }
  return MessagesUtils.error(t("An unexpected error occurred."));
};

export function ImageStoreFileTypes({ storeId, isDefault }: Props) {
  const [fileTypes, setFileTypes] = useState<FileType[]>([]);
  const [messages, setMessages] = useState<MessageType[]>([]);
  const [model, setModel] = useState<AddFileTypeModel>(emptyModel());
  const isAdmin = !!window.isAdmin;

  const fileTypesUrl = `/rhn/manager/api/cm/imagestores/${storeId}/filetypes`;

  const handleError = (error: any) => {
    const response = error?.responseJSON ?? error;
    if (response?.messages?.length) {
      setMessages(toErrorMessages(response));
    } else {
      setMessages(Network.responseErrorMessage(error));
    }
  };

  const loadFileTypes = () => {
    return Network.get(fileTypesUrl)
      .then((data) => {
        if (Array.isArray(data)) {
          setFileTypes(data);
          setMessages([]);
        } else {
          setMessages(toErrorMessages(data));
        }
      })
      .catch(handleError);
  };

  useEffect(() => {
    loadFileTypes();
  }, [storeId]);

  const updateFileType = (extension: string, enabled: boolean) =>
    Network.post(`${fileTypesUrl}/update`, { extension, enabled })
      .then((response) => {
        if (response?.success) {
          setMessages([]);
          setFileTypes((prev) =>
            prev.map((fileType) => (fileType.extension === extension ? { ...fileType, enabled } : fileType))
          );
        } else {
          setMessages(toErrorMessages(response));
        }
      })
      .catch(handleError);

  const deleteFileType = (extension: string) =>
    Network.post(`${fileTypesUrl}/delete`, { extension })
      .then((response) => {
        if (response?.success) {
          setMessages([]);
          loadFileTypes();
        } else {
          setMessages(toErrorMessages(response));
        }
      })
      .catch(handleError);

  const addFileType = () => {
    const data = { ...model, extension: model.extension.trim() };
    return Network.post(`${fileTypesUrl}/add`, data)
      .then((response) => {
        if (response?.success) {
          setMessages([]);
          setModel(emptyModel());
          loadFileTypes();
        } else {
          setMessages(toErrorMessages(response));
        }
      })
      .catch(handleError);
  };

  return (
    <div>
      <h3>{t("File Types")}</h3>
      <Messages items={messages} />
      <Table data={fileTypes} identifier={(fileType) => fileType.extension}>
        <Column columnKey="extension" header={t("Extension")} cell={(row) => row.extension} />
        <Column columnKey="filetype" header={t("File type")} cell={(row) => row.filetype} />
        <Column columnKey="comment" header={t("Comment")} cell={(row) => row.comment} />
        <Column
          columnKey="enabled"
          header={t("Enabled")}
          cell={(row) => (
            <span data-testid={`file-type-enabled-${row.extension}`}>
              {isAdmin ? (
                <Toggler
                  value={row.enabled}
                  text={row.enabled ? t("Enabled") : t("Disabled")}
                  handler={(enabled) => updateFileType(row.extension, enabled)}
                />
              ) : (
                <span>{row.enabled ? t("Enabled") : t("Disabled")}</span>
              )}
            </span>
          )}
        />
        {isAdmin && !isDefault && (
          <Column
            columnKey="actions"
            columnClass="text-right"
            headerClass="text-right"
            header={t("Actions")}
            cell={(row) => (
              <Button
                className="btn-default btn-sm"
                icon="fa-trash"
                title={t("Delete")}
                handler={() => deleteFileType(row.extension)}
              />
            )}
          />
        )}
      </Table>
      {isAdmin && (
        <>
          <h3>{t("Add File Type")}</h3>
          <Form model={model} onChange={(newModel) => setModel({ ...newModel })} onSubmit={addFileType}>
            <Text
              name="extension"
              label={t("Extension")}
              required
              hint={t("The extension must start with a dot, for example .iso.")}
              labelClass="col-md-3"
              divClass="col-md-6"
            />
            <DEPRECATED_Select
              name="filetype"
              label={t("File type")}
              required
              options={fileTypeOptions}
              labelClass="col-md-3"
              divClass="col-md-6"
            />
            <Text name="comment" label={t("Comment")} labelClass="col-md-3" divClass="col-md-6" />
            <DEPRECATED_Check name="enabled" label={t("Enabled")} divClass="col-md-6 col-md-offset-3 offset-md-3" />
            <div className="row">
              <div className="col-md-offset-3 offset-md-3 col-md-6">
                <SubmitButton id="add-file-type" className="btn-primary" text={t("Add")} />
              </div>
            </div>
          </Form>
        </>
      )}
    </div>
  );
}
