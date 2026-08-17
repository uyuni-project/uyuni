/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ReactNode, Component, Fragment, useEffect, useState } from "react";

import _partition from "lodash/partition";

import SpaRenderer from "core/spa/spa-renderer";

import { AsyncButton, Button } from "components/buttons";
import { CustomDiv } from "components/custom-objects";
import { DangerDialog } from "components/dialog/DangerDialog";
import { Dialog } from "components/dialog/Dialog";
import { DEPRECATED_Check, DEPRECATED_Select, Form } from "components/input";
import { ChannelLink } from "components/links";
import { Messages, MessageType, Utils as MessagesUtils } from "components/messages/messages";
import { SectionToolbar } from "components/section-toolbar/section-toolbar";
import { CustomDataHandler } from "components/table/CustomDataHandler";
import { SearchField } from "components/table/SearchField";
import { Toggler } from "components/toggler";
import { DEPRECATED_onClick } from "components/utils";

import { Cancelable } from "utils/functions";
import { DEPRECATED_unsafeEquals } from "utils/legacy";
import Network from "utils/network";

import { SetupHeader } from "../setup-header";
import { getProductSelectionState } from "./product-check/product-selection.utils";
import { ProductCheck } from "./product-check/ProductCheck";
import { isProductRequestCancellation, searchCriteriaInExtension } from "./products.utils";
import { SCCDialog } from "./products-scc-dialog";

declare global {
  interface Window {
    // See java/build/classes/com/suse/manager/webui/templates/products/show.jade
    issMaster_flag_from_backend?: any;
    refreshNeeded_flag_from_backend?: any;
    refreshRunning_flag_from_backend?: any;
    scc_refresh_file_locked_status?: any;
    noToolsChannelSubscription_flag_from_backend?: any;
  }
}

const messageMap = {
  // Nothing for now
};

const _DATA_ROOT_ID = "baseProducts";

const _PRODUCT_STATUS = {
  installed: "INSTALLED",
  available: "AVAILABLE",
  unavailable: "UNAVAILABLE",
};

const _CHANNEL_STATUS = {
  notSynced: "NOT_MIRRORED",
  syncing: "IN_PROGRESS",
  synced: "FINISHED",
  failed: "FAILED",
};

const _COLS = {
  selector: { width: 2, um: "em" },
  showSubList: { width: 2, um: "em" },
  description: { width: "", um: "" },
  arch: { width: 5, um: "em" },
  channels: { width: 7, um: "em" },
  recommended: { width: 9, um: "em" },
  mix: { width: 4, um: "em" },
};

function loadMetadata() {
  return Network.get("/rhn/manager/api/admin/products/metadata");
}

function reloadData() {
  return Network.get("/rhn/manager/api/admin/products");
}

type ProductsPageWrapperProps = Record<never, never>;

class ProductsPageWrapperState {
  issMaster = window.issMaster_flag_from_backend;
  refreshNeeded = window.refreshNeeded_flag_from_backend;
  refreshRunning = window.refreshRunning_flag_from_backend || window.scc_refresh_file_locked_status;
  noToolsChannelSubscription = window.noToolsChannelSubscription_flag_from_backend;
  serverData: any[] = [];
  errors: MessageType[] = [];
  loading = true;
  selectedItems: any[] = [];
  sccSyncRunning = false;
  addingProducts = false;
  scheduledItems: any[] = [];
  scheduleResyncItems: any[] = [];
}

/**
 * Generate the page wrapper, tabs, scc-popup,
 * and everything around the product list except the list
 */
class ProductsPageWrapper extends Component<ProductsPageWrapperProps, ProductsPageWrapperState> {
  state = new ProductsPageWrapperState();
  private metadataRequest?: Cancelable;
  private productsRequest?: Cancelable;
  private isUnmounted = false;

  UNSAFE_componentWillMount() {
    if (!this.state.refreshRunning) {
      this.refreshServerData();
    }
  }

  componentWillUnmount() {
    this.isUnmounted = true;
    this.metadataRequest?.cancel();
    this.productsRequest?.cancel();
  }

  forceStartSccSync = () => {
    // trigger the refresh at the first page load if
    return (
      window.refreshNeeded_flag_from_backend &&
      window.issMaster_flag_from_backend &&
      !window.refreshRunning_flag_from_backend
    );
  };

  refreshServerData = () => {
    if (this.isUnmounted) {
      return;
    }

    this.setState({ loading: true });

    this.metadataRequest?.cancel();
    this.productsRequest?.cancel();

    const metadataRequest = loadMetadata();
    this.metadataRequest = metadataRequest;
    metadataRequest
      .then((metadata) => {
        if (this.isUnmounted || this.metadataRequest !== metadataRequest) {
          return;
        }
        this.setState({
          issMaster: metadata.issMaster,
          refreshNeeded: metadata.refreshNeeded,
          refreshRunning: metadata.refreshRunning || metadata.refreshFileLocked,
          noToolsChannelSubscription: metadata.noToolsChannelSubscription,
        });

        if (
          this.state.noToolsChannelSubscription &&
          this.state.issMaster &&
          !this.state.refreshNeeded &&
          !this.state.refreshRunning
        ) {
          this.setState({
            errors: MessagesUtils.warning(
              t(
                "No SUSE Multi-Linux Manager Server Subscription available. Products requiring Client Tools Channel will not be shown."
              )
            ),
          });
        }
      })
      .catch((error) => {
        if (this.metadataRequest === metadataRequest) {
          this.handleResponseError(error);
        }
      });

    const productsRequest = reloadData();
    this.productsRequest = productsRequest;
    productsRequest
      .then((data) => {
        if (this.isUnmounted || this.productsRequest !== productsRequest) {
          return;
        }
        this.setState({
          serverData: data[_DATA_ROOT_ID],
          loading: false,
          selectedItems: [],
          scheduleResyncItems: [],
          scheduledItems: [],
        });
      })
      .catch((error) => {
        if (this.productsRequest === productsRequest) {
          this.handleResponseError(error);
        }
      });
  };

