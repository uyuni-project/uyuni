<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
-->

# Search Server: Specification for a Re-implementation

Status: draft for review. It describes the behavior of `search-server/spacewalk-search`
(package `spacewalk-search`, service `rhn-search`) as found in the repository, plus
the planned improvements. Code references are relative to
`search-server/spacewalk-search/`.

A prototype of Phase 1 exists in `search-server/uyuni-search`. Where it differs from the text, or where this spec
changed because of it, the section says so. It was compared with the old server on synthetic data
(§10) and on real data (§10.1).

## 1. Purpose and scope

The search server is a local, internal service. It does **not** search documentation.
It maintains full-text indexes of Uyuni objects, which it builds by polling the Uyuni
PostgreSQL database. It answers search requests from the Uyuni web application
(`java/core`), which is its only client. Searchable object types:

| Index name | Content |
|---|---|
| `package` | Packages (name, version, summary, ...) |
| `errata` | Errata / advisories |
| `server` | Registered systems (about 45 attributes) |
| `hwdevice` | Hardware devices of systems |
| `snapshotTag` | Snapshot tags of systems |
| `serverCustomInfo` | Custom system info values |
| `xccdfIdent` | XCCDF (SCAP) identifiers, such as CVE ids |

For the packages, errata and systems indexes, results are filtered so that a user only
sees objects they are allowed to see.

### 1.1 Delivery phases

