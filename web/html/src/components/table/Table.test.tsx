/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

/**
 * Generic sanity checks for the table component.
 * Module specific tests belong on the submodule instead.
 */

import type { ReactElement } from "react";

import { click, render, RenderOptions, screen, server, type, waitForElementToBeRemoved } from "utils/test-utils";

import { Column } from "./Column";
import { SearchField } from "./SearchField";
import { Table } from "./Table";

describe("Table component", () => {
  // IMPROVE: Would be nice to infer types here to ensure this stays in sync with the component
  // Minimal required props based on the table's types
  const baseProps = {
    data: [],
    identifier: (item) => item.value,
    // Only used to await loading states here in tests
    loadingText: "LOADING_TEXT",
  };

  /** Render and wait for the first load to be done */
  async function renderAndLoad(ui: ReactElement, options?: Omit<RenderOptions, "queries">) {
    const result = render(ui, options);
    await waitForElementToBeRemoved(() => screen.queryByText(baseProps.loadingText));
    return result;
  }

  test("renders with minimal props", async (done) => {
    expect(async () => {
      await renderAndLoad(<Table {...baseProps}>{null}</Table>);
      done();
    }).not.toThrow();
  });

  test("renders static data", async () => {
    const data = [
      {
        value: "Value 0",
      },
      {
        value: "Value 1",
      },
      {
        value: "Value 2",
      },
    ];

    await renderAndLoad(
      <Table {...baseProps} data={data}>
        <Column columnKey="value" cell={(item) => item.value} />
      </Table>
    );

    data.forEach((item) => {
      expect(screen.queryByText(item.value)).not.toBe(null);
    });
  });

  test("renders async data", async () => {
    const data = [
      {
        value: "Value 0",
      },
      {
        value: "Value 1",
      },
      {
        value: "Value 2",
      },
    ];
    server.mockGetJson("/getData", {
      items: data,
      total: data.length,
    });

    await renderAndLoad(
      <Table {...baseProps} data={"/getData"}>
        <Column columnKey="value" cell={(item) => item.value} />
      </Table>
    );

    data.forEach((item) => {
      expect(screen.queryByText(item.value)).not.toBe(null);
    });
  });

  test("renders correct number of pages for multiple pages of data", async () => {
    const itemsPerPage = 1;
    const totalItems = 1234;

    server.mockGetJson("/getData", {
      items: [{ value: "Value" }],
      total: totalItems,
    });

    await renderAndLoad(
      <Table {...baseProps} data={"/getData"} initialItemsPerPage={itemsPerPage}>
        <Column columnKey="value" cell={(item) => item.value} />
      </Table>
    );

    expect(
      screen.queryByText(`${totalItems}`, {
        selector: "option",
      })
    ).not.toBe(null);
  });

  test("loading indicator for tables using SimpleDataProvider", async () => {
    const data = [{ value: "Value 0" }];

    const { rerender } = render(
      <Table {...baseProps} loading={true}>
        {null}
      </Table>
    );

    // Check if loading indicator appears
    expect(screen.queryByText(baseProps.loadingText)).not.toBe(null);

    rerender(
      <Table {...baseProps} data={data} loading={false}>
        <Column columnKey="value" cell={(item) => item.value} />
      </Table>
    );
    await waitForElementToBeRemoved(() => screen.queryByText(baseProps.loadingText));

    // Check if loading indicator disappears and data is displayed
    expect(screen.queryByText(baseProps.loadingText)).toBe(null);
    expect(screen.queryByText(data[0].value)).not.toBe(null);
  });

  test("counts matching selections across local pages and keeps Clear All for empty results", async () => {
    await renderAndLoad(
      <Table
        {...baseProps}
        data={[{ value: "A1" }, { value: "A2" }, { value: "B" }]}
        initialItemsPerPage={1}
        initialSearch="A"
        searchField={<SearchField filter={(row, criteria) => row.value.startsWith(criteria)} />}
        selectable
        selectedItems={["A1", "B"]}
      >
        <Column columnKey="value" header="Value" cell={(item) => item.value} />
      </Table>
    );

    expect(screen.getByText(/1 selected in these results, 1 selected outside the current filter/)).toBeTruthy();
    expect(screen.getByRole("button", { name: /Select all 2 items/ })).toBeTruthy();

    await type(screen.getByTestId("default-table-search"), "C");
    expect(screen.getByText(/0 selected in these results, 2 selected outside the current filter/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Select all/ })).toBeNull();
    expect(screen.getByRole("button", { name: "Clear All" })).toBeTruthy();
  });

  test("does not infer selection on unseen server pages from the total selected count", async () => {
    server.mockGetJson("/getData", { items: [{ value: "A1" }], total: 2 });
    const onSelect = jest.fn();
    await renderAndLoad(
      <Table
        {...baseProps}
        data="/getData"
        initialItemsPerPage={1}
        initialSearch="A"
        searchField={<SearchField />}
        selectable
        selectedItems={["A1", "B"]}
        onSelect={onSelect}
      >
        <Column columnKey="value" header="Value" cell={(item) => item.value} />
      </Table>
    );

    expect(screen.queryByText(/across all pages selected/i)).toBeNull();
    server.mockGetJson("/getData", ["A1", "A2"]);
    await click(screen.getByRole("button", { name: /Select all 2 items/ }));
    await screen.findByText(/1 selected in these results, 1 selected outside the current filter/);
    expect(onSelect).toHaveBeenCalledWith(["A1", "B", "A2"]);
  });

  test("is filtered by a basic SearchField", async () => {
    const data = [
      {
        value: "Value 0",
      },
      {
        value: "Value 1",
      },
      {
        value: "Value 2",
      },
    ];
    const filter = (datum, criteria) => {
      if (criteria) {
        return datum.value.indexOf(criteria) !== -1;
      }
      return true;
    };
    await renderAndLoad(
      <Table {...baseProps} data={data} searchField={<SearchField filter={filter} />}>
        <Column columnKey="value" cell={(item) => item.value} />
      </Table>
    );
    const input = screen.getByTestId("default-table-search");
    await type(input, "Value 1");

    expect(screen.queryByText("Value 0")).toBe(null);
    expect(screen.queryByText("Value 1")).not.toBe(null);
    expect(screen.queryByText("Value 2")).toBe(null);
  });
});