  handleSelectedItems = (items) => {
    this.setState((prevState) => {
      let arr = prevState.selectedItems;
      // add all items those are not yet in the existsing set
      arr = arr.concat(items.filter((i) => !arr.map((a) => a.identifier).includes(i.identifier)));
      return { selectedItems: arr };
    });
  };

  handleUnselectedItems = (items) => {
    this.setState((prevState) => {
      let arr = prevState.selectedItems;
      // keep all items in the existsing set those are not in the unselected items
      arr = arr.filter((a) => !items.map((i) => i.identifier).includes(a.identifier));
      return { selectedItems: arr };
    });
  };

  clearSelection = () => {
    this.setState({ selectedItems: [] });
  };

  updateSccSyncRunning = (sccSyncStatus) => {
    if (this.isUnmounted) {
      return;
    }

    // if it was running and now it's finished
    if (this.state.sccSyncRunning && !sccSyncStatus) {
      this.refreshServerData(); // reload data
      this.setState({ errors: [] });
    }

    if (sccSyncStatus) {
      this.setState({ errors: MessagesUtils.info(t("The product catalog refresh is running...")) });
    }
    this.setState({ sccSyncRunning: sccSyncStatus });
  };

  submit = () => {
    this.setState({ addingProducts: true, errors: [] });
    Network.post(
      "/rhn/manager/admin/setup/products",
      this.state.selectedItems.map((i) => i.identifier)
    )
      .then((data) => {
        if (this.isUnmounted) {
          return;
        }
        // returned data format is { productId : "error" }. If the value is null or missing the operation succeeded
        const failedProducts = this.state.selectedItems.filter(
          (i) => !DEPRECATED_unsafeEquals(data[i.identifier], null)
        );
        let resultMessages: MessageType[] | null = null;
        if (failedProducts.length === 0) {
          resultMessages = MessagesUtils.success("Selected channels/products were scheduled successfully for syncing.");
        } else {
          resultMessages = MessagesUtils.warning(
            failedProducts.map((a) => (
              <Fragment key={a.identifier}>
                {a.label}: {data[a.identifier]}
              </Fragment>
            )),
            true,
            t("The following product installations failed. Please check log files.")
          );
        }
        this.setState({
          errors: resultMessages,
          selectedItems: [],
          addingProducts: false,
        });
        this.refreshServerData();
      })
      .catch(this.handleResponseError);
  };

  resyncProduct = (id, name) => {
    this.setState((prevState) => {
      const scheduleResyncItemsNew = prevState.scheduleResyncItems.concat([id]);

      Network.post("/rhn/manager/admin/setup/products", [id])
        .then((data) => {
          if (this.isUnmounted) {
            return;
          }
          // if the id is not present in the response or it is null, the operation went fine.
          if (DEPRECATED_unsafeEquals(data[id], null)) {
            this.setState((innerPrevState) => ({
              errors: MessagesUtils.success("The product '" + name + "' sync has been scheduled successfully"),
              scheduleResyncItems: scheduleResyncItemsNew.filter((i) => !DEPRECATED_unsafeEquals(i, id)),
              scheduledItems: innerPrevState.scheduledItems.concat([id]),
            }));
          } else {
            this.setState({
              errors: MessagesUtils.warning("The product '" + name + "' sync was not scheduled correctly: " + data[id]),
              scheduleResyncItems: scheduleResyncItemsNew.filter((i) => !DEPRECATED_unsafeEquals(i, id)),
            });
          }
        })
        .catch(this.handleResponseError);

      return { scheduleResyncItems: scheduleResyncItemsNew };
    });
  };

  addOptionalChannels = (product, channels) => {
    this.setState({ addingProducts: true, errors: [] });
    Network.post("/rhn/manager/admin/setup/channels/optional", channels)
      .then((data) => {
        if (this.isUnmounted) {
          return;
        }
        // returned data format is { channel : "error" }. If the value is null or missing the operation succeeded
        const failedChannels = channels.filter((c) => !DEPRECATED_unsafeEquals(data[c], null));
        let resultMessages: MessageType[] | null = null;
        if (failedChannels.length === 0) {
          resultMessages = MessagesUtils.success(t("Selected channels were scheduled successfully for syncing."));
        } else {
          resultMessages = MessagesUtils.warning(
            failedChannels.map((c) => (
              <Fragment key={c}>
                {c}: {data[c]}
              </Fragment>
            )),
            true,
            t('The following channel installations for "{product}" failed. Please check log files.', { product })
          );
        }
        this.setState({
          errors: resultMessages,
          selectedItems: [],
          addingProducts: false,
        });
        this.refreshServerData();
      })
      .catch(this.handleResponseError);
  };