- **Phase 1 (this spec's main body):** a drop-in replacement. It keeps the XML-RPC
  contract (§3) and Lucene-compatible query behavior (§5) unchanged, apart from the score thresholds (§5.5)
  and the small differences of §5.1 and §5.2. No change is needed in `java/core`.
- **Phase 2 (planned, keep in mind from the start):** replace XML-RPC with a REST-like
  JSON-over-HTTP API (§12) and migrate the Java callers. The Phase 1 design must not
  block this. In particular, the transport layer must be thin and separate from the
  search, visibility and indexing logic, and all of that logic must work with plain typed
  request/response objects, not XML-RPC types.
- **Phase 3 (evaluation, only after Phase 2 is done):** evaluate replacing the separate index store with
  PostgreSQL full-text search (§12.1). This depends on Phase 2, because it needs structured queries
  instead of the Lucene syntax. The search logic of Phase 1 must therefore sit behind an
  interface (search, visibility, indexing) so the engine can be exchanged.
- **Phase 1.5 (candidate, between Phase 1 and 2):** run the new search server as its own container, like the
  other Uyuni microservices (§2.1), instead of inside the server container. It has migration effort of its
  own, which is why it is a separate step and not part of Phase 1. Phase 1 must not prevent it, see §2.1.

### 1.2 Non-goals

- Documentation or web crawling. `nutch/` is mentioned in the README but not present or used.
- Changing the product's user-visible search features.
- Remote or multi-tenant exposure. The service stays local to the server host (or container).

## 2. Deployment context

- Runs as a systemd service `rhn-search.service` next to the Uyuni server (a container in
  current Uyuni). Entry point is `Main`. Restart policy: `on-failure`.
- Listens on `search.rpc_address:search.rpc_port`, default `127.0.0.1:2828`. Clients read
  `search_server.host` / `search_server.port` (`ConfigDefaults.getSearchServerUrl()`,
  `java/core/.../common/conf/ConfigDefaults.java:742`) and build `http://host:port/RPC2`.
- Reads PostgreSQL via JDBC with the `db_*` settings from `rhn.conf`. The pool is limited
  by `search.connection.maxPoolSize` (10).
- Stores indexes below `search.index_work_dir`, default `/var/lib/rhn/search/indexes`
  (one subdirectory per index, named as in §3.4). The service needs this directory
  to persist across restarts.
- Config files: defaults in `/usr/share/rhn/config-defaults/rhn_search.conf`,
  overridden by `/etc/rhn/rhn.conf`. The memory heap is set via
  `rhn-search.java.maxmemory` (default 512 MB, 32 MB initial). Directories can be
  overridden by the system properties `rhn.config.dir` and `search.config.dir`.
- Maintenance command: `rhn-search cleanindex` stops the service, deletes all index
  directories and the `rhnIndexerWork` rows (`DeleteIndexes`), then starts the
  service so everything is rebuilt (§7.6).
- Logs to `/var/log/rhn/search/` (log4j2, logrotate). Whatever replaces it should keep a
  comparable log location, or log to stdout/journal, whichever the container setup expects.

### 2.1 Running as a separate service (Phase 1.5)

Today the search server runs as `rhn-search.service` inside the server container, and
the web application reaches it on `127.0.0.1`. Other Uyuni components that already run as separate
containers are, for example, `containers/server-attestation-image` (built from
`microservices/coco-attestation`) and `containers/server-hub-xmlrpc-api-image`. The new search server could follow
that pattern. Phase 1 keeps the in-container service, but must be built so that Phase 1.5 is configuration and
packaging work, not a redesign:

- **Configuration from the environment as well as `rhn.conf`:** every setting of §8, including the database
  connection, must be overridable by environment variables or a mounted config file. Defaults stay as they are.
- **Listen address configurable:** the default stays `127.0.0.1`. The new container always runs in the same pod as
  the server, and containers of a pod share one network namespace, so the service stays on the pod's localhost and the
  loopback boundary still protects the unauthenticated endpoint. Only if it is ever bound to a pod or
  cluster network address does the authentication of §11, item 8 become a **precondition**.
- **Client side:** `search_server.host` / `search_server.port` already allow a remote host, so the Java callers do
  not need to change for this (only the deployment values do).
- **Index storage:** `search.index_work_dir` must be a dedicated volume, for example a persistent volume in the Helm chart. With rebuild
  from the database being always possible (§7.6), a lost volume costs time but no data.
- **Database access:** the service needs a database account with read access to the source tables of §4, the
  visibility tables of §6, `pxtsessions`, and read/write access to `rhnIndexerWork`. A dedicated, least-privilege
  role is recommended instead of reusing the main application account.
- **Lifecycle:** the service must start while the database is still unavailable and retry, report readiness (the
  `/healthz` of §12 comes earlier here, so a health endpoint belongs to Phase 1.5), and shut down cleanly on SIGTERM.
- **Logging to stdout**, with a format switch, so that container logs work.
- **Operations:** `cleanindex` must be usable without systemd (for example as a command of the same binary or an
  admin call), and the container image and Helm values (`containers/`) need the new service, its volume, and network
  policy. Both the podman-based and the Helm-based server deployments have to be covered.
- **Migration:** on upgrade the old in-container service is removed from the server image, and the first start of the
  new container rebuilds the indexes (§7.6). Searches return partial results until that has finished, which for
  large installations can take a long time; surface the progress via the status of §12 or the logs.

Decision: the search server always belongs to the server pod, never to an independent deployment. The prototype
(Phase 1) runs next to the server in the server container, as the old service does today. In addition, from the start,
CI runs it as a standalone process or container against a seeded PostgreSQL (needed for the golden tests of §10), so
that the separation of Phase 1.5 is proven early. Still open for Phase 1.5: how the single-container (mgradm/podman)
installation, whose tooling lives outside this repository (uyuni-tools), starts the additional container.

Status of the prototype: the configuration through environment variables (§8), logging to stdout, the
`cleanindex` and `index-once` commands without systemd, a database that is unavailable at start (indexing retries at
every interval) and a clean stop on SIGTERM are done. A health endpoint, `GET /healthz`, is already there, with the
number of documents and the state of the jobs per index. Open: a JSON log format, the dedicated database role, the
image, the Helm values and the migration of the old service.

## 3. Wire protocol (Phase 1: must stay compatible)

### 3.1 Transport

HTTP/1.1 `POST /RPC2` with an XML-RPC body, `Content-Type: text/xml` response. Any other
path returns HTTP 404 with a small HTML page. There is no authentication. The trust boundary
is the loopback interface.

XML-RPC handlers are registered under the names `index`, `db` and `admin`
(`search.rpc_handlers`). Methods are called as `index.search`, and so on.

### 3.2 Methods

#### `index.search`

```
index.search(sessionId: string, indexName: string, query: string, fineGrained: boolean) -> [Result]
```

- `sessionId` is the web session id (`pxtsessions.id`) of the requesting user. It is a string
  to avoid XML-RPC int overflow, and is parsed as a 64-bit integer.
- `indexName`: one of the index names in §1.
- `query`: a query in the syntax of §5.
- `fineGrained`: `true` makes multi-token phrase terms require all n-grams (AND). `false` makes them
  match any n-gram (OR, forgiving matches such as spelling variants). See §5.3.
- Returns an ordered list (best first) of `Result` structs (§3.3).
- Legacy overloads also exist (a numeric `sessionId`, a missing `fineGrained`, and a `lang` parameter
  which is accepted but ignored). Only the 4-argument string form is used by clients. A
  re-implementation may drop the others, but must not reject the 4-argument form. `lang` is
  hard-coded to `en_US`. The prototype takes the session id, the index name and the query, then an optional
  language string, which it ignores, and an optional boolean `fineGrained` (false if missing).
- For `package`, `errata` and `server`, results are post-filtered by visibility (§6). Other indexes
  are not filtered by the server today.

Callers: `PackageSearchHelper`, `ErrataSearchAction`, `SystemSearchHelper`, `XccdfSearchHelper`
(all in `java/core/src/main/java/com/redhat/rhn/frontend/action/`) and the XML-RPC API handlers
`PackagesSearchHandler` and `SystemSearchHandler`, which build on the same helpers.

#### `db.search`

```
db.search(sessionId: string, namespace: string, query: string) -> [Result]
```

Runs a predefined SQL query instead of a full-text search. `query` has the form
`queryName:(param0, param1, ...)`. Parameters are split on commas and trimmed. The `namespace`
argument is currently unused. Only two queries exist (`db/errata_handler.xml`), both restricted
to errata in channels available to the session user's organization. Results contain `id` only.

| `queryName` | Params | Behavior |
|---|---|---|
| `listErrataByCVE` | `%cve%` (SQL LIKE pattern) | Errata whose CVE name matches `LOWER(cve.name) LIKE param0` |
| `listErrataByIssueDateRange` | `from`, `to` as `YYYY-MM-DD HH24:MI:SS` | Errata issued in the range (inclusive), ordered by issue date ascending |

A malformed query (no `:(` or no `)`) is a query error (100). So is an unknown query name in the prototype, the old
server answered with a generic fault (code -1). The prototype numbers the results by position in `rank`, the old server
returned -1.

#### `admin.updateIndex`

```
admin.updateIndex(indexName: string) -> boolean
```

Triggers an immediate indexing run for the named job (§7). Returns `true` if scheduled and
`false` if the name is unknown or scheduling fails. Names accepted are the **task names** of §3.4,
which differ from the index name for packages. The Java server calls it after errata changes
(`ErrataManager.java:1589`). Returns immediately without waiting for the run to finish.

### 3.3 `Result` struct

| Field | Type | Notes |
|---|---|---|
| `rank` | int | Position in the result list |
| `id` | string | Object id, as a string |
| `name` | string | Display name (see per-index mapping in §4) |
| `uuid` | string | Only set for `server`; otherwise `""` |
| `score` | float | Relevance score from the engine |
| `matchingField` | string | Field the first query term matched on (§5.5) |
| `matchingFieldValue` | string | Stored value of that field |

Additional members, for specific indexes only:

- `hwdevice`: `serverId`. `name` is the device `description`.
- `snapshotTag`: `serverId`, `snapshotId`; `name` is the tag name.
- `serverCustomInfo`: `serverId`, `value`.

Clients read `id` and `name` (and `uuid`, `matchingField*`, and the extras above). A new implementation
may add fields but must not remove or rename any. The Java callers do not interpret the `id` of `serverCustomInfo`
results (they read `serverId` and `value`), so its format may change (§4.6).

### 3.4 Index names versus task names

| Index name (search, storage dir) | Task name (`admin.updateIndex`, scheduler) | `rhnIndexerWork.object_type` |
|---|---|---|
| `package` | `packages` | `package` |
| `errata` | `errata` | `errata` |
| `server` | `server` | `server` |
| `hwdevice` | `hwdevice` | `hwdevice` |
| `snapshotTag` | `snapshotTag` | `snapshot_tag` |
| `serverCustomInfo` | `serverCustomInfo` | `server_custom_info` |
| `xccdfIdent` | `xccdfIdent` | `xccdf_ident` |

(`package` vs `packages` is a historical inconsistency of `BuilderFactory` that must be preserved in Phase 1.
Note that `IndexPackagesTask` writes to `package`, and `IndexHandler` and `DeleteIndexes` also use `package`.)

The checkpoint names of the last column are the ones of the old server. With the same names, two search servers on one
database skip what the other has indexed, and one resets the checkpoint of the other. The prototype uses its own names,
`uyuni-search/<name>` (for example `uyuni-search/package` and `uyuni-search/snapshot_tag`), so that it can run next to
the old server on one database. The column is `VARCHAR(40)`, the longest name has 31 characters. `cleanindex` of one
server removes only its own rows.

### 3.5 Error model

XML-RPC faults:

| Code | Meaning |
|---|---|
| 100 | Query could not be parsed (also: bad `db.search` query form) |
| 200 | Index or engine error |
| 300 | Database error |

Searching an index that does not exist yet, or one that is empty, must return an empty list
(today this is detected by matching the Lucene error text; a re-implementation should check
for the missing index explicitly).

## 4. Data model per index

SQL for loading source rows is in `src/config/com/redhat/satellite/search/db/*.xml` (MyBatis
mappers). **That SQL is part of the contract and should be carried over verbatim** unless the
Uyuni schema has changed. Fields are named as in the indexer tasks
(`src/java/com/redhat/satellite/search/scheduler/tasks/`).

"Keyword" means the value is one case-sensitive token (no tokenization). "Text" means the default
n-gram analysis (§5.1). "Std" means standard tokenization without n-grams. "Stored" fields
can be returned in results. Unless stated, a field is text and stored.

The prototype also indexes a companion field `F_word` for every text field `F` that is expanded into n-grams. It holds
the whole words of the value, is not stored, and is not listed with each field below (§5.1). Std fields have none.

### 4.1 `package`

Source: `listPackagesFromId` (`package.xml`; `rhnPackage` joined to name, EVR, arch).

- `id` (keyword, unique key).
- Text: `name`, `description`, `summary`.
- Keyword: `arch`, `version`, `release`, `filename`. `epoch` is also keyword, but is not populated
  by the current task.
- Result `name` = `name`.

### 4.2 `errata`

Source: `listErrataFromId` (`errata.xml`).

- `id` (keyword, unique key).
- Indexed fields: `name` (= the `advisory`, stored), `advisoryName` (keyword, stored), and `synopsis`,
  `description`, `topic`, `solution` (Std, not stored).
- The document builder drops every other field, namely `advisory`, `advisoryType`, `advisoryRel`, `product`,
  `issueDate`, `updateDate`, `notes`, `orgId`, `created`, `modified`, `lastModified`.
  **Known bug:** clients build queries on `notes` and `product` (`ErrataSearchAction.java` "all fields" mode), which therefore never match. A
  re-implementation should index them (improvement, §11); the observable change is only that more results appear.
  The prototype indexes them as Std like the other free text fields. As n-gram text, a loose search matched every erratum
  with an `e` or `n` in its notes.
- Result `name` = advisory.
- Only the first indexing of an errata is recorded (§7.4).

### 4.3 `server` (systems)

Source: `getServerByIdOrDate` (`server.xml`; `rhnServer` plus LEFT JOINs to info, RAM, location, DMI,
CPU, virtual instance and the primary network interface).

- `id` (keyword, unique key) and `system_id` (text copy of the id, so prefix search with n-grams works).
- Text fields: `name`, `description`, `info`, `runningKernel`, `machine`, `rack`, `room`, `building`,
  `address1`, `address2`, `city`, `state`, `country`, `hostname`, `ipaddr`, `ip6addr`, `dmiVendor`,
  `dmiSystem`, `dmiProduct`, `dmiBiosVendor`, `dmiBiosVersion`, `dmiBiosRelease`, `dmiAsset`, `dmiBoard`,
  `cpuBogoMIPs`, `cpuCache`, `cpuFamily`, `cpuStepping`, `cpuFlags`, `cpuModel`, `cpuVersion`, `cpuVendor`,
  `cpuAcpiVersion`, `cpuApic`, `cpuApmVersion`, `cpuChipset`, `uuid`.
- `name` and `hostname` use the "server name" analysis (§5.1): lowercase, split on whitespace, `.` and `-`, then n-grams.
- Range-searchable keyword fields: `checkin`, `registered` (dates, minute resolution), `ram`, `swap`,
  `cpuMHz`, `cpuNumberOfCpus` (numbers). See §5.4 for the encoding.
- Result `name` = `name`, `uuid` = `uuid`.

### 4.4 `hwdevice`

Source: `getHardwareDeviceById` (`hwdevice.xml`, table `rhnDevice`). Unique key: `id`.
Fields: `serverId`, `pciType` and `id` keyword; the others are text: `classInfo`, `bus`, `detached`,
`device`, `driver`, `description`, `vendorId`, `deviceId`, `subVendorId`, `subDeviceId`.
Result `name` = `description`.

### 4.5 `snapshotTag`

Source: `getSnapshotTagByIdOrDate` (`snapshot_tag.xml`). The unique key `uniqId` is a composite id of
`(serverId, snapshotId)` computed by `SnapshotTag.makeUniqId`. Fields (keyword): `snapshotId`, `tagNameId`,
`serverId`, `orgId`, `created`, `modified`. Text: `name`. The document `id` is the tag id from the SQL
(`rhnTag.id`), several snapshots can share it. The composite id is only the unique key `uniqId`, which the old
server indexes as n-gram text (D13). Clients use `serverId`/`snapshotId`.
Result `name` = tag name.

### 4.6 `serverCustomInfo`

Source: `getServerCustomInfoByIdOrDate` (`server_custom_info.xml`). Unique key `id` is a composite of
`(serverId, keyId)` (`ServerCustomInfo.makeUniqId`, a plain concatenation that can collide; the prototype uses `<serverId>-<keyId>`). Fields: `serverId`, `created`, `modified`,
`createdBy`, `lastModifiedBy` and `id` are keyword. Text: `value`, `label`.

### 4.7 `xccdfIdent`

Source: `getXccdfIdentById` (`xccdf_ident.xml`). Fields: `id` (keyword, unique), `identifier` (text).
Result `name` = `identifier`. Queries are of the form `identifier:(...)`.

## 5. Search semantics

### 5.1 Analysis (tokenization)

The original uses Lucene 2.x (`NGramTokenFilter`, `StandardAnalyzer`). The behavior to reproduce:

- **Text (default analyzer):** standard tokenization, lowercase, then every token is expanded into all
  character n-grams of length `search.min_ngram` (1) to `search.max_ngram` (5). A token of length 7 that is
  `abcdefg` yields `a, ab, abc, abcd, abcde, b, bc, ...`. This makes any 1 to 5 character fragment of a token
  matchable (substring-style search).
- **Server name analysis** (`name`, `hostname` of `server`): split on whitespace, `.` and `-`; lowercase;
  then n-gram.
- **Keyword:** the whole value is a single token. Case is preserved; queries on keyword fields are
  case-sensitive.
- **Std** (errata `synopsis`, `description`, `topic`, `solution`, and in the prototype `notes` and `product`):
  standard tokenization and lowercase, no n-grams, and no stop words (D15).
- The query is analyzed with the same analyzer as the field it targets. The prototype only differs in one point: a
  word is expanded into n-grams of at least 3 characters (`search.min_query_ngram`, default 3), because the
  1 and 2 character n-grams of a longer word match almost every document and only add noise. A word shorter than that
  is searched as it is, it is an n-gram of the index as well. The index is unchanged.
- **Whole words (prototype).** The n-grams cannot tell the word `vi` from the same letters inside `device`. So every
  text field `F` that is expanded into n-grams has a companion field `F_word` with its whole words: standard
  analyzer, lower case, no n-grams. For the system `name` and `hostname` the splitter of this section without
  n-grams. The field is added automatically for every such field and named by its suffix `_word`. A query word in
  `F` adds a clause on `F_word` for each of its words, with a score factor (`WORD_BOOST`, 3, not tuned), so that a
  hit that contains the word ranks above one that only contains its fragments. This clause only adds score. The
  n-gram clause stays the one that decides what matches. If a word could match on its own, a query of several words
  such as `CVE-2020-1234` would match everything that contains `cve`. The matching field of a hit (§5.5, item 4) is
  reported as `F`, not as `F_word`.
- **Known difference (tokenizer):** the standard tokenizer of Lucene 9 follows the Unicode word rules and splits
  a word at a hyphen. The one of Lucene 2 kept a word with a hyphen and a digit whole (`asset-12`, `upgrade-5`).
  A query for `asset-12` now needs the n-grams of `asset` and of `12`, which can be in different places of a text. On the
  seeded data this added a few hits and removed none. Check it on real data (§10.1).

### 5.2 Query syntax

Classic Lucene query parser syntax, as produced by the clients:

- Field terms: `field:term`, `field:(a b)`, boolean operators `AND`, `OR`, `NOT` (uppercase, the
  clients uppercase them), `+` / `-`, grouping with `()`, boosts (`^2`), prefix wildcard (`term*`),
  phrases (`"a b"`).
- Default field when none is given: `name`.
- Ranges: `field:{a TO b}` (exclusive) and `field:[a TO b]` (inclusive).
- Parse errors produce fault 100.
- Unquoted words are split at white space and combined with OR, as in Lucene 2. This needs an explicit setting in
  Lucene 9. Without it, the words of `name:(nginx static)` were analyzed together and all their n-grams required at
  once, so a fine-grained search behaved like AND.
- The limit of boolean clauses is raised to 65536, a long text has up to 15 n-grams per character. This replaces the
  retry loop of the old server (D11). A query above the limit is a query error (100).

Examples of real queries, to be used as acceptance cases:

```
(name:(kernel)^2 summary:(kernel) filename:(kernel)) AND (arch:x86_64 arch:noarch )
(description:(q) topic:(q) solution:(q) notes:(q) product:(q) name:(q) synopsis:(q))
(name:(RHSA-2020:1234))
(name:(foo) filename:(foo))
identifier:(CVE-2020-1234 OR CVE-2021-4321)
hostname:(web*) ipaddr:(10.0.*)
ram:{0 TO 4096}
cpuMHz:{2000 TO 9223372036854775807}
checkin:["20200101" TO "20210101"]
```

(The exact date and range strings are built in `SystemSearchHelperType`; see its `buildQuerySearchCheckin`, `buildQuerySearchRegistered`.)

### 5.3 Phrase handling and `fineGrained`

`NGramQueryParser` rewrites any phrase query produced from analyzed text (that is, every multi-n-gram token
of a text field) into a boolean query of single n-gram term queries. With `fineGrained=false` they are
all optional (SHOULD): any shared n-gram scores, so near-matches and typos are returned and
ranked lower. With `fineGrained=true` they are all required (MUST): the stricter variant used for
"advanced"/free-form queries.

### 5.4 Numbers and dates

- Numeric keyword fields (`ram`, `swap`, `cpuMHz`, `cpuNumberOfCpus`, `cpuBogoMIPS`) are stored in Lucene
  `NumberTools` encoding (fixed-width base-36), so that range queries over strings sort numerically.
  A range whose two bounds are all digits is converted with the same encoding before the query is executed.
  Stored values are decoded for `matchingFieldValue`.
- Date keyword fields (`checkin`, `registered`) are `DateTools` strings at minute resolution (12 characters,
  `yyyyMMddHHmm`). A range whose two bounds are both 12 characters long is executed as a constant-score range query.
- Boundaries `0` and `Long.MAX_VALUE` are used by clients for "less than" and "greater than" searches.

A new implementation does not have to use this encoding internally, as long as the range queries above return the same sets.

### 5.5 Result post-processing

1. Results are ordered by score, descending. `rank` is the index in that order.
2. Old server: hits below a score threshold are dropped, and the cut-off applies to all following hits (the list is sorted). The prototype changes this, see the decision below the list:

   | Index | Rule |
   |---|---|
   | `server`, `hwdevice`, `snapshotTag`, `serverCustomInfo` | score < `search.system_score_threshold` (0.01) |
   | `errata`, first query field is `name` | score < `search.errata.advisory_score_threshold` (0.30) |
   | `errata`, other | score < `search.errata_score_threshold` (0.01) |
   | all others (`package`, `xccdfIdent`) | score < 0.001, or score < `search.score_threshold` (0.10) beyond the 10th hit |

3. `search.max_hits_returned` (0 = unlimited) caps the list.
4. `matchingField` is the field of the first term of the rewritten query (falling back to the first field
   name in the query string). `matchingFieldValue` is the stored value of that field in the hit
   (`""` if not stored). The UI shows these to explain why a result matched. Note that the field is decided by the
   query alone: it is the same for every hit of a request, even if a hit matched in another field. Only the value
   is per hit. A per-hit matching field would explain the results better (§11, item 10).

The prototype uses `ClassicSimilarity` (the TF-IDF of Lucene 2) and normalizes the returned scores to a top score
of 1 when the best score is above 1, as the old `Hits` did.

**Decision: relative thresholds.** The absolute thresholds above depended on the score normalization of Lucene 2
(coordination and query norm), which Lucene 9 no longer has. Copied over, they let all weak n-gram matches of a loose
search pass (3.6 times more package hits than the old server, mostly noise), and in the other direction the old
values cut valid errata hits of queries with many clauses. Measured against the old server on seeded data
(§10), the prototype uses these rules instead:

- Only loose searches (`fineGrained=false`) are cut. A fine-grained search returns everything that matches
  completely.
- A loose search has two groups of hits, and returns the **first group that has a hit the user may see**: first the
  hits that match completely (all n-grams of every word, and all words searched in the same field, as the result
  of the fine-grained search of the same query), then the near matches, which is what a misspelled word finds.
  Deciding before the visibility check would show nothing to a user who cannot see the complete matches.
- A word shorter than 3 characters (`search.min_query_ngram`) is no fragment in a complete match: it is part of every
  name that contains these letters, `vi` of `device`. It has to be the whole word, found in the companion field
  `F_word` (§5.1). A word of 3 or more characters is still searched as a fragment (`lib` finds `library`), but the
  hits with the exact word come first.
- A near match needs a fraction of the score of the best hit **that the user may see**: `search.near_match_ratio.system`
  (0.5), `search.near_match_ratio.errata_advisory` (0.3), `search.near_match_ratio.errata` (0.5),
  `search.near_match_ratio` (0.5, packages and `xccdfIdent`). The old keys `search.score_threshold` and the three
  others are ignored, with a warning in the log, because their values are absolute scores of Lucene 2. The first 10
  are always kept. Before the visibility
  check, hits below 10 percent of the top score are dropped, to bound the number of ids that are checked.

Measured on real data (§10.1), packages of openSUSE Leap, loose search, per query: spelled correctly, recall 1.00 and
0 non-matching hits (old server: 1.00 and 191); misspelled, recall 0.87 and 42 non-matching hits (old server: 0.92
and 380). A loose search for `qt` returns 2.8 thousand hits in 0.17 seconds, the old server 84 thousand in 10 seconds.

The whole-word fields (§5.1) changed the short words of the same data (322 thousand packages, loose search in name
and summary). `vi` returns 81 hits instead of 3837, the first are `myspell-vi` and `aspell-vi`. `go` returns 1106 hits
instead of 2902, and the package `go` is first. For `gcc`, `git` and `vim` the number of hits is the same, but the
package of that name is the first hit now, where it was `relaxngcc-javadoc`, `jgit` and `vimb`. Typo tolerance did not
change (recall 0.87, 43 non-matching hits per query, before 42). The index is rebuilt automatically after the change of
the format (about 100 seconds for the 322 thousand packages), the package index has 367 MB on disk. There is no
figure from before the change for the size.

Scores are engine-specific. A different engine will not produce the same numbers, so the thresholds must be
re-tuned empirically in the new implementation, using the golden tests of §10. Preserve the **ordering by relevance**
and the idea of cutting off the tail, not the exact values.

## 6. Visibility filtering (security-relevant)

After the engine returns hits for `package`, `errata` or `server`, the id list is intersected with the ids
that the requesting user may see, using one SQL query per index, in batches of at most 1000 ids (an old Oracle
limit; PostgreSQL does not need it):

| Index | Query | Rule (summary) |
|---|---|---|
| `package` | `verifyPackageVisibility` (`package.xml`) | Package is in a channel that is public and owned by a trusted org of the user's org, or protected with a channel trust for the user's org, or in a channel family the user has permissions for |
| `errata` | `verifyErrataVisibility` (`errata.xml`) | Same channel rules, through `rhnChannelErrata` |
| `server` | `verifyServerVisibility` (`server.xml`) | Row exists in `rhnUserServerPerms` for the session's user |

The session id is resolved through `pxtsessions` (`web_user_id`). The order of the hits is preserved. An unknown or
expired session yields no visible rows, i.e. an empty result.

Requirements:

- Fail closed: if the visibility check cannot run, return an error, never unfiltered results.
- `hwdevice`, `snapshotTag`, `serverCustomInfo` and `xccdfIdent` are **not** filtered by the server. The Java callers
  filter by system permissions afterwards. Phase 1 keeps this; verify it in `SystemSearchHelper` before
  changing it. A hardening option is listed in §11.

## 7. Indexing

### 7.1 Overview

Every index is filled and kept current by a background job in the service itself, which reads from the
Uyuni database. Nothing pushes data in. The jobs differ in how they pick up changes (§7.4).

### 7.2 When indexing runs

1. **At service start:** all seven jobs are scheduled to fire immediately (start time = now). After a
   fresh install, or after `rhn-search cleanindex`, the first run therefore does the complete initial
   indexing in the background while the service is already answering requests (with empty or partial results).
2. **Periodically:** each job repeats indefinitely at a fixed interval of `search.schedule.interval`
   milliseconds (default 300000, i.e. 5 minutes), measured between job starts. If a run was missed, the trigger
   is rescheduled to the next regular time and the existing repeat count is kept (no catch-up burst).
3. **On demand:** `admin.updateIndex(taskName)` fires a one-off trigger for the job at once (§3.2).
   The Java server uses it after errata changes (so new errata are searchable without waiting up to 5 minutes).
4. **Not on a DB change.** There are no notifications from the database or from the web application, so changes
   become visible with a delay of up to one interval, and (for packages and errata) only for new rows (§7.4).

Jobs are independent of each other and run in a scheduler thread pool. A job's runs for the same index must not overlap
(`GenericIndexTask` is a Quartz `StatefulJob`). `IndexPackagesTask` and `IndexErrataTask` are not
stateful, so an on-demand run can overlap a periodic run. This is only prevented by the Lucene index write lock;
a run that cannot get it logs "Indexer already running. Skipping" and ends without error.

Prototype: every index has its own thread, so runs of one index never overlap (D4). The interval is measured between
the starts of two runs. Requests of `admin.updateIndex` that arrive while one is queued share that run. The checkpoint
time is only written at the end of a complete run, and it is the database time from before the first row was read
(D5), so an interrupted run reads all changed rows again.

### 7.3 Run algorithm (per job)

Common steps (`GenericIndexTask`, used by `server`, `hwdevice`, `snapshotTag`, `serverCustomInfo`, `xccdfIdent`):

1. Create the empty index if it doesn't exist (so searching works before any record exists).
2. Read the checkpoint from `rhnIndexerWork`, selected by `object_type` (§3.4):
   - `last_id`: the highest object id handled so far (0 if there is no row).
   - `last_modified`: the timestamp of the last checkpoint write (epoch if there is no row).
3. Run the job's source query (`get...ByIdOrDate` / `get...ById`) with `id = last_id` and
   `last_modified`, ordered by id ascending. It returns every row that is new (`id > last_id`) and, for
   the queries that support it, changed (`modified >= last_modified`; see §7.4).
4. For each row, build the document (§4) and **upsert** it by the unique field: delete any existing document
   with that key, then add the new one.
5. Every 10 documents (the prototype: 1000, after committing the documents), and after the last one, write a checkpoint: `UPDATE rhnIndexerWork SET last_id = <id of
   the current row>, last_modified = <now>`, or `INSERT` if no row exists. `now` is the indexer's clock at that time.
6. After all rows, **delete** stale documents: select all ids that exist in the source table, walk through
   all documents in the index, and remove each document whose unique field is not in that id set.

`IndexPackagesTask` and `IndexErrataTask` differ: step 4 is a plain *add* without removing an existing
document, and step 6 is skipped (they never update or delete).

### 7.4 What each job picks up

| Job | New rows | Changed rows | Deleted rows | Notes |
|---|---|---|---|---|
| packages | `id > last_id` | not picked up | not removed | Visibility filtering hides packages that are no longer in a channel; removed packages stay in the index |
| errata | `id > last_id` | not picked up | not removed | Edited errata keep stale index content |
| server | `id > last_id` | `modified >= last_modified` on server, network address, info/checkin, RAM, location, DMI or CPU | yes | One document per system |
| hwdevice | `id > last_id` | not picked up | yes | |
| snapshotTag | `tag_id > last_id` or `modified > last_modified` | yes | yes | Rows ordered by `snapshot_id`, though `last_id` compares to `tag_id` (inconsistent; see §11) |
| serverCustomInfo | not by id | `modified > last_modified` only | yes | `last_id` is stored but not used in the query |
| xccdfIdent | `id > last_id` | not picked up | yes | |

Known weaknesses of the current mechanism (to be handled by the new design, §11):

- `last_modified` is the indexer host's clock at the time of the checkpoint, compared with database timestamps. With clock skew, or
  a row modified while a long run is in progress, changes can be missed or reprocessed.
- A document is written with a separate writer open/flush/close per row, so large initial runs are very slow
  (hundreds of thousands of packages).
- Deleting stale documents needs a full table id scan and a full index scan on every run.

### 7.5 Concurrency and consistency during indexing

- Searches open the index on every request. They see the state of the last completed write; there is no cache.
  A document is searchable shortly after its write is flushed, so results can be partial during long runs.
- A visibility check always runs against the live database at query time (§6). It is not part of the index, so
  permission changes take effect immediately without reindexing.
- The scheduler and the RPC server share one process. A crash mid-run is safe because the checkpoint is written
  only after documents are stored: on restart, at most the last 10 rows are indexed again, and upserts make that harmless
  (for the add-only jobs this can create a duplicate document, an existing minor bug).

### 7.6 Rebuild

`rhn-search cleanindex` (stops the service, deletes the index directories, and deletes the `rhnIndexerWork`
row of every index via the `deleteLast*` queries, then restarts). The next start performs the complete
initial indexing (§7.2). Whenever the index format or analysis changes, a rebuild is required.
A re-implementation with a different index format must either use a new `search.index_work_dir`/version marker, or
detect an incompatible directory and rebuild on its own (§11), and must not read old Lucene directories.
It needs no migration: all data can be regenerated from PostgreSQL.

Prototype: the commit data of every index holds a format marker. At start, an index without the current marker, such as
one of the old server, is deleted, together with its checkpoint, and rebuilt. Raise the marker whenever the analysis or
the document layout changes. `uyuni-search cleanindex` deletes all indexes and checkpoints, with the service stopped.

### 7.7 Testing hook

If the JVM system property `isTesting` is set, the interval becomes 100 ms with no repeat, checkpoints
are not written, and the package checkpoint is cleared before the run, so unit tests index the full data set.
This is a test-only behavior and need not be carried over, but the new implementation should offer an
equivalent way to run one indexing pass synchronously (a CLI command or test API). The prototype has
`uyuni-search index-once`, with the service stopped.

## 8. Configuration reference

From `src/config/search/rhn_search.conf` (all in `rhn.conf` syntax, `key = value`). Keep names and defaults.

The prototype reads the defaults from `/usr/share/rhn/config-defaults/uyuni_search.conf`, not from `rhn_search.conf`.
That file belongs to the old package, it may be installed on the same system, and it names the index directory of the old
server. Reading it would make the prototype use, and then delete as a foreign format, the indexes of the old server.
For the same reason the default of `search.index_work_dir` is `/var/lib/uyuni-search/indexes` in the prototype.
Both servers read `/etc/rhn/rhn.conf`, and the keys have the same names, so a value that an administrator set there for
the old server (`search.index_work_dir`, `search.rpc_port`) applies to the new one too. The unit file pins the index
directory (§13, item 14).

| Key | Default | Meaning |
|---|---|---|
| `search.rpc_address` / `search.rpc_port` | `127.0.0.1` / `2828` | Listen address |
| `search.index_work_dir` | `/var/lib/rhn/search/indexes` (prototype `/var/lib/uyuni-search/indexes`) | Index storage (required) |
| `search.schedule.interval` | `300000` | Indexing interval, ms |
| `search.score_threshold` | `.10` | Old server only, absolute score. Ignored by the prototype, with a warning |
| `search.system_score_threshold` | `.01` | Old server only, as above |
| `search.errata_score_threshold` | `.01` | Old server only, as above |
| `search.errata.advisory_score_threshold` | `.30` | Old server only, as above |
| `search.near_match_ratio` | prototype only, `.5` | §5.5, fraction of the best visible score, packages and XCCDF |
| `search.near_match_ratio.system` | prototype only, `.5` | §5.5, systems, hardware, snapshot tags, custom info |
| `search.near_match_ratio.errata` | prototype only, `.5` | §5.5, patches |
| `search.near_match_ratio.errata_advisory` | prototype only, `.3` | §5.5, patches, search by advisory name |
| `search.min_ngram` / `search.max_ngram` | `1` / `5` | §5.1 |
| `search.min_query_ngram` | prototype only, `3` | §5.1, shortest n-gram of a query word |
| `search.max_hits_returned` | `0` | Hit cap, 0 = none |
| `search.doc.limit_results` | `false` | Read but unused; may be dropped |
| `search.log.explain.results` | `false` | Debug: log score explanations |
| `search.connection.driver_class` | `org.postgresql.Driver` | JDBC only; drop in non-JVM implementations |
| `search.connection.maxPoolSize` | `10` | DB pool size |
| `search.connection.max_idle_time*` | `0` | Pool tuning (c3p0 only) |
| `db_*` (`db_name`, `db_host`, `db_port`, `db_user`, `db_password`, ...) | from `rhn.conf` | Database connection; the same settings as the rest of Uyuni |

The prototype reads every key from the environment too, which wins over the files: the key in upper case with every
character that is not a letter or digit replaced by `_` (`search.rpc_port` becomes `SEARCH_RPC_PORT`, `db_host`
becomes `DB_HOST`). It does not read `search.rpc_handlers` (the three handlers are fixed), `search.doc.limit_results`,
`search.connection.driver_class` and the c3p0 settings. `search.max_hits_returned` cuts exactly at the number, and at
most 100000 hits are fetched from the index per query.

## 9. Packaging and operations to update on replacement

- `spacewalk-search.spec`, `rel-eng` metadata, and any container image definitions that install the RPM
  (the Java server's `spacewalk-java.spec` links files for `rhn-search`; see line 577).
- `rhn-search.service`, `rhn-search` launcher, logrotate file, and the `cleanindex` command (keep the command name for operators).
- `REUSE.toml` entries for `search-server/spacewalk-search/*`.
- The index directory. The server image and the Helm chart mount the volume `var-search` at `/var/lib/rhn/search`
  (`containers/server-helm/templates/server.yaml`), mgradm does the same outside this repository. They move to
  `/var/lib/uyuni-search`, and the old directory `/var/lib/rhn/search` with its volume is removed during the migration.
- Ant/Ivy/Checkstyle build files in `search-server/spacewalk-search` (removed with the Java code).
- Changelog fragment for the replacing change (`write-changelog` skill).
- CI: acceptance tests for package, errata and system search must pass unchanged.

### 9.1 Build and dependency strategy: Maven first, OBS after the prototype

- **Prototype upstream with plain Maven.** The new server lives in the repository as a Maven project (like
  `microservices/*`, with `microservices/uyuni-java-parent` as the parent). `pom.xml` is the only build description,
  and `mvn verify` runs the tests. Packaging constraints of OBS do not drive the design during the prototype.
- **Keep the dependency count low, and enforce it.** Intended runtime dependencies: Lucene (core, analysis-common,
  queryparser), the PostgreSQL JDBC driver, a connection pool only if the JDK is not sufficient, a logging
  facade plus backend (matching the other Uyuni Java code), and Jackson from Phase 2. Test-only: JUnit and, for the
  database tests, Testcontainers or an equivalent. Explicitly not wanted: an XML-RPC library (a small codec instead, behind the thin
  transport layer, removed after Phase 2), a DI container, a scheduler library, an ORM, a web framework (the JDK `HttpServer` is enough).
  Every new dependency must be justified in the pull request. CI should print `mvn dependency:tree` so changes are visible.
- **Record what the prototype uses.** At the end of the prototype, list every dependency with its exact version, the
  minimal JDK it needs, and which distribution packages (Leap/SLE/Uyuni projects on OBS) already provide it at which version.
  Lucene 10 requires Java 21, and OBS builds cannot download from Maven Central, so this list decides the packaging route.
  The prototype uses Lucene 9.12.1 (Java 11 or later), because only JDK 17 was available when it was written. Moving to
  Lucene 10 is a version change, the code does not depend on it.
- **Then update the OBS packaging.** Based on that list, choose per dependency:
  1. A `BuildRequires: mvn(...)` on the distribution or Uyuni package, as the existing microservice specs do (preferred).
  2. If a package is missing or too old, add or update it in the Uyuni project, or use the existing
     `buildconf/obs-maven-config.yaml` mechanism to fetch specific artifacts, as a fallback.
  Then rewrite `spacewalk-search.spec` (or a new spec/package name, decided at this point), `rel-eng` metadata,
  and the container definitions. The old Ant/Ivy dependencies (Lucene 2.4.1, PicoContainer, Quartz, c3p0, MyBatis, cglib,
  SimpleFramework, redstone-xmlrpc) disappear from the build requirements.
- **Do not change the OBS packages before the prototype passes the golden tests of §10.** Until then, the old package stays the
  shipped one, and the new code is built and tested in CI only.

**Dependencies of the prototype** (the record that this section asks for):

| Dependency | Version | Scope |
|---|---|---|
| `lucene-core`, `lucene-analysis-common`, `lucene-queryparser` | 9.12.1 | runtime |
| `lucene-queries`, `lucene-sandbox`, `lucene-facet` | 9.12.1 | runtime, pulled in by `lucene-queryparser` |
| `postgresql` (JDBC) | 42.7.7 | runtime |
| `log4j-api`, `log4j-core` | 2.20.0 | runtime |
| `junit-jupiter` | 5.8.2 | test |

The versions of PostgreSQL JDBC and log4j are the ones that `microservices/uyuni-java-parent` manages. The build
needs JDK 17 (`release 17` of the parent). No XML-RPC library, scheduler, pool, DI container or web framework is used:
the XML-RPC codec, the scheduler, the connection pool and the HTTP server (`com.sun.net.httpserver`) are small classes
of the project. Still open: which of these packages the Leap, SLE and Uyuni projects on OBS provide, and at which
version.

### 9.2 Naming

The new search server is called **`uyuni-search`**. It follows the naming of the existing components
(`uyuni-java-common`, `uyuni-coco-attestation`) and does not reuse the
old `rhn-search` / `spacewalk-search` names, so logs, specs and charts show which implementation runs.

| Item | Name |
|---|---|
| Maven artifact | `org.uyuni-project:uyuni-search` |
| RPM package and spec | `uyuni-search` (a `mgr-*`/`mlm-*` variant for SUSE-branded builds is decided at the OBS step, §9.1) |
| systemd service (in-container, Phase 1) | `uyuni-search.service` |
| Container image (Phase 1.5) | `uyuni-search-image` under `containers/` |
| Source location | `search-server/uyuni-search` for the prototype (next to the old `spacewalk-search`). The move to `microservices/uyuni-search` is still open; this spec moves with it |

Compatibility: the package `Obsoletes`/`Provides` `spacewalk-search`, and the `rhn-search cleanindex` command is kept as an
alias for operators (§2, §7.6) for at least one release. The configuration keys of §8 keep their `search.*` names.

## 10. Test and acceptance strategy


- **Port the existing unit tests as behavior examples** (`src/java/**/tests`): n-gram analysis, query parser,
  document builders, index manager, handlers, scheduler.
- **Golden tests:** seed a database with a fixed data set, replay the real query strings (§5.2, taken from the Java
  callers' `preprocessSearchString` methods and `SystemSearchHelperType`) against the old and new
  implementation, and compare the **sets of ids** and the visibility behavior. Do not compare scores. Compare
  ordering only loosely (the top hit for an exact name match must stay first).
- **Visibility tests:** two organizations, trusted and untrusted channels, protected channels, system permissions;
  an expired session returns nothing.
- **Indexing tests:** new, changed and deleted rows for each job; a restart in the middle of a run; two overlapping
  runs; `admin.updateIndex` for each task name, and for an unknown name (`false`).
- **Protocol tests:** the XML-RPC faults, 404 for other paths, string session ids larger than 2^31.
- The repository acceptance test suite (`testsuite/`, run by CI only) covers the end-to-end UI paths.

Status of the prototype:

- Done: unit tests for the analysis, the query parser, ranges, the search service and the thresholds, the index store,
  the XML-RPC codec and the transport (faults, 404, session ids above 2^31). Database tests run all jobs and searches
  against the real schema (enabled by `UYUNI_SEARCH_TEST_DB`): new, changed and deleted rows, a lost index, a restart,
  visibility for two organizations and an unknown session, failing closed.
- Done: the golden comparison replays 283 requests against the old and the new server and compares the id sets.
  Its scripts (seed data, comparison script, server setup) are not part of the repository, they compare with the old
  server that this change replaces.
- Not done: the unit tests of the old server were not ported, the new tests were written from the behavior. The
  visibility tests do not cover protected channels with a channel trust and channel family permissions. There is no test
  for two overlapping runs of the same index through `admin.updateIndex`, for a restart in the middle of a run, or for a
  failing stale-document query.

### 10.1 Validation on real data

**Done for packages and errata.** A script of the comparison loads the metadata of openSUSE Leap 15.6 (base,
non-OSS, updates) and 16.0 into the seeded database: 322139 packages of all architectures, 5153 advisories and 21062
CVEs, spread over channels of two organizations, one private, and some packages in no channel. It replays 558
requests built from real names, with misspellings, hyphens with digits (`python311-pip`, `libxml2-2`), short words
and phrases, and measures recall and noise (`measure.py`). What it found, and what was changed because of it:

- Every complete match in a loose search was kept, which flooded multi-word queries (`shared library`, 46 thousand
  hits against 3.7 thousand), advisory ids (all 2456 visible advisories, as their ids share most words) and two
  letter words (`vi`, `lib`). The two groups of §5.5 and the minimum word length came from this.
- A threshold applied before the visibility check can leave a user without a hit. The cut is made after it now.
- Fine-grained results of the new server contain complete matches that the old server dropped by its score cut-off,
  for example `kernel` in the summary of `pcfclock-kmp-default`.
- The real schema is stricter than the synthetic seed: empty descriptions are rejected, and text columns have a
  length limit.

**Weaknesses of the old server seen on the way:**

- Out of memory on searches with tens of thousands of hits (the default of 512 MB), the server answers nothing.
- Loose searches take 5 to 10 seconds where they match 80 thousand packages.
- Indexing 322 thousand packages takes about 12 minutes, the prototype needs under 2 minutes.
- The same documents are indexed again whenever the checkpoint is gone (D4), and the hit counts of snapshot tags
  grew on unchanged data (D13).
- Two servers that use the same names in `rhnIndexerWork` skip what the other has indexed (the comparison needed a
  database copy for each). The prototype has its own names there now (§3.4), so the two can run on one database.
  A copy of a database with the checkpoints of the old server is still no start for the old server if its index is
  gone: it believes that everything is indexed and finds nothing.

### 10.2 End-to-end test with a running Uyuni server

Done with the dev container of the repository (`.devcontainer/dev`, a server installed by `mgradm install podman`).
The jar of the prototype with its eight runtime dependencies was copied into the server container, `rhn-search` was
stopped, and `uyuni-search` was started in its place on port 2828 with the existing `/etc/rhn/rhn.conf`. The data is
a real sync of the openSUSE Leap 15.6 update repository (254 packages of x86_64 and noarch, 41 advisories) and six
system profiles. A script runs the package search methods of the XML-RPC API, which go through the
Java code that talks to the search server, once per server, and compares the results.

- **Upgrade of a running server works.** At its first start, `uyuni-search` found the Lucene 2 indexes of the old
  server in the same directory, recognized them as a foreign format (§7.6), deleted and rebuilt all seven within a
  second, and reset the checkpoints. No manual step was needed.
- **Package search through the API:** 98 calls, 63 with hits. 91 return exactly the hits of the old server, none
  fails. The 7 that differ all return more hits with the new server: one hyphenated name gets one more near match
  (the tokenizer, §5.1), and the short words `lib` (86 against 79) and `vi` (177 against 25, measured before the
  whole-word fields, §11 item 11) get many more. The
  short words are the whole-word problem of §5.5 in the real application.
- **System search:** hostname and name-and-description searches return the right systems. `admin.updateIndex` returned
  true and the six systems were searchable at once, without waiting for the interval of §7.2. The IP search found
  nothing, because the profiles created through the API have no network address, so there was nothing to find.
- **Patch (errata) search in the web UI:** the all-fields search works. The search by CVE failed with an internal server
  error. The search server was not the cause: it answered `db.search` correctly (one hit, the right advisory). The page
  `erratasearch.jsp` read `${cve.name}` of CVEs that are strings since a change of 2026-08-28, which fails for every
  result that has a CVE. This is a bug of the web application on `master`, independent of the search server. A fix is
  on the branch `fix-erratasearch-cve-view` (two lines and a changelog fragment). No test covers the page: the unit test
  of the action asserts nothing and never renders the page, there are no JSP tests, and no acceptance test submits the
  patch search form.
- **Not yet done in the web UI:** the package search page and the system search page, the XCCDF search, and the
  patch search by advisory name.

Things the test showed that matter for the integration:

- **The names of the score thresholds had to change.** The server image ships a defaults file
  (`/usr/share/rhn/config-defaults/rhn_search.conf`) with the absolute thresholds of the old server
  (`search.score_threshold=.10` and three more). The prototype first read the same keys with a new meaning, fractions
  of the best score (§5.5), so an old file, or a value that an administrator set in `rhn.conf`, would have changed
  the behavior without a message. The test overrode them through the environment. The keys have new names now
  (`search.near_match_ratio` and three more, §8), and the old ones are ignored with a warning in the log.
- **The JSPs of the server are precompiled.** `web.xml` maps the page URLs to the generated classes and the Jasper
  servlet runs with `development=false`, so editing a deployed `.jsp` has no effect. To test a fix of a page in the dev
  container, remove the mapping of that page from the deployed `web.xml` and restart Tomcat. Whoever tests a page fix
  needs to know this.
- **The database service of the dev container does not survive a restart** (restart loop, the init script of the image
  cannot run twice). A fix is on the branch `fix-db4eclipse-restart`. The `uyuni-server` unit also starts before its
  database is healthy and then stays failed, a report for uyuni-tools.

**Still open:**

- **Systems and custom data** are synthetic. Check names with several `-` and `.`, and real hardware and custom
  info of an anonymized installation.
- **Real search strings** from the logs of a running server (`Performing system search`, the `index.search` calls)
  instead of generated ones. The distribution of real queries decides whether the thresholds are right.
- **The rest of the web UI** (§10.2): the package and system search pages, the XCCDF search, patch search by advisory.
- **Whether a threshold of 0.5 cuts hits that users expect**, such as summary-only matches in a loose search when
  a query has complete matches in names only.
- **The boost of the whole-word clause** (`WORD_BOOST`, 3, in `UyuniQueryParser`) is not tuned. The measurements by
  sets of hits cannot see it, it only changes the order. A check would search about 50 real package names by their
  exact name with the boost at 1, 2, 3 and 5 and keep the smallest value with which the exact package is nearly
  always first. The order looked right on `gcc`, `git`, `vim` and `go`.
- **The end-to-end test with the API (§10.2) with the whole-word fields.** Its numbers are from before them.
- **Size beyond 322 thousand packages**, and memory with the default heap of 512 MB under concurrent searches.

## 11. Possible improvements

Items 1 to 3 are in scope of Phase 1 (they do not change the contract). The rest are candidates for planning.

1. **Fix the known defects** D1 to D15 of §11.1 (none changes the wire contract).
2. **Reliable change detection:** use database timestamps only (`SELECT now()` at the start of the run as the new
   checkpoint, not the app clock), and write the checkpoint only after the batch is committed. Or reindex by comparing
   `modified` columns, or a change-log table.
3. **Efficient indexing:** commit documents in batches, not one writer cycle per row; delete stale documents by
   diffing id sets or with change tracking rather than a full scan on each run.
4. **Observability:** a health/readiness endpoint, metrics (documents per index, last successful run, run duration, lag),
   and structured logs. `rhn-search` should say whether the first full indexing is still in progress.
5. **Rebuild management:** an index format/analyzer version marker so that a software upgrade rebuilds by itself;
   build into a new directory and swap atomically, so searches keep working during a full rebuild.
6. **Faster freshness:** database `LISTEN/NOTIFY` (or the existing Taskomatic/Java side calling `admin.updateIndex` for
   systems and packages too) instead of waiting for the interval.
7. **Simplify the stack (Phase 3):** evaluate PostgreSQL full-text search with `pg_trgm`, only after Phase 2.
   See §12.1. It is deliberately not part of Phase 1, which uses current Lucene on the JVM to keep the query
   behavior of §5 with the least risk.
8. **Hardening:** a unix socket or a shared secret instead of "anything on localhost", request size/timeout limits, visibility
   filtering for `hwdevice`, `snapshotTag`, `serverCustomInfo` and `xccdfIdent` in the server, a bounded result size.
9. **Remove dead code and config:** `search.doc.limit_results`, the `lang` parameter, the `BooleanQuery.TooManyClauses` retry loop, unused `maxPackageId`/`maxErrataId`/`maxServerId` queries,
   the nutch reference.
10. **Per-hit matching field:** report the field each hit matched in, not the first field of the query, so that the
    UI can show why a hit was found (§5.5, item 4). The `matchingField` member stays, it only becomes correct.
11. **Whole-word fields** (done in the prototype, §5.1). The index held n-grams only, so a word shorter than
    `search.min_query_ngram` could not be told from the same letters inside another word: `vi` found `device`, and
    `qt`, `go` or `lib` found thousands of packages (§5.5, §10.1). Every n-gram text field `F` has a companion field
    `F_word` with its whole words now. A query adds a boosted clause on it, so that exact word matches rank above
    fragments, and the complete match of a word shorter than 3 characters is the exact word. Results are in §5.5.
    It costs one more field per text field, a rebuild through the format marker (§7.6, the format is 3), and a boost
    that is not tuned (§10.1). Clients are not affected.

### 11.1 Known defects (candidates to fix in the re-implementation)

These are bugs and inconsistencies in the current behavior. None of them changes the wire contract
(§3). The effect is only that results become more complete or more current, so they can be fixed as
part of the re-implementation. Each entry says what is wrong, the proposed fix, and the
user-visible effect. IDs are stable so they can be referenced in issues and commits.

| ID | Defect | Proposed fix | Visible effect |
|---|---|---|---|
| D1 | Errata `notes` and `product` are queried by the "all fields" errata search (`ErrataSearchAction`), but the document builder drops them (§4.2), so they never match | Index both fields | More errata found in the all-fields mode |
| D2 | Packages are only added when `id > last_id`; edited packages are never reindexed and deleted packages stay in the index until the visibility filter hides them (§7.4) | Detect changes and deletions like the server job does (upsert, stale-document removal) | Index no longer holds stale packages |
| D3 | Errata are only added, never updated or deleted (§7.4). Editing an advisory keeps the old synopsis/description in the index | Same as D2 | Edited errata are searchable by their new text |
| D4 | Add-only jobs (packages, errata) can create a duplicate document when a run is interrupted and repeats the last rows (§7.5). Also, the two jobs can overlap on an on-demand run (§7.2) | Upsert by unique key; serialize runs per index | No duplicate hits |
| D5 | The checkpoint `last_modified` is taken from the indexer host's clock, written after the rows were read, and compared with database timestamps (§7.4). With clock skew, or a row changed during a run, changes can be missed | Use the database clock (`SELECT now()` taken **before** reading the rows) as the next checkpoint | No missed updates |
| D6 | `snapshotTag`: the rows are ordered by `snapshot_id`, but the checkpoint stores the `tag_id` and compares `tag_id > last_id`. A stored id from one ordering is used in the other | Order by the same key that is checkpointed, or checkpoint only by timestamp | New tags are not skipped after an interrupted run |
| D7 | `serverCustomInfo`: the source query filters only on `modified > last_modified` and ignores `last_id`; the checkpoint id is the composite id, which is not an object id | Use the timestamp only, and don't write a meaningless id | None, apart from D5's effect |
| D8 | Missing index detection depends on the text of a Lucene I/O error, with a hard-coded path (`IndexManager.search`) | Explicitly check whether the index exists; return `[]` | No change |
| D9 | `package` documents define `epoch` as keyword, but the task never fills it (§4.1) | Fill it from `rhnPackageEVR.epoch`, or drop it | Searches on `epoch:` work, if anything uses them |
| D10 | Visibility checks use IN lists in batches of 1000, a leftover of an Oracle limit (§6) | One query per request using an array parameter (like the recent package-lookup fix) | Faster large result sets |
| D11 | Dead code and config: `search.doc.limit_results` (read but unused), the `lang` parameters, the `TooManyClauses` retry loop, unused `max*Id` queries | Remove | None |
| D12 | The document builders call `String.valueOf` on column values, so a database NULL is indexed as the text `null` | Skip null and empty values | A search for the word `null` no longer matches |
| D13 | `snapshotTag`: the unique key `uniqId` is indexed as n-gram text, so the lookup of an existing document by that key never finds it and every run adds the same documents again. Observed: the hit counts of one query grew from 849 to 1516 on unchanged data | Index `uniqId` as keyword, upsert by it | No duplicate hits |
| D14 | `search.max_hits_returned` cuts after the hit with that index, so one hit too many is returned | Cut at the configured number | One hit fewer |
| D15 | Errata text fields use `StandardAnalyzer` with the English stop words. A query for a stop word (`the`) has no terms and the clause is dropped | Analyze without stop words | Such words can be searched |

Status: all of D1 to D15 are fixed in the prototype. D8 because all indexes are created at start, so an empty index
returns an empty list. D11 as far as the code goes: the `lang` argument is accepted and ignored.

**Decision (D2, D3): fix them.** Stale content in the package and errata results is not wanted. The
regression risk is low, because the fix reuses the pattern the `server` job has used for years. Both tables
have the needed columns (`rhnPackage.modified`, `rhnErrata.modified` / `last_modified`).
Conditions that keep the risk low:

- Upsert by unique key (`id`) for changed rows, and stale-document removal for deleted rows, exactly as in §7.3.
- Never delete on a partial view: if the "all ids" query fails or returns an error, the stale-removal step
  is skipped for that run (not treated as an empty table, which would wipe the index).
- The first run after an upgrade finds the old documents without a timestamp, so it must be a full rebuild
  (§7.6 version marker), not an incremental run.
- Cost: the id scan on large installations (hundreds of thousands of packages) must stay within the
  interval. Measure it in the indexing tests (§10); if needed, remove deleted rows by diffing id sets in
  chunks, not by one scan per document.
- Visibility filtering (§6) is unaffected, because it runs at query time against the live database.

Not defects, but behaviors worth a conscious decision: `hwdevice`, `snapshotTag`, `serverCustomInfo`
and `xccdfIdent` are not visibility-filtered by the server (§6), and the 4-argument-only `fineGrained` semantics (§5.3).
Whether to keep them is listed in §11 item 8 and §13.

## 12. Phase 2: REST-like JSON API

The goal is to replace XML-RPC with JSON over HTTP, and migrate the callers in `java/core`.
Phase 1 must keep the transport layer thin so that this is an addition, not a rewrite. A proposed shape (to be refined at the start of Phase 2):

| Phase 1 (XML-RPC) | Phase 2 (proposed) |
|---|---|
| `index.search(session, index, query, fine)` | `POST /api/v1/search/{index}` with JSON body `{"query": "...", "fineGrained": false, "limit": N}`; the session id goes in a header (e.g. `X-Session-Id`) instead of the body, so it doesn't end up in logs |
| `db.search(session, ns, "listErrataByCVE:(%x%)")` | Dedicated endpoints, e.g. `GET /api/v1/errata?cve=CVE-2021-1&session=...` and `GET /api/v1/errata?issuedFrom=...&issuedTo=...`; no string-encoded query names |
| `admin.updateIndex(name)` | `POST /api/v1/indexes/{index}/refresh` returning `202 Accepted` (and a status resource, `GET /api/v1/indexes/{index}`, with document count, last run, state) |
| Fault codes 100/200/300 | HTTP 400 / 500 / 503, with a JSON error body `{"code": "query_error", "message": "..."}` |
| `Result` struct | The same members as JSON fields, with typed ids (numbers) and a wrapper `{ "total": N, "results": [...] }`; the index-specific extras stay optional |
| (none) | `GET /healthz`, `GET /metrics` |

Phase 2 considerations:

- Both protocols can be served at the same time during the migration (XML-RPC on `/RPC2`, JSON on `/api/v1`), so the Java callers can move one
  by one. Remove XML-RPC only after the last call site is migrated.
- The structured filters used by the Java helpers (arch lists, date ranges, numeric ranges) could become real JSON
  parameters instead of strings pasted into a Lucene query; only then can the free-form Lucene syntax be limited to the
  "free form" search mode that exposes it to users. This is the point where the query model can be redesigned
  without changing semantics for existing users.
- API versioning from day one (`/api/v1`), and an OpenAPI description checked into the repository.
- Authentication as in §11, item 8, so that the JSON endpoint is safe even if it becomes reachable beyond loopback.
- Java side: one HTTP client class replacing `org.apache.xmlrpc` use in `PackageSearchHelper`,
  `ErrataSearchAction`, `SystemSearchHelper`, `XccdfSearchHelper`, `ErrataManager` and the API handlers, plus removal of the `SearchServer*Exception` mapping to XML-RPC faults.

### 12.1 Phase 3: PostgreSQL full-text search (evaluation)

**Idea:** serve searches from PostgreSQL itself (`tsvector` and GIN indexes for words, `pg_trgm` for the
1 to 5 character n-gram / substring behavior), instead of a separate Lucene index kept in sync by polling.

**Gains:**
- No separate index store, polling jobs, `rhnIndexerWork` checkpoint table, stale-document scan or `cleanindex`
  command (§7). Search results are always current, so the consistency window of §7.5 disappears.
- Visibility filtering (§6) becomes a join in the same query, which removes the post-filter step and its
  batching, and makes "fail closed" structural.
- Less memory and disk, and one fewer data copy to back up or rebuild.

**Costs and risks:**
- Query load and index maintenance move onto the main database, which also serves the whole product. It needs
  measurement on large installations (hundreds of thousands of packages, tens of thousands of systems) before any decision.
- Relevance changes (`ts_rank` and trigram similarity are not Lucene scores). The thresholds of §5.5 must be redefined.
- The free-form Lucene syntax (§5.2) would have to be parsed and translated in the service. That is
  why this is Phase 3: after Phase 2 the web application sends structured parameters (fields, filters, ranges)
  for most searches, and only the "free form" mode needs the syntax. That mode could be limited to a smaller documented subset
  (`field:term`, `AND/OR/NOT`, prefix, ranges) if the evaluation shows that is acceptable.
- Schema changes (new columns/indexes, with migrations in `schema/spacewalk/upgrade/next`) belong to the server's database, so they are
  a bigger, product-wide change than a self-contained service.

**Exit criteria for the evaluation:** a prototype for the `package` and `server` searches that (1) returns the same id sets
as Phase 2 on the golden tests of §10, apart from documented differences, (2) meets the latency of the Lucene version on a large
data set, (3) shows no relevant additional load on concurrent product use. If it fails, Phase 2 stays the final
state; nothing in Phase 1 or 2 is wasted, because the API of §12 is engine-neutral.

## 13. Open decisions

1. Index engine: current Lucene on a modern JVM for Phase 1 (recommended), which keeps the query behavior of §5. PostgreSQL full-text search
   is a Phase 3 evaluation (§12.1). The sections of this spec are otherwise engine-neutral.
2. Which of the defects D1 to D15 (§11.1) are fixed in the re-implementation. Recommended: all of them, since
   none changes the contract. They should be separate, individually testable changes, and the golden tests of §10
   should expect the corrected behavior.
3. (Resolved by D2/D3 if accepted) packages and errata start tracking updates and deletions.
4. Whether result scores are part of the contract (today: returned, but only used for ordering by the Java side).
5. The values of the relative score thresholds of §5.5 (0.5, advisories 0.3). Checked on real package and advisory
   data (§10.1), not on real search strings, systems and the web UI.
6. Errata typo tolerance. The text fields of an erratum are searched word by word, as before, so a misspelled word
   finds nothing. N-grams would find it, but measured on the seeded data they add noise. Keep, or add fuzzy matching.
7. A default for `search.max_hits_returned` (today 0, unlimited, with at most 100000 hits fetched per query). The
   Java side passes all returned ids to an SQL `IN` list, thousands of ids cost time there.
8. Whether the per-hit matching field (§11, item 10) is worth a change of the Java callers.
9. The location of the code: `search-server/uyuni-search` today, `microservices/uyuni-search` in §9.2.
10. Lucene 10 once a JDK 21 is available for the build (§9.1).
11. The tokenizer difference of §5.1, hyphens and digits in a word.
12. (Decided and done) Whole-word fields (§11 item 11). Open is only the value of the boost (§10.1), 3 now.
13. (Decided and done) New names for the score threshold keys of §8, because the old names are in the defaults file of
    the server image with the old absolute meaning (§10.2).
14. The `search.*` keys of `rhn.conf` are shared with the old server. A value set there for one applies to the other.
    The prototype avoids the dangerous cases with its own defaults file and index directory, and its unit file pins
    `search.index_work_dir` by an environment variable (§8, packaging). Whether the keys of the new
    server should get a namespace of their own is open.
