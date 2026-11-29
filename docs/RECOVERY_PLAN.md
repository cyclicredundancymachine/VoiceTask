# Recovery reliability follow-up

## Report
An accepted task is retained as UNCERTAIN after an unconfirmed create. The old UI hides the transport cause, asks for opaque RTM identifiers and labels local-only deletion ambiguously. Screenshots establish the state, not the original network failure.

## Implementation and verification plan
1. Preserve sanitized method/transport failure details; mark creation as potentially dispatched at request-body start rather than header-start. Never replay an ambiguous create automatically.
2. Put pending tasks before collapsible configuration. Show human-readable state, original due date, attempts and error. Clearly label Copy text and Delete locally; deletion must be atomic, independent of slow network calls, give feedback and never call RTM delete.
3. Replace identifier entry with Check RTM: search across lists and completed tasks, present readable candidates, require user confirmation and revalidate exact remote IDs/account/title before linking. Never infer identity solely from title/time.
4. If a successful fresh lookup returns no exact-title candidates, offer an explicit checked-by-user Send again confirmation warning that duplicates remain possible. Preserve original UUID/date/account; authorize the retry atomically once and retain a local recovery audit. Failed searches never enable this action.
5. Add non-destructive Room 1-to-2 migration for recovery audit events; local deletion removes associated audit records.
6. Add mock tests for failed/ambiguous sends, search/account/match/race safety, confirmed resend and preserved dates. Add device DB/UI checks without deleting or resending the user's reported task.
7. Build/lint/test, install if the phone is available, update documentation and the already-authorized public GitHub/Drive deliverables. Announce phone control in CAPS before starting and when stopping.

## Scope
The widget, speech engine, frozen due-date policy and credentials remain intact. A candidate match is not proof of identity until the user confirms it. A zero-result search is not proof of absence; the user must explicitly accept the duplicate risk for recreation. No developer action will resend or delete the reported task.

## Current outcome
Implementation, 55 local tests, full build/lint/instrumentation compilation, signature verification and independent host migration checks are complete. Five Android tests are provided but unrun. Phone/live recovery validation is pending; no developer resend/deletion of the reported task has occurred.

Official references: https://www.rememberthemilk.com/services/api/methods/rtm.tasks.add.rtm ; https://www.rememberthemilk.com/services/api/methods/rtm.tasks.getList.rtm ; https://www.rememberthemilk.com/help/answer/basics-search-advanced