  handleResponseError = (jqXHR: JQueryXHR | Error | undefined, arg = {}) => {
    if (this.isUnmounted || isProductRequestCancellation(jqXHR)) {
      return;
    }

    this.setState((prevState) => {
      const msg = Network.responseErrorMessage(jqXHR, (status, msg) =>
        messageMap[msg] ? t(messageMap[msg], arg) : null
      );
      return { errors: prevState.errors.concat(msg) };
    });
  };

  render() {
    let pageContent;
    if (this.state.refreshRunning) {
      pageContent = (
        <div className="alert alert-warning" role="alert">
          {t("A refresh of the product data is currently running in the background. Please try again later.")}
        </div>
      );
    } else if (this.state.issMaster) {
      const submitButtonTitle = this.state.sccSyncRunning
        ? t("The product catalog is still refreshing, please wait.")
        : this.state.selectedItems.length === 0
          ? t("Select some product first.")
          : undefined;
      const addProductButton =
        this.state.sccSyncRunning || this.state.selectedItems.length === 0 || this.state.addingProducts ? (
          <Button
            id="addProducts"
            icon={this.state.addingProducts ? "fa-plus-circle fa-spin" : "fa-plus"}
            className="btn btn-primary"
            title={submitButtonTitle}
            text={t("Add products")}
            disabled
          />
        ) : (
          <Button
            id="addProducts"
            icon="fa-plus"
            className={"btn btn-primary"}
            text={
              t("Add products") +
              (this.state.selectedItems.length > 0 ? " (" + this.state.selectedItems.length + ")" : "")
            }
            handler={this.submit}
          />
        );

      pageContent = (
        <div className="row" id="suse-products">
          <div className="col-sm-9">
            <Messages items={this.state.errors} />
            <div>
              <SectionToolbar>
                <div className="action-button-wrapper">
                  <div className="btn-group">
                    <Button
                      id="clearSelection"
                      icon="fa-eraser"
                      className={"btn-default"}
                      title={t("Clear products selection")}
                      text={t("Clear")}
                      handler={this.clearSelection}
                      disabled={this.state.selectedItems.length === 0}
                    />
                    {addProductButton}
                  </div>
                </div>
              </SectionToolbar>
              <Products
                data={this.state.serverData}
                loading={this.state.loading}
                readOnlyMode={this.state.sccSyncRunning}
                handleSelectedItems={this.handleSelectedItems}
                handleUnselectedItems={this.handleUnselectedItems}
                selectedItems={this.state.selectedItems}
                resyncProduct={this.resyncProduct}
                addOptionalChannels={this.addOptionalChannels}
                scheduledItems={this.state.scheduledItems}
                scheduleResyncItems={this.state.scheduleResyncItems}
              />
            </div>
          </div>
          <div className="col-sm-3 hidden-xs" id="wizard-faq">
            <SCCDialog
              forceStart={this.forceStartSccSync()}
              updateSccSyncRunning={(sccSyncStatus) => this.updateSccSyncRunning(sccSyncStatus)}
            />
            <hr />
            {this.state.selectedItems.length > 0 ? (
              <>
                <div className="text-left">
                  <h4>Selected products</h4>
                  <ul>
                    {this.state.selectedItems.map((i) => (
                      <li key={i.identifier}>
                        {i.label} [{i.arch}]
                      </li>
                    ))}
                  </ul>
                </div>
                <hr />
              </>
            ) : null}
            <h4>{t("Why aren't all products displayed in the list?")}</h4>
            <p>
              {t(
                "The products displayed on this list are directly linked to your Organization credentials (Mirror credentials) as well as your SUSE subscriptions."
              )}
            </p>
            <p>
              {t(
                "If you believe there are products missing, make sure you have added the correct Organization credentials in the previous wizard step."
              )}
            </p>
          </div>
        </div>
      );
    } else {
      pageContent = (
        <div className="alert alert-warning" role="alert">
          {t(
            "This server is configured as a Peripheral server in a Hub configuration. Products can only be managed on the Hub server."
          )}
        </div>
      );
    }

    return (
      <div className="responsive-wizard">
        <SetupHeader />
        {pageContent}
      </div>
    );
  }
}

type ProductsProps = {
  data: any[];
  loading?: boolean;
  readOnlyMode?: boolean;
  resyncProduct: any;
  addOptionalChannels: any;
  scheduledItems: any;
  scheduleResyncItems: any;
  selectedItems: any[];
  handleSelectedItems: (...args: any[]) => any;
  handleUnselectedItems: (...args: any[]) => any;
};

class ProductsState {
  popupItem: null | unknown = null;
  archCriteria: any[] = [];
  visibleSubList: any[] = [];
  showInstalledOnly = false;
  showSelectedOnly = false;
}

/**
 * Show the products data
 */
class Products extends Component<ProductsProps, ProductsState> {
  state = new ProductsState();

  getDistinctArchsFromData = (data: any[] = []) => {
    return Array.from(new Set(data.map((item) => item.arch)))
      .filter(Boolean) // Some items don't have an arch set so pick those out
      .sort();
  };

