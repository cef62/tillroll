# Contributing to Tillroll

## Making a change

1. Branch from `main` (`feat/…`, `fix/…`, `docs/…`, `build/…`, `ci/…`, `spike/…`). Never commit to `main` directly.
2. Read the project context, learnings and relevant ADRs first (AGENTS.md, "Read before you start").
3. Write the failing test first when the change is logic, then the code. Pure logic lives in `:shared` `commonMain`
   with its test in `commonTest`; it runs on the JVM as Android host tests.
4. Run the quality gate below.
5. Write the retro (Knowledge system, below).
6. Open a pull request against `main` and get an adversarial review. CI must be green.

## Quality gate

Run before every commit that finishes a task and before opening a PR. Report the results as a table (check, status,
details). `scripts/gate.sh` runs check 1 and the docs check, and ends with `GATE OK`; commit only after that line.

| # | Check | How |
|---|---|---|
| 1 | Verify | `./gradlew check assembleDebug`: unit tests, ktlint, Android lint, debug build. New logic has a test |
| 2 | Step gate | every gate criterion of the plan step is met, with evidence in the PR (reports, numbers, screenshots) |
| 3 | Docs | README and `PROJECT_CONTEXT.md` reflect the change; comments explain why, not what |
| 4 | Staleness | no orphaned files, no unused dependencies in `libs.versions.toml`, no docs pointing at removed code |
| 5 | Retro | ADRs, learning entry and context updates are in the PR (`scripts/check-docs.sh` checks their shape) |

The Android build needs the Android SDK. Cloud agent sandboxes may not be able to download it; then CI on the PR is
the verify step, and the PR says so.

## Knowledge system

The repository is the project's memory. Every step leaves three kinds of record:

| Where | What | Rules |
|---|---|---|
| `docs/adr/NNNN-title.md` | One decision: context, options, decision, consequences | Status and Date lines required. Accepted ADRs are never edited: write a new one with `Supersedes: NNNN` |
| `docs/context/learnings/YYYY-MM-DD-<step>-<topic>.md` | What we expected, what happened, root cause, the rule from now on | At least one per PR, even "no surprises", with estimate vs actual. One file per entry so parallel PRs never conflict |
| `docs/context/PROJECT_CONTEXT.md` | The current truth in under 2 pages | Update the parts your change affects |

Promote a learning when it should change behaviour: into AGENTS.md (how agents work), a lint rule or test (so the
machine enforces it), or an ADR (if it is a decision). At each phase gate, one agent reviews `learnings/`, merges
duplicates and promotes recurring items.

## Pull requests

- PRs are squash-merged, so the title is in conventional-commit form (`feat: …`, `fix: …`, `docs: …`, `build: …`).
- Body: the template's `## Summary`, `## Gate evidence`, `## Test plan` (what was run, ticked; manual checks still to
  do, unticked) and `## Retro`. CI fails a PR without a `## Retro` section.
- Name what was not tested and any risk the reviewer must know.

## Adversarial review

Every PR gets an adversarial review before merge, on top of CI. The reviewer's job is to break the change and to
check the step's gate, not to approve it. The agent that wrote the change never reviews it.

- **Reviewer:** a fresh agent (or a human), read-only, on Opus for a complex PR (data integrity, security or
  encryption, background services, or many files) and Sonnet for a simple one (docs, copy, small isolated fixes),
  given the diff, the PR body, the step's gate criteria from the plan and an **attack list** written for this
  change: the inputs, races, failure paths, devices, Android versions and upgrade paths most likely to break it. It
  reads the code the diff touches, not only the diff.
- **Findings** need a concrete reproduction (input or sequence → wrong result), proven by a test, a script or exact
  steps. No reproduction, no finding. Severity: **Critical** (data loss, security, privacy leak, broken release),
  **Major** (wrong behaviour a user will hit, or an unmet gate criterion), **Minor** (edge case or polish).
- **Verdict:** FAIL if any Critical or Major finding is open, else PASS. The report goes on the PR as a comment.
- **FAIL:** fix each finding with a regression test, then a scoped re-review of the fixes plus another adversarial
  round. Add an extra round whenever a fix goes beyond its finding.
- **Strike rule:** two failed rounds is the preferred stop (continue only when the open findings are concrete,
  reproduced and the fix is small and local); four is the hard maximum, then stop and ask the maintainer.
- Minors may be deferred: list them in the PR with the reason.
- A failed round is a learning entry too.

## Human gates

Phase gates (G0 to G3 in the delivery plan) and steps marked as human gates need the owner's explicit approval
before merge. A gate criterion can only be waived by the owner, and the waiver becomes an ADR.
