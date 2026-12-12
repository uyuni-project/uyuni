<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Java coding standards

Read by the implementer before pushing and by the reviewer. Scope: `java/` only.

Cite the section name when flagging a rule.

## What to review

- Review only code added or changed in the PR. Code that already breaks a rule and is not touched by the PR is not flagged.
- When a PR changes code that already broke a rule, suggest moving it to the right component; do not report it as a violation.

## Components and boundaries

- Recognise the component by its role:
  - Entry point (Controller / Handler): receives input from outside the business logic and dispatches work. Struts Actions (`extends RhnAction`, `RhnSetAction`, `RhnListAction`, `DispatchAction`, ...), Spark controllers (`com.suse.manager.webui.controllers`), XMLRPC handlers (`extends BaseHandler`), Taskomatic jobs (`extends RhnJavaJob`, `implements RhnJob`), message actions (`implements MessageAction`).
  - Manager: business rules, validation and orchestration.
  - Factory: persistence, i.e. the Repository role. Recognised by `extends HibernateFactory` or direct use of the Hibernate session or mode queries. A `*Factory` that only builds objects (GoF factory, e.g. `SerializerFactory`, `HandlerFactory`) is not a persistence Factory. When flagging a Factory rule, say that "Factory" here means the persistence component.
- Only these calls between components are allowed: entry point → Manager, Manager → Factory, Manager → Manager, Manager → external system (Salt, Cobbler, ...). Any other call between components is a violation, for example Factory → Factory, Factory → Manager, entry point → Factory, entry point → entry point (same or different protocol).
- An entry point does not contain business logic or modify Entities. Shared logic goes in a Manager; shared presentation helpers (parameter parsing, rendering) go in a helper class.
- A Manager does not know which protocol called it: no Spark `Request`/`Response`, XMLRPC types, HTTP status codes or JSON.
- A Manager does not throw or return errors specific to one entry point (e.g. `FaultException` and its subclasses are XMLRPC errors). This holds even when the Manager is only called by one entry point today. Suggest a standard or domain exception instead; when several errors must be reported together, `UyuniErrorReport` can be used.
- A Factory does not contain business rules. A condition on domain state that decides what happens belongs in a Manager.
- If a caller has to make several calls in a specific order to complete one operation, that sequence belongs in one Manager method.
- Input shape (missing parameter, bad format) is checked in the entry point; business rules (permissions, state) in the Manager.
- A new class named `*Service` gets a warning: in this codebase the Service Layer role is played by Managers, so business logic goes in a `*Manager`. Suggest the `*Manager` name.
- A new class named `*Factory` that does not do persistence gets an informational comment: "Factory" also names the persistence component here, so the name can mislead readers. Do not report it as a violation.
