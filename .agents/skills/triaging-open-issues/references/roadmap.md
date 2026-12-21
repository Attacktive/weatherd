# Roadmap Triage and Queue Rules

Use this reference for **Roadmap triage**, **Full triage**, and **Approved execution** (when updating `#194`).

## 1. Gather and Verify Evidence

- Read all open issues in `Attacktive/weatherd` (paginate every list), [roadmap #194](https://github.com/Attacktive/weatherd/issues/194), and open pull requests.
- For generic titles such as "Request", read the full issue body and reporter replies.
- Check linked PRs and releases, including closed PRs no longer on the open list.
- If evidence is unavailable, state explicitly what is unknown.
- Compare every roadmap claim against its primary source:
  - Closed without merge is neither shipped nor rejected.
  - Distinguish **merged**, **released to beta**, **promoted to production**, and **validated by the reporter**.
  - Design agreement is not runtime validation; check each part of a multi-part request separately.
  - Call out stale roadmap entries.

## 2. Build the Decision Queue

Lead the chat report with this four-slot queue. On approval, place the same queue at the very top of `#194`, before the detailed categories, replacing any old summary rather than leaving competing recommendations.

```markdown
- **Now:** [#NNN](url) — <concrete first action>. Expected outcome / stopping condition: <outcome>. Why now: <reason>.
- **Next:** [#NNN](url) — <first action> (prerequisite: <none or condition>; kind: prototype / clarification / investigation / implementation).
- **Later:** [#NNN](url) — <relative order rationale, without implying a commitment or deadline>.
- **Interrupt priorities:** [#NNN](url) — <concrete new evidence or condition that would preempt Now or Next>.
```

### Queue Rules

- **Now:** Name exactly one recommended issue or PR (with a direct link), its concrete first action, its expected outcome or stopping condition, and why it is the best actionable work now. If nothing is actionable, write `None` and state the evidence needed instead of inventing work.
- **Next:** Name the next actionable issue, PR, or small related batch in order, with its first action and any prerequisite. Distinguish a prototype, clarification, investigation, and implementation; never present blocked work as ready to implement.
- **Later:** Name subsequent issues, PRs, or deferred priorities in relative order where justified. Never imply a commitment or invent a deadline.
- **Interrupt priorities:** List higher-risk issues separately with the concrete new evidence or condition that would preempt Now or Next. Never rank a blocked high-risk issue as active work solely because of its severity.
- Keep all four labels and write `None` for any slot with no qualifying item. Never repeat the same work across Now, Next, or Later to fill empty slots.
- Recompute the queue from current evidence on every run; never hard-code issue numbers or infer priority from category order.
- Treat a reporter's priority request as evidence of preference, not authorization to reprioritize.

## 3. Categorize the Open Backlog

Below the queue, group every open issue other than `#194` **exactly once** by next action:

1. **Investigate**
2. **Finish in flight**
3. **Validate**
4. **Clarify**
5. **Park**

### Categorization and Preservation Rules

- Issue references in the decision queue summarize these entries; they are not additional backlog entries.
- An open standalone PR with no corresponding open issue may occupy a queue slot without adding a synthetic or duplicate issue entry. Link PRs associated with an open issue to that issue's existing entry.
- Link related reports without declaring them duplicates.
- Give the reason for each group's position. For blocked issues, name the specific evidence or decision that would unblock them.
- When publishing `#194`, retain the **Untriaged** intake heading even when empty (required by the existing watcher), and preserve unrelated content. Apply the release-retention policy below.

## 4. Recently shipped retention

- Keep the current production release and **all** newer betas with verified publication, even when multiple betas are newer than production. Here, *superseded* means a release at or below the current production version, not an earlier beta that is still newer than production; remove duplicate entries for versions already represented by production.
- Verify beta publication through the tag-triggered Release workflow's successful `Upload AAB to Google Play` step and the GitHub Release. Branch-only, build-only, or manually dispatched builds with skipped publication steps do not qualify. A successful upload or completed Play edit is **not** proof that Google Play has finished reviewing or rolling out the build; report those separately.
- Limit each retained release entry to two sentences. Remove obsolete historical workflow failures and superseded release summaries that no longer affect current work.
- Before pruning a release, copy any release, PR, workflow, validation, or promotion links still needed by unresolved issues into the relevant backlog entries, preserving their meaning and status. Preserve all unrelated roadmap sections, including **Resolved reports** and **Maintenance**, and link to [GitHub Releases](https://github.com/Attacktive/weatherd/releases) for full history.
- Recheck production promotion and beta publication evidence immediately before every approved roadmap publication, including changes since triage approval. If evidence is incomplete, retain uncertain entries and disclose the limitation rather than guessing.
