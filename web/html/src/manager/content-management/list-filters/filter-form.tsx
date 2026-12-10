/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useEffect, useState } from "react";

import { DateTime, DEPRECATED_Select, Form, Radio, Text } from "components/input";
import { Messages, Utils as MessagesUtils } from "components/messages/messages";
import { MessagesContainer } from "components/toastr/toastr";
import { ToggleButtonGroup } from "components/toggle-button-group/toggle-button-group";

import { localizedMoment } from "utils";
import produce from "utils/produce";

import { clmFilterOptions, findClmFilterByKey, getClmFiltersOptions } from "../shared/business/filters.enum";
import { FilterFormType } from "../shared/type/filter.type";
import AppStreamsForm from "./appstreams/appstreams";
import TemplatesForm from "./templates";

// Matches the name and value column sizes of the suseContentFilter table
const FILTER_FIELD_MAX_LENGTH = 128;

const isWithinMaxLength = (value: string) => value.length <= FILTER_FIELD_MAX_LENGTH;

enum FilterBy {
  Type = "Type",
  Template = "Template",
}

export type Props = {
  filter: Partial<FilterFormType>;
  errors: any;
  onChange: (...args: any[]) => any;
  onClientValidate: (...args: any[]) => any;
  editing?: boolean;
};

const FilterForm = (props: Props) => {
  const initialFilterBy = props.filter.template ? FilterBy.Template : FilterBy.Type;
  const [filterBy, setFilterBy] = useState(initialFilterBy);

  // If the filter type changes, resets the matcher filter
  const { editing, filter, onChange } = props;

  // Only return a hint for too long values, so empty required fields keep the default "is required" hint
  const maxLengthHint = (name: string) => {
    const value = (filter as Record<string, unknown>)[name];
    return typeof value === "string" && !isWithinMaxLength(value)
      ? t("Must not exceed {max} characters.", { max: FILTER_FIELD_MAX_LENGTH })
      : undefined;
  };

  useEffect(() => {
    if (!editing) {
      onChange(
        produce(filter, (draft) => {
          const selectedFilter = findClmFilterByKey(filter.type);
          if (selectedFilter && selectedFilter.matchers.length === 1) {
            draft.matcher = selectedFilter.matchers[0].key;
          } else {
            delete draft.matcher;
          }
          if (clmFilterOptions.ADVISORY_TYPE.key === filter.type) {
            draft[clmFilterOptions.ADVISORY_TYPE.key] = "Security Advisory";
          }
          if (clmFilterOptions.ISSUE_DATE.key === filter.type) {
            draft[clmFilterOptions.ISSUE_DATE.key] = localizedMoment();
          }
          if (clmFilterOptions.PACKAGE_BUILD_DATE.key === filter.type) {
            draft[clmFilterOptions.PACKAGE_BUILD_DATE.key] = localizedMoment();
          }
        })
      );
    }
  }, [props.filter.type]);

  const filterType = filter.type || "";
  const selectedFilter = findClmFilterByKey(filterType);
  const selectedFilterMatchers = selectedFilter?.matchers;

  return (
    <Form
      model={{ ...props.filter }}
      errors={props.errors}
      onValidate={props.onClientValidate}
      onChange={(model) => {
        props.onChange(model);
      }}
    >
      <>
        <MessagesContainer containerId="filter-modal-errors" />
        {props.editing && (
          <Messages
            key="filter-editing-messages"
            items={MessagesUtils.info(
              t("Bear in mind that all the associated projects need to be rebuilt after a filter update")
            )}
          />
        )}
        {!props.editing ? (
          <div className="row form-group mt-3">
            <div className="col-md-6 col-md-offset-3 offset-md-3">
              <ToggleButtonGroup
                value={filterBy}
                onChange={setFilterBy}
                options={[
                  {
                    value: FilterBy.Type,
                    label: t("Manual Filter"),
                    icon: "fa-filter",
                  },
                  {
                    value: FilterBy.Template,
                    label: t("Use Template"),
                    icon: "fa-file-text-o",
                  },
                ]}
              />
            </div>
          </div>
        ) : null}
        {filterBy === FilterBy.Type ? (
          <Text
            key="filter_name"
            name="filter_name"
            validators={isWithinMaxLength}
            invalidHint={maxLengthHint("filter_name")}
            label={t("Filter Name")}
            labelClass="col-md-3"
            divClass="col-md-8"
            required
            disabled={props.editing}
          />
        ) : (
          <Text
            key="labelPrefix"
            name="labelPrefix"
            validators={isWithinMaxLength}
            invalidHint={maxLengthHint("labelPrefix")}
            label={t("Prefix")}
            labelClass="col-md-3"
            divClass="col-md-8"
            hint={t("The prefix will be prepended to the name of every individual filter created by the template")}
            required
            disabled={props.editing}
          />
        )}

        {filterBy === FilterBy.Type ? (
          <>
            <DEPRECATED_Select
              name="type"
              label={t("Filter Type")}
              labelClass="col-md-3"
              divClass="col-md-8"
              required
              disabled={props.editing}
              options={getClmFiltersOptions()}
              getOptionValue={(filter) => filter.key}
              formatOptionLabel={(filter) => `${filter.entityType.text} (${filter.text})`}
            />

            {selectedFilterMatchers?.length ? (
              <DEPRECATED_Select
                name="matcher"
                label={t("Matcher")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
                disabled={props.editing}
                options={selectedFilterMatchers}
                getOptionValue={(matcher) => matcher.key}
                getOptionLabel={(matcher) => matcher.text}
              />
            ) : null}

            {clmFilterOptions.NAME.key === filterType && (
              <Text
                name={clmFilterOptions.NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.NAME.key)}
                label={t("Package Name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.NEVRA.key === filterType && (
              <>
                <Text name="packageName" label={t("Package Name")} labelClass="col-md-3" divClass="col-md-8" required />
                <Text name="epoch" label={t("Epoch")} labelClass="col-md-3" divClass="col-md-8" />
                <Text name="version" label={t("Version")} labelClass="col-md-3" divClass="col-md-8" required />
                <Text name="release" label={t("Release")} labelClass="col-md-3" divClass="col-md-8" required />
                <Text name="architecture" label={t("Architecture")} labelClass="col-md-3" divClass="col-md-8" />
              </>
            )}

            {clmFilterOptions.PACKAGE_NEVR.key === filterType && (
              <>
                <Text name="packageName" label={t("Package Name")} labelClass="col-md-3" divClass="col-md-8" required />
                <Text name="epoch" label={t("Epoch")} labelClass="col-md-3" divClass="col-md-8" />
                <Text name="version" label={t("Version")} labelClass="col-md-3" divClass="col-md-8" required />
                <Text name="release" label={t("Release")} labelClass="col-md-3" divClass="col-md-8" required />
              </>
            )}

            {clmFilterOptions.ADVISORY_NAME.key === filterType && (
              <Text
                name={clmFilterOptions.ADVISORY_NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.ADVISORY_NAME.key)}
                label={t("Advisory name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.ADVISORY_TYPE.key === filterType && (
              <Radio
                name={clmFilterOptions.ADVISORY_TYPE.key}
                required
                items={[
                  { label: t("Security Advisory"), value: "Security Advisory" },
                  { label: t("Bug Fix Advisory"), value: "Bug Fix Advisory" },
                  { label: t("Product Enhancement Advisory"), value: "Product Enhancement Advisory" },
                ]}
                label={t("Advisory Type")}
                labelClass="col-md-3"
                divClass="col-md-8"
              />
            )}

            {clmFilterOptions.ISSUE_DATE.key === filterType && (
              <>
                {filter.hasInvalidDateFormat && (
                  <div className="col-md-8 col-md-offset-3 offset-md-3">
                    <Messages
                      key="filter-issue-date-messages"
                      items={MessagesUtils.warning(
                        t(
                          "The stored issue date is in an invalid format. Please select a valid date and save the filter."
                        )
                      )}
                    />
                  </div>
                )}

                <DateTime
                  name={clmFilterOptions.ISSUE_DATE.key}
                  label={t("Issued")}
                  labelClass="col-md-3"
                  divClass="col-md-8"
                  required
                />
              </>
            )}

            {clmFilterOptions.PACKAGE_BUILD_DATE.key === filterType && (
              <DateTime
                name={clmFilterOptions.PACKAGE_BUILD_DATE.key}
                label={t("Build")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.SYNOPSIS.key === filterType && (
              <Text
                name={clmFilterOptions.SYNOPSIS.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.SYNOPSIS.key)}
                label={t("Synopsis")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.KEYWORD.key === filterType && (
              <Radio
                name={clmFilterOptions.KEYWORD.key}
                required
                items={[
                  { label: t("Reboot Required"), value: "reboot_suggested" },
                  { label: t("Package Manager Restart Required"), value: "restart_suggested" },
                ]}
                openOption
                label={t("Advisory Keywords")}
                labelClass="col-md-3"
                divClass="col-md-8"
                inline={true}
              />
            )}

            {clmFilterOptions.PACKAGE_NAME.key === filterType && (
              <Text
                name={clmFilterOptions.PACKAGE_NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.PACKAGE_NAME.key)}
                label={t("Package Name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.PACKAGE_PROVIDES_NAME.key === filterType && (
              <Text
                name={clmFilterOptions.PACKAGE_PROVIDES_NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.PACKAGE_PROVIDES_NAME.key)}
                label={t("Package Provides Name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.PROVIDES_NAME.key === filterType && (
              <Text
                name={clmFilterOptions.PROVIDES_NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.PROVIDES_NAME.key)}
                label={t("Provides Name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.STREAM.key === filterType && <AppStreamsForm matcher={filter.matcher} />}

            {clmFilterOptions.PTF_NUMBER.key === filterType && (
              <Text
                name={clmFilterOptions.PTF_NUMBER.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.PTF_NUMBER.key)}
                label={t("Number")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.PTF_PACKAGE_NAME.key === filterType && (
              <Text
                name={clmFilterOptions.PTF_PACKAGE_NAME.key}
                validators={isWithinMaxLength}
                invalidHint={maxLengthHint(clmFilterOptions.PTF_PACKAGE_NAME.key)}
                label={t("Package Name")}
                labelClass="col-md-3"
                divClass="col-md-8"
                required
              />
            )}

            {clmFilterOptions.STREAM.key !== filterType && (
              <Radio
                inline
                name="rule"
                items={[
                  { label: t("Deny"), value: "deny" },
                  { label: t("Allow"), value: "allow" },
                ]}
                label={t("Rule")}
                labelClass="col-md-3"
                divClass="col-md-8"
              />
            )}
          </>
        ) : null}

        {filterBy === FilterBy.Template ? <TemplatesForm {...props} /> : null}
      </>
    </Form>
  );
};

export default FilterForm;