  filterData = (data) => {
    let filtered = data;

    if (this.state.archCriteria.length > 0) {
      filtered = filtered.filter((p) => this.state.archCriteria.includes(p.arch));
    }

    if (this.state.showInstalledOnly || this.state.showSelectedOnly) {
      filtered = filtered.filter((p) => {
        const isInstalled = this.state.showInstalledOnly && p.status === _PRODUCT_STATUS.installed;

        const isSelected =
          this.state.showSelectedOnly && this.props.selectedItems.some((item) => item.identifier === p.identifier);

        return isInstalled || isSelected;
      });
    }
    return filtered;
  };

  handleSelectedItems = (items) => {
    this.props.handleSelectedItems(items);
  };

  compareProducts = (prod1, prod2) => {
    const suseStr = "SUSE";
    const isProd1Suse = prod1.label.startsWith(suseStr);
    const isProd2Suse = prod2.label.startsWith(suseStr);

    // if one of the products is SUSE, it's lower in the ordering
    if (isProd1Suse && !isProd2Suse) {
      return -1;
    }
    if (!isProd1Suse && isProd2Suse) {
      return 1;
    }

    // otherwise use the label-based ordering
    return prod1.label.toLowerCase().localeCompare(prod2.label.toLowerCase());
  };

  buildRows = (message) => {
    return Object.keys(message).map((id) => message[id]);
  };

  showChannelsfor = (item) => {
    this.setState({ popupItem: item });
  };

  handleVisibleSublist = (id) => {
    this.setState((prevState) => {
      let arr = prevState.visibleSubList;
      if (arr.includes(id)) {
        arr = arr.filter((i) => i !== id);
      } else {
        arr = arr.concat([id]);
      }
      return { visibleSubList: arr };
    });
  };

  setFilters = (model) => {
    this.setState(model);
  };

  render() {
    const archFilter = (
      <div className="multiple-select-wrapper table-input-search">
        {/* TODO: Remove this <Form> wrapper once https://github.com/SUSE/spacewalk/issues/14250 is implemented */}
        <Form>
          <DEPRECATED_Select
            name="product-arch-filter"
            placeholder={t("Filter by architecture")}
            options={this.getDistinctArchsFromData(this.props.data)}
            isMulti
            onChange={(_, archCriteria) => this.setState({ archCriteria })}
          />
        </Form>
      </div>
    );

    const installedFilter = (
      <Form
        model={{
          showInstalledOnly: this.state.showInstalledOnly,
          showSelectedOnly: this.state.showSelectedOnly,
        }}
        onChange={this.setFilters}
      >
        <div className="d-flex align-items-center me-5">
          <span className="me-3 mb-1">{t("Filter by:")}</span>
          <span className="me-4">
            <DEPRECATED_Check name="showInstalledOnly" label={t("Installed")} />
          </span>
          <span>
            <DEPRECATED_Check name="showSelectedOnly" label={t("Selected")} />
          </span>
        </div>
      </Form>
    );
    return (
      <div>
        <CustomDataHandler
          data={this.buildRows(this.filterData([...this.props.data]).sort(this.compareProducts))}
          identifier={(raw) => raw.identifier}
          loading={this.props.loading}
          additionalFilters={[archFilter]}
          titleButtons={[installedFilter]}
          searchField={
            <SearchField
              filter={searchCriteriaInExtension}
              placeholder={t("Filter by product Description")}
              name="product-description-filter"
            />
          }
        >
          <CheckList
            data={(d) => d}
            bypassProps={{
              nestedKey: "extensions",
              isSelectable: true,
              selectedItems: this.props.selectedItems,
              listStyleClass: "product-list",
              showChannelsfor: this.showChannelsfor,
              cols: _COLS,
              resyncProduct: this.props.resyncProduct,
              scheduledItems: this.props.scheduledItems,
              scheduleResyncItems: this.props.scheduleResyncItems,
              handleVisibleSublist: this.handleVisibleSublist,
              visibleSubList: this.state.visibleSubList,
              readOnlyMode: this.props.readOnlyMode,
            }}
            handleSelectedItems={this.props.handleSelectedItems}
            handleUnselectedItems={this.props.handleUnselectedItems}
            treeLevel={1}
            childrenDisabled={false}
          />
        </CustomDataHandler>
        {this.state.popupItem ? (
          <ChannelsPopUp
            item={this.state.popupItem}
            addOptionalChannels={this.props.addOptionalChannels}
            onClose={() => this.setState({ popupItem: null })}
          />
        ) : null}
      </div>
    );
  }
}

type CheckListProps = {
  data: any;
  bypassProps: any;
  treeLevel: any;
  childrenDisabled?: boolean;
  handleSelectedItems: (...args: any[]) => any;
  handleUnselectedItems: (...args: any[]) => any;
};

/**
 * Generate a custom list of elements for the products data
 */
class CheckList extends Component<CheckListProps> {
  isRootLevel = (level) => {
    return DEPRECATED_unsafeEquals(level, 1);
  };

