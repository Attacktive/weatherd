---
name: triaging-open-issues
description: Use when a maintainer asks to organize, prioritize, or triage Weatherd’s open GitHub issues, or to reconcile its issue backlog with roadmap #194.
---

# Triaging Weatherd issues

Separate **highest user risk** from **best action available now**. A live-weather regression waiting for a version and refresh method may outrank scenery in impact while a scenery PR is the next thing to review.

1. Read all open issues in `Attacktive/weatherd` (paginate), [roadmap #194](https://github.com/Attacktive/weatherd/issues/194), and open PRs. For generic titles like “Request,” read the body and reporter replies. Check linked PRs and releases, including closed PRs no longer on the open list. If evidence is unavailable, say what is unknown.
2. Compare each roadmap claim with its source. Closed without merge is not shipped or rejected. Merged, released to beta, promoted to production, and validated by the reporter are different states. Design agreement is not runtime validation; check each part of a multi-part request separately.
3. Lead the chat report with the next action and what would preempt it. Group every open issue other than #194 once by next action: investigate, finish in flight, validate, clarify, or park. Link related reports without declaring them duplicates. For each group give the reason for its position; for blocked issues name the specific evidence or decision that would unblock them. Call out stale roadmap entries.
4. End the chat report by asking: **“Would you like me to update roadmap #194 with this queue?”** Stop there. Running triage does not change GitHub. If the maintainer agrees, re-read #194, preserve unrelated edits and links, apply only the proposed roadmap changes through Gremlin, and read the issue back. If intervening changes invalidate the proposed queue, show the revised proposal before publishing. Approval covers #194 only—not comments, labels, closures, or PR actions.
