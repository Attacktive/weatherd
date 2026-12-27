---
name: triaging-open-issues
description: "Use when triaging Weatherd's open GitHub issues manually or on a schedule, or when a maintainer asks to prioritize work, audit or update native issue types, labels, Priority or Status, assess lifecycle changes, or reconcile the backlog with roadmap #194."
---

# Triaging Weatherd Issues

Separate **highest user risk** from **best action available now**. A live-weather regression waiting for a version and refresh method may outrank scenery in impact while a scenery PR is the next thing to review.

## Scope and Required References

Choose the write scope from the current request before classifying changes:

- **Audit, dry run, or proposals only:** Read-only, even on a schedule.
- **Approval follow-up:** Execute only the approved changes. For example, “apply M01” authorizes that label change alone, not routine corrections on the same or other issues.
- **New manual or scheduled triage:** Apply routine metadata and report the results.

| Request | Read before acting |
| --- | --- |
| Prioritize work or reconcile `#194` only | [Roadmap](references/roadmap.md) |
| Audit or update metadata, or assess lifecycle changes only | [Issue metadata](references/issue-metadata.md) |
| General backlog triage, including scheduled runs | Both references above |
| Any write, automatic or approved | Also read [Applying changes](references/applying-changes.md) |

Stay within the requested issues and properties. Do not reconstruct the roadmap for metadata-only work or fetch per-issue native fields for roadmap-only work.

## What to Apply

Use the same rules for all authors, including third-party reporters.

| Change | Action |
| --- | --- |
| Set or correct Type or Priority, add relevant existing labels, set or change Status while keeping an open issue open | Apply through Gremlin when supported by current evidence. Skip ambiguous changes. No proposal IDs or approval round. |
| Remove or replace labels | Get explicit maintainer approval of the exact delta (`M##`), including additions that are part of a replacement. |
| Close as `Done`, `Not planned`, or `Duplicate`, or reopen | Require separate maintainer approval per issue (`L##`) covering destination Status, state effect, and duplicate target if applicable. |
| Publish the queue | Require approval of `#194`'s body only. Separately authorized mechanical roadmap maintenance is unchanged. |

Never modify assignees, milestones, unrelated fields, titles, other bodies, comments, or pull requests. Never assign work or commit to a release.

## Reporting

Report routine outcomes separately from pending decisions. Ask only for applicable approvals: exact label changes, individual lifecycle decisions, and roadmap publication. Approval of one never covers another. On unattended runs, leave those decisions pending without blocking independent routine updates.