  render() {
    return this.props.data ? (
      <ul className={this.props.bypassProps.listStyleClass}>
        {this.isRootLevel(this.props.treeLevel) ? (
          <li className="list-header">
            <CustomDiv
              className="col text-center"
              width={this.props.bypassProps.cols.selector.width}
              um={this.props.bypassProps.cols.selector.um}
            ></CustomDiv>
            <CustomDiv
              className="col text-center"
              width={this.props.bypassProps.cols.showSubList.width}
              um={this.props.bypassProps.cols.showSubList.um}
            ></CustomDiv>
            <CustomDiv
              className="col col-description-width"
              width={this.props.bypassProps.cols.description.width}
              um={this.props.bypassProps.cols.description.um}
            >
              {t("Product Description")}
            </CustomDiv>
            <CustomDiv
              className="col"
              width={this.props.bypassProps.cols.arch.width}
              um={this.props.bypassProps.cols.arch.um}
              title={t("Architecture")}
            >
              {t("Arch")}
            </CustomDiv>
            <CustomDiv
              className="col text-right"
              width={this.props.bypassProps.cols.channels.width}
              um={this.props.bypassProps.cols.channels.um}
            >
              {t("Channels")}
            </CustomDiv>
            <CustomDiv
              className="col text-right"
              width={this.props.bypassProps.cols.recommended.width}
              um={this.props.bypassProps.cols.recommended.um}
            >
              {t("Recommended")}
            </CustomDiv>
            <CustomDiv
              className="col text-right"
              width={this.props.bypassProps.cols.mix.width}
              um={this.props.bypassProps.cols.mix.um}
            ></CustomDiv>
          </li>
        ) : null}
        {this.props.data.map((l, index) => {
          return (
            <CheckListItem
              key={l.identifier}
              item={l}
              bypassProps={this.props.bypassProps}
              handleSelectedItems={this.props.handleSelectedItems}
              handleUnselectedItems={this.props.handleUnselectedItems}
              treeLevel={this.props.treeLevel}
              childrenDisabled={this.props.childrenDisabled}
              index={index}
            />
          );
        })}
      </ul>
    ) : null;
  }
}

type CheckListItemProps = {
  item: any;
  bypassProps: any;
  treeLevel: any;
  childrenDisabled?: boolean;
  index: number;
  handleSelectedItems: (...args: any[]) => any;
  handleUnselectedItems: (...args: any[]) => any;
};

class CheckListItemState {
  withRecommended = true;
}

/**
 * A component to generate a list item which contains
 * all information for a single product
 */
export class CheckListItem extends Component<CheckListItemProps, CheckListItemState> {
  state = new CheckListItemState();

  UNSAFE_componentWillReceiveProps(nextProps) {
    if (this.isSelected(nextProps.item, nextProps.bypassProps.selectedItems)) {
      this.handleWithRecommendedState(nextProps.bypassProps.selectedItems);
    }
  }

  isRootLevel = (level) => {
    return DEPRECATED_unsafeEquals(level, 1);
  };

  isSelected = (item, selectedItems) => {
    return selectedItems.filter((i) => DEPRECATED_unsafeEquals(i.identifier, item.identifier)).length === 1;
  };

  isInstalled = () => {
    return this.props.item.status === _PRODUCT_STATUS.installed;
  };

  isSublistVisible = () => {
    return this.props.bypassProps.visibleSubList.includes(this.props.item.identifier);
  };

  handleSelectedItem = () => {
    const currentItem = this.props.item;
    // add base product first (the server fails if it tries to add extentions first)
    let arr = [this.props.item];

    // this item was selected but it is going to be removed from the selected set,
    // so all children are going to be removed as well
    if (this.isSelected(currentItem, this.props.bypassProps.selectedItems)) {
      arr = arr.concat(this.getChildrenTree(currentItem));
      this.handleUnselectedItems(arr);
    } else {
      // this item was not selected and it is going to be added to the selected set,

      // if any required product, add them first
      if (currentItem.required) {
        arr = arr.concat(currentItem.required);
      }

      // if it has the recommended flag enabled,
      // all recommended children are going to be added as well
      if (this.state.withRecommended && this.isRootLevel(this.props.treeLevel)) {
        arr = arr.concat(this.getRecommendedChildrenTree(currentItem));
      }
      this.handleSelectedItems(arr);
    }
  };

  getChildrenTree = (item) => {
    const arr = this.getNestedData(item);
    let nestedArr = [];
    arr.forEach((child) => {
      nestedArr = nestedArr.concat(this.getChildrenTree(child));
    });
    return arr.concat(nestedArr);
  };

  getRecommendedChildrenTree = (item) => {
    return this.getChildrenTree(item).filter((el) => el.recommended);
  };

  handleSelectedItems = (items) => {
    this.props.handleSelectedItems(items);
  };

  handleUnselectedItems = (items) => {
    this.props.handleUnselectedItems(items);
  };

  handleWithRecommended = () => {
    this.setState((prevState) => {
      const withRecommendedNow = !prevState.withRecommended;

      // only if this item is already selected
      if (this.isSelected(this.props.item, this.props.bypassProps.selectedItems)) {
        const arr = this.getRecommendedChildrenTree(this.props.item);
        // if the recommended flag is now enabled, select all recommended children
        if (withRecommendedNow) {
          this.props.handleSelectedItems(arr);
        } // else unselected them all
        else {
          this.props.handleUnselectedItems(arr);
        }
      }

      return { withRecommended: withRecommendedNow };
    });
  };

  // check if all recommended children are in the selection set,
  // and set the 'withRecommended' flag state accordingly
  handleWithRecommendedState = (arr) => {
    // it matters only for the root node
    if (DEPRECATED_unsafeEquals(this.props.treeLevel, 1)) {
      this.setState({
        withRecommended: this.getRecommendedChildrenTree(this.props.item).every((i) => arr.includes(i)) ? true : false,
      });
    }
  };

