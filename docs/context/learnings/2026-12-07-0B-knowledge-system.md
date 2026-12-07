# 2026-12-07 · Step 0B · Knowledge system

- Expected: one `LEARNINGS.md` file and one `PROJECT_CONTEXT.md`, as the plan described.
- Happened: steps 0A and 0B were built in parallel on separate branches, and both needed to add a learning entry.
  A single log file would conflict on every parallel PR.
- Root cause: the plan was written before the parallel-branch workflow was concrete.
- Also: the owner asked to follow the conventions of his `hop` repository (agent rule files, CONTRIBUTING quality
  gate, adversarial review, squash merges with `--admin` only on his word). Those were adopted; Changesets and
  release workflows wait for step 3A.
- Rule from now on: learnings are one file per entry in `docs/context/learnings/`. Parallel PRs pick ADR numbers
  from disjoint ranges agreed when the steps start (0A took 0011); `scripts/check-docs.sh` fails on duplicates.
- Estimate vs actual: planned with 0A as about 3 to 4 days of calendar time; written in under an hour, but pushing
  waits on the GitHub App install.
- Review: the adversarial review passed with 5 minor findings. Fixed: ADR files with bad names were silently
  skipped; the Retro check could fail a valid long PR body (pipe + pipefail); a private planning link in the public
  context file. Deferred: the Retro check accepts an empty section (reviewers catch it).
