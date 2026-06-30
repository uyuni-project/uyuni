/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ChangeEvent, Component } from "react";

import { RequiredChannelsResultType } from "core/channels/api/use-mandatory-channels-api";

import { ChannelAnchorLink } from "components/links";
import { Toggler } from "components/toggler";
import { DEPRECATED_onClick } from "components/utils";
import { Loading } from "components/utils/loading/Loading";

import { Channel } from "./activation-key-channels-api";
import { Badge } from "components/badge/Badge";

type ChildChannelsProps = {
  channels: Channel[];
  base: any;
  showBase: boolean;
  selectedChannelsIds: number[];
  selectChannels: (...args: any[]) => any;
  isDependencyDataLoaded: boolean;
  requiredChannelsResult: RequiredChannelsResultType;
  fetchMandatoryChannelsByChannelIds: (...args: any[]) => any;
  collapsed: boolean;
};

type ChildChannelsState = {
  collapsed: boolean;
};

class ChildChannels extends Component<ChildChannelsProps, ChildChannelsState> {
  constructor(props: ChildChannelsProps) {
    super(props);

    this.state = {
      collapsed: this.props.collapsed,
    };
  }

  componentDidMount = () => {
    this.props.fetchMandatoryChannelsByChannelIds({ base: this.props.base, channels: this.props.channels });
  };

  handleChannelChange = (event: ChangeEvent<HTMLInputElement>) => {
    const channelId = parseInt(event.target.value, 10);
    const selectedFlag = event.target.checked;
    const channelIds: number[] = this.selectChannelWithDependencies(channelId, selectedFlag);

    this.props.selectChannels(channelIds, selectedFlag);
  };

  selectChannelWithDependencies = (channelId: number, select: boolean) => {
    let dependingChannelIds: Set<number> | [];
    if (select) {
      dependingChannelIds = this.props.requiredChannelsResult.requiredChannels.get(channelId) || [];
    } else {
      // unselect
      dependingChannelIds = this.props.requiredChannelsResult.requiredByChannels.get(channelId) || [];
    }
    return dependingChannelIds
      ? [channelId, ...Array.from(dependingChannelIds).filter((c) => c !== channelId)]
      : [channelId];
  };

  toggleRecommended = () => {
    if (this.areRecommendedChildrenSelected()) {
      this.props.selectChannels(
        this.props.channels.filter((channel) => channel.recommended).map((channel) => channel.id),
        false
      );
    } else {
      this.props.selectChannels(
        this.props.channels
          .filter((channel) => channel.recommended && !this.props.selectedChannelsIds.includes(channel.id))
          .map((channel) => channel.id),
        true
      );
    }
  };

  toggleChannelVisibility = () => {
    this.setState((prevState) => ({ collapsed: !prevState.collapsed }));
  };

  areRecommendedChildrenSelected = (): boolean => {
    const recommendedChildren = this.props.channels.filter((channel) => channel.recommended);
    const selectedRecommendedChildren = recommendedChildren.filter((channel) =>
      this.props.selectedChannelsIds.includes(channel.id)
    );
    const unselectedRecommendedChildren = recommendedChildren.filter(
      (channel) => !this.props.selectedChannelsIds.includes(channel.id)
    );

    return selectedRecommendedChildren.length > 0 && unselectedRecommendedChildren.length === 0;
  };

  renderChannels = () => {
    if (!this.props.isDependencyDataLoaded) {
      return <Loading text="Loading dependencies.." />;
    } else {
      if (this.props.channels.length === 0) {
        return <span>&nbsp;{t("no child channels")}</span>;
      } else {
        return this.props.channels.map((c) => {
          const toolTip = this.props.requiredChannelsResult.dependenciesTooltip(c.id, this.props.channels);
          const mandatoryChannelsForBaseId: Set<number> | null | undefined =
            this.props.base && this.props.requiredChannelsResult.requiredChannels.get(this.props.base.id);

          const isMandatory = mandatoryChannelsForBaseId && mandatoryChannelsForBaseId.has(c.id);
          const isDisabled = !!isMandatory;
          return (
            <div key={c.id} className="checkbox">
              <input
                type="checkbox"
                value={c.id}
                id={"child_" + c.id}
                name="childChannels"
                checked={isMandatory || this.props.selectedChannelsIds.includes(c.id)}
                disabled={isDisabled}
                onChange={(event) => this.handleChannelChange(event)}
              />
              {
                // add an hidden carbon-copy of the disabled input since the disabled one will not be included in the form submit
                isDisabled ? (
                  <input
                    type="checkbox"
                    value={c.id}
                    name="childChannels"
                    hidden={true}
                    checked={isMandatory || this.props.selectedChannelsIds.includes(c.id)}
                    readOnly={true}
                  />
                ) : null
              }
              <label title={toolTip} htmlFor={"child_" + c.id}>
                {c.name}
              </label>
              &nbsp;
              {toolTip ? (
                <span>
                  <i
                    className="fa fa-info-circle spacewalk-help-link"
                    data-bs-toggle="tooltip"
                    data-bs-custom-class="wide-tooltip"
                    title={toolTip}
                  ></i>
                </span>
              ) : null}
              &nbsp;
              {c.recommended ? <Badge text={t("Recommended")} small color="yellow" variant="special" /> : null}
              {isMandatory ? <Badge text={t("Mandatory")} small color="red" variant="special" /> : null}
              <ChannelAnchorLink id={c.id} newWindow={true} />
            </div>
          );
        });
      }
    }
  };

  render() {
    return (
      <div className="child-channels-block">
        <h4 className="pointer" {...DEPRECATED_onClick(() => this.toggleChannelVisibility())}>
          <i className={"fa " + (this.state.collapsed ? "fa-angle-right" : "fa-angle-down")} />
          {this.props.base.name}
        </h4>
        {/* keep the block hidden but in the DOM to let the form submit collects checkboxes */}
        <div className={this.state.collapsed ? "hide" : "col-lg-12"}>
          {this.props.channels.some((channel) => channel.recommended) ? (
            <Toggler
              handler={() => this.toggleRecommended()}
              value={this.areRecommendedChildrenSelected()}
              text={t("include recommended")}
            />
          ) : null}
          {this.renderChannels()}
          <hr />
        </div>
      </div>
    );
  }
}

export default ChildChannels;
