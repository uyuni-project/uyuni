/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import type { FC, ReactElement } from "react";

import { ChildChannelType } from "core/channels/type/channels.type";

import { Badge } from "components/badge/Badge";
import { ChannelAnchorLink } from "components/links";
import { Highlight } from "components/table/Highlight";

import { ChannelDependencyData, ChannelProcessor } from "./channel-processor";
import styles from "./channels-selection.module.scss";

type Props = {
  /** The child channel */
  channel: ChildChannelType;
  /** The text currently used to filter the list of channels */
  search?: string;
  /** true if this channel is selected */
  isSelected: boolean;
  /** The channel processor used to retrieve the information about the channels */
  channelProcessor: Readonly<ChannelProcessor>;
  /** Callback to invoke when a channel is selected/deselected */
  onToggleChannelSelect: (channelId: number, toState?: boolean) => void;
};

function getTooltip(channelDependencies: ChannelDependencyData): string {
  let tooltip = "";
  if (channelDependencies.requiresNames.length) {
    const namesAsList = channelDependencies.requiresNames.map((name) => "  - " + name).join("\n");
    tooltip += `${t("This channel requires:")}\n${namesAsList}`;
  }
  if (tooltip) {
    tooltip += "\n\n";
  }
  if (channelDependencies.requiredByNames.length) {
    const namesAsList = channelDependencies.requiredByNames.map((name) => "  - " + name).join("\n");
    tooltip += `${t("This channel is required by:")}\n${namesAsList}`;
  }
  return tooltip;
}

const ChildChannel: FC<Props> = ({ search = "", ...props }: Props): ReactElement => {
  const { id, name, recommended, parentId } = props.channel;
  const identifier = "child_" + id;

  const tooltip = getTooltip(props.channelProcessor.getDependencyData(id));
  const requiredBy = props.channelProcessor.getRequiredBy(id);

  const selectedBaseChannelId = props.channelProcessor.getSelectedBaseChannelId();
  const selectedBaseChannel = selectedBaseChannelId
    ? props.channelProcessor.getChannelById(selectedBaseChannelId)
    : undefined;
  const parent = props.channelProcessor.getChannelById(parentId);
  const isRequiredBySelectedBaseChannel = Boolean(selectedBaseChannel && requiredBy?.has(selectedBaseChannel));
  const isReqiredByBase = requiredBy?.has(parent);

  return (
    <div className={styles.child_channel}>
      <input
        type="checkbox"
        value={id}
        id={identifier}
        name="childChannels"
        readOnly
        checked={props.isSelected}
        onClick={() => props.onToggleChannelSelect(id)}
        disabled={isRequiredBySelectedBaseChannel}
      />
      <label className={`${styles.collapsible} ${styles.child_name}`} title={tooltip || undefined} htmlFor={identifier}>
        <Highlight enabled={search !== undefined && search.length > 0} text={name} highlight={search}></Highlight>
      </label>
      <span>
        {tooltip ? (
          <span>
            <i
              className="fa fa-info-circle spacewalk-help-link"
              data-bs-toggle="tooltip"
              data-bs-custom-class="wide-tooltip"
              title={tooltip}
            ></i>
          </span>
        ) : null}
        {recommended ? <Badge text={t("Recommended")} small color="yellow" variant="special" /> : null}
        {isReqiredByBase ? <Badge text={t("Mandatory")} small color="red" variant="special" /> : null}
        <ChannelAnchorLink id={id} newWindow={true} />
      </span>
    </div>
  );
};

export default ChildChannel;
