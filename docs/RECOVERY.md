# Outbox recovery (0.1.5)

Pending tasks appear above the collapsible Settings section. Every accepted task remains local until explicitly removed. The card shows its original due date, attempt count and useful sanitized error.

## Unconfirmed send
A request can reach RTM even if its reply is interrupted. The app cannot infer that the task is absent, and never automatically repeats an ambiguous create. If the create reply was lost, the task may be undated and have RTM's default priority because later field updates need its returned identifiers.

1. Tap **Check RTM**. The app checks the original account and searches all lists, both completion states and archived lists for exact-title candidates. It never treats title/time as proof of identity.
2. If the corresponding task appears, select it and confirm **Use existing task**. The app revalidates its opaque IDs/account/title and resumes verification of priority 1 and the original due date. The selected task's current list is retained.
3. If no match returns, keep it locally, check again, or delete the local copy. A failed/malformed search never authorizes a new send.
4. **Send again…** is available only after a successful empty search. It requires a checked acknowledgment that the user inspected RTM and accepts the possible duplicate. The app checks again, then atomically queues one approved send, retains UUID/date/account and records a local recovery audit. This is user-authorized recreation, not an automatic retry or an exactly-once server guarantee.

## Delete locally
**Delete locally** appears on the outbox card and inside recovery dialogs. It confirms that RTM will not be changed. Deletion is transactional and does not wait behind a network request. A changed or actively claimed task cannot be removed from a stale dialog; the app explains that outcome. Related recovery audit events are removed with the local task.
**Copy text** is available even during sending.

## Automatic safeguards
- Network failures before request-body dispatch can retry normally. Only explicit, well-formed RTM rejection is conclusive; malformed/unknown create replies stay uncertain.
- Readback first narrows by title, then checks stored opaque IDs. Recent-change/full-list fallbacks remain for renamed/older records.
- A temporarily missing known remote task retries verification against its stored IDs, without another add. Five missing-ID checks require review. Other safe transient failures continue the normal retry policy.
- Widget updates reread authoritative rows and are serialized. Attention flags update only their own column, preventing stale background snapshots from restoring old state.
- Room v1-to-v2 migration preserves outbox/drafts and adds verification-miss counts and a recovery-event table; no destructive fallback is configured.

## Verification boundary
62 local tests pass, including recovery/account/race/duplicate policies and transport failures. Host SQLite migration/schema/default/foreign-key checks pass. Android migration/deletion/audit tests are implemented; actual device execution and live recovery search are pending until the phone is available. The original reported transport cause cannot be reconstructed from the old generic error.

Version 0.1.6 adds immediate foreground sending and visible status while keeping this recovery policy intact. See SCHEDULING.md. No additional Room migration is introduced.
