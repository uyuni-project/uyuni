/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { useState } from "react";

import { Button } from "components/buttons";

import Network from "utils/network";

import { useWebSocket } from "../../shared/websocket/useWebSocket";
import { CounterBadge } from "components/badge/CounterBadge";

type Props = {
  count?: number;
};

export function SsmCounter(props: Props) {
  const [count, setCount] = useState(props.count ?? 0);
  const [errors, setErrors] = useState<string[]>([]);
  useWebSocket(errors, setErrors, "ssm-count", (value: number) => {
    setCount(value);
  });
  const ssm_clear = () => {
    Network.post("/rhn/manager/api/sets/system_list/clear");
  };

  return (
    <>
      <a href="/rhn/ssm/index.do" id="manage-ssm" title={t("Manage selected system set")} className="hide-overflow">
        <div id="header_selcount" className="hide-overflow">
          <div id="spacewalk-set-system_list-counter">
            <CounterBadge count={count} />
          </div>
          <span id="ssm-text" className="hide-overflow">
            {count === 1 ? t("system selected") : t("systems selected")}
          </span>
        </div>
      </a>
      <Button
        id="clear-ssm"
        tooltipPlacement="bottom"
        title={t("Clear selected system set")}
        handler={ssm_clear}
        icon="fa-eraser"
      />
    </>
  );
}
