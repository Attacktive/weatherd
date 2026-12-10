# Native Issue Metadata Audit

Use this reference for **Metadata audit**, **Full triage**, and **Approved execution** (when applying metadata or lifecycle changes).

## Scope

Audit **open backlog issues only**, except when the maintainer specifically requests a reopening assessment for a closed issue (which remains subject to separate lifecycle approval). Exclude roadmap `#194`, pull requests, and routine closed-issue sweeps from metadata proposals.

## 1. Evidence Gathering and Live Discovery via Gremlin

1. Paginate all open backlog issues in `Attacktive/weatherd` (plus any closed issue specifically requested for reopening). Read each issue's full body and reporter replies (especially for generic titles such as "Request"), check linked open, closed, and merged PRs and releases, and state explicitly when evidence is unknown. In metadata-only mode, gather this issue/PR/release evidence without reconstructing roadmap `#194` or the decision queue.
2. Inspect the current Gremlin tool schemas (`update_issue`, `get_issue`, `list_issue_types`, `list_labels`, `list_issue_fields`, `list_issue_field_values`).
3. Discover enabled types (`list_issue_types`), repository labels (`list_labels`), and native field definitions (`list_issue_fields`), paginating all results.
4. Locate the single unambiguous single-select field named `Priority` and its exact allowed option names. Use the field definition's numeric `id` as `field_id` and the option's exact `name` string as `value`.
5. Discover supported `Status` names from the current `update_issue` schema.
6. For each audited issue, read its current type, labels, native `status.name`, `state`, `state_reason`, and every page of `list_issue_field_values`.
7. Use `get_issue` to distinguish an explicit `null` Status (**unset**) from a missing or unreadable Status (**unknown**).

### Discovery Guardrails

- Never hard-code field IDs, option IDs, or allowed values.
- Never assume a missing read is an unset value, and never substitute GitHub Projects fields for native Priority or Status.
- If a capability, definition, or value is unavailable or ambiguous, report the blocked property rather than guessing.
- Distinguish configured versus live discovery; never use an uncorroborated configured field ID for an unassigned field.

## 2. Classification Rules

Propose metadata independently of the decision queue, grounded in issue bodies, reporter replies, shipped work, and the discovered catalog.

- **Type:**
  - `Bug`: unexpected behavior or a regression.
  - `Feature`: requested new behavior.
  - `Task`: concrete investigation, validation, or maintenance action.
  - Classify the issue's actual scope, not merely its current next action. Preserve an existing type unless evidence justifies a correction.
- **Labels:**
  - Use existing active labels and their descriptions, favoring technical areas such as `graphics`, `UI/UX`, or `performance`.
  - Add only relevant missing labels; preserve existing labels by default.
  - Never mechanically duplicate the native type with `bug` or `enhancement`, infer `duplicate`/`wontfix`/`invalid` from deferral, or create new labels.
  - Propose removal or replacement only with specific justification and explicit approval of the exact delta.
- **Priority** (using the discovered options):
  - `Urgent`: active severe regression, crash, or broken core functionality requiring immediate attention.
  - `High`: significant user risk or maintainer-approved important work.
  - `Medium`: ordinary improvement.
  - `Low`: optional polish or speculative work.
  - A blocked serious bug can remain `High` even when a `Medium` feature is `Now`.
  - Never promote a request merely because the reporter asked for priority, a prototype exists, or it is next in the queue. Never downgrade shipped-but-unvalidated or blocked work merely because it is not actionable today. Preserve existing priorities unless a material reason warrants change.
- **Status** (reflects actual workflow progress, not risk, queue position, or mere presence of a PR):
  - `Backlog`: deferred, blocked before work starts, or not yet selected for execution.
  - `Todo`: accepted and ready to start, with no active work.
  - `In progress`: concrete investigation or implementation underway.
  - `In review`: concrete change or deliverable awaiting review or acceptance validation.
  - Never advance an issue solely because it is `Now` or `Next`, a reporter requested urgency, or someone opened a PR.
  - Preserve an existing Status unless current evidence justifies a transition; propose a value for an unset Status only when evidence supports it.
  - Never mark a shipped change `Done` while required validation is outstanding.
- **Lifecycle changes** (separate section and separate approval):
  - `Done`: completed with required validation satisfied.
  - `Not planned`: explicitly declined.
  - `Duplicate`: confirmed same underlying issue with a specific canonical target.
  - Propose closure only with evidence supporting closure; never infer closure from deferral, related symptoms, or a merged PR alone.
  - Do not reopen closed issues during an open-backlog sweep; consider reopening only when specifically requested, showing the intended open Status and evidence.

### Proposal Hygiene

- Prefer filling genuinely unset properties; leave ambiguous classifications unresolved.
- Never clear Type, Priority, or Status as routine triage.
- Show only changed properties; write `None` if no changes qualify.

## 3. Output Templates

Assign every proposal a stable ID (`M01`, `M02`, ... for ordinary metadata; `L01`, `L02`, ... for lifecycle changes) scoped to the report and approval workflow, bound to its exact target, property, before-value, and after-value.

- Never reassign an existing ID to a different delta when regenerating or refreshing a report.
- Give revised proposals **new** IDs and require fresh approval; retain existing IDs and approvals for unchanged proposals; never re-execute previously applied proposals.

### Ordinary Metadata Proposals

```markdown
| ID | Issue | Author | Property | Current | Proposed | Reason |
| --- | --- | --- | --- | --- | --- | --- |
| M01 | [#NNN](url) | @user | Priority | unset | High | <short evidence-based reason> |
| M02 | [#NNN](url) | @user | Labels | `graphics` | +`performance` | <short evidence-based reason> |
```

Distinguish `unset` from `unknown` in the `Current` column. For labels, show exact `+add` / `-remove` deltas.

### Lifecycle Proposals (Separate Approval Required)

```markdown
| ID | Issue | Author | Current Status / State | Proposed Status / State | Duplicate Target | Reason |
| --- | --- | --- | --- | --- | --- | --- |
| L01 | [#NNN](url) | @user | In review / open | Done / closed (completed) | — | <evidence supporting closure> |
```

Write `None` under either heading if no proposals qualify.
