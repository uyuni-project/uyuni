<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# AI Contribution Policy

You are welcome to use AI coding tools when contributing to Uyuni, as long as you take full responsibility for what you submit. Reviewing code takes time, and maintainers need to know that every change has been read, tested, and understood by a real person.

## You are responsible for your code

You are responsible for every line of code, test, and documentation in your pull request, no matter how it was written. You must understand how your change works and be able to answer questions about it during review. Do not submit raw, unreviewed output from a coding agent, and do not answer review questions by deferring to the tool that generated the code.

If you use a coding agent, point it at the repository instructions in [`AGENTS.md`](AGENTS.md). Following them does not replace your own review.

Do not let an AI agent open pull requests, file issues, or post comments on your behalf. A person must review and send each one.

## Disclose AI use and write your own description

Use the AI Assistance section in the pull request template to let reviewers know whether you used AI tools and, if AI generated code, tests, or documentation, which parts. Disclosing AI use does not count against your pull request. It helps reviewers know where to look.

The pull request description, issue reports, and review replies must reflect your own understanding of the change. Do not paste AI-generated summaries. Using a tool to translate your text or fix its grammar is fine.

## Issues, testing, and screenshots

* **Start with an issue or RFC:** For new features, refactors, or non-trivial bug fixes, link to an existing GitHub issue that a maintainer has already agreed to (either in a comment or with a label like `help wanted`, `good first issue`, or `accepted`), or an accepted Uyuni RFC for larger architectural changes. Opening an issue and immediately opening a pull request without waiting for maintainer feedback does not count.
  * If your issue has had no maintainer response after one week, ping us on [Gitter](https://www.uyuni-project.org/pages/contact.html#Gitter).
  * Small fixes like typos, broken links, minor documentation updates, or obvious one-line bug fixes do not need an issue first.
  * Maintainers and SUSE contributors working from internal trackers (such as Bugzilla `bsc#` or Jira `jsc#`) can link those directly. Summarize the relevant details in the pull request, since community reviewers may not have access.
* **Keep `good first issue` for people learning the codebase:** Please do not use AI coding agents to solve issues labeled `good first issue`. Those exist to help new human contributors get familiar with Uyuni.
* **Test your changes by hand:** Unit tests, especially AI-written ones, do not replace checking the behavior in a running Uyuni. Describe the exact steps you ran by hand to verify your change. If manual testing does not apply, for example for a documentation-only change, say so.
* **Include real screenshots for web interface changes:** If your pull request changes the web interface, attach before and after screenshots taken from a real, running Uyuni instance. Do not attach mocked HTML previews or generated images.
* **Keep changes focused:** Do not mix unrelated formatting changes, cleanups, or documentation rewrites into the same pull request. Be extra careful and thorough when touching database schemas, migrations, Salt states, APIs, authentication, or container and upgrade paths.

## Security reports

Do not submit unverified, AI-generated vulnerability reports. Confirm that the issue is real and reproducible before reporting it as described in [`SECURITY.md`](SECURITY.md).

## Licensing

You are responsible for making sure your contribution follows Uyuni's licensing rules and does not include copyrighted or license-incompatible code from elsewhere. AI tools can reproduce code from their training data, so do not submit generated code that you suspect was copied from another project.

New files need an SPDX header, and CI checks for it with `reuse lint`. Check the header the tool wrote. The copyright holder must be you or your employer, not the AI tool or an unrelated author.

## Maintainers and reviewers

This policy applies to maintainers too. If you review pull requests, treat AI review comments, including the automated Copilot review, as suggestions. Check them before you ask the author to act on them, and make the final decision yourself.

## Maintainer discretion

Maintainers may convert a pull request to draft or close it without a full code review if:

* The pull request template is incomplete or AI use was not disclosed.
* The author cannot explain the code or answer technical questions about it.
* The code uses made-up APIs, non-existent configuration options, or shows a basic misunderstanding of how Uyuni works.
* The pull request introduces unrequested changes without an agreed-upon issue or RFC.
* Review comments are repeatedly answered with unverified AI-generated replies.

Maintainers will say which point applies. A pull request closed for these reasons can be reopened, or submitted again, once the problems are fixed.
