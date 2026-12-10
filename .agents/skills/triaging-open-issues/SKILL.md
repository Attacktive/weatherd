---
name: triaging-open-issues
description: "Use when a maintainer asks to organize, prioritize, or triage Weatherd's open GitHub issues, decide what to tackle next, audit or propose native issue types, labels, Priority, Status, or lifecycle changes, or reconcile the backlog with roadmap #194."
---

# Triaging Weatherd Issues

Separate **highest user risk** from **best action available now**. A live-weather regression waiting for a version and refresh method may outrank scenery in impact while a scenery PR is the next thing to review.

## Execution Modes and Required References

Select the narrowest mode that matches the request, and read every required reference file before acting:

| Mode | When to use | Required references |
| --- | --- | --- |
| **Roadmap triage** | Prioritizing work, deciding what to tackle next, or reconciling roadmap `#194` | Read [references/roadmap.md](references/roadmap.md) |
| **Metadata audit** | Auditing or proposing native Type, Labels, Priority, Status, or lifecycle changes | Read [references/issue-metadata.md](references/issue-metadata.md) |
| **Full triage** | Default for general backlog triage or scheduled runs | Read [references/roadmap.md](references/roadmap.md) and [references/issue-metadata.md](references/issue-metadata.md) |
| **Approved execution** | Only after explicit maintainer approval of specific roadmap, metadata, or lifecycle proposals | Read [references/applying-changes.md](references/applying-changes.md), plus [references/roadmap.md](references/roadmap.md) for roadmap execution and [references/issue-metadata.md](references/issue-metadata.md) for metadata or lifecycle execution (both when applicable) |

Do not reconstruct the roadmap for a metadata-only request, and do not fetch per-issue native field values for a roadmap-only request.

## Global Invariants

These rules apply in every mode and never depend on loading a reference file:

- **Read-only by default:** Ordinary triage and scheduled invocations are strictly read-only. This skill grants no mutation authority.
- **No silent or bundled approval:**
  - Roadmap approval covers **only** `#194`'s body.
  - Metadata approval must name the approved proposal IDs (for example, `M01`, `M03`) or explicitly approve the entire displayed metadata table. Never infer metadata approval from roadmap approval, a generic triage request, or a reporter's request.
  - Lifecycle changes (closure as `Done`, `Not planned`, or `Duplicate`, or reopening) require **separate explicit approval per issue** by ID (`L##`), identifying the issue, destination Status, state effect, and duplicate target if applicable. Approving the ordinary metadata table **never** authorizes closing or reopening an issue.
- **Scope boundaries:** Never modify assignees, milestones, unrelated fields, titles, bodies, comments, or pull requests during triage. Never rewrite titles, bodies, or reporter comments to compensate for generic titles. Never assign work or commit to a release.
- **Third-party issues:** Apply every approval and scope boundary to all issues, especially those authored by someone other than the maintainer or Gremlin.
- **Mechanical roadmap maintenance:** Leave separately authorized mechanical roadmap maintenance unchanged.

## Closing Approval Prompt

End every read-only triage or audit report with only the lines that apply, then **stop**:

```markdown
<!-- Include when a roadmap queue was produced: -->
Would you like me to update roadmap #194 with this queue?

<!-- Include when M## metadata proposals exist: -->
Which exact metadata proposals (by ID, or the full metadata table) would you like me to apply?

<!-- Include when L## lifecycle proposals exist: -->
For each lifecycle change below, please confirm explicitly by ID (`L##`) whether to apply it (including the destination Status, state effect, and duplicate target where applicable).
```

Do not mutate any issue, label, field, status, or roadmap body before receiving that approval.
