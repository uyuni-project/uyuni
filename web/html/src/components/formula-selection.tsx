/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

import { type ReactNode, Component } from "react";

import { SectionToolbar } from "components/section-toolbar/section-toolbar";
import { MessagesContainer, showErrorToastr, showInfoToastr, showWarningToastr } from "components/toastr/toastr";

import { Utils } from "utils/functions";
import { DEPRECATED_unsafeEquals } from "utils/legacy";

import { AsyncButton, Button } from "../components/buttons";
import Network from "../utils/network";
import { MessageType } from "./messages/messages";
const capitalize = Utils.capitalize;

type Props = {
  dataUrl: string;
  saveRequest: (...args: any[]) => any;
  warningMessage?: string;
  addFormulaNavBar: (...args: any[]) => any;
};

type State = {
  formulas: Record<string, any>;
  activeSelectedFormulas?: any;
  groups: { groupless: any[] };
  activeFormulas: any[];
  acviteSelectedFormulas: any[];
  showDescription: boolean | string;
  messages: MessageType[];
  errors: MessageType[];
};

class FormulaSelection extends Component<Props, State> {
  constructor(props: Props) {
    super(props);

    this.state = {
      formulas: {},
      groups: { groupless: [] },
      activeFormulas: [],
      acviteSelectedFormulas: [],
      showDescription: false,
      messages: [],
      errors: [],
    };
    this.init();
  }

  init = () => {
    Network.get(this.props.dataUrl).then((data) => {
      const groupDict = { groupless: [] };
      const formulaDict: any = {};
      data.formulas.forEach(function (e) {
        e.selected = data.selected.indexOf(e.name) >= 0;
        const group = e.group || "groupless";
        if (DEPRECATED_unsafeEquals(groupDict[group], undefined)) groupDict[group] = [];
        groupDict[group].push(e);
        formulaDict[e.name] = e;
      });
      this.setState({
        activeFormulas: get(data.active, data.selected),
        activeSelectedFormulas: data.selected,
        formulas: formulaDict,
        groups: groupDict,
      });
    });
  };

  withUpdatedFormulas = (
    prevState: Readonly<State>,
    isSelected: (name: string, formula: any) => boolean
  ): Pick<State, "formulas" | "groups"> => {
    const formulas: Record<string, any> = {};
    for (const [name, formula] of Object.entries(prevState.formulas)) {
      formulas[name] = { ...formula, selected: isSelected(name, formula) };
    }
    const groups = { groupless: [] as any[] } as State["groups"];
    for (const [groupName, groupFormulas] of Object.entries(prevState.groups)) {
      groups[groupName] = groupFormulas.map((formula) => formulas[formula.name]);
    }
    return { formulas, groups };
  };

  saveRequest = () => {
    const selectedFormulas: unknown[] = [];
    jQuery.each(this.state.formulas, function (name, formula) {
      if (formula.selected) selectedFormulas.push(name);
    });

    this.setState({ activeFormulas: selectedFormulas });
    return this.props.saveRequest(this, selectedFormulas).then(() => {
      this.init();
      window.scrollTo(0, 0);
    });
  };

  resetChanges = () => {
    this.setState((prevState) => {
      const selectedFormulas = prevState.activeSelectedFormulas ?? [];
      return this.withUpdatedFormulas(prevState, (name) => selectedFormulas.indexOf(name) >= 0);
    });
  };

  removeAllFormulas = () => {
    this.setState((prevState) => this.withUpdatedFormulas(prevState, () => false));
  };

  getGroupItemState = (group) => {
    let selectedCount = 0;
    group.forEach(function (formula) {
      if (formula.selected) selectedCount++;
    });
    if (selectedCount === 0) return 0;
    else if (selectedCount === group.length) return 1;
    else return 2;
  };

  getListIcon = (state) => {
    if (!state) return "fa fa-lg fa-square-o";
    else if (DEPRECATED_unsafeEquals(state, 1)) return "fa fa-lg fa-check-square-o";
    else return "fa fa-lg fa-minus-square-o";
  };

  getListStyle = (state) => {
    if (state) return "list-group-item list-group-item-info";
    else return "list-group-item";
  };

  getDescription(formula) {
    if (this.state.showDescription === formula.name)
      return <p className="list-group-item-text formula-description">{formula.description}</p>;
    else return null;
  }

