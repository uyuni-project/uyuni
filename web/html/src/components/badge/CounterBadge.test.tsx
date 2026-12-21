/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { render, screen } from "@testing-library/react";

import { CounterBadge } from "./CounterBadge";

describe("CounterBadge Component", () => {
  test("renders the counter badge with the correct count", () => {
    render(<CounterBadge count={1} />);
    expect(screen.getByText("1")).toBeTruthy();
  });

  test.each([
    [-1, "0"],
    [0, "0"],
    [999, "999"],
    [1000, "999+"],
  ])("renders count %s as %s", (count, expected) => {
    render(<CounterBadge count={count} />);
    expect(screen.getByText(expected)).toBeTruthy();
  });

  test("uses the default status class", () => {
    render(<CounterBadge count={1} />);
    const badge = screen.getByText("1");

    expect(badge.className).toContain("badge");
    expect(badge.className).toContain("counter-badge");
    expect(badge.className).toContain("badge--default");
  });

  test("applies the highlight status class", () => {
    render(<CounterBadge count={999} status="highlight" />);
    const badge = screen.getByText("999");

    expect(badge.className).toContain("badge");
    expect(badge.className).toContain("counter-badge");
    expect(badge.className).toContain("badge--highlight");
  });
});