  scheduleResyncInProgress = () => {
    return this.props.bypassProps.scheduleResyncItems.includes(this.props.item.identifier);
  };

  productResyncScheduled = () => {
    return this.props.bypassProps.scheduledItems.includes(this.props.item.identifier);
  };

  resyncProduct = () => {
    this.props.bypassProps.resyncProduct(this.props.item.identifier, this.props.item.label);
  };

  getNestedData = (item) => {
    if (
      item &&
      this.props.bypassProps.nestedKey &&
      !DEPRECATED_unsafeEquals(item[this.props.bypassProps.nestedKey], null)
    ) {
      return item[this.props.bypassProps.nestedKey];
    }
    return [];
  };

  channelsStatusSync = (channelList, isRootProduct) => {
    const iconSize = isRootProduct ? "fa-1-5x" : "";
    const wrapPrefix = isRootProduct ? null : "(";
    const wrapSuffix = isRootProduct ? null : ")";
    const testPrefix = isRootProduct ? "Product" : "Child products";
    if (channelList.filter((c) => c.status === _CHANNEL_STATUS.failed).length > 0) {
      return (
        <span className="text-danger" title={t(testPrefix + " channels sync failed")}>
          {wrapPrefix}
          <i className={"fa fa-exclamation-circle " + iconSize}></i>
          {wrapSuffix}
        </span>
      );
    } else if (channelList.filter((c) => c.status === _CHANNEL_STATUS.syncing).length > 0) {
      return (
        <span className="text-info" title={t(testPrefix + " channels sync in progress")}>
          {wrapPrefix}
          <i className={"fa fa-spinner fa-spin " + iconSize}></i>
          {wrapSuffix}
        </span>
      );
    } else if (channelList.filter((c) => c.status === _CHANNEL_STATUS.synced).length > 0) {
      return (
        <span className="text-success" title={t(testPrefix + " channels synced")}>
          {wrapPrefix}
          <i className={"fa fa-check-circle " + iconSize}></i>
          {wrapSuffix}
        </span>
      );
    }
  };

  hasVisibleCheckbox = (item) => {
    return item.status === _PRODUCT_STATUS.available || item.status === _PRODUCT_STATUS.installed;
  };

  getSelectionSummary = (item, selectedItems) => {
    const selectedIds = new Set(selectedItems.map((i) => i.identifier));

    return this.computeSelectionSummary(item, selectedIds);
  };

  computeSelectionSummary = (item, selectedIds) => {
    const children = (item.extensions ?? []).filter(this.hasVisibleCheckbox);

    if (children.length === 0) {
      const isSelected = item.status === _PRODUCT_STATUS.installed || selectedIds.has(item.identifier);

      return {
        selected: isSelected ? 1 : 0,
        total: 1,
      };
    }

    return children.reduce(
      (summary, child) => {
        const childSummary = this.computeSelectionSummary(child, selectedIds);

        return {
          selected: summary.selected + childSummary.selected,
          total: summary.total + childSummary.total,
        };
      },
      {
        selected: 0,
        total: 0,
      }
    );
  };