  generateList = () => {
    const list: ReactNode[] = [];
    const groups = this.state.groups;

    if (groups.groupless.length > 0) {
      list.push(
        <span key="groupless" className="list-group-item disabled">
          <strong>
            <i className="fa fa-lg fa-square-o" />
            {t(" No group")}
          </strong>
        </span>
      );
      groups.groupless.forEach(function (this: FormulaSelection, formula) {
        list.push(
          <button
            onClick={this.onListItemClick}
            id={formula.name}
            key={formula.name}
            title={formula.description}
            className={this.getListStyle(formula.selected)}
          >
            <i className={this.getListIcon(formula.selected)} />
            &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;
            {capitalize(formula.name)}
            {formula.description ? (
              <i id={"info_button_" + formula.name} className="fa fa-lg fa-info-circle pull-right" />
            ) : null}
            {this.getDescription(formula)}
          </button>
        );
      }, this);
    }
    for (const group_name in groups) {
      if (group_name === "groupless") continue;
      const group = groups[group_name];
      const group_state = this.getGroupItemState(group);
      list.push(
        <button
          onClick={this.onGroupItemClick}
          id={"group_" + group_name}
          key={"group_" + group_name}
          className={this.getListStyle(group_state)}
        >
          <strong>
            <i className={this.getListIcon(group_state)} />
            {" " + capitalize(group_name)}
          </strong>
        </button>
      );
      group.forEach(function (this: FormulaSelection, formula) {
        list.push(
          <button
            onClick={this.onListItemClick}
            id={formula.name}
            key={formula.name}
            className={this.getListStyle(formula.selected)}
          >
            <i className={this.getListIcon(formula.selected)} />
            &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;
            {capitalize(formula.name)}
            {formula.description ? (
              <i
                id={"info_button_" + formula.name}
                data-bs-toggle="tooltip"
                title={formula.description}
                className="fa fa-lg fa-info-circle pull-right"
              />
            ) : null}
            {this.getDescription(formula)}
          </button>
        );
      }, this);
    }
    return list;
  };

  onListItemClick = (e) => {
    e.preventDefault();
    const formulaId =
      e.currentTarget?.id ||
      (DEPRECATED_unsafeEquals(e.target.href, undefined) ? e.target.parentElement.id : e.target.id);
    const formula = this.state.formulas[formulaId];

    if (e.target.id.startsWith("info_button_")) {
      this.setState((prevState) => ({
        showDescription: prevState.showDescription === formula.name ? false : formula.name,
      }));
    } else {
      this.setState((prevState) =>
        this.withUpdatedFormulas(prevState, (name, item) => (name === formula.name ? !item.selected : item.selected))
      );
    }
  };

  onGroupItemClick = (e) => {
    e.preventDefault();

    let groupEl = e.target;
    while (!groupEl.id.startsWith("group_")) groupEl = groupEl.parentElement;
    const groupName = groupEl.id.slice(6);
    this.setState((prevState) => {
      const group = prevState.groups[groupName];
      const state = this.getGroupItemState(group);
      const nextSelected = state !== 1;
      return this.withUpdatedFormulas(prevState, (_name, item) =>
        group.some((groupFormula) => groupFormula.name === item.name) ? nextSelected : item.selected
      );
    });
  };

  componentDidUpdate(prevProps, prevState) {
    if (this.props.warningMessage !== prevProps.warningMessage && this.props.warningMessage) {
      showWarningToastr(this.props.warningMessage);
    }
    if (this.state.messages !== prevState.messages && this.state.messages.length > 0) {
      showInfoToastr(
        <>
          {this.state.messages.map((msg, index) => (
            <div key={`error${index}`}>{msg}</div>
          ))}
        </>
      );
    }
    if (this.state.errors !== prevState.errors && this.state.errors.length > 0) {
      showErrorToastr(
        <>
          {this.state.errors.map((err, index) => (
            <div key={`error${index}`}>{err}</div>
          ))}
        </>,
        { autoHide: false }
      );
    }
  }

  render() {
    this.props.addFormulaNavBar(this.state.activeFormulas);

    return (
      <div>
        <p>
          {t(
            "On this page you can select Salt Formulas for this group/system, which can then be configured on group and system level. This allows you to automatically install and configure software."
          )}
        </p>
        <SectionToolbar>
          <div className="action-button-wrapper d-block w-100">
            <MessagesContainer />
            <span className="btn-group pull-right">
              <Button
                id="clear-btn"
                icon="fa-eraser"
                text="Remove all"
                className="btn-default"
                handler={this.removeAllFormulas}
              />
              <Button
                id="reset-btn"
                icon="fa-undo"
                text="Reset Changes"
                className="btn-default"
                handler={this.resetChanges}
              />
              <AsyncButton
                className="btn-primary"
                id="save-btn"
                icon="fa-floppy-o"
                action={this.saveRequest}
                text={t("Save")}
              />
            </span>
          </div>
        </SectionToolbar>
        <div className="panel panel-default">
          <div className="panel-heading">
            <h4>{t("Formulas")}</h4>
          </div>
          <div className="panel-body">
            <form
              id="chooseFormulaForm"
              className="form-horizontal"
              onSubmit={function (e) {
                e.preventDefault();
              }}
            >
              <div className="row">
                <label htmlFor="chooseFormulas" className="col-lg-3 control-label">
                  Choose formulas:
                </label>
                <div className="col-lg-6">
                  <div id="chooseFormulas" className="list-group">
                    {this.generateList()}
                  </div>
                </div>
              </div>
            </form>
          </div>
        </div>
      </div>
    );
  }
}

function get(value, def) {
  if (DEPRECATED_unsafeEquals(value, undefined)) return def;
  return value;
}

export { FormulaSelection };
