---
name: uyuni-translations
description: Prepare the Weblate translation pull requests of Uyuni and uyuni-tools, for master and main and for the Manager-5.1 and Manager-5.2 branches - lock and commit in Weblate with wlc, merge the branch into its Weblate branch in a worktree, regenerate the strings, hand over the push, and open the pull request. Use when asked to "update the translations", "merge the translations with Weblate", "sync master-weblate", or when Weblate reports a merge conflict.
---

# Translations and Weblate

Translators work in Weblate (`l10n.opensuse.org`, project `uyuni`) on one
Weblate branch for each development branch. New strings reach them when the
development branch is merged into the Weblate branch and the string files are
regenerated; the translations come back through a pull request merged with a
merge commit. This is done after the branch freeze of every release, and in
between when new strings are needed.

## What developers change

- Java and JSP: only the `en_US` file of `StringResource_*.xml`.
- Web, backend, spacecmd, client tools: the strings in the code, `_()` or
  `N_()`. uyuni-tools: `L()`, `NL()` or `PL()`.
- Never the `.po`, `.pot` or other-language XLIFF files by hand: this
  procedure does it. CI realigns the files after each push to a Weblate
  branch ("Update translation files").

## The branches

Work in a clone of the original repository, never in a fork. The Manager
branches are in the private repositories, which may not be reachable from
where you run.

| Repository | Weblate branch | Target | Strings command |
| --- | --- | --- | --- |
| `uyuni-project/uyuni` | `master-weblate` | `master` | `update-all-translation-strings.sh` |
| `uyuni-project/uyuni-tools` | `weblate-main` | `main` | `./extract_strings` |
| `SUSE/spacewalk` | `weblate-Manager-5.1`, `weblate-Manager-5.2` | `Manager-5.1`, `Manager-5.2` | `update-all-translation-strings.sh` |
| `SUSE/uyuni-tools` | `weblate-Manager-5.1`, `weblate-Manager-5.2` | `Manager-5.1`, `Manager-5.2` | `./extract_strings` |

Do the steps below for each pair that needs it: the strings are generated
from the code of each branch.

## Weblate access

The Weblate steps use `wlc`, the Weblate client (`pip install wlc`), with the
API key of a user with rights on the project `uyuni`. The key is in
`~/.config/weblate`, or in `WLC_URL` and `WLC_KEY`:

```ini
[weblate]
url = https://l10n.opensuse.org/api/

[keys]
https://l10n.opensuse.org/api/ = <the key>
```

- Never print the key, never read the configuration file out loud and never
  ask for the key: `wlc` reads it.
- Act only on components, `uyuni/<component>`, never on the project `uyuni`:
  it also holds the documentation and the other branches.
- In the Uyuni sandbox, `wlc` is installed and the key is the file
  `~/.config/uyuni-sandbox/weblate/weblate` of the host (its README).
- Check this before any other step: `wlc repo uyuni/<one of the components>`
  must print `needs_commit`. If `wlc` is missing or the key is rejected, stop
  and say so first: the user sets the key up as above, or locks, commits and
  pushes the components in the Weblate buttons themselves, and for steps 6 and
  8 presses "Pull" and "Unlock". Never go on with the git steps while Weblate
  is not locked.

The components of a pair are those that use its repository and Weblate
branch (`main`), and those linked to them (`linked`), which share their
repository and have their own pending translations:

```bash
repo=uyuni-project/uyuni weblate=master-weblate
list=$(wlc --format json list-components uyuni | jq -r --arg repo "$repo" --arg branch "$weblate" '
  . as $all
  | [$all[] | select(.branch == $branch and (.repo | test("[:/]" + $repo + "(\\.git)?$")))] as $main
  | ($main | map("weblate://uyuni/" + .slug)) as $links
  | ($main | map(.slug + " main")) + [$all[] | select(.repo as $r | $links | index($r)) | .slug + " linked"]
  | .[]')
comps=$(echo "$list" | cut -d" " -f1)
main=$(echo "$list" | awk '$2 == "main" {print $1}')
```

It finds nothing for a branch that does not exist: stop, then.

## Steps

1. **Lock and commit in Weblate.** Lock every component, commit the pending
   translations of every component, push once for each main component, and
   check them all: `needs_commit`, `needs_push` and `needs_merge` must be
   `False` and `merge_failure` empty.

   ```bash
   for c in $comps; do wlc lock "uyuni/$c"; done
   for c in $comps; do wlc commit "uyuni/$c"; done
   for c in $main; do wlc push "uyuni/$c"; done
   for c in $comps; do wlc repo "uyuni/$c" | grep -E '^(needs_commit|needs_push|needs_merge|merge_failure):'; done
   ```

   When a command fails, stop: the components stay locked, tell the user.

