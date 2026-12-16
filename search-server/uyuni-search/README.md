<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: GPL-2.0-only
-->

# uyuni-search

First prototype of the replacement for `spacewalk-search` (service `rhn-search`), as described in
[`../SPECIFICATION.md`](../SPECIFICATION.md). It implements Phase 1: the same XML-RPC contract and the same
Lucene query behavior, so `java/core` needs no change.

## Build and test

```bash
mvn -f search-server/uyuni-search verify          # unit tests, no database needed
```

The tests that run the indexing jobs against PostgreSQL are skipped unless `UYUNI_SEARCH_TEST_DB` is set to the
JDBC URL of a database with the Uyuni schema (`make -C schema/spacewalk/postgres main`, then load `main.sql`;
without the server's PostgreSQL extension, a composite type can stand in for `evr_t`). The user must be a
superuser (default `spacewalk`/`spacewalk`, see `UYUNI_SEARCH_TEST_USER`, `UYUNI_SEARCH_TEST_PASSWORD`).
The tests empty and refill the tables they use, never point them at a real installation.

## Run

```bash
java -cp 'target/classes:target/dependency/*' org.uyuni.search.Main            # serve
java -cp ... org.uyuni.search.Main cleanindex                                  # delete indexes, service stopped
java -cp ... org.uyuni.search.Main index-once                                  # one pass of all jobs, service stopped
```

Configuration is the `rhn.conf` syntax of the old server with the same keys (`search.*`, `db_*`), read from
`/usr/share/rhn/config-defaults/uyuni_search.conf` (not `rhn_search.conf`, which belongs to the old server) and
`/etc/rhn/rhn.conf`. The index directory defaults to `/var/lib/uyuni-search/indexes`, not the one of the old
server. Because the keys are the same, a `search.*` value that someone set in `rhn.conf` for the old server applies to
this one too. Every key can also be set by an
environment variable: the key in upper case, with every other character replaced by `_`
(`search.rpc_port` -> `SEARCH_RPC_PORT`, `db_host` -> `DB_HOST`). `SEARCH_LOG_LEVEL` sets the log level.
Logs go to stdout. `GET /healthz` reports document counts and the state of the indexing jobs.

## Replacing rhn-search (not packaged yet)

uyuni-search replaces `rhn-search`. It listens on the same port, 2828, and speaks the same protocol, so the web
application (`search_server.host` and `search_server.port` in `rhn.conf`) needs no change. The two servers cannot run
at the same time. `src/main/dist/` has the files that a package will install:

| File | Installed as | Content |
|---|---|---|
| `uyuni_search.conf` | `/usr/share/rhn/config-defaults/uyuni_search.conf` | port 2828, own index directory |
| `uyuni-search.service` | systemd unit | pins the index directory by an environment variable |
| `uyuni-search` | `/usr/sbin/uyuni-search` | launcher, heap from `uyuni-search.java.maxmemory` in `rhn.conf` |

With such a package installed, a tester would run:

```bash
systemctl disable --now rhn-search
systemctl enable --now uyuni-search           # builds its own index from scratch, 127.0.0.1:2828
curl http://127.0.0.1:2828/healthz            # firstRunComplete true for all indexes
```

To go back: `systemctl disable --now uyuni-search`, then `systemctl enable --now rhn-search`. The new server keeps its
own checkpoints (`uyuni-search/<name>` in `rhnIndexerWork`) and indexes (`/var/lib/uyuni-search/indexes`), and does not
touch those of the old one. The first start builds all indexes from scratch (about 12 minutes on real data, spec 10.1).
The old directory `/var/lib/rhn/search` is not used any more and can be removed after the switch.

## Layout

| Package | Content |
|---|---|
| `rpc` | Thin transport: XML-RPC codec, HTTP server, mapping of the three methods to `SearchApi` |
| `SearchApi` | Typed operations, free of XML-RPC. Phase 2 adds a JSON transport on top of it |
| `query` | Query parser (n-gram phrases, number and date ranges), scoring thresholds, matching field |
| `index` | The seven index definitions (SQL, document layout, analysis), the on-disk index |
| `indexing` | One indexing run, scheduler (periodic and on demand) |
| `db` | JDBC pool, checkpoints (`rhnIndexerWork`), visibility filter, the `db.search` queries |

## Differences to the old server

- Lucene 9.12 instead of 2.4.1, with `ClassicSimilarity` (the TF-IDF of Lucene 2). Scores are not the same
  numbers, so the thresholds changed (spec section 5.5): a loose search returns the hits that match completely
  and, only if the user can see none, the near matches above a fraction of the best visible score (0.5, advisories
  0.3). A fine-grained search is not cut. The ratios are `search.near_match_ratio` and three more, the keys of
  the old server (`search.score_threshold` and so on) are absolute scores of Lucene 2 and ignored.
- Fixed defects: D1 (errata notes and product), D2/D3 (changed and deleted packages and errata), D4 (no
  duplicates, runs of one index never overlap), D5 (database clock), D6, D7, D8, D9 (epoch), D10 (one visibility
  query per request with an array parameter), D11 (dead code). `search.max_hits_returned` caps the list exactly.
- The first start deletes index directories of the old Lucene 2 format (and of any other format) and rebuilds.
- Queries expand a word into n-grams of at least 3 characters (`search.min_query_ngram`), see spec section 5.1.
  Without it, a loose search matched noise through single letters.
- Errata `notes` and `product` are word-level text, like `description`.
- Every text field that is expanded into n-grams also has a companion field of its whole words (`name_word` for
  `name` and so on, spec section 5.1). Exact words rank above fragments, and a word shorter than 3 characters has to
  be a whole word. Without it, `vi` found every name that contains these letters.
- Null and empty values are not indexed. The old server indexed the text `null`.
- The id of `serverCustomInfo` documents is `<serverId>-<keyId>`. The old plain concatenation could collide.
- `cpuBogoMIPs` is indexed as its plain integer value, not as an encoded one.
- `StandardAnalyzer` has no English stop words any more (errata text fields).
- At most 100000 hits are fetched per query.