  render() {
    const currentItem = this.props.item;
    const selectionState = getProductSelectionState(currentItem, this.props.bypassProps.selectedItems);
    const selectionSummary = this.getSelectionSummary(currentItem, this.props.bypassProps.selectedItems);

    /** generate item selector content **/
    let selectorContent: ReactNode = null;
    if (this.props.bypassProps.isSelectable && currentItem.status === _PRODUCT_STATUS.available) {
      selectorContent = (
        <ProductCheck
          id={"checkbox-for-" + currentItem.identifier}
          value={currentItem.identifier}
          onChange={this.handleSelectedItem}
          selectionState={getProductSelectionState(currentItem, this.props.bypassProps.selectedItems)}
          disabled={this.props.bypassProps.readOnlyMode || this.props.childrenDisabled}
          data-bs-toggle="tooltip"
          title={
            this.props.childrenDisabled
              ? t("To enable this product, the parent product should be selected first")
              : selectionState === "partially"
                ? t(`${selectionSummary.selected}/${selectionSummary.total} child products selected`)
                : selectionState === "checked"
                  ? t("Product selected")
                  : t("Select this product")
          }
        />
      );
    } else if (this.isInstalled()) {
      selectorContent = (
        <ProductCheck
          id={"checkbox-for-" + currentItem.identifier}
          value={currentItem.identifier}
          selectionState="checked"
          disabled={true}
          title={t("This product is mirrored.")}
        />
      );
    }

    /** generate show nested list icon **/
    let showNestedDataIconContent;
    if (this.getNestedData(currentItem).length > 0) {
      const openSubListIconClass = this.isSublistVisible() ? "fa-angle-down" : "fa-angle-right";
      showNestedDataIconContent = (
        <i
          className={"fa " + openSubListIconClass + " fa-1-5x pointer product-hover"}
          {...DEPRECATED_onClick(() => this.props.bypassProps.handleVisibleSublist(currentItem.identifier))}
        />
      );
    }

    /** generate product description content **/
    let handleDescriptionClick: (() => any) | undefined = undefined;
    let hoverableDescriptionClass = "";
    if (this.getNestedData(currentItem).length > 0) {
      handleDescriptionClick = () => this.props.bypassProps.handleVisibleSublist(currentItem.identifier);
      hoverableDescriptionClass = "product-hover pointer";
    }
    const productDescriptionContent = (
      <span
        className={"product-description " + hoverableDescriptionClass}
        {...DEPRECATED_onClick(handleDescriptionClick)}
      >
        {currentItem.label}&nbsp;
        {currentItem.recommended ? (
          <span className="recommended-tag" title={"This extension is recommended"}>
            {t("recommended")}
          </span>
        ) : null}
      </span>
    );

    /** generate recommended toggler if needed **/
    // only for root and installed products
    let recommendedTogglerContent;
    if (
      !this.isInstalled() &&
      this.isRootLevel(this.props.treeLevel) &&
      this.getNestedData(currentItem).some((i) => i.recommended)
    ) {
      recommendedTogglerContent = (
        <Toggler handler={this.handleWithRecommended.bind(this)} value={this.state.withRecommended} />
      );
    }

    /** generate channel sync status **/
    let channelSyncContent;
    if (this.isInstalled()) {
      const currentProductChannels = currentItem.channels.filter((c) => c.status !== _CHANNEL_STATUS.notSynced);
      channelSyncContent = this.channelsStatusSync(currentProductChannels, true);
    }

    let childProductChannelSyncContent;
    if (this.isInstalled()) {
      const childProductChannels: any[] = [];

      // add all channels of the subtree
      this.getChildrenTree(currentItem)
        .filter((product) => product.status === _PRODUCT_STATUS.installed)
        .forEach((prod) => {
          prod.channels
            .filter((channel) => channel.status !== _CHANNEL_STATUS.notSynced)
            .forEach((chan) => {
              childProductChannels.push(chan);
            });
        });

      childProductChannelSyncContent = this.channelsStatusSync(childProductChannels, false);
    }

    /** generate product resync button **/
    let resyncActionContent;
    if (this.isInstalled()) {
      const isResyncActionInProgress = this.scheduleResyncInProgress();
      const isResyncProductScheduled = this.productResyncScheduled();
      const isReadonly = this.props.bypassProps.readOnlyMode;

      let conditionalResyncStyleClass;
      let conditionalResyncTitle;

      if (isReadonly) {
        conditionalResyncStyleClass = "text-muted";
        conditionalResyncTitle = t("SCC product catalog refresh in progress");
      } else if (isResyncActionInProgress) {
        conditionalResyncStyleClass = "fa-spin text-muted";
        conditionalResyncTitle = t("Scheduling channels product resync");
      } else if (isResyncProductScheduled) {
        conditionalResyncStyleClass = "text-muted";
        conditionalResyncTitle = t("Channels product resync scheduled");
      } else {
        conditionalResyncStyleClass = "text-info";
        conditionalResyncTitle = t("Schedule channels product resync");
      }

      resyncActionContent = (
        <AsyncButton
          className="btn btn-default btn-sm"
          id="resyncProduct"
          defaultType="btn-default"
          disabled={isReadonly || isResyncActionInProgress || isResyncProductScheduled}
          action={!isReadonly ? this.resyncProduct : undefined}
          icon={isResyncProductScheduled ? "fa-clock-o " : "fa-refresh " + conditionalResyncStyleClass}
          title={conditionalResyncTitle}
        />
      );
    }

    const evenOddClass = this.props.index % 2 === 0 ? "list-row-even" : "list-row-odd";
    const productStatus = this.isInstalled() ? "product-installed" : "";
    return (
      <li className={evenOddClass + " " + (this.isSublistVisible() ? "sublistOpen" : "")} key={currentItem.identifier}>
        <div className={"product-details-wrapper " + productStatus} data-identifier={currentItem.identifier}>
          <CustomDiv
            className="col text-center"
            width={this.props.bypassProps.cols.selector.width}
            um={this.props.bypassProps.cols.selector.um}
          >
            {selectorContent}
          </CustomDiv>
          <CustomDiv
            className="col text-center"
            width={this.props.bypassProps.cols.showSubList.width}
            um={this.props.bypassProps.cols.showSubList.um}
          >
            {showNestedDataIconContent}
          </CustomDiv>
          <CustomDiv
            className="col col-description-width"
            width={this.props.bypassProps.cols.description.width}
            um={this.props.bypassProps.cols.description.um}
          >
            {productDescriptionContent}
          </CustomDiv>
          <CustomDiv
            className="col"
            width={this.props.bypassProps.cols.arch.width}
            um={this.props.bypassProps.cols.arch.um}
            title={t("Architecture")}
          >
            {this.isRootLevel(this.props.treeLevel) ? currentItem.arch : ""}
          </CustomDiv>
          <CustomDiv
            className="col text-right"
            width={this.props.bypassProps.cols.channels.width}
            um={this.props.bypassProps.cols.channels.um}
          >
            {channelSyncContent}
            {childProductChannelSyncContent}
            <button
              className="btn btn-tertiary showChannels"
              onClick={() => this.props.bypassProps.showChannelsfor(currentItem)}
              title={t("Show product's channels")}
            >
              <i className="fa fa-list" />
            </button>
          </CustomDiv>
          <CustomDiv
            className="col text-center"
            width={this.props.bypassProps.cols.recommended.width}
            um={this.props.bypassProps.cols.recommended.um}
          >
            {recommendedTogglerContent}
          </CustomDiv>
          <CustomDiv
            className="col text-center"
            width={this.props.bypassProps.cols.mix.width}
            um={this.props.bypassProps.cols.mix.um}
          >
            {resyncActionContent}
          </CustomDiv>
        </div>
        {this.isSublistVisible() ? (
          <CheckList
            data={this.getNestedData(currentItem)}
            bypassProps={this.props.bypassProps}
            handleSelectedItems={this.handleSelectedItems}
            handleUnselectedItems={this.handleUnselectedItems}
            treeLevel={this.props.treeLevel + 1}
            childrenDisabled={
              !(this.isSelected(currentItem, this.props.bypassProps.selectedItems) || this.isInstalled())
            }
          />
        ) : null}
      </li>
    );
  }
}

