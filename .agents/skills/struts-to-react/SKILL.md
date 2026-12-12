---
name: struts-to-react
description: Migrate one Struts form or detail page (a `*.do` URL) to a Spark controller plus React page, including RBAC schema, removal of the old Struts code, tests, Cucumber updates and changelogs. Use when the user gives a legacy page URL such as /rhn/account/UserDetails.do and asks to migrate it. Supports form and read-only detail pages only; list (rhn:list) and tabbed pages are out of scope.
disable-model-invocation: true
argument-hint: "[/rhn/path/Page.do]"
allowed-tools: Read Grep Glob Edit Write Bash(npm *) Bash(npx *) Bash(mvn *) Bash(git status*) Bash(git diff*) Bash(reuse lint*)
---

# Migrate a Struts page to Spark + React

Target page: $ARGUMENTS (a legacy page URL, e.g. `/rhn/account/UserDetails.do`). If empty, ask the user for it. No spec file is needed.
Reference migration: the "My Account" page (`/rhn/manager/account/user-details`). Read its files
as the template before planning:

- Java: `java/core/src/main/java/com/suse/manager/webui/controllers/account/` (`UserDetailsController`; `service/UserDetailsService`; `beans/UserDetailsJson`, `beans/UserDetailsRequest`), jade template under `java/core/src/main/resources/com/suse/manager/webui/controllers/account/templates/`, test `java/core/src/test/java/com/suse/manager/webui/controllers/account/UserDetailsControllerTest.java`
- React: `web/html/src/manager/account/` (`index.ts`, `UserDetails/user-details{,.renderer,.types,.test}.ts*`), registered in `web/html/src/manager/index.ts`
- Style references: `admin/handlers/ServerSettingsController.java`, `web/html/src/manager/admin/server-settings/`

If a path above no longer exists, locate it with `grep -rl UserDetailsController java/core/src/main`.

Follow the root `AGENTS.md` (smallest complete change, no unrelated refactors, SPDX headers, changelog rules).

## Workflow: plan first, then implement

Work in plan mode. If plan mode is not active, stop and ask the user to switch to it (Shift+Tab) before exploring. Ask the user about every doubt (scope, URL, behavior differences) before writing the plan; do not guess.
Never ask "is the plan ok" in text: present it with ExitPlanMode.

### 1. Explore (read-only)
1. Find the mapping: `grep -n 'path="/<dir>/<Page>"' java/webapp/src/main/webapp/WEB-INF/struts-config.xml` (GET action and the `...Submit` POST action, form bean, forwards, `acls` property).
2. Read the action classes, JSP, included `.jspf` fragments, form bean definition, validation XSD (`validation/<formName>.xsd`), and any helper (`*ActionHelper`).
3. **Scope gate:** if the page uses `rhn:list`/`rhn:listdisplay` tables, tabs with sub-pages, or wizard flows, stop and tell the user it is out of scope.
4. Find every reference to the URL: `grep -rn '<Page>.do\|<path>' java/core/src java/webapp web/html/src testsuite schema` (menu in `MenuTree.java` + `MenuTreeTest`, `header.jsp`, other JSPs/actions/forwards, `nav/*.xml`, RBAC data in `schema/spacewalk/common/data/endpoint*.sql`, acceptance features). Links from already-migrated sibling pages must point to the new URL; drop query parameters and JSON fields that only existed for the old URL (e.g. `?uid=`).
5. **Shared code and sibling pages:** for every action class/JSP/fragment/form bean/XSD the page uses, grep for other users (other `<action>` mappings in `struts-config.xml` with the same `type`, `name` or validation XSD, JSP includes, Java references). Group them into: the target page, other legacy pages (e.g. `/users/EditAddress.do` uses the same actions as `/account/EditAddress.do`), and non-page code (helpers, tests).
   - If other legacy pages use the same code, **stop and ask the user** (`AskUserQuestion`): list each sibling URL and the shared classes, with the options "migrate them too (same plan)" and "migrate only the target page, keep the shared code". Wait for the reply before continuing the exploration or writing the plan. Apply the scope gate (step 3) to every sibling the user adds.
   - Never delete code that a page still on Struts uses. Delete shared code only once every page using it is migrated. If siblings stay on Struts, list the kept shared code and those pages, and why, in the plan.
