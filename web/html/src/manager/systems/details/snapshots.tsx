/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { AsyncButton, Button } from "components/buttons";
import { HumanDateTime } from "components/datetime";
import { Dialog } from "components/dialog/Dialog";
import { Messages, MessageType, Utils as MessagesUtils } from "components/messages/messages";
import { Column } from "components/table/Column";
import { Table } from "components/table/Table";

import { Utils as FunctionsUtils } from "utils/functions";
import Network from "utils/network";

type Snapshot = {
  number: number;
  active: boolean;
  default: boolean;
  type?: string;
  preNumber?: number | null;
  description: string;
  date: string;
  user?: string;
  usedSpace?: number | null;
  cleanup?: string;
  userdata?: string;
};

type Props = {
  serverId: string;
  canManageSnapshots: boolean;
};

type SnapshotInfo = {
  updated?: string | null;
  snapshots: Snapshot[];
};

type HttpApiResponse<T> = {
  success: boolean;
  message?: string;
  result?: T;
  data?: T;
};

const Snapshots = ({ serverId, canManageSnapshots }: Props) => {
  const [messages, setMessages] = useState<MessageType[]>([]);
  const [snapshotInfo, setSnapshotInfo] = useState<SnapshotInfo>({
    snapshots: [],
  });
  const [dialog, setDialog] = useState<"create" | number | null>(null);
  const [description, setDescription] = useState("");
  const [saving, setSaving] = useState(false);
  const [dialogErrors, setDialogErrors] = useState<MessageType[]>([]);

  useEffect(() => {
    Network.get<HttpApiResponse<SnapshotInfo> | SnapshotInfo>("/rhn/manager/api/system/getSnapshotInfo?sid=" + serverId)
      .then((response) => {
        if (isHttpApiResponse(response)) {
          if (response.success) {
            const data = getResponseData(response);
            if (data) {
              setSnapshotInfo(data);
            } else {
              setMessages(MessagesUtils.error(response.message || t("Unable to load snapshot information.")));
            }
          } else {
            setMessages(MessagesUtils.error(response.message || t("Unable to load snapshot information.")));
          }
        } else {
          setSnapshotInfo(response);
        }
      })
      .catch((error) => {
        setMessages(Network.responseErrorMessage(error));
      });
  }, [serverId]);

  const refreshSnapshots = () => {
    return Network.post<HttpApiResponse<number> | number>("/rhn/manager/api/system/scheduleSnapshotRefresh", {
      sid: Number(serverId),
    })
      .then((response) => {
        if (isHttpApiResponse(response) && !response.success) {
          throw response;
        }
        const actionId = isHttpApiResponse(response) ? getResponseData(response) : response;
        if (actionId === undefined) {
          throw response;
        }
        showScheduledAction(actionId);
      })
      .catch((error) => {
        setMessages(getErrorMessages(error));
        throw error;
      });
  };

  const showScheduledAction = (actionId: number) => {
    const href = `/rhn/systems/details/history/Event.do?sid=${serverId}&aid=${actionId}`;
    setMessages(
      MessagesUtils.info(
        <span>
          {t("The action has been scheduled.")} <a href={href}>{t("View action details")}</a>
        </span>
      )
    );
  };

  const openDialog = (value: "create" | number) => {
    setDescription("");
    setDialogErrors([]);
    setDialog(value);
  };

  const submitSnapshotAction = async () => {
    if (dialog === null) {
      return;
    }
    const operation = dialog === "create" ? "create" : "delete";
    const payload = dialog === "create" ? { description } : { number: dialog };
    setSaving(true);
    setDialogErrors([]);
    try {
      const { actionId } = await Network.post<{ actionId: number }>(
        `/rhn/manager/systems/details/snapshots/${operation}/${serverId}`,
        payload
      );
      showScheduledAction(actionId);
      setDialog(null);
    } catch (error) {
      setDialogErrors(Network.responseErrorMessage(error as JQueryXHR));
      throw error;
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      {messages.length > 0 && <Messages items={messages} />}
      <div className="panel panel-default">
        <div className="panel-heading">
          <div className="pull-right">
            {canManageSnapshots && (
              <Button
                id="create-snapshot"
                className="btn-default"
                icon="fa-plus"
                text={t("Create Snapshot")}
                handler={() => openDialog("create")}
              />
            )}
            <AsyncButton
              id="refresh-snapshots"
              icon="fa-refresh"
              text={t("Refresh Snapshots")}
              action={refreshSnapshots}
            />
          </div>
          <h4>{t("Btrfs Snapshots")}</h4>
        </div>
        <div className="panel-body">
          {snapshotInfo.updated && (
            <p>
              {t("Updated")} <HumanDateTime value={snapshotInfo.updated} />
            </p>
          )}
          <Table
            data={snapshotInfo.snapshots}
            identifier={(row) => String(row.number)}
            initialSortColumnKey="number"
            initialSortDirection={-1}
            emptyText={t("No snapshots available.")}
          >
            <Column
              columnKey="number"
              header={t("#")}
              comparator={FunctionsUtils.sortByNumber}
              cell={(row: Snapshot) => (
                <span>
                  {row.number}
                  {row.active && (
                    <span className="label label-success" style={{ marginLeft: "6px" }}>
                      {t("active")}
                    </span>
                  )}
                  {row.default && (
                    <span className="label label-info" style={{ marginLeft: "4px" }}>
                      {t("default")}
                    </span>
                  )}
                </span>
              )}
            />
            <Column columnKey="type" header={t("Type")} cell={(row: Snapshot) => row.type || ""} />
            <Column
              columnKey="preNumber"
              header={t("Pre #")}
              comparator={FunctionsUtils.sortByNumber}
              cell={(row: Snapshot) => row.preNumber ?? ""}
            />
            <Column columnKey="date" header={t("Date")} cell={(row: Snapshot) => row.date} />
            <Column columnKey="user" header={t("User")} cell={(row: Snapshot) => row.user || ""} />
            <Column
              columnKey="usedSpace"
              header={t("Used Space")}
              comparator={FunctionsUtils.sortByNumber}
              cell={(row: Snapshot) => formatUsedSpace(row.usedSpace)}
            />
            <Column columnKey="cleanup" header={t("Cleanup")} cell={(row: Snapshot) => row.cleanup || ""} />
            <Column columnKey="description" header={t("Description")} cell={(row: Snapshot) => row.description} />
            <Column columnKey="userdata" header={t("Userdata")} cell={(row: Snapshot) => row.userdata || ""} />
            {canManageSnapshots && (
              <Column
                columnKey="actions"
                header={t("Actions")}
                cell={(row: Snapshot) =>
                  row.number > 0 && !row.active && !row.default ? (
                    <Button
                      className="btn-default btn-sm"
                      icon="fa-trash"
                      title={t("Delete snapshot {number}", { number: row.number })}
                      handler={() => openDialog(row.number)}
                    />
                  ) : null
                }
              />
            )}
          </Table>
        </div>
      </div>
      <Dialog
        id="snapshot-action"
        isOpen={dialog !== null}
        onClose={() => setDialog(null)}
        closableModal={!saving}
        title={dialog === "create" ? t("Create Btrfs Snapshot") : t("Delete Btrfs Snapshot")}
        content={
          <>
            {dialogErrors.length > 0 && <Messages items={dialogErrors} />}
            {dialog === "create" ? (
              <div className="form-group">
                <label htmlFor="snapshot-description">{t("Description")}</label>
                <input
                  id="snapshot-description"
                  className="form-control"
                  value={description}
                  maxLength={255}
                  disabled={saving}
                  onChange={(event) => setDescription(event.target.value)}
                />
              </div>
            ) : (
              <p>{t("Delete snapshot {number}? This action cannot be undone.", { number: dialog })}</p>
            )}
          </>
        }
        footer={
          <>
            <AsyncButton
              text={dialog === "create" ? t("Create") : t("Delete")}
              defaultType={dialog === "create" ? "btn-primary" : "btn-danger"}
              action={submitSnapshotAction}
            />
            <Button className="btn-default" text={t("Cancel")} disabled={saving} handler={() => setDialog(null)} />
          </>
        }
      />
    </>
  );
};

const formatUsedSpace = (bytes?: number | null) => {
  if (bytes === undefined || bytes === null) {
    return "";
  }

  const units = ["B", "KiB", "MiB", "GiB", "TiB"];
  let value = bytes;
  let unit = 0;

  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }

  return unit === 0 ? `${value} ${units[unit]}` : `${value.toFixed(2)} ${units[unit]}`;
};

const getErrorMessages = (error: JQueryXHR | HttpApiResponse<unknown>) => {
  if (isHttpApiResponse(error) && error.success === false) {
    return MessagesUtils.error(error.message || t("Unable to schedule snapshot refresh."));
  }
  return Network.responseErrorMessage(error as JQueryXHR);
};

const isHttpApiResponse = <T,>(value: unknown): value is HttpApiResponse<T> =>
  value !== null && typeof value === "object" && Object.prototype.hasOwnProperty.call(value, "success");

const getResponseData = <T,>(response: HttpApiResponse<T>) => response.data ?? response.result;

export default Snapshots;
