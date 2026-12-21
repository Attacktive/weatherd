# Applying Approved Triage Changes

Use this reference **only** in **Approved execution** mode, after the maintainer explicitly approves specific roadmap, metadata (`M##`), or lifecycle (`L##`) proposals. Also load [roadmap.md](roadmap.md) for roadmap execution and [issue-metadata.md](issue-metadata.md) for metadata or lifecycle execution (both when applicable) so evidence refresh and recomputation follow the domain rules even in a fresh or compacted context.

## 1. Pre-Flight Refresh

Before writing anything:

1. Refresh roadmap `#194`, the issue/PR/release evidence behind any approved queue, and the current values and catalog definitions for every approved `M##` / `L##` proposal.
2. Confirm every approved proposal's material evidence, before-values, and allowed definitions still hold (or, if a target's entire intended effect is already satisfied, that all other material evidence and applicable catalog definitions remain consistent — see §5). If any changed, show the revised proposals with new IDs (retaining existing IDs and approvals for unchanged proposals and never re-executing previously applied proposals) and obtain fresh approval for the revised proposals before writing. Never overwrite intervening maintainer edits.

## 2. Broker Smoke-Test Gate (Native Type, Priority, and Status)

Before applying any native Type, Priority, or Status write (including lifecycle changes):

1. Call `get_deployment_info` to get the currently deployed broker revision.
2. Consult the [canonical smoke-test results ledger](https://github.com/Attacktive/agent-broker/blob/verification/issue-metadata/docs/issue-metadata-smoke-test-results.md) against the [disposable-issue smoke-test procedure](https://github.com/Attacktive/agent-broker/blob/main/docs/issue-metadata-smoke-test.md) for that exact deployed revision and relevant mutation family.
3. Verify recorded passing coverage for:
   - Tested operations
   - Independent readback
   - Unrelated-metadata preservation
   - Bot attribution (`attacktive-gremlin[bot]`)
   (The existence of the checklist or successful discovery does not demonstrate write capability.)
4. For **Status**, require separate passing coverage through `update_issue(status=...)` for the exact intended transition:
   - `open → open`
   - Closure as `Done`
   - Closure as `Not planned`
   - Closure as `Duplicate`
   - `closed → open` reopening
   Require evidence of the destination Status and state, closure reason or duplicate relationship when applicable, unchanged unrelated metadata, and matching bot attribution. A raw `state`/`state_reason` update, a no-op, or coverage of a different Status transition is not a substitute.
5. Distinguish a single-field partial pass from a full pass: never claim cross-field preservation, and keep writes blocked where required preservation or attribution checks remain unverified.
6. If the revision or evidence is missing, stale, or incomplete for the intended operation, keep that proposal read-only and report the blocker.
7. Run a missing smoke test only in a separately authorized test repository; never create test issues or perform experimental writes against backlog issues under triage approval.

## 3. Sequential Execution Through Gremlin

Process approved changes **one at a time**, verifying each before starting the next. Never combine independent changes into an opaque bulk mutation.

Before each write:

- Inspect the current Gremlin schema.
- For native Type, Priority, or Status writes, recheck `get_deployment_info` and halt if the deployment identity changed or became unavailable.
- Re-read the target issue (`get_issue`), its relevant `list_issue_field_values` pages, and any affected catalog definitions; confirm the approved evidence, catalog definitions, and before-values still match the approved proposal (except when already satisfied with no evidence or catalog drift — see §5).

### Mutation Rules and Safety Invariants

- **Additive labels:** Use `add_labels`.
- **Label removals or replacements (only when expressly approved):** Prefer a narrow removal operation if the current schema supports it. Otherwise, use `update_issue(labels=...)` with a freshly read full label set preserving unrelated labels — **only after** disclosing the residual read/write race and obtaining explicit maintainer acceptance of that risk (never claim a fresh read is an atomic concurrency guard).
- **Native Type and Priority:** Use `update_issue(issue_type=...)` and `update_issue(issue_field_values=[{field_id, value}])`, omitting all unapproved parameters. Pass only nonempty assignments; never clear a field or replace an entire field collection for routine triage.
- **Native Status (isolated call invariant):** Always set Status in a **separate** `update_issue(status=...)` call; never combine it with Type, Priority, labels, `state`, `state_reason`, or other edits. Never use raw `state`/`state_reason` edits as a fallback.
- **Ordinary open-status changes:** Re-read `state`, `state_reason`, and `status` immediately before the call; the change must target an open issue and leave it open.
- **Separately approved Duplicate closure:** Resolve the exact canonical issue with `get_issue`, verify its identity and relationship, and pass `duplicate_issue_id` per the current schema.
- **No-op avoidance:** Do not issue writes that leave the target unchanged.

## 4. Post-Write Verification and Attribution

After every write:

1. Read back the issue (`get_issue`) and all relevant `list_issue_field_values` pages to confirm the requested change and preservation of unrelated metadata against the pre-write snapshot.
2. For Type and field writes, require `metadata_verified` when exposed; inspect `metadata_attribution` (including any family results) and verify the acting bot is `attacktive-gremlin[bot]` wherever exposed.
3. For Status writes, independently read back `status.name` and `state`, verify the expected `state_reason` for terminal Statuses and the duplicate target where exposed, and verify the acting bot from a matching transition event wherever exposed (the issue's original author is not proof of who changed its Status).
4. Distinguish verified values from unavailable attribution; never claim attribution was verified when it was not. If attribution is unavailable, report it explicitly and halt further metadata writes until the maintainer decides how to proceed (see §5).

## 5. Stop-Condition Matrix

| Condition | Required Action |
| --- | --- |
| **Already satisfied** (entire intended effect is already present and all other material evidence and applicable catalog definitions remain consistent) | Skip without writing, record as skipped, and continue the batch. If material evidence or catalog definitions drifted, treat as **Pre-write drift or conflict** and halt the entire batch. |
| **Smoke-test gate missing, stale, or incomplete for a native operation** (pre-execution, §2) | Keep the affected native Type, Priority, or Status proposal(s) read-only and report the blocker. Ungated approved operations (such as `add_labels` or `#194`) may still proceed. |
| **Pre-write drift or conflict** (live before-value — including an already-satisfied value accompanied by conflicting evidence — catalog definition, mid-batch deployment identity, or material evidence no longer matches the approved proposal) | **Halt the entire batch immediately** before mutating that target. Report completed changes, the conflicting proposal, and remaining unapplied proposals; assign new IDs to revised proposals (retaining existing IDs and approvals for unchanged ones, never re-executing applied ones) and request fresh approval for the revised proposals. |
| **Write failure, readback mismatch, or unavailable/unverified attribution** | **Halt the entire batch immediately.** Report the exact target/error (or attribution limitation) plus completed, possibly applied, and remaining changes. Never retry automatically, roll back automatically, or fall back to personal credentials. Wait for the maintainer's decision before any further metadata writes. |

## 6. Publishing Roadmap `#194`

1. If an approved lifecycle change materially altered the queue or open-issue coverage, recompute and obtain fresh roadmap approval before publishing.
2. Immediately before publishing `#194`, refresh `#194`, the queue evidence, and release/promotion evidence again; account for any beta upload or production promotion completed since approval. Preserve unrelated edits, the **Untriaged** heading (even when empty), and older release evidence relevant to unresolved issues; apply the [Recently shipped retention policy](roadmap.md#4-recently-shipped-retention). Seek fresh approval if the approved queue recommendation materially changed.
3. Publish only if approved and still current, then read `#194` back to verify the decision queue, unique issue coverage, `Untriaged` heading, retained release entries, and preserved older release evidence and unrelated sections (including **Resolved reports** and **Maintenance**) against the pre-write snapshot.

## 7. Final Delivery Report

Separately report:

- Applied metadata and lifecycle changes (by proposal ID)
- Skipped, unapproved, and blocked proposals
- Any attribution verification limits
- Roadmap `#194` changes (if approved and published)
