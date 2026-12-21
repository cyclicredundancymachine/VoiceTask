# Original due dates and timezone changes

Pico:VoiceTask freezes the phone's calendar date, capture time and capture timezone when a task is accepted. Moving to another timezone or retrying later does not change that original due date.

Version 0.1.7 expresses that calendar date as midnight in the RTM account's timezone, converts it to an explicit UTC timestamp and sends it with `has_due_time=0` and `parse=0`. The task title remains literal. A bare ISO date could be interpreted as UTC midnight and produce the previous date in a timezone west of UTC. The account timezone must be available; the app does not guess it.

Readback still checks the original date, absence of a due time, priority, title, list and stored task identifiers before declaring ordinary synchronization complete. A date mismatch now explicitly says the task already exists and needs review. It does not authorize sending another copy.

Task names help find candidates, but identical names do not establish identity. Existing opaque RTM list/series/task identifiers remain authoritative for a previously created task. Completion status and intentional edits in RTM must be preserved during reviewed reconciliation. An explicitly accepted later remote edit can be recorded in the recovery audit while retaining the original local capture date.

Regression coverage includes Chicago winter/summer, a New York daylight-saving transition, Bangkok, differing capture/account zones, and refusal to write when the account timezone cannot be verified.

References: [RTM date format](https://www.rememberthemilk.com/services/api/overview.rtm), [setDueDate](https://www.rememberthemilk.com/services/api/methods/rtm.tasks.setDueDate.rtm).
