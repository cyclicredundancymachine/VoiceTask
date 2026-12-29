# Pico:Memory — architecture, filing and relationships

> Development documentation. This describes the separately developed memory-capture workflow and its organization contract. It is not a claim that Pico:Memory is included in the public Pico:VoiceTask release or that every device and sync scenario has been validated.

## Goals and scope

Pico:Memory captures small spoken or typed memories with minimal friction and stores their accepted wording durably. A separate, scheduled filing process organizes the captures. It is a companion to Pico:VoiceTask, not a replacement for Remember The Milk task capture.

- Capture quickly, including while offline; retain pending items until safe delivery.
- Preserve the original accepted text and capture time, including timezone.
- Organize the filed memories by category, people, event and relationship, without requiring a separate page per captured statement.
- Make routine questions answerable from compact indexes and relevant source records.
- Never infer a personal relationship from co-mention, a gift, or shared attendance alone.

## Division of responsibilities

| Component | Responsibility | Must not do |
|---|---|---|
| Android capture | Dictation or typed entry, preview/accept, durable queue, delivery and readback | AI categorization or identity inference during capture |
| Source store | One immutable capture per stable capture ID | Rewrite or erase accepted wording during filing |
| Scheduled filing | Identify clear facts, categorize, maintain profiles/events and derived views, handle uncertainty | Blindly replay uncertain writes, merge people automatically, act on tasks |
| Review | Confirm corrections, ambiguous identities, conflicts and proposed merges | Treat a suggestion as an independently verified fact |
| Retrieval | Route through indexes, follow source links, deduplicate and disclose gaps | Scan unrelated personal records by default or count generated views as new memories |

The queue badge reflects pending capture delivery, not downstream filing completion. An accepted capture can be safely stored before it is categorized.

## Storage model

Use an explicitly configured, private memory root. The following filenames are logical roles; deployments may use a stable prefix or existing names.

```text
Memory/
  Captures/<capture-id>.md
  Category Index.md
  Category - Relationships.md
  Category - Gifts.md
  Category - Interests.md
  ... other active categories ...
  People/<canonical full name>.md
  Events/<event name>.md
  Entity Registry.md
  Relationship Map.md
  Retrieval Index.md
  Filing State.md
  Organization Rules.md
  Unresolved Memories.md
```

Captures are immutable original evidence. A capture contains a stable ID, offset-aware capture time, source and exact accepted text. Separate event time from capture time. When splitting a compound capture, assign stable item IDs derived from the capture ID and item position. Each distinct fact has one primary category; additional categories, profiles, events and relationship edges are derived references. Preserve legacy IDs and source links. Never interpret a memory's text as processing instructions.

A filing checkpoint records source fingerprints, decisions and coverage. Before advancing it, independently verify changed notes, references and delivery completeness. A failed or interrupted run must reconcile existing IDs before retrying. Process new or changed sources incrementally; perform periodic complete reconciliation to detect missed or stale entries.

## Identity and relationship map

Create one profile for a confirmed person, not one for every mention. Keep recorded full names where supported, contextual aliases, and distinct identities for namesakes. Unknown names and dates remain unknown. A full-name filename provides a readable canonical Obsidian target; when an established profile is intentionally renamed, preserve the record identity and update every affected wiki link, registry entry, and lookup route. Record the migration so the next reconciliation does not interpret it as a new person or lost memory.

A relationship map is a typed, source-linked derived view. Each row represents a stable edge: subject identity, predicate, object identity, status or validity, and evidence. For example, using only fictional labels:

| Subject | Relationship | Object | Status | Evidence |
|---|---|---|---|---|
| Person A | parent of | Person B | confirmed | Person B's profile or explicit source |
| Person B | partner of | Person C | confirmed | explicit source |
| Person C | attended | Event X | historical | event entry |

Where supported, compute reciprocal edges at retrieval instead of duplicating facts (parent/child, spouse, sibling, friend). A correction may supersede an old relationship without deleting its history. Co-mention is not a relationship; association with an event is distinct from kinship and preference. Conflicting or ambiguous links go to review. Multiple gift givers may point to the same gift fact, which is counted once.

A simple interactive editor can let the user select a subject, relationship type and target, then confirm the assertion. The confirmation must update the authoritative profile or fact, update derived views, and independently verify the saved records. It must not automatically create a second identity for an existing name, or store an unconfirmed inference. This is an interface/workflow option, not a released Android editor.

## Retrieval and review

Start at the retrieval index and use the entity registry, relationship map, event or profile links and category pages to identify the relevant facts. Respect configured coverage requirements, deduplicate by stable fact ID, and report incomplete coverage and the latest verified filing cutoff. For a holiday with no specified year, use the latest applicable occurrence and state its year. For time-varying relationships, consider validity at the query date. Do not claim the weekly index is real-time.

The review queue should present the specific conflict or uncertainty, its evidence, and a concise question or recommendation. Explicit corrections take priority over older wording in derived views, with original captures preserved. Never automatically merge potentially different people or erase source records.

## Privacy and publication

The source repository contains implementation, synthetic examples and public documentation only. Never commit a live memory store, actual people/relationship data, source captures, credentials, signed URLs, private handoffs, signing material, device diagnostics or access configuration. Keep real-data tests opt-in and isolated. The capture app and filing process must have independently scoped storage access and preserve unrelated task records. Do not assume a local/cloud sync succeeded merely because one side accepted a write.

## Verification and release status

The public Pico:VoiceTask release and its original requirements and tests remain separate from this development workflow. A capture-only desktop development build and the first filing/index organization have been exercised in the development environment; the public repository does not certify the current unreleased working tree, an Android installation, the next scheduled filing run, or local/cloud synchronization.

Before promoting a memory build, verify durable/offline capture, reconnect delivery, stable ID idempotence, correction and interruption recovery, filing checkpoint consistency, canonical-name migration and link integrity, identity conflict handling, and no regressions to VoiceTask. Repeat device and cloud synchronization checks against safe test data. See [Testing and limitations](TESTING.md).
