<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Java coding standards

Read by the implementer before pushing and by the reviewer. Scope: `java/` only.

Cite the section path and rule number when flagging a rule, for example "ruled out by Components > Managers, rule 2".

## What to review

1. Review only code added or changed in the PR. Code that already breaks a rule and is not touched by the PR is not flagged.
2. When a PR changes code that already broke a rule, suggest moving it to the right component; do not report it as a violation.

## Components

Recognise the component by its role, as described at the start of each subsection.

### Calls between components

1. Only these calls between components are allowed: entry point → Manager, Manager → Factory, Manager → Manager, Manager → external system (Salt, Cobbler, ...). Any other call between components is a violation, for example Factory → Factory, Factory → Manager, entry point → Factory, entry point → entry point (same or different protocol).

### Entry points

Entry point (Controller / Handler): receives input from outside the business logic and dispatches work. Struts Actions (`extends RhnAction`, `RhnSetAction`, `RhnListAction`, `DispatchAction`, ...), Spark controllers (`com.suse.manager.webui.controllers`), XMLRPC handlers (`extends BaseHandler`), Taskomatic jobs (`extends RhnJavaJob`, `implements RhnJob`), message actions (`implements MessageAction`).

1. An entry point does not contain business logic or modify Entities. Shared logic goes in a Manager; shared presentation helpers (parameter parsing, rendering) go in a helper class.
2. Input shape (e.g. missing parameter, bad format) is checked in the entry point; business rules (e.g. permissions, state) in the Manager.

### Managers

Manager: business rules, validation and orchestration.

1. A Manager does not know which protocol called it: no Spark `Request`/`Response`, XMLRPC types, HTTP status codes or JSON.
2. A Manager does not throw or return errors specific to one entry point (e.g. `FaultException` and its subclasses are XMLRPC errors). This holds even when the Manager is only called by one entry point today. Suggest a standard or domain exception instead; when several errors must be reported together, `UyuniErrorReport` can be used.
3. If a caller has to make several calls in a specific order to complete one operation, that sequence belongs in one Manager method.
4. When a change adds to a Manager a group of methods for a sub-topic the Manager does not cover yet (e.g. addresses in a `UserManager`), suggest moving that logic to a dedicated class used by the Manager: another Manager (e.g. `UserAddressManager`) or an internal helper (e.g. `SystemEntitler`, used by `SystemEntitlementManager`). Do not flag a Manager for its existing size, nor for methods that fit its current topic. This is a suggestion, not a violation.

### Factories

Factory: persistence, i.e. the Repository role. Recognised by `extends HibernateFactory` or direct use of the Hibernate session or mode queries. A `*Factory` that only builds objects (GoF factory, e.g. `SerializerFactory`, `HandlerFactory`) is not a persistence Factory. When flagging a Factory rule, say that "Factory" here means the persistence component.

1. A Factory does not contain business rules. A condition on domain state that decides what happens belongs in a Manager.

## Naming

1. A new class named `*Service` gets a warning: in this codebase the Service Layer role is played by Managers, so business logic goes in a `*Manager`. Suggest the `*Manager` name.
2. A new class named `*Factory` that does not do persistence gets an informational comment: "Factory" also names the persistence component here, so the name can mislead readers. Do not report it as a violation.

## Tests

1. A new or changed public Manager method comes with a test in the matching `*ManagerTest` that exercises its business rules directly, not only through an entry point.
2. An entry point test covers only the entry point's own behaviour: input shape checks, conversion of input and output, and mapping of exceptions to protocol errors. It does not repeat the Manager's business cases. An entry point that only passes arguments to a Manager and returns the result does not need a test. The test may go through the real Manager; mocking it is not required.
