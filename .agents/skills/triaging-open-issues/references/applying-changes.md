# Applying Triage Changes

Use [issue metadata](issue-metadata.md) for metadata and lifecycle changes and [roadmap](roadmap.md) for queue publication. Build the write list from the current request: routine metadata for a new triage run, only explicitly approved changes for an approval follow-up, nothing for audits, dry runs, or proposal-only requests.

## 1. Pre-Flight Refresh

Refresh the evidence and live values relevant to the requested changes only. For approved changes, confirm the exact target, before-values, definitions, and material evidence still match. Never overwrite intervening maintainer edits. See §5 for conflicts.

## 2. Broker Smoke-Test Gate (Closure and Reopening Only)

Routine Type, Priority, additive labels, and open-to-open Status updates go straight to §3 without deployment or smoke-test checks.

Before an individually approved lifecycle change:

1. Call `get_deployment_info` to get the currently deployed broker revision.
2. Consult the [canonical smoke-test results ledger](https://github.com/Attacktive/agent-broker/blob/verification/issue-metadata/docs/issue-metadata-smoke-test-results.md) against the [disposable-issue smoke-test procedure](https://github.com/Attacktive/agent-broker/blob/main/docs/issue-metadata-smoke-test.md) for that exact deployed revision and relevant mutation family.
3. Verify recorded passing coverage for:
   - Tested operations
   - Independent readback
   - Unrelated-metadata preservation
   - Bot attribution (`attacktive-gremlin[bot]`)
   (The existence of the checklist or successful discovery does not demonstrate write capability.)
4. For **Status**, require separate passing coverage through `update_issue(status=...)` for the exact intended transition:
   - Closure as `Done`
   - Closure as `Not planned`
   - Closure as `Duplicate`
   - `closed → open` reopening
   Require evidence of the destination Status and state, closure reason or duplicate relationship when applicable, unchanged unrelated metadata, and matching bot attribution. A raw `state`/`state_reason` update, a no-op, or coverage of a different Status transition is not a substitute.
5. Distinguish a single-field partial pass from a full pass: never claim cross-field preservation, and keep writes blocked where required preservation or attribution checks remain unverified.
6. If the revision or evidence is missing, stale, or incomplete for the intended operation, keep that proposal read-only and report the blocker.
7. Run a missing smoke test only in a separately authorized test repository; never create test issues or perform experimental writes against backlog issues under triage approval.

## 3. Sequential Execution Through Gremlin

Process the write list **one change at a time**, verifying each before starting the next. Never expand the list during an approval follow-up.

Before each write:

- Inspect the current Gremlin schema.
- For closure or reopening only, recheck `get_deployment_info` and block the transition if the deployment changed or became unavailable.
- Re-read the target issue (`get_issue`), relevant `list_issue_field_values` pages, and affected catalog definitions. Compare with the evidence and before-values used to classify or approve the change (§5).

### Mutation Rules and Safety Invariants

- **Additive labels:** Use `add_labels`.
- **Label removals or replacements (only when expressly approved):** Prefer a narrow removal operation if the current schema supports it. Otherwise, use `update_issue(labels=...)` with a freshly read full label set preserving unrelated labels — **only after** disclosing the residual read/write race and obtaining explicit maintainer acceptance of that risk (never claim a fresh read is an atomic concurrency guard).
- **Native Type and Priority:** Use `update_issue(issue_type=...)` and `update_issue(issue_field_values=[{field_id, value}])`, omitting unrelated parameters. Pass only nonempty assignments; never clear a field or replace an entire field collection for routine triage.
- **Native Status (isolated call invariant):** Always set Status in a **separate** `update_issue(status=...)` call; never combine it with Type, Priority, labels, `state`, `state_reason`, or other edits. Never use raw `state`/`state_reason` edits as a fallback.
- **Ordinary open-status changes:** Re-read `state`, `state_reason`, and `status` immediately before the call; the change must target an open issue and leave it open.
- **Separately approved Duplicate closure:** Resolve the exact canonical issue with `get_issue`, verify its identity and relationship, and pass `duplicate_issue_id` per the current schema.
- **No-op avoidance:** Do not issue writes that leave the target unchanged.

## 4. Post-Write Verification and Attribution

After every write:

1. Read back the issue (`get_issue`) and all relevant `list_issue_field_values` pages to confirm the requested change and preservation of unrelated metadata against the pre-write snapshot.
2. For Type and field writes, require `metadata_verified` when exposed; inspect `metadata_attribution` (including any family results) and verify the acting bot is `attacktive-gremlin[bot]` wherever exposed.
3. For Status writes, independently read back `status.name` and `state`, verify the expected `state_reason` for terminal Statuses and the duplicate target where exposed, and verify the acting bot from a matching transition event wherever exposed (the issue's original author is not proof of who changed its Status).
4. Report missing attribution separately from value verification. A matching value alone does not establish who changed it.

## 5. Handling Exceptions

| Condition | Action |
| --- | --- |
| Intended effect already present | Skip without writing. |
| Before-value, catalog, or evidence changed | Skip the affected change. For revised approval-required decisions, request fresh approval under a new ID. |
| Missing lifecycle smoke-test evidence | Block only the affected transition. |
| Isolated write error, readback mismatch, or unavailable attribution | Stop writes to that issue, record the error and any uncertain effects, and continue with independent issues. |
| Shared failure, such as invalid credentials, wrong acting identity, or evidence that writes corrupt unrelated fields | Stop all writes that depend on the failing capability and report the scope. |

Never retry uncertain writes, roll back automatically, or fall back to personal credentials.

## 6. Publishing Roadmap `#194`

1. If an approved lifecycle change materially altered the queue or open-issue coverage, recompute and obtain fresh roadmap approval before publishing.
2. Immediately before publishing `#194`, refresh `#194`, the queue evidence, and release/promotion evidence again; account for any beta upload or production promotion completed since approval. Preserve unrelated edits, the **Untriaged** heading (even when empty), and older release evidence relevant to unresolved issues; apply the [Recently shipped retention policy](roadmap.md#4-recently-shipped-retention). Seek fresh approval if the approved queue recommendation materially changed.
3. Publish only if approved and still current, then read `#194` back to verify the decision queue, unique issue coverage, `Untriaged` heading, retained release entries, and preserved older release evidence and unrelated sections (including **Resolved reports** and **Maintenance**) against the pre-write snapshot.

## 7. Final Delivery Report

Separately report:

- Applied changes by issue and property, including IDs for approved decisions
- Skipped, pending, blocked, failed, and possibly applied changes with reasons
- Any attribution verification limits
- Roadmap `#194` changes (if approved and published)
