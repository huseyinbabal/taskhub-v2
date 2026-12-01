# ADR 0002: Reference other features' entities by id

Status: proposed
Date: 2026-12-01

## Context

SPEC § Session 2 models `Project.owner → User` and `members ↔ User`. JPA associations would force the `User` entity (with its password hash) to be public and used outside the `user` package. CLAUDE.md says features talk to each other through services only.

## Decision

Entities reference another feature's entity by id. `Project` holds `ownerId` and a set of `memberIds` (table `project_members`). The database still enforces the relations with foreign keys.

## Consequences

- `User` and its repository stay package-private.
- A project response carries `ownerId`, not a nested user.
- Lists that need names from another feature (task lists, T11) use a JPQL DTO projection with an explicit join instead of `@EntityGraph`. SPEC allows both.
- Members are added and removed with single SQL statements (T9), so concurrent changes don't conflict and the member set isn't loaded.