6. Look up the English text of every message key in `java/core/src/main/resources/com/redhat/rhn/frontend/strings/{jsp,java,database}/StringResource_en_US.xml`.

### 2. UI parity checklist (mandatory in the plan)
Table with one row per element on the old page: label (exact English text), field/control, validation (min/max length, required), visibility/ACL rule (`rhn:require`, role checks), enabled/disabled conditions, links, buttons, messages, with the React component that replaces it.
Take length limits and conditional requirements from the validation XSD/JSP and keep them in named constants with a comment naming the XSD.
The new UI must match the old one; any intentional difference must be listed and approved. Ask the user to compare old/new in a browser at the end (you cannot render the app).

### 3. Business logic parity
Port the action logic into a `<Page>Service` in the `service` sub-package (like `UserDetailsService`), keeping the same validations, ordering and messages. Reuse existing helpers and the existing validation XSD (`Validator` + `ValidatorService`) instead of re-implementing; keep the XSD where it is if other pages still use it. Port input cleaning the form bean or action applied (e.g. `Scrubber.scrub`, trimming). Scrubbing is often implicit: a form bean of type `ScrubbingDynaActionForm` in `struts-config.xml` is scrubbed by `RhnRequestProcessor` on every String field except those listed in its `no_scrub` property (`no_paren_scrub` keeps parentheses), so scrub the same fields in the service. Errors are localized server-side with `LocalizationService` and returned as `ResultJson.error(messages)` with HTTP 400. Call out any behavior that cannot be ported 1:1 (e.g. Struts form defaults) in the plan.

### 4. Plan contents
Context, UI parity table, logic parity notes, files to add/change/delete, sibling pages migrated or left on Struts, shared code kept, RBAC and schema changes, tests, Cucumber impact, verification, open questions.
Note that specs may use wrong paths: the Java sources are under `java/core/src/main/java`, not `java/code/src`; there is no React Router, pages are registered by key in `web/html/src/manager/<area>/index.ts`.

## Implementation rules

**Backend** (`com.suse.manager.webui.controllers.<area>`; the service goes in `<area>.service` and the request/response beans in `<area>.beans`, the controller stays in `<area>`):
- `<Page>Controller.initRoutes(JadeTemplateEngine jade)`: `get("/manager/<area>/<page>", withUserPreferences(withCsrfToken(withUser(...))), jade)` for the view and `post("/manager/api/<area>/<page>", withUser(...))` for the API. Use the matching `withOrgAdmin`/`withProductAdmin` wrapper if the old action had `acls`.
- Gson with `serializeNulls()`, plus `ECMAScriptDateAdapter` only if the payload has `Date` fields; beans for request/response; return `ResultJson.success(data, messages)` / `ResultJson.error(messages)`.
- Jade template: copy `server-settings.jade`, change the element id, page key and renderer arguments.
- Register in `java/core/src/main/java/com/suse/manager/webui/Router.java`.
- If the old action redirected to another page with a success message, use `FlashScopeHelper`: the POST calls `FlashScopeHelper.flash(request, message)` and returns `ResultJson.successMessage(message)`; the target controller adds `FlashScopeHelper.flash(request)` to the jade model as `flashMessage`. If the target page is not migrated, ask the user how to show the message.
- Checkstyle: see the `run-java-checkstyle` skill (e.g. javadoc on public methods, lines at most 120 characters).

**Frontend** (`web/html/src/manager/<area>/<Page>/`):
- `index.ts` exports `{"<area>/<page>": () => import("./<Page>/<page>.renderer")}`; add the area to `web/html/src/manager/index.ts`.
- `renderer.tsx` uses `SpaRenderer.renderNavigationReact`; component wrapped in `withPageWrapper`; use `TopPanel`, `Panel`, `Form`, `Text`, `Password`, `Check`, `Select`, `AsyncButton`, `Network.post`.
- Strings: reuse the exact English text through `t()`. Markup goes in one string with rich-text tags: `t("... <strong>x</strong>", { strong: (s) => <strong>{s}</strong> })`; do not split sentences. List the new strings (they need `.po` translation) in the final report.
- After a successful post that redirected in Struts, set `window.location.href` to the target page; the target page shows `flashMessage` with `showSuccessToastr` in a `useEffect` and renders `<MessagesContainer />`.
- Keep field names, button text and success messages that Cucumber steps depend on.

