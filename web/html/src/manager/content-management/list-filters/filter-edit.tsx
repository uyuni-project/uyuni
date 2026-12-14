/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ComponentProps, useEffect, useState } from "react";

import { Button } from "components/buttons";
import { closeDialog, Dialog } from "components/dialog/LegacyDialog";
import { ModalButton } from "components/dialog/ModalButton";
import { showDialog } from "components/dialog/util";
import { showErrorToastr, showSuccessToastr } from "components/toastr/toastr";
import { Loading } from "components/utils/loading/Loading";

import useLifecycleActionsApi from "../shared/api/use-lifecycle-actions-api";
import { FilterFormType } from "../shared/type/filter.type";
import { mapFilterFormToRequest } from "./filter.utils";
import FilterForm from "./filter-form";

type FilterEditModalContentProps = ComponentProps<typeof FilterForm> & {
  open: boolean;
  isLoading: boolean;
};

const FilterEditModalContent = ({
  open,
  isLoading,
  filter,
  errors,
  onChange,
  onClientValidate,
  editing,
}: FilterEditModalContentProps) => {
  if (!open) {
    return null;
  }

  if (isLoading) {
    return <Loading text={t("Updating the filter...")} />;
  }

  return (
    <FilterForm
      filter={filter}
      errors={errors}
      editing={editing}
      onChange={(updatedFilter) => onChange(updatedFilter)}
      onClientValidate={onClientValidate}
    />
  );
};

type FilterEditProps = {
  id: string;
  initialFilterForm: Partial<FilterFormType>;
  icon?: string;
  buttonText?: string;
  buttonTitle?: string;
  className?: string;
  onChange: (...args: any[]) => any;
  openFilterId?: number;
  projectLabel?: string;
  editing?: boolean;
  autoOpen?: boolean;
  onClose?: () => void;
  hideButton?: boolean;
};

const redirectToProject = (projectLabel: string) => {
  window.pageRenderers?.spaengine?.navigate?.(`/rhn/manager/contentmanagement/project/${projectLabel || ""}`);
};

const FilterEdit = (props: FilterEditProps) => {
  const [open, setOpen] = useState(false);
  const [item, setItem] = useState(props.initialFilterForm);
  const [errors, setErrors] = useState({});
  const [formValidInClient, setFormValidInClient] = useState(true);
  const { onAction, cancelAction, isLoading } = useLifecycleActionsApi({ resource: "filters" });
  // Determine if delete is allowed - disable if filter is in use
  const isFilterInUse = !!(item.projects && item.projects.length > 0);

  const itemId = item.id?.toString() ?? undefined;
  const modalNameId = `${props.id}-modal`;

  useEffect(() => {
    if (props.autoOpen) {
      showDialog(modalNameId);
      setOpen(true);
      setItem(props.initialFilterForm);
      return;
    }

    const openWithInitial = props.initialFilterForm.id && props.initialFilterForm.id === props.openFilterId;

    const openCreateWithParams = props.openFilterId === -1 && !props.editing;

    if (openWithInitial || openCreateWithParams) {
      showDialog(modalNameId);
      setOpen(true);
      setItem(props.initialFilterForm);
    }
  }, []);

  const onSave = () => {
    if (!formValidInClient) {
      showErrorToastr(t("Check the required fields below"), { autoHide: false, containerId: "filter-modal-errors" });
    } else {
      if (props.editing) {
        onAction(mapFilterFormToRequest(item, props.projectLabel), "update", itemId)
          .then((updatedListOfFilters) => {
            if (props.projectLabel) {
              redirectToProject(props.projectLabel);
            } else {
              closeDialog(modalNameId);
              showSuccessToastr(t("Filter updated successfully"));
              props.onChange(updatedListOfFilters);
            }
          })
          .catch((error) => {
            setErrors(error.errors);
            showErrorToastr(error.messages, { autoHide: false });
          });
      } else {
        onAction(mapFilterFormToRequest(item, props.projectLabel), "create")
          .then((updatedListOfFilters) => {
            if (props.projectLabel) {
              redirectToProject(props.projectLabel);
            } else {
              closeDialog(modalNameId);
              showSuccessToastr(t("Filter created successfully"));
              props.onChange(updatedListOfFilters);
            }
          })
          .catch((error) => {
            setErrors(error.errors);
            // Server errors come as a plain list of messages, validation errors as { messages, errors }
            const messages = Array.isArray(error) ? error : error.messages;
            if (messages?.length) {
              showErrorToastr(messages, { autoHide: false, containerId: "filter-modal-errors" });
            }
          });
      }
    }
  };

  const modalTitle = props.editing ? t("Filter Details") : t("Create a new filter");

  return (
    <>
      {!props.hideButton && (
        <ModalButton
          id={`${props.id}-modal-link`}
          icon={props.icon}
          text={props.buttonText}
          title={props.buttonTitle}
          target={modalNameId}
          className={props.className}
          onClick={() => {
            setOpen(true);
            setItem(props.initialFilterForm);
          }}
        />
      )}
      <Dialog
        id={modalNameId}
        title={modalTitle}
        closableModal={false}
        className="modal-lg"
        autoFocus={false}
        content={
          <FilterEditModalContent
            filter={item}
            errors={errors}
            open={open}
            onChange={setItem}
            onClientValidate={setFormValidInClient}
            isLoading={isLoading}
            editing={props.editing}
          />
        }
        onClosePopUp={() => {
          setOpen(false);
          props.onClose?.();
        }}
        buttons={
          <div className="w-100">
            {props.editing && (
              <Button
                id={`${props.id}-modal-delete-button`}
                className="btn-danger pull-left"
                text={t("Delete")}
                disabled={isLoading || isFilterInUse}
                title={
                  isFilterInUse
                    ? t("This filter cannot be deleted because it is currently in use by one or more projects")
                    : undefined
                }
                handler={() => {
                  onAction(mapFilterFormToRequest(item, props.projectLabel), "delete", itemId)
                    .then((updatedListOfFilters) => {
                      closeDialog(modalNameId);
                      showSuccessToastr(t("Filter deleted successfully"));
                      props.onChange(updatedListOfFilters);
                    })
                    .catch((error) => {
                      showErrorToastr(error.messages, { autoHide: false });
                    });
                }}
              />
            )}
            <div className="pull-right btn-group">
              <Button
                id={`${props.id}-modal-cancel-button`}
                className="btn-default"
                text={t("Cancel")}
                handler={() => {
                  cancelAction();
                  if (props.projectLabel) {
                    redirectToProject(props.projectLabel);
                  } else {
                    closeDialog(modalNameId);
                  }
                }}
              />
              <Button
                id={`${props.id}-modal-save-button`}
                className="btn-primary"
                text={t("Save")}
                disabled={isLoading}
                handler={onSave}
              />
            </div>
          </div>
        }
      />
    </>
  );
};

export default FilterEdit;
