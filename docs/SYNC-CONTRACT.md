# Farmeez sync contract (the original proposal)

> A first version of sync is now in the code and in testing. This page is the
> proposal it started from; where they differ, the code is right
> (`server/api/app/routers/sync.py`, `android/sync-core`).


Status: design proposal, written before implementation. Today Farmeez Go
(Android) is standalone/offline and Farmeez Hub (server/PWA) is standalone;
they share domain concepts but no wire protocol. This document is the
contract the planned sync will implement against, so both sides can evolve
toward it independently.

## Goals

- A phone with no signal keeps working; changes upload later, in order,
  exactly once (idempotent).
- Hub is the shared truth for teams (owner/manager/worker); the phone is
  the field truth while offline.
- Photos are first-class but sync last (large, deferrable).
- No account or internet required: sync happens on the farm LAN.

## Identity & clocks

- Every record has a UUID public id on both sides (Go already uses UUIDs;
  Hub adoption of UUID public ids is part of this work — internal integer
  ids stay server-private).
- Every syncable table gets `updated_at` (UTC ISO-8601) and `deleted_at`
  (nullable, soft delete) — Go schema v5, Hub migration.
- Devices carry a stable `device_id`; every mutation carries a client
  generated `mutation_id` (UUID) for idempotent retry.

## Proposed API (Hub)

```
POST /api/auth/login                 (exists; PIN for workers, password others)
GET  /api/sync/changes?since=<cursor>   → {cursor, upserts:{assets:[],activities:[],tasks:[],workers:[],areas:[],schedules:[]}, deletes:[]}
POST /api/sync/push                     → batch apply, per-record ack {mutation_id, status}
POST /api/photos (exists)               → photo upload by checksum; linked after
GET  /api/sync/status                   → counts per table (diagnostics)
```

- Push is append-friendly: activity log entries are
  immutable — conflicts are impossible, only duplicates (dedupe by
  `mutation_id`/UUID).
- Master data (assets, workers, areas): last-write-wins by `updated_at`,
  with the losing version kept in server audit history.
- Tasks: completion is idempotent on both sides (completing twice = one
  completion, first timestamp wins).
- Deletes are soft (`deleted_at`) and propagate; hard delete stays an
  owner-only Hub action.

## Outbox (Go)

1. Every local mutation writes the record **and** an outbox row in one
   Room transaction.
2. A WorkManager job (network-connected constraint) drains the outbox in
   order, chunked (≤100 records), then pulls changes since cursor.
3. Photo upload runs after its parent record is acked, resumable by
   checksum; failures retry with backoff and never block text sync.

## AuthN/Z for sync

- Phone signs in once (PIN/password per role) and caches a refresh token in
  Android Keystore; offline work needs no token refresh.
- Workers see only their tasks/photos feed; pay/personal-data fields are
  owner/manager-only on both sides (server enforces; Go hides UI).

## Explicitly out of scope

- Internet relay hosting (a later, separate product decision).
- Real-time collab editing; background bidirectional streaming.