2. **Create the worktree.** Set `target` from the table. Every git step
   happens in a dedicated worktree outside the checkout, created from the
   Weblate branch of the original repository: never in the checkout you work
   in, and not in `.worktrees/`, which git does not ignore.

   ```bash
   target=master
   remote=$(git remote -v | awk -v r="$repo" '$3 == "(fetch)" && $2 ~ ("[:/]" r "(\\.git)?$") {print $1; exit}')
   git fetch "$remote" "$target" "$weblate"
   name=weblate-update-$target-$(date +%Y%m%d)
   git worktree add -b "$name" "../worktrees/$name" "$remote/$weblate"
   cd "../worktrees/$name"
   ```

3. **Merge the target, in the worktree.**

   ```bash
   git merge --no-edit "$remote/$target"
   ```

   On conflicts, keep the translations of the Weblate branch and the new
   source strings of the target; when unsure, ask the user. Before going on,
   `git diff --check` must report no conflict marker, `msgfmt -c -o /dev/null
   <file>` must pass for every `.po` file you edited and `xmllint --noout
   <file>` for every XLIFF file. Then `git add <files>` and `git commit
   --no-edit`.

4. **Update the strings, in the worktree.** `git status --short` must show
   nothing first: the scripts commit what changed in each directory and reset
   the rest, and `./extract_strings` ends with `git reset --hard`. Both
   commands commit every directory that changed ("update strings for
   translations ..."), signed when `commit.gpgSign` is set. Tools: `make`,
   `intltool`, the gettext tools and Python 3; for uyuni-tools `xgettext`,
   `msguniq` and `msgmerge`.

   ```bash
   ADDITIONAL_SAFE_BRANCHNAME="$name" scripts/translation/update-all-translation-strings.sh   # uyuni, SUSE/spacewalk
   ./extract_strings                                                                          # uyuni-tools
   git log --oneline "$remote/$weblate"..HEAD
   ```

   The scripts commit nothing when no string changed: the merge commit is
   then all that is pushed.

5. **Push, by the user**, from the worktree. It needs maintainer rights on the
   Weblate branch. Do not push unless the user asks; where git is read-only,
   as in the sandbox, hand over this and every git command.

   ```bash
   git push "$remote" "HEAD:$weblate"
   ```

6. **Let Weblate pull.** After the push, pull in Weblate and check the
   components again: `needs_merge` `False` and `merge_failure` empty.

   ```bash
   for c in $main; do wlc pull "uyuni/$c"; done
   for c in $comps; do wlc repo "uyuni/$c" | grep -E '^(needs_commit|needs_push|needs_merge|merge_failure):'; done
   ```

   - On a merge failure in Uyuni or `SUSE/spacewalk`, the user runs
     `uyuni-conflict-merge.sh` of the `suma-release-tools` repository
     (`gitlab.suse.de/galaxy/suma-release-tools`, internal), then
     `cd VCS-merge/uyuni`, solves what could not be resolved automatically and
     pushes. For the Manager branches, the script of that repository for the
     version. This repository is not reachable from here: tell the user.
   - In uyuni-tools, the user merges the conflict by hand.

7. **Open the pull request**, from the Weblate branch to the target, once the
   push of step 5 reached the remote (the commits are the same) and Weblate
   pulled (step 6). The body is the template of the target branch, because the
   repositories and branches differ. Create one pull request for each pair,
   and write down its link. If one is already open, use its link. The user
   merges it, when its tests pass, with "Create a merge commit": never
   squash or rebase, the Weblate history depends on it.

   ```bash
   [ "$(git ls-remote "$remote" "refs/heads/$weblate" | cut -f1)" = "$(git rev-parse HEAD)" ] || echo "not pushed yet"
   gh pr list --repo "$repo" --head "$weblate" --base "$target" --json url --jq '.[].url'
   git show "$remote/$target:.github/PULL_REQUEST_TEMPLATE.md" | sed \
     -e 's/^\*\*add description\*\*$/Translation update/' \
     -e 's/^- \[ \] \*\*DONE\*\*$/- [x] **DONE**/' \
     -e 's/^- \[ \] No changelog needed$/- [x] No changelog needed/' > "${TMPDIR:-/tmp}/pr-body.md"
   gh pr create --repo "$repo" --base "$target" --head "$weblate" --title "Weblate $target" --body-file "${TMPDIR:-/tmp}/pr-body.md"
   ```

   Where `gh` is not signed in, as in the sandbox, hand over the title, the
   body and this command.

8. **Unlock**, once the pull request is merged. First check that it is a merge
   commit; if it is not, do not unlock: the history of the Weblate branch must
   be fixed first, tell the user. Then remove the worktree.

   ```bash
   gh api "repos/$repo/commits/<merge commit of the pull request>" --jq '.parents | length'   # 2: a merge commit
   for c in $comps; do wlc unlock "uyuni/$c"; done
   for c in $comps; do wlc lock-status "uyuni/$c"; done   # locked: False
   git worktree remove "../worktrees/$name" && git branch -D "$name"
   ```

## Hand over

End with the link of every pull request opened (repository, target and link),
the push command of step 5 for the pairs not pushed yet, what is still locked
in Weblate, and a reminder of steps 6 and 8 (and of the merge in step 7).