**Navigation / removal:**
- Point `MenuTree.java`, `MenuTreeTest.java`, `header.jsp`, other JSPs and Struts forwards to the new URL (`/rhn/manager/<area>/<page>`).
- Remove the Struts mappings, action, JSP and old tests only when no page still on Struts uses them (see "Shared code and sibling pages"). Fix stale javadoc references.
- Leave `StringResource_*.xml` entries alone (separate cleanup).

**RBAC schema:**
- In `schema/spacewalk/common/data/endpoint.sql` and `endpointNamespace.sql` replace the old `.do` endpoints with the new view (GET) and API (POST) endpoints, keeping the same namespace and access modes as the old ones.
- Add `schema/spacewalk/upgrade/next/NNN-rbac-<topic>.sql`: list `next/`, use the highest number + 1 (never reuse a number) and copy the structure of a sibling `*-rbac-*.sql` (idempotent inserts, then `DELETE FROM access.endpoint` for the old URLs; `endpointNamespace` cascades).
- `schema/spacewalk/postgres/main.sql` is generated and untracked: do not edit it.

**Changelogs / headers:**
- Changelogs: follow the `write-changelog` skill (format, location, validation; ask the user for the target branch). A migration normally needs three fragments sharing one `<author>.<topic>`: `java/spacewalk-java.changes.*`, `web/spacewalk-web.changes.*`, and `schema/spacewalk/susemanager-schema.changes.*` (because of the `upgrade/next` script, e.g. `- Update RBAC endpoints of the Edit Address page`).
- SPDX headers: follow the `check-reuse-licensing` skill for every new file (Jade files are covered by `REUSE.toml`).

## Tests (mandatory)

- Java: `<Page>ControllerTest extends BaseControllerTestCase` covering view model, successful update, each validation error, permission/role-dependent behavior, invalid body, and the flash message on the target view if one is used. Update tests of deleted/changed Struts classes and `MenuTreeTest`.
- Jest: `<page>.test.tsx` covering render of every field, conditional elements, payload posted, redirect (`window.location.href`) after success, flash toastr, error toastr, disabled states. Mock `Network.post` with `jest.spyOn(...).mockImplementation(() => Utils.cancelable(promise))` (create rejected promises lazily).
- Cucumber (static only): grep `testsuite/features` and `testsuite/features/step_definitions` for the old URL, menu path, field names/ids and page texts. Update what changed, following `testsuite/AGENTS.md` and `testsuite/CODING_STANDARDS.md` (read both first; cite the rule section when relevant). Run a Cucumber `--dry-run` and RuboCop if available. **Never run acceptance tests locally.** In the final report, list the affected scenarios (file + scenario name) for the user to watch in CI.

## Verification (report every check you could not run, with the reason)

- Frontend: use the `run-frontend-checks` skill (install, TypeScript, ESLint on `html/src/manager/<area>` and `html/src/manager/index.ts`, Jest with `--testPathPattern <page>`).
- Java tests: use the `run-java-tests` skill (database check, Maven setup, log handling) with `-Dtest='<Page>ControllerTest,MenuTreeTest'`.
- Java style: use the `run-java-checkstyle` skill.
- Licensing: use the `check-reuse-licensing` skill (`reuse lint`).

## Finish
Stop at the working tree: no commit, no PR. Final report: what changed, the new schema migration file and that its number is unique, the changelog fragments, the UI parity table result, behavior differences, sibling pages migrated or left on Struts, shared code kept, new strings needing translation, checks run / not run, affected Cucumber scenarios, and a reminder to confirm the target base branch with the user before opening a PR.
