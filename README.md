# Inis — Android

A complete digital implementation of the board game **Inis** (base game, 2–4 players)
for Android: local pass-and-play on one device, or online asynchronous play backed by
your own Google Drive via a Google Apps Script.

## What's here

| Path | What it is |
| --- | --- |
| `core/` | The full rules engine — pure Kotlin/JVM, no Android dependencies. Every card, clash, draft and victory rule lives here, with a large JUnit suite (random-game fuzzing with conservation invariants, plus directed rules tests). |
| `app/` | The Android app (Jetpack Compose): board rendering, hands, decision prompts, hot-seat handoff, online lobby & sync. |
| `google-apps-script/` | `Code.gs` — the tiny web app you deploy once to your Google account so online games are stored as JSON files in your Drive. See its README for the 5-minute setup. |
| `app/src/main/assets/game_assets/` | Drop-in folders for card/tile/token art. Anything missing renders as a colored placeholder, so the game is fully playable without art. See its README for exact file names. |

## Building

Open the project in Android Studio and run the `app` configuration — no extra setup.
The rules engine tests run with `./gradlew :core:test` (pure JVM, no emulator needed).

## Playing online

1. Deploy `google-apps-script/Code.gs` as a web app (instructions in
   `google-apps-script/README.md`).
2. In the app: Settings → set your name and paste the web app URL.
3. Create a game, share the 5-letter code (and the URL) with your friends; they join
   with the same screen. The app polls Drive every few seconds and pushes moves as
   soon as you make them. Games survive app restarts — resume from the home screen.

## Rules fidelity

The engine implements the full base game: Assembly (Brenn, victory check, Advantage
cards, Flock of Crows, card draft — including the 2-player double-draft variant),
Seasons with complete Triskel reaction timing (Geis on full declarations, The Dagda,
reaction windows only offered to players who actually hold a matching card — except
the Geis window, which is offered to every opponent at once behind a 45-second
anonymous timer so nobody can tell who holds it), clashes
(Citadels step, attack/withdraw/epic maneuvers, ending by agreement, Dagda's
Cauldron), the printed territory effects (Swamp, Mountains toll, Gates of Tír Na Nóg
on turn-direction changes), Deeds as victory wilds, Pretender tokens and the Brenn
tiebreak. Designer clarifications (partial card effects, "replace is not remove",
Tale of Cuchulain "up to 2", Salt Mine/Cove give-backs, Hills vs Iron Mine, …) are
baked in. House rule (per the game owner): the Gates of Tír Na Nóg and the Stone
Circle enter play with 1 Sanctuary already built.

Territory tiles live on a hexagonal grid: every territory occupies one hex, and its
neighbors are exactly the tiles in the surrounding cells, so the board fits together
like the physical game. When a new territory is placed (Exploration, Tailtu's Land),
the placing player chooses which existing territories it touches — 2 up to the
physical maximum of 6 — and the tile slots into the free hex whose neighbors are
exactly that set, with a ghost preview shown before confirming. Tap any territory
for its details; pinch and drag to zoom and pan the island.

## Hidden information

Online games store the complete state (including hands) in a single Drive JSON per
game. The app only shows you your own hand; keeping friends honest is up to you.
