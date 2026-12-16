# Task 5 implementation contract

This document assigns the shared interfaces and file ownership for parallel
implementation. `FirstPlanMultiverseCards.md` remains authoritative for game
rules. This document does not add balance values.

## Module boundaries

| Work | Owned paths |
| --- | --- |
| A: battle engine | `src/main/java/ru/himukai/multiversecards/domain/pve/**`; corresponding `src/test/java/.../domain/pve/**` |
| B: persistence | `src/main/java/ru/himukai/multiversecards/infra/db/pve/**`; migrations `V4__pve_campaigns.sql` and later B-only migrations; persistence tests under `infra/db/pve/**` |
| C: dialogue FSM | `src/main/java/ru/himukai/multiversecards/dialogue/**`; migration `V5__dialogue_sessions.sql`; FSM tests under `dialogue/**` |
| D: campaign content | `src/main/resources/pve/**`; `src/main/java/ru/himukai/multiversecards/infra/config/pve/**`; corresponding tests |
| E: character wiki | `src/main/java/ru/himukai/multiversecards/wiki/**`; corresponding tests under `src/test/java/.../wiki/**` |
| F: Telegram navigation | `src/main/java/ru/himukai/multiversecards/commands/pve/**`; callback adapter files assigned after A–E review; do not edit `TelegramBot.java`, `Response`, dispatcher, or migrations without coordinator approval |

The coordinator owns integration wiring (`Main.java`, shared `TelegramBot.java`,
`Response`, dispatcher), shared DTO changes, and documentation. No contributor
edits another work's owned paths. B and C use distinct migration versions and
must not edit an applied migration.

## Java contracts

The domain boundary uses immutable records and enums under `domain.pve`:

- `BattleCard(cardId, hp, st, df)` and `BattleEnemy(enemyId, hp, st, df)` are
  snapshots of combat stats. Card snapshots already include upgrades and must
  not apply rarity again.
- `BattleResult(outcome, remainingCardHp, rounds)` returns `VICTORY` or
  `DEFEAT`; each side's simultaneous group attack resolves before deciding
  whether the opposing side can answer.
- `BattleEngine.battle(squad, enemy, random)` is pure apart from the injected
  random source. Randomness is injectable and no incomplete round is persisted.
- Persistence works with campaign/player/card IDs, selected formation, per-card
  campaign HP, stage state, victory count, cooldown timestamp and a unique
  reward claim. Reward grant and claim are one transaction.
- FSM events are typed values; transitions are declared in a transition table
  and map `(state,event)` to a handler/result. Persisted session state includes
  state key, context JSON, revision and expiry. Callback revision prevents
  stale buttons from applying transitions.

Names may be refined by the owner before integration, but semantics and module
boundaries above are fixed. Cross-module API changes require coordinator review.

## JSON contract

Campaign files live in `src/main/resources/pve/campaigns/`; enemy definitions
live in `src/main/resources/pve/enemies/`. IDs are stable strings. A campaign
declares its universe, configurable exact squad size and ordered stage list.
Each stage references one enemy and declares type (`NORMAL`, `ELITE`, `BOSS`),
display label, inclusive gold bounds, a guaranteed card pool for bosses and a
chance-drop list of `{cardId, probability}` entries. Probabilities are in
`[0,1]`; the chance-drop sum is at most 1. Normal/elite stages can produce at
most one card; bosses guarantee one card and may additionally produce one
chance-drop card. Content validation rejects duplicate IDs, missing references,
invalid ranges and invalid probability sums. No unapproved asset or invented
balance value is introduced.

## Database ownership

B owns `V4__pve_campaigns.sql` and its following versions. It must persist
campaign access/progress, exact selected formation, per-player/per-card campaign
HP, victory counters and cooldowns. Reward idempotency is enforced in the
database transaction. A loss restores all currently selected cards to their
campaign maximum HP and locks that stage until the preceding stage is cleared;
cards retain individual saved HP when swapped out. Cooldown and this lock are
independent gates. An unfinished fight/round is never persisted.

C owns `V5__dialogue_sessions.sql`. Session migration cannot create or alter
tables owned by B. C persists explicit FSM state and context and supports
restart restoration and stale callback rejection.

## Wiki image service

E provides a Telegram-independent client/service boundary. Gallery lookup is
made when requested, uses a TTL cache and bounded HTTP behavior, validates
URLs/formats and returns image URLs plus attribution/license metadata. Mapping
from character to card variants is stable. Only verified Wikimedia Commons
files may be included; unavailable images are reported as such, never invented.
The existing card image and card data are not changed.
