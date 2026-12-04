# Sub-spec: migrate one tab of a tabbed page

Loaded from `SKILL.md` when the scope gate finds that the target URL is a tab of a
navigation tree. It adds to, and where stated overrides, the main skill.

**One tab per run.** Migrate only the tab whose URL the user gave. The other tabs stay on
Struts and must keep working. Never put several tabs in one plan. If the user gave the
whole page rather than one tab, ask which tab to migrate first.

List tabs and wizard flows stay out of scope (see the scope gate in `SKILL.md`): if the
chosen tab uses `rhn:list`/`rhn:listdisplay`, stop and tell the user.

## 1. Detect the tab (exploration)
- Find the nav tree: `grep -rn '/rhn/<dir>/<Page>.do' java/webapp/src/main/webapp/WEB-INF/nav/`
  (it is the content of an `<rhn-tab-url>` element).
- Record the tree label, tab name, `formvar` (the id request parameter), the tab `acl`
  and the tree `acl_mixins`. The plan must list them.
- Record the other tabs of the tree and say that they stay on Struts.

## 2. Shared tab chrome
The old JSP gets the title, toolbar and tabs from the nav tree. In the new page:
- The jade template renders the header (toolbar, icon, `h1`) and the tabs; React renders
  only the tab body. This replaces `TopPanel` for tab pages.
- Tabs come from `ViewHelper.getInstance().renderNavigationMenu(request, "/WEB-INF/nav/<tree>.xml")`
  and are put in the model as `tabs` (jade: `!{tabs}`). Put the call in a `protected`
  `renderTabs(Request)` method so the controller test can stub it.
- Port header-only ACLs (for example the "Manage Channel" link shown to channel admins)
  into the jade model as booleans computed in the service.
- Port the old toolbar and help link into the jade header too: buttons (e.g. Delete,
  Deactivate/Reactivate) that point to Struts actions that stay keep their old URL, and
  conditional buttons (e.g. depending on a disabled user) get their booleans from the model.
  The help link uses `docsLocale` (see `users-user-details.jade`). When those actions
  forward back to the page with errors, see "Navigation / removal" in `SKILL.md`.
- Reference: `ChannelDetailsController`, `ChannelDetailsService` and
  `channels/templates/channel-details.jade` under
  `java/core/src/{main/java,main/resources}/com/suse/manager/webui/controllers/channels/`;
  React in `web/html/src/manager/channels/ChannelDetails/`.

## 3. Nav XML
- Change only the `<rhn-tab-url>` of the migrated tab to `/rhn/manager/<area>/<page>`.
- Keep `acl`, the other tabs and `formvar` unchanged. Add `<rhn-tab-directory>` only when
  the old tab had sub-URLs that must still highlight it.

## 4. Pages keyed by an entity id (`?cid=`, `?sid=`, ...)
- The view route reads the id from the query string: parse it, look it up with the
  user-scoped factory method (for example `ChannelFactory.lookupByIdAndUser`), and
  `halt(404)` if the id is invalid, missing or not visible to the user.
- The POST body carries the id. Return 400 for an invalid body, 404 for an unknown entity
  and 403 when the user may see but not change it. Port the permission rule from the old
  action and from the nav `acl`/`acl_mixins`, not only from the JSP.
- The RBAC namespace of the old endpoint is kept (see the RBAC rules in `SKILL.md`).

## 5. Links to the tab
Besides JSP, Java and menu references, update links in React: shared components such as
`web/html/src/components/links.tsx`, other TSX under `web/html/src`, and JSP fragments
(`*.jspf`). The channel details migration touched about 25 such files. Grep for the old
URL with and without the query string in `java`, `web` and `testsuite`.

## 6. Tests
- Java: the controller test stubs `renderTabs`; cover 404 (bad/missing id), 403, 400 and
  the flash message on the view.
- Jest: cover only the tab body (the header and tabs are server-rendered).

## 7. Report
List the tabs of the tree that are still on Struts, so the user can pick the next one.
