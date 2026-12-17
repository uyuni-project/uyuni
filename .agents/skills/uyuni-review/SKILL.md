---
name: uyuni-review
description: Review a change to Uyuni (a diff, a snippet, a commit range, or a pull request of uyuni-project/uyuni or SUSE/spacewalk) - answer the question asked, say what is missing or risky against the Uyuni rules, and draft a review comment to paste, without posting it. Use when asked to "review", "check this PR/diff", "does this make sense" or to write a review comment.
---

# Reviewing a change

The user wants an honest opinion and a comment they can post. Never post,
approve or request changes yourself (no `gh pr review`, `gh pr comment` or
other write calls); reading with `gh pr view` and `gh pr diff` is fine. In the
sandbox devcontainer `gh` is not signed in: read public pull requests from
`https://github.com/<owner>/<repo>/pull/<number>.diff`, and their title and
description with:

```bash
curl -s https://api.github.com/repos/<owner>/<repo>/pulls/<number> | jq -r '.title, .body'
```

## Before judging

- Answer the question that was asked first. Outside it, only report real
  problems: bugs, security issues, data loss, broken behaviour.
- Read the context: the surrounding code, the callers, the tests and the pull
  request description. A snippet alone often hides the answer; when context is
  missing and matters, ask for it or state the assumption.
- Do not change or run code in the user's checkout unless asked.
- Do not invent behaviour, API semantics or line numbers: check them, or say
  that it is an assumption.

## What to check

Intent, correctness, simplicity, security and tests as usual, where they
apply; flag mechanisms for cases that cannot happen and tests that pass
without the feature. For Uyuni also:

1. Compatibility: XML-RPC API, schema and configuration changes, upgrades
   from supported versions, mixed client versions, and ports to `Manager-X.Y`.
2. `AGENTS.md`: generated files, and the change-specific expectations of each
   touched subsystem (schema with its migration, Salt idempotency and guards).
3. Commits: one logical change each, formatting apart, `bsc#` in the subject.
4. Project rules: changelog fragments (`write-changelog`), REUSE headers of
   new files (`check-reuse-licensing`), every `DONE` box of the template.
5. SQL, above all the mode queries
   (`java/core/src/main/resources/com/redhat/rhn/common/db/datasource/xml/`):
   queries run twice for the same result, and many joined tables in a
   comma-separated `FROM` list. With nine or more, PostgreSQL's collapse
   limits (8 by default) gave bad plans that explicit `JOIN`s fixed; ask for
   `EXPLAIN ANALYZE` on realistic data and statistics.
6. Style and naming only where they hurt readability; preferences are `nit:`.

## Answer

- **Verdict**: one line, *Makes sense*, *Makes sense with changes*, *Needs
  rework* or *Cannot tell (missing: ...)*.
- **Answer to your question**: a few sentences.
- **What I would change**: bullets, most important first, each with why,
  where, and `blocking` or `nit`.
- **Also noticed**: real problems outside the question; omit if none.
- **Comment for the PR**: the text to paste, in one fenced `markdown` block.

## The comment

- Written as the user, to the author: polite, direct, about the code, not the
  person. Prefer "could we..." or "what about..." to orders.
- Start with the point. If the change is fine, say so in one or two lines; do
  not invent concerns.
- Be specific: name the file, the function or the condition, explain the risk
  and propose an alternative, with a `suggestion` block for an exact
  replacement.
- Make clear what blocks the merge, and ask when you are not sure instead of
  asserting a bug.
- Short by default (3 to 8 lines). For unrelated points on different lines,
  write one block per point, each labelled with its file and line.

A point, for example (made up): "`SystemHandler.java` L212 (blocking):
`lookup()` returns null for a system of another organization, so `getName()`
throws. Could we return the not-found fault, as `listSystems()` does?"

When the user disagrees, check the code again and change the verdict only if
the argument holds. When asked to shorten, soften or tighten the comment,
rewrite only the comment.
