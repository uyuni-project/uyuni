/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { Button } from "components/buttons";

type SelectedRowDetailsProps = {
  /** total number of filtered items */
  itemCount: number;

  /** number of selected items */
  selectedCount: number;

  /** Selected rows in the filtered results, if known across all pages */
  matchingSelectedCount?: number;

  /** flag indicating whether to show the number of selected items */
  selectable?: boolean;

  /** function called when the clear button is clicked. This should reset the selection. */
  onClear: () => void;

  /** function called when the Select All button is clicked. Should set the selection */
  onSelectAll: () => void;
};

/** Panel containing selected row details for a table */
export function SelectedRowDetails({ selectable = false, selectedCount = 0, ...props }: SelectedRowDetailsProps) {
  const isVisible = selectable && selectedCount > 0;

  const { itemCount, matchingSelectedCount } = props;
  const allSelected = itemCount > 0 && matchingSelectedCount === itemCount;
  const canSelectAll = itemCount > 0 && !allSelected;

  const selectionSummary = () => {
    if (matchingSelectedCount !== undefined && matchingSelectedCount < selectedCount) {
      return t("{matching} selected in these results, {outside} selected outside the current filter.", {
        matching: matchingSelectedCount,
        outside: selectedCount - matchingSelectedCount,
      });
    }
    if (allSelected) {
      return t(
        `All {totalCount, plural,
                    one {1 item}
                    other {{totalCount} items}
                  } across all pages selected.` as string,
        { totalCount: itemCount }
      );
    }
    return t(
      `{itemCount, plural,
                    one {1 item selected.}
                    other {{itemCount} items selected.}
                  }` as string,
      { itemCount: selectedCount }
    );
  };

  return (
    <div className={`selected-row-details ${isVisible ? "show-details" : "hide-details"}`} aria-hidden={!isVisible}>
      {isVisible && (
        <>
          {selectionSummary()}
          {canSelectAll && (
            <>
              <Button className="btn-tertiary ms-2" handler={props.onSelectAll}>
                {t(
                  `Select all {totalCount, plural,
                    one {1 item}
                    other {{totalCount} items}
                  } across all pages` as string,
                  { totalCount: itemCount }
                )}
              </Button>
              <span aria-hidden="true">&nbsp;|&nbsp;</span>
            </>
          )}
          <Button className="btn-tertiary ms-2" handler={props.onClear}>
            {t("Clear All")}
          </Button>
        </>
      )}
    </div>
  );
}