const ChannelsPopUp = (props) => {
  const [checked, setChecked] = useState<boolean[]>([]);
  const [installed, setInstalled] = useState<boolean>(props.item.status === _PRODUCT_STATUS.installed);

  const sorted = props.item.channels.sort((a, b) => a.label.toLowerCase().localeCompare(b.label.toLowerCase()));
  const [mandatoryChannels, optionalChannels] = _partition(sorted, (c) => !c.optional);

  useEffect(() => {
    setInstalled(props.item.status === _PRODUCT_STATUS.installed);
    setChecked(optionalChannels.map((i) => i.status === _CHANNEL_STATUS.synced));
  }, [props.item]);

  const updateChecked = (index) => {
    const updated = [...checked];
    updated[index] = !checked[index];
    setChecked(updated);
  };

  const showConfirm = () => {
    return !!optionalChannels.filter(
      (c) => c.status === _CHANNEL_STATUS.notSynced || c.status === _CHANNEL_STATUS.failed
    ).length;
  };

  const addOptionalChannels = () => {
    const channels = optionalChannels
      .filter((item, index) => checked[index])
      .filter((c) => c.status === _CHANNEL_STATUS.notSynced || c.status === _CHANNEL_STATUS.failed);
    if (channels.length !== 0) {
      props.addOptionalChannels(
        props.item.label,
        channels.map((c) => c.label)
      );
    }
  };

  const titlePopup = t("Product Channels - ") + props.item.label;
  const contentPopup = [
    installed && showConfirm() ? (
      <Messages
        key="messages"
        items={MessagesUtils.info(t("Select the optional channels you wish to add and confirm."))}
      />
    ) : null,
    <div key="channel-lists">
      <ChannelList title={t("Mandatory Channels")} items={mandatoryChannels} className={"product-channel-list"} />
      <ChannelList
        title={t("Optional Channels")}
        items={optionalChannels}
        className={"product-channel-list"}
        checked={installed ? checked : null}
        updateChecked={updateChecked}
      />
    </div>,
  ];

  return installed ? (
    <DangerDialog
      id={"show-channels-popup"}
      title={titlePopup}
      isOpen={!!props.item}
      onClose={() => props.onClose()}
      content={contentPopup}
      submitText={t("Confirm")}
      btnClass="btn-primary"
      onConfirm={showConfirm() ? () => addOptionalChannels() : undefined}
    />
  ) : (
    <Dialog
      id="show-channels-popup"
      isOpen={!!props.item}
      onClose={() => props.onClose()}
      content={contentPopup}
      title={titlePopup}
    />
  );
};

const decodeChannelStatus = (status) => {
  let decoded: ReactNode = "";
  switch (status) {
    case _CHANNEL_STATUS.notSynced:
      decoded = <span className="text-muted">{t("not synced")}</span>;
      break;
    case _CHANNEL_STATUS.syncing:
      decoded = <span className="text-info">{t("sync in progress")}</span>;
      break;
    case _CHANNEL_STATUS.synced:
      decoded = <span className="text-success">{t("synced")}</span>;
      break;
    case _CHANNEL_STATUS.failed:
      decoded = <span className="text-danger">{t("sync failed")}</span>;
      break;
  }
  return decoded;
};

const ChannelList = (props) => {
  return props.items.length > 0 ? (
    <div>
      <h4>{props.title}</h4>
      <ul className={props.className}>
        {props.items.map((c, i) => (
          <li key={c.label}>
            {props.checked && c.optional ? (
              <label style={{ marginBottom: "0px" }}>
                <input
                  type={"checkbox"}
                  checked={props.checked[i]}
                  onChange={() => props.updateChecked(i)}
                  disabled={c.status === _CHANNEL_STATUS.synced || c.status === _CHANNEL_STATUS.syncing}
                />
                &nbsp;<strong>{c.name}</strong>
              </label>
            ) : (
              <>
                &nbsp;<strong>{c.name}</strong>
              </>
            )}
            &nbsp;{decodeChannelStatus(c.status)}
            <br />
            {!DEPRECATED_unsafeEquals(c.id, -1) ? (
              <ChannelLink id={c.id} newWindow={true}>
                {c.label}
              </ChannelLink>
            ) : (
              c.label
            )}
          </li>
        ))}
      </ul>
    </div>
  ) : null;
};

export const renderer = () =>
  SpaRenderer.renderNavigationReact(<ProductsPageWrapper />, document.getElementById("products"));
