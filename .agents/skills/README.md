<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Skills

Step-by-step procedures for the agents, one folder per skill with a
`SKILL.md`. They work wherever an agent works on the checkout: on your host, in
the sandbox devcontainer or anywhere else. Where git is read-only, as in the
sandbox devcontainer, and for what needs credentials or the SUSE network, the
skills that change code end with the commands to run on the host and the text of
the pull request.

| Skill | In the sandbox | On your host |
| --- | --- | --- |
| `run-*`, `write-changelog`, `check-reuse-licensing` | all (Java tests: database on the host) | all |
| `uyuni-contributing` | the change, the checks, the commit messages, the pull request text | create the branch, commit, push, open the pull request |
| `uyuni-porting` | conflicts and adaptations in the worktree, Python, frontend, REUSE and changelog checks | fetch `SUSE/spacewalk`, worktree, cherry-picks, Java build and tests of `Manager-X.Y` (SUSE network), push |
| `uyuni-review`, `secure-code-review` | all, reading public pull requests | post the comment |
| `handover` | all | all |

Claude Code and opencode also have a `security-review` subagent
(`.claude/agents`, `.opencode/agents`) that follows `secure-code-review` and
cannot edit files.

## Writing a skill

Check a new or changed skill with
[skill-doctor](https://github.com/amaljithkuttamath/skill-doctor), a Claude Code
plugin:

```bash
claude plugin marketplace add amaljithkuttamath/skill-doctor
claude plugin install skill-doctor@skill-doctor-marketplace
```

Then `/skill-doctor:skill-doctor` in Claude Code writes a report ("I just want a
health check"), and `/skill-doctor:treat` applies the fixes. Keep only the
fields of the Agent Skills specification and plain instructions: opencode does
not support the features only Claude Code has, such as hooks.
