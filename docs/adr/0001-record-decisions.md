# 0001. Record decisions as ADRs, with project context and a learnings log in the repository

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Work is done by several agents in parallel, each starting without the others' memory. Decisions, mistakes and the current state of the project must outlive any single session.

## Options considered

1. Keep decisions in chat threads and planning docs.
2. Keep them in the repository, next to the code: ADRs, a project context file and learning entries.

## Decision

Option 2. `docs/adr/` holds one decision per file; `docs/context/PROJECT_CONTEXT.md` holds the current truth; `docs/context/learnings/` holds one file per lesson. AGENTS.md makes agents read them first and write them before a PR can merge; CI checks their shape.

## Consequences

Every PR carries a retro. Accepted ADRs are immutable and superseded by new ones. Learning entries are one file each, so parallel PRs do not conflict.
