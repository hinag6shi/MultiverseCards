# Sanrio PvE balance proposal (not active game data)

Status: **proposal only; do not load this file as campaign content**. Enemy-art
candidates supplied by the user are stored under
`src/main/resources/pve/enemies/images/`; they are not yet referenced by enemy
JSON. The proposal is based on the current Sanrio card stats and a two-card
starter squad; all values below need player approval before moving them to
`src/main/resources/pve/` campaign data.

## Approved enemy identity decision

- `sanrio_kuromi_monster` uses `sanrio_kuromi_monster.jpg`. Its collection
  display rarity is `ENEMY`; its hidden upgrade/shard rarity is `DIVINE`, per
  the agreed enemy-card rule. This identity/rarity decision is approved, while
  combat stats and production JSON remain pending.
- `enemy_hello_kitty_reaper.jpg` is the Kitty reaper image.

## Proposed shape

- Squad size: 2 cards. The current starter set contains two cards, with ST
  16/23, HP 100/83 and DF 11/10.
- Five ordered stages: three normal, one elite and one boss.
- Normal/elite/boss enemy stat triples are proposed below as HP/ST/DF.
- Gold bounds are inclusive. Drop probabilities are individual and their sum
  stays under 100%; the remaining probability means no drop.
- All card IDs below already exist in `Sanrio.json`; no ENEMY card is included
  in gacha.

| Stage | Type | Proposed enemy HP/ST/DF | Gold | Guaranteed pool | Chance drops |
| --- | --- | ---: | ---: | --- | --- |
| 1 | NORMAL | 70 / 18 / 8 | 20–30 | — | `sanrio_hello_kitty_common` 25% |
| 2 | NORMAL | 125 / 27 / 12 | 30–45 | — | `sanrio_badtz_doctor_uncommon` 20%; `sanrio_ribbon_melody_uncommon` 15% |
| 3 | NORMAL | 210 / 39 / 18 | 45–65 | — | `sanrio_purin_rare` 15%; `sanrio_cinnamoroll_rare` 15% |
| 4 | ELITE | 340 / 55 / 30 | 70–100 | — | `sanrio_keroppi_rare` 20%; `sanrio_badtz_rock_rare` 15% |
| 5 | BOSS | 520 / 78 / 42 | 120–180 | `sanrio_purin_rare`, `sanrio_cinnamoroll_rare` | `sanrio_cinnamoroll_cupid_epic` 12% |

Enemy names and images are intentionally omitted pending approved identity and
image licensing. The figures aim to make the two starter cards capable of
clearing the first stage while making later stages depend on acquired cards or
upgrades. This has not been simulated against a full progression economy and
is not a balance claim.

## Decisions needed before activation

1. Approve or revise the two-card squad and five-stage shape.
2. Approve or revise each enemy stat triple and gold/drop values.
3. Supply or approve source files/licenses for enemy artwork and character
   gallery images.

After approval, transfer the values into production campaign JSON and add
loader tests for those files. Until then no campaign is advertised as playable.
