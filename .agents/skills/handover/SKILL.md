---
name: handover
description: Write a handover document (handover_<agent>.md) with the agreed solution, the affected files, the tests to run and the definition of done, so that another agent or a person can finish the work without asking. Use when asked to "prepare a handover", "write a handover document", "hand over to another agent" or to leave the rest of the work to someone else. Not for the commands and pull request text at the end of a task: the other skills cover those.
---

# Writing a handover document

Write `handover_<agent>.md` in the root of the repository, named after you,
for example `handover_claude.md` or `handover_opencode.md`; git ignores these
files. The reader did not see this conversation: they must be able to finish
the work without asking for clarification.

## Sections

1. **Goal**: the problem, the issue or bug (`bsc#`, `#`), the target branch.
2. **Agreed solution**: what was decided and why. Add the alternatives that
   were rejected, with the reason, so that nobody proposes them again.
3. **Affected files**: per file, what changes, marked done or to do.
4. **Next steps**: in order, each small enough to check on its own.
5. **Testing**: the tests to add or change, and the commands that must pass
   (the `run-*`, `write-changelog` and `check-reuse-licensing` skills). Say
   which ones need the host when the work happens in the sandbox devcontainer.
6. **Definition of done**: the checks, the commits and who makes them, the
   changelog, the pull request (`uyuni-contributing`).
7. **Open points**: ideally none; otherwise the question and who decides.

## Rules

- Only verified facts: paths, names and commands you checked; mark the rest
  as assumptions.
- Point to the code instead of copying it.
- No credentials, tokens or private hostnames. Check with
  `trufflehog filesystem --no-update --no-verification --fail handover_<agent>.md`
  (exit code 183 is a finding).

End by giving the path of the document and a one-line summary.
