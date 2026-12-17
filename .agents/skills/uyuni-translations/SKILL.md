---
name: uyuni-translations
description: Walk the user through the Weblate translation pull requests of Uyuni and uyuni-tools, for master and main and for the Manager-5.1 and Manager-5.2 branches - lock and commit in Weblate, merge the branch into its Weblate branch in a worktree, regenerate the strings, push, open the pull request, unlock. One step at a time, saying who runs it and waiting for the answer, so it also works where git is read-only, as in the sandbox. Use when asked to "update the translations", "merge the translations with Weblate", "sync master-weblate", or when Weblate reports a merge conflict.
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

## How to run this skill

The user does not know the procedure and often cannot let you run it: in the
sandbox, git is read-only, `gh` is not signed in and `wlc` has no key unless
the user gave one. So you guide, one step at a time.

1. **One step at a time.** Show a step only when the user answered the
   previous one. Never show the steps after it, never batch two.
2. **Every step has the same shape**, in this order:
   - `Step N of 8: <name>`, and who runs it: **me**, **you on your host**
     (a terminal of your computer, not the terminal of VS Code connected to
     the sandbox) or **you in Weblate** (the web page).
   - Why, in one or two lines.
   - What happens: the commands, or "I run these".
   - What you should see.
   - What to answer: `done`, or paste the output if something went wrong.
