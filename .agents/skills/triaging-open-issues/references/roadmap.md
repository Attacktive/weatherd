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

## 4. Recently Shipped Retention

- Keep only the current production release and newer successfully published beta releases in **Recently shipped**. Verify distribution status from release and promotion evidence; do not infer publication from a merge or tag alone.
- Limit each release entry to two sentences. Remove superseded releases, duplicate entries, and historical workflow failures that no longer affect current work.
- Preserve older release links and evidence needed for unresolved issues in their relevant backlog entries, and preserve unrelated sections. Link to [GitHub Releases](https://github.com/Attacktive/weatherd/releases) for the full history.
- Apply this policy whenever publishing an approved roadmap update; if distribution evidence is incomplete, retain uncertain entries and report the limitation rather than guessing.
