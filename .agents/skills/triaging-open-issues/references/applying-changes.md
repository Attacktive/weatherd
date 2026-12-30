# Applying Triage Changes

Use [issue metadata](issue-metadata.md) for metadata and lifecycle changes and [roadmap](roadmap.md) for queue publication. Build the write list from the current request: routine metadata for a new triage run, only explicitly approved changes for an approval follow-up, nothing for audits, dry runs, or proposal-only requests.

## 1. Pre-Flight Refresh

Refresh the evidence and live values relevant to the requested changes only. For approved changes, confirm the exact target, before-values, definitions, and material evidence still match. Never overwrite intervening maintainer edits. See §4 for conflicts.

## 2. Sequential Execution Through Gremlin

Process the write list **one change at a time**, verifying each before starting the next. Never expand the list during an approval follow-up.

Before each write:

- Inspect the current Gremlin schema.
- Re-read the target issue (`get_issue`), relevant `list_issue_field_values` pages, and affected catalog definitions. Compare with the evidence and before-values used to classify or approve the change (§4).

### Mutation Rules and Safety Invariants

- **Additive labels:** Use `add_labels`.
- **Label removals or replacements (only when expressly approved):** Prefer a narrow removal operation if the current schema supports it. Otherwise, use `update_issue(labels=...)` with a freshly read full label set preserving unrelated labels — **only after** disclosing the residual read/write race and obtaining explicit maintainer acceptance of that risk (never claim a fresh read is an atomic concurrency guard).
- **Native Type and Priority:** Use `update_issue(issue_type=...)` and `update_issue(issue_field_values=[{field_id, value}])`, omitting unrelated parameters. Pass only nonempty assignments; never clear a field or replace an entire field collection for routine triage.
- **Native Status (isolated call invariant):** Always set Status in a **separate** `update_issue(status=...)` call; never combine it with Type, Priority, labels, `state`, `state_reason`, or other edits. Never use raw `state`/`state_reason` edits as a fallback.
- **Ordinary open-status changes:** Re-read `state`, `state_reason`, and `status` immediately before the call; the change must target an open issue and leave it open.
- **Separately approved Duplicate closure:** Resolve the exact canonical issue with `get_issue`, verify its identity and relationship, and pass `duplicate_issue_id` per the current schema.
- **No-op avoidance:** Do not issue writes that leave the target unchanged.

## 3. Post-Write Verification and Attribution

After every write:

1. Read back the issue (`get_issue`) and all relevant `list_issue_field_values` pages to confirm the requested change and preservation of unrelated metadata against the pre-write snapshot.
2. For Type and field writes, require `metadata_verified` when exposed; inspect `metadata_attribution` (including any family results) and verify the acting bot is `attacktive-gremlin[bot]` wherever exposed.
3. For Status writes, independently read back `status.name` and `state`, verify the expected `state_reason` for terminal Statuses and the duplicate target where exposed, and verify the acting bot from a matching transition event wherever exposed (the issue's original author is not proof of who changed its Status).
4. Report attribution separately from value verification. Use the current API or broker contract to determine whether the operation exposes an actor. A missing actor in one response does not establish that attribution is unsupported. If support is unclear, treat the missing attribution as unexpected (§4).

## 4. Handling Exceptions

| Condition | Action |
| --- | --- |
| Intended effect already present | Skip without writing. |
| Before-value, catalog, or evidence changed | Skip the affected change. For revised approval-required decisions, request fresh approval under a new ID. |
| API or broker does not expose attribution for this operation, and all other checks passed | Report attribution as not exposed, not verified. Continue with the remaining properties on this issue and with other issues. |
| Isolated write error or readback mismatch | Stop writes to that issue, record the error and any uncertain effects, and continue with independent issues. |
| Shared failure: expected attribution is missing or unverifiable, wrong acting identity, invalid credentials, or evidence that writes corrupt unrelated fields | Stop all writes that depend on the failing capability across every issue. Report the affected scope and any uncertain effects. |

Never retry uncertain writes, roll back automatically, or fall back to personal credentials.

## 5. Publishing Roadmap `#194`

1. If an approved lifecycle change materially altered the queue or open-issue coverage, recompute and obtain fresh roadmap approval before publishing.
2. Immediately before publishing `#194`, refresh `#194`, the queue evidence, and release/promotion evidence again; account for any beta upload or production promotion completed since approval. Preserve unrelated edits, the **Untriaged** heading (even when empty), and older release evidence relevant to unresolved issues; apply the [Recently shipped retention policy](roadmap.md#4-recently-shipped-retention). Seek fresh approval if the approved queue recommendation materially changed.
3. Publish only if approved and still current, then read `#194` back to verify the decision queue, unique issue coverage, `Untriaged` heading, retained release entries, and preserved older release evidence and unrelated sections (including **Resolved reports** and **Maintenance**) against the pre-write snapshot.

## 6. Final Delivery Report

Separately report:

- Applied changes by issue and property, including IDs for approved decisions
- Skipped, pending, blocked, failed, and possibly applied changes with reasons
- Any attribution verification limits
- Roadmap `#194` changes (if approved and published)