3. **What you run yourself.** Announce the commands first. For anything that
   changes Weblate or a remote (lock, commit, push, pull, unlock, the pull
   request), wait for the user's OK. Run one block at a time, stop at the first
   failure and say what failed, what state everything is in (for example "the
   components are locked") and what to do. Run a step only when you can: git
   steps only when git can write, Weblate steps only when `wlc` works, the pull
   request only when `gh` is signed in. Otherwise it is the user's step.
4. **What the user runs.** Give one block that stands alone: it starts with
   `cd` to the absolute path of the checkout, every value is written out (no
   variable from an earlier block, no placeholder: the paths, names and
   components in the blocks below are examples for Uyuni `master`, replace them
   with the real ones), and it runs in a subshell
   with `set -e`, so a failure stops it without closing the terminal. Say
   where to run it. In the sandbox, the checkout is at the same path as on the
   host.
5. **After a step of the user**, check the result from here with read-only
   commands, show what you found, and only then explain the next step. Where
   git is read-only, use `GIT_OPTIONAL_LOCKS=0 git ...`.
6. **Never**: run a git command that writes where git is read-only, push
   unless the user asks, print, read or ask for the Weblate key, or act on the
   project `uyuni` as a whole: it also holds the documentation and other
   branches. Act on components, `uyuni/<component>`.
7. **Resume.** The state check of step 0 shows how far a round got (locked
   components, a worktree, a pull request): start at the step it points to.

## The branches

Work in a clone of the original repository, never in a fork. The Manager
branches are in the private repositories, which may not be reachable from
where you run: say so and let the user decide.

| Repository | Weblate branch | Target | Strings command |
| --- | --- | --- | --- |
| `uyuni-project/uyuni` | `master-weblate` | `master` | `scripts/translation/update-all-translation-strings.sh` |
| `uyuni-project/uyuni-tools` | `weblate-main` | `main` | `./extract_strings` |
| `SUSE/spacewalk` | `weblate-Manager-5.1`, `weblate-Manager-5.2` | `Manager-5.1`, `Manager-5.2` | `scripts/translation/update-all-translation-strings.sh` |
| `SUSE/uyuni-tools` | `weblate-Manager-5.1`, `weblate-Manager-5.2` | `Manager-5.1`, `Manager-5.2` | `./extract_strings` |

Do the steps for each pair that needs it, one pair after the other: the
strings are generated from the code of each branch.

## Step 0: start (you run it)

Say what this is: eight steps, who runs each one, and that you stop after each
of the user's steps. Then check, read-only:

```bash
pwd; git rev-parse --show-toplevel; git remote -v
test -w "$(git rev-parse --git-common-dir)" && echo "git: can write" || echo "git: read-only"
command -v wlc > /dev/null && echo "wlc: installed" || echo "wlc: missing"
gh auth status > /dev/null 2>&1 && echo "gh: signed in" || echo "gh: not signed in"
```

Then ask which pairs of the table to do, and name the remote of each (the one
of `git remote -v` that points to the original repository). Without the remote
of a pair, the user adds it, or skips the pair.

For the pair, find its Weblate components and their state, without a key.
The components of a pair are those that use its repository and Weblate branch
(`main`), and those linked to them (`linked`), which share their repository
and have their own pending translations. It finds nothing for a branch that
does not exist: stop, then.

```bash
repo=uyuni-project/uyuni weblate=master-weblate
list=$(python3 - "$repo" "$weblate" <<'PY'
import json, re, sys, urllib.request
repo, branch = sys.argv[1:3]
url = "https://l10n.opensuse.org/api/projects/uyuni/components/?page_size=100"
components = []
while url:
    request = urllib.request.Request(url, headers={"User-Agent": "uyuni-translations-skill"})
    with urllib.request.urlopen(request, timeout=30) as answer:
        page = json.load(answer)
    components += page["results"]
    url = page["next"]
mine = re.compile(r"[:/]" + re.escape(repo) + r"(\.git)?$", re.IGNORECASE)
main = [c for c in components if c["branch"] == branch and mine.search(c["repo"])]
links = {"weblate://uyuni/" + c["slug"] for c in main}
for c in main:
    print(c["slug"], "main")
for c in components:
    if c["repo"] in links:
        print(c["slug"], "linked")
PY
)
comps=$(echo "$list" | cut -d" " -f1)
main=$(echo "$list" | awk '$2 == "main" {print $1}')
for c in $comps; do
  echo "$c locked=$(curl -s "https://l10n.opensuse.org/api/components/uyuni/$c/lock/" | python3 -c 'import sys, json; print(json.load(sys.stdin)["locked"])')"
done
git worktree list
curl -s "https://api.github.com/repos/$repo/pulls?head=${repo%%/*}:$weblate&state=open" | python3 -c 'import sys, json; [print("open pull request:", p["html_url"]) for p in json.load(sys.stdin)]'
```

The last two commands show a worktree and a pull request of an earlier round
(the pull request lookup works for public repositories only). Tell the user the
state in plain words ("Weblate is not locked, no worktree, no pull request: we
start at step 1"), show the plan as a table (step, who runs it, what it does),
and ask for `go`. Who runs what:

| Step | Where git cannot write, as in the sandbox | Where everything works |
| --- | --- | --- |
| 1. Weblate access | me | me |
| 2. Lock, commit, push in Weblate | me with the key, otherwise you | me |
| 3. Worktree and merge | you on your host, then I solve conflicts | me |
| 4. Update the strings | you on your host | me |
| 5. Push | you on your host | you |
| 6. Weblate pulls | me with the key, otherwise you | me |
| 7. Pull request | I write the text, you create it | me |
| 8. Merge, unlock, clean up | you merge and clean up, I unlock with the key | you merge, I do the rest |

## Step 1: Weblate access (me)

Why: Weblate must be locked before any git step, or a translator can add
translations while you merge.

The Weblate steps use `wlc`, the Weblate client, with the API key of a user
with rights on the project `uyuni`: the file `~/.config/weblate`, or `WLC_URL`
and `WLC_KEY`. Never print the key, never read the file out loud and never ask
for it.

```ini
[weblate]
url = https://l10n.opensuse.org/api/

[keys]
https://l10n.opensuse.org/api/ = <the key>
```

Check it with one component of the pair, and show the result:

```bash
wlc --format json repo "uyuni/$(echo "$main" | head -1)" | jq '{needs_commit, needs_push, needs_merge, merge_failure}'
```

If it prints the four fields, go on to step 2. If `wlc` is missing or the key
is rejected, stop and give the user the choices, then wait:

- **Give the key** (for the sandbox, only for this round). Create it in
  Weblate: your profile, "API access" (<https://l10n.opensuse.org/accounts/profile/#api>).
  Then, on your host:

  ```bash
  mkdir -p ~/.config/uyuni-sandbox/weblate
  install -m 600 ~/.config/weblate ~/.config/uyuni-sandbox/weblate/weblate
  ```

  The file appears in the running sandbox. If `wlc` still says no key, recreate
  the container. Delete the file when the round is over: an agent that is
  hijacked can use it to lock, commit, push and pull as you. Without a sandbox,
  the file `~/.config/weblate` above is all.
- **Run the `wlc` commands on your host**: I give them to you at steps 2, 6 and
  8. `wlc` is `pip install --user wlc`.
- **Use the Weblate pages**: for each component, "Manage", "Repository
  maintenance", and the buttons "Lock", "Commit", "Push", "Pull" and "Unlock".
  I give you the component names and the order.

## Step 2: lock, commit and push in Weblate (me with the key, otherwise you)

Why: it freezes the translations and puts everything translated so far in the
Weblate branch, so the merge in step 3 does not lose any.

Lock every component, commit the pending translations of every component, push
once for each main component, and check them all: `needs_commit`, `needs_push`
and `needs_merge` false and no `merge_failure`. Write the component names of
the pair in the block, whoever runs it:

```bash
(
  set -euo pipefail
  comps="backend web java"   # all the components of the pair
  main="backend web java"    # the main ones
  for c in $comps; do wlc lock "uyuni/$c"; done
  for c in $comps; do wlc commit "uyuni/$c"; done
  for c in $main; do wlc push "uyuni/$c"; done
  for c in $comps; do
    wlc --format json repo "uyuni/$c" | jq -e '(.needs_commit or .needs_push or .needs_merge or ((.merge_failure // "") != "")) | not' > /dev/null || { echo "NOT CLEAN: $c"; exit 1; }
    echo "clean: $c"
  done
)
```

You should see `clean: <component>` for each one. When a command fails, the
components stay locked: say so, and ask before anything else. When the user
ran it, check from here that every component says `locked=True` (the loop of
step 0).

## Step 3: worktree and merge (you on your host, then me)

Why: the Weblate branch gets the new code of the target branch, in a worktree
of its own so the checkout you work in is not touched. The worktree is in
`.worktrees/` of the checkout, so that the sandbox sees it too.

Write the values of the pair in the block (the absolute path of the checkout
from step 0, the remote, the date of today). `name` is the same in every later
block.

```bash
(
  set -euo pipefail
  cd /home/user/uyuni                       # the checkout
  remote=uyuni weblate=master-weblate target=master
  name=weblate-update-uyuni-master-20261211  # weblate-update-<repository>-<target>-<date>
  git fetch "$remote" "$target" "$weblate"
  exclude=$(git rev-parse --git-path info/exclude)
  grep -qx '/.worktrees/' "$exclude" || echo '/.worktrees/' >> "$exclude"
  git worktree add -b "$name" ".worktrees/$name" "$remote/$weblate"
  cd ".worktrees/$name"
  git merge --no-edit "$remote/$target" || echo "CONFLICTS: answer 'conflicts'"
)
```

You should see "Already up to date", a merge summary, or `CONFLICT` lines. Ask
for `done` or `conflicts`. Then check, from here:

```bash
cd .worktrees/<name>    # written out
GIT_OPTIONAL_LOCKS=0 git log --oneline -3
GIT_OPTIONAL_LOCKS=0 git status --short
```

On conflicts, solve them here, in the files of the worktree: keep the
translations of the Weblate branch and the new source strings of the target;
when unsure, ask the user. Before going on, `git diff --check` reports no
conflict marker, `msgfmt -c -o /dev/null <file>` passes for every `.po` you
edited and the XLIFF files parse (`xmllint` is not in the sandbox):

```bash
python3 -c 'import sys, xml.dom.minidom as m; [m.parse(f) for f in sys.argv[1:]]' <xliff files>
```

Then the user commits what you solved (list the files), on the host:

```bash
(
  set -euo pipefail
  cd /home/user/uyuni/.worktrees/weblate-update-uyuni-master-20261211
  git add path/one.po path/two.xlf
  git commit --no-edit
)
```

## Step 4: update the strings (you on your host)

Why: the new strings of the code reach the translation files, so that the
translators see them.

The scripts commit every directory that changed ("update strings for
translations ...") and reset the rest, and `./extract_strings` ends with
`git reset --hard`: the worktree must be clean first. The commits are signed
when `commit.gpgSign` is set: expect a prompt of your key. Tools: `make`,
`intltool`, the gettext tools and Python 3; for uyuni-tools `xgettext`,
`msguniq` and `msgmerge`. The output is long; it ends without an error.

```bash
(
  set -euo pipefail
  cd /home/user/uyuni/.worktrees/weblate-update-uyuni-master-20261211
  remote=uyuni weblate=master-weblate
  name=weblate-update-uyuni-master-20261211
  test -z "$(git status --short)" || { echo "the worktree is not clean"; exit 1; }
  for tool in make intltool-update msgmerge xgettext python3; do command -v $tool > /dev/null || { echo "missing: $tool"; exit 1; }; done
  ADDITIONAL_SAFE_BRANCHNAME="$name" scripts/translation/update-all-translation-strings.sh   # uyuni, SUSE/spacewalk
  # ./extract_strings                                                                         # uyuni-tools
  git log --oneline --first-parent "$remote/$weblate"..HEAD
)
```

For uyuni-tools, use `./extract_strings` instead of the script line. Check from
here: the last lines show the commits to push, the merge commit and one
"update strings" commit for each directory that changed. The scripts commit
nothing when no string changed: then the merge commit is all that is pushed.

## Step 5: push (you on your host)

Why: the Weblate branch gets the merge. It needs maintainer rights on it. Push
only when the user answered `go`.

```bash
(
  set -euo pipefail
  cd /home/user/uyuni/.worktrees/weblate-update-uyuni-master-20261211
  git push uyuni HEAD:master-weblate
  git rev-parse HEAD
  git ls-remote uyuni refs/heads/master-weblate
)
```

The two last lines must be the same commit. Check it from here: for a public
repository,

```bash
curl -s "https://api.github.com/repos/$repo/branches/$weblate" | python3 -c 'import sys, json; print(json.load(sys.stdin)["commit"]["sha"])'
GIT_OPTIONAL_LOCKS=0 git -C .worktrees/<name> rev-parse HEAD
```

For a private repository, ask the user to paste the two lines. If they differ,
stop: do not go on to step 6.

## Step 6: Weblate pulls (me with the key, otherwise you)

Why: Weblate takes the pushed branch, so that its translations continue on top
of the merge.

```bash
(
  set -euo pipefail
  comps="backend web java"   # all the components of the pair
  main="backend web java"    # the main ones
  for c in $main; do wlc pull "uyuni/$c"; done
  for c in $comps; do
    wlc --format json repo "uyuni/$c" | jq -e '(.needs_merge or ((.merge_failure // "") != "")) | not' > /dev/null || { echo "MERGE PROBLEM: $c"; exit 1; }
    echo "pulled: $c"
  done
)
```

On a merge failure:

- In Uyuni or `SUSE/spacewalk`, the user runs `uyuni-conflict-merge.sh` of the
  `suma-release-tools` repository (`gitlab.suse.de/galaxy/suma-release-tools`,
  internal), then `cd VCS-merge/uyuni`, solves what could not be resolved
  automatically and pushes. For the Manager branches, the script of that
  repository for the version. It is not reachable from here: tell the user and
  wait.
- In uyuni-tools, the user merges the conflict by hand.

## Step 7: the pull request (I write the text, you create it)

Why: the Weblate branch reaches the target through a pull request, from the
Weblate branch to the target, once the push of step 5 reached the remote
(the commits are the same) and Weblate pulled (step 6). Create one pull
request for each pair, and write down its link.

First check that none is open (step 0 showed it; for a private repository ask
the user). If one is, use its link and go to step 8.

Then build the text. The title is `Weblate <target>`, for example
`Weblate master`. The body is the template of the target branch, because the
repositories and branches differ, with the options chosen for a translation
update: one description, the documentation and tests options that fit, the
`DONE` boxes and "No changelog needed" ticked, and no issue or port. Read the
template from the fetched ref of step 3, so it is the one of the target:

```bash
git show "$remote/$target:.github/PULL_REQUEST_TEMPLATE.md" | sed \
  -e 's/^\*\*add description\*\*$/Translation update/' \
  -e '/^- No documentation needed: \*\*add explanation/d' \
  -e '/^- Documentation issue was created/d' \
  -e '/^- API documentation added/d' \
  -e '/^- (OPTIONAL) \[Documentation PR\]/d' \
  -e 's/^- No tests: \*\*add explanation\*\*$/- No tests: translations only/' \
  -e '/^- No tests: already covered$/d' \
  -e '/^- Unit tests were added$/d' \
  -e '/^- Cucumber tests were added$/d' \
  -e 's/^Issue(s): #$/Issue(s): none/' \
  -e 's/^Port(s): #.*$/Port(s): none/' \
  -e 's/^- \[ \] \*\*DONE\*\*$/- [x] **DONE**/' \
  -e 's/^- \[ \] No changelog needed$/- [x] No changelog needed/'
```

The other options of a template (for example about a GUI diff) change from a
branch to another: read the result, and make it right by hand. It must have no
`**add` left and no unticked box except the "Re-run test" ones.

Show the user the **title and the whole body** in a code block, and the block
to create it, with that body inside it. Where `gh` is signed in, ask before
you run it yourself:

```bash
(
  set -euo pipefail
  gh pr create --repo uyuni-project/uyuni --base master --head master-weblate \
    --title "Weblate master" --body-file - <<'BODY'
<the whole body, as shown>
BODY
)
```

Without `gh`, the user can also open
`https://github.com/<repo>/compare/<target>...<weblate>?expand=1` and paste
the title and the body. Ask for the link of the pull request, and check it from
here: the body has no placeholder and every `DONE` box is ticked. When the
repository is public, the check `check-done-checkboxes` of the pull request
fails otherwise.

Remind the user that the pull request is merged when its checks pass, with
**"Create a merge commit"**: never squash or rebase, the Weblate history
depends on it. Then wait for the answer that it is merged.

## Step 8: unlock and clean up (me with the key, otherwise you)

Why: translators can work again, on top of the merged history.

First check that it was a merge commit; if it was not, do not unlock: the
history of the Weblate branch must be fixed first, tell the user. For a public
repository:

```bash
sha=$(curl -s "https://api.github.com/repos/$repo/pulls/<number>" | python3 -c 'import sys, json; p = json.load(sys.stdin); print(p["merged"] and p["merge_commit_sha"])')
curl -s "https://api.github.com/repos/$repo/commits/$sha" | python3 -c 'import sys, json; print(len(json.load(sys.stdin)["parents"]), "parents: 2 is a merge commit")'
```

`False` for the first command means the pull request is not merged yet: wait.
For a private repository, ask the user whether they chose "Create a merge
commit". Then unlock, and check from here (step 0's loop must say
`locked=False`):

```bash
(
  set -euo pipefail
  comps="backend web java"   # all the components of the pair
  for c in $comps; do wlc unlock "uyuni/$c"; done
  for c in $comps; do wlc lock-status "uyuni/$c"; done
)
```

Then the user removes the worktree and its branch, on the host:

```bash
(
  set -euo pipefail
  cd /home/user/uyuni
  git worktree remove .worktrees/weblate-update-uyuni-master-20261211
  git branch -D weblate-update-uyuni-master-20261211
)
```

## Hand over

End with the link of every pull request (repository, target and link), what is
still locked in Weblate, what is left of the round (the pairs not done) and
the next step for each, in the same format as the steps above.
