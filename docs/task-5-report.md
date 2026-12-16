# Task 5 implementation status

This report distinguishes implemented foundations from features that are still
blocked. The PvE campaign is **not playable yet**: there is no approved
production campaign JSON, Telegram PvE navigation is not implemented, and the
character gallery is deliberately disabled until Commons results are verified.

## Current module map

```mermaid
flowchart LR
    Telegram[Telegram adapter] --> Dialogue[DialogueMachine]
    Telegram --> Pve[PveService]
    Dialogue --> SessionStore[PostgresDialogueSessionStore]
    Pve --> Access[StageAccessPolicy]
    Pve --> Engine[BattleEngine]
    Pve --> CampaignRepo[PostgresPveCampaignRepository]
    Pve --> PlayerService[PlayerService]
    Config[PveContentLoader] --> Pve
    Wiki[CommonsGalleryService] -. disabled pending verified data .-> Telegram
    CampaignRepo --> PostgreSQL[(PostgreSQL)]
    SessionStore --> PostgreSQL
```

## Dialogue FSM

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> AWAITING_REGISTRATION_NAME: Start
    AWAITING_REGISTRATION_NAME --> REGISTERED: Text(name)
    REGISTERED --> AWAITING_RENAME: Callback(rename)
    AWAITING_RENAME --> REGISTERED: Text(name)
    AWAITING_REGISTRATION_NAME --> IDLE: Cancel / Back / timeout
    AWAITING_RENAME --> REGISTERED: Cancel / Back
    REGISTERED --> REGISTERED: Help
```

Transitions are keyed by `(state,event type)` and session context/revision are
stored in PostgreSQL. Callback revision checks reject stale interactions.

## PvE flow

```mermaid
sequenceDiagram
    participant User
    participant Service as PveService
    participant Gate as StageAccessPolicy
    participant Repo as CampaignRepository
    participant Engine as BattleEngine
    User->>Service: play(campaign, stage, squad)
    Service->>Repo: load progress and per-card HP
    Service->>Gate: check predecessor, defeat lock, cooldown
    Gate-->>Service: allowed / denial
    Service->>Service: validate exact owned squad; snapshot upgraded stats
    Service->>Engine: synchronous battle with injected RNG
    alt victory
        Service->>Repo: transactionally claim reward and update stage
    else defeat
        Service->>Repo: restore selected card HP and lock defeated stage
    end
```

The service checks stage access immediately before a synchronous battle. The
repository reward method does not independently enforce predecessor/cooldown
eligibility, so direct calls that bypass `PveService` remain unsupported and
can evade that policy. An atomic database access gate is not implemented.

## ER model

```mermaid
erDiagram
    PLAYERS ||--o{ PLAYER_CARDS : owns
    PLAYERS ||--o{ PVE_CAMPAIGN_PROGRESS : progresses
    PVE_CAMPAIGN_PROGRESS ||--o{ PVE_CAMPAIGN_FORMATION : selects
    PVE_CAMPAIGN_PROGRESS ||--o{ PVE_CAMPAIGN_CARD_HP : stores
    PVE_CAMPAIGN_PROGRESS ||--o{ PVE_STAGE_PROGRESS : tracks
    PVE_CAMPAIGN_PROGRESS ||--o{ PVE_REWARD_CLAIMS : deduplicates
    PLAYERS ||--o| DIALOGUE_SESSIONS : interacts
    PLAYER_CARDS ||--o{ PVE_CAMPAIGN_FORMATION : selected_card
    PLAYER_CARDS ||--o{ PVE_CAMPAIGN_CARD_HP : campaign_hp
```

Campaign and enemy definitions are intended to come from JSON; no production
campaign records are stored in these tables.

## Java API boundary

```mermaid
classDiagram
    class PveService {
      +play(playerId, campaignId, stageId, selectedCardIds, now) BattleResult
    }
    class StageAccessPolicy {
      +check(orderedStages, progress, stageId, now) Denial
    }
    class BattleEngine {
      +battle(squad, enemy, random) BattleResult
    }
    class PveCampaignRepository {
      <<interface>>
      +load(playerId, campaignId) CampaignState
      +saveFormation(...)
      +recordVictory(...)
      +recordDefeat(...)
    }
    PveService --> StageAccessPolicy
    PveService --> BattleEngine
    PveService --> PveCampaignRepository
```

## Git and CI flow

```mermaid
flowchart LR
    Main[main] --> Task[task/5-pve]
    Engine[feat/pve-engine] -->|PR 17| Task
    Content[feat/pve-content] -->|PR 18| Task
    FSM[feat/dialogue-fsm] -->|PR 19| Task
    DB[feat/pve-persistence] -->|PR 20| Task
    Wiki[feat/character-wiki] -->|PR 16| Task
    Navigation[feat/pve-navigation] -->|PR 21| Task
    Task -->|after full acceptance and user approval| Main
```

`mvn -B clean verify` runs in GitHub Actions. PostgreSQL integration checks
must be started explicitly with `PVE_POSTGRES_IT=true`; regular CI has no
required network dependency for Commons because wiki tests use mocked HTTP.

## Checks and unresolved scope

- Commands: `JAVA_HOME=/usr/lib/jvm/java-25-openjdk PATH=/usr/lib/jvm/java-25-openjdk/bin:$PATH mvn -B clean verify`; `PVE_POSTGRES_IT=true mvn -B -Djacoco.skip=true -Dtest=PostgresPveCampaignRepositoryIT test`.
- Final Java 25 verification: 128 tests, 0 failures/errors/skips. JaCoCo 0.8.14 reported 54% instruction coverage and 44% branch coverage across 87 classes.
- PostgreSQL 17.11: clean V1–V5 migration and upgrade from an existing V3 schema were exercised in isolated schemas; reward idempotency is covered.
- The default local Java is 27; JaCoCo 0.8.14 cannot instrument its class-file major version 71. The final clean verification used the installed Java 25 runtime used by CI, so the coverage figures above are the valid local report.
- PRs: [#16 wiki client](https://github.com/hinag6shi/MultiverseCards/pull/16), [#17 battle engine](https://github.com/hinag6shi/MultiverseCards/pull/17), [#18 content loader](https://github.com/hinag6shi/MultiverseCards/pull/18), [#19 dialogue FSM](https://github.com/hinag6shi/MultiverseCards/pull/19), [#20 persistence](https://github.com/hinag6shi/MultiverseCards/pull/20), [#21 navigation/orchestration](https://github.com/hinag6shi/MultiverseCards/pull/21).
- The balance file at [task-5-balance-proposal.md](task-5-balance-proposal.md) is a proposal only and is not loaded by the application.
- Character gallery remains disabled until three relevant, licensed images per character can be verified; search results and metadata must not be treated as topical approval.
- Manual Telegram acceptance has not been run. No deployment was performed.
