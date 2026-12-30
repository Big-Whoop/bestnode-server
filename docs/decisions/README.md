# Decisions

Light architecture decision records, one file each, `NNNN-title.md`. They hold the decisions that span both
repositories and those of the server. The client's own decisions are numbered from 1001 in
[bestnode-client/docs/decisions](https://github.com/Big-Whoop/bestnode-client/tree/main/docs/decisions).

A record has a status (proposed, accepted, superseded by NNNN), a context, the decision and its
consequences. A decision is changed by a new record that supersedes the old one.

| ADR | Title | Status |
|---|---|---|
| [0001](0001-repositories-name-licences.md) | Two repositories, the name BestNode and their licences | accepted, GitHub Packages superseded by 0020 |
| [0002](0002-stack-without-modulith.md) | Java 25, Spring Boot 4.2, WebFlux, no Spring Modulith | accepted |
| [0003](0003-reactive-working-rules.md) | The reactive working rules from PIUS | accepted |
| [0004](0004-server-authority-typed-uci.md) | The server is the authority; the client builds UCI from typed fields | accepted |
| [0005](0005-websocket-protocol.md) | One outbound WebSocket per client with JSON messages | accepted, extended by 0015 and 0016 |
| [0006](0006-sse-and-arrow-throttling.md) | Spectators over SSE, with throttled engine output | accepted, extended by 0016 |
| [0007](0007-chesslib.md) | chesslib for chess rules | accepted |
| [0008](0008-postgres-r2dbc-flyway-accounts.md) | PostgreSQL with R2DBC and Flyway; own registration | accepted, amended by 0023 |
| [0009](0009-frontend.md) | React web UI with chessground | accepted, charts and arrows superseded by 0017 |
| [0010](0010-hosting-compose-only.md) | The repositories ship an image and a Compose proposal, nothing more | accepted |
| [0011](0011-feature-process.md) | Spec-driven features with one human gate | accepted |
| [0012](0012-tournament-settings-capabilities.md) | Tournament settings and engine capabilities | accepted |
| [0013](0013-ci-on-llmb.md) | CI on self-hosted runners in Peter's homelab | accepted |
| [0014](0014-lag-compensation.md) | Lag compensation from measured round trips | accepted, amended by 0022 |
| [0015](0015-seat-messages.md) | The message set of F02: seats, ready and pong | accepted |
| [0016](0016-tournament-protocol-and-stream.md) | Tournaments in the protocol and on the stream | accepted, one engine per client superseded by 0019 |
| [0017](0017-game-page-graph-and-arrows.md) | The game page's graph and arrows as in enginetournament | accepted, arrow colours amended by 0024 |
| [0018](0018-wdl-in-the-protocol.md) | Win, draw and loss chances in the protocol | accepted |
| [0019](0019-engines-per-client-limits.md) | Several engines per client, within limits the client declares | accepted, loaded/busy superseded by 0035 |
| [0020](0020-protocol-on-the-homelab-nexus.md) | The protocol artifact on Peter's Nexus until Maven Central | accepted |
| [0021](0021-interrupted-games.md) | Interrupted games: replacement games, the 5 % window and reconnecting | accepted, the window, Resume and overtime superseded by 0022 |
| [0022](0022-disconnects-on-the-clock.md) | Disconnects on the clock and the tolerance budget | accepted |
| [0023](0023-accounts-on-spring-security.md) | Accounts on Spring Security, sessions in PostgreSQL, device authorization for clients | accepted |
| [0024](0024-named-colour-palette.md) | One named colour palette for the web UI | accepted, new colours amended by 0036 |
| [0025](0025-games-wait-for-their-followers.md) | Games wait for the spectators following into them | accepted |
| [0026](0026-chess960.md) | Chess960 in the protocol and the rules | accepted |
| [0027](0027-adjudication-from-engine-scores.md) | Adjudication from the engines' own scores | accepted |
| [0028](0028-syzygy-tablebase-adjudication.md) | Syzygy tablebase adjudication with a Java port of Fathom | accepted |
| [0029](0029-format-encounters-cycles.md) | A schedule is format, games per encounter and cycles | accepted (F17) |
| [0030](0030-elo-estimates.md) | Elo estimates: Ordo's model, a small prior, game pairs as units, rankings over a window | accepted (F18) |
| [0031](0031-opening-books.md) | Opening books as suites, positions per round or encounter, book moves in the game | accepted (F19) |
| [0032](0032-parallel-games-per-engine.md) | Parallel games per engine, allowed by both owners and recorded per game | accepted, the caps superseded by 0035 |
| [0033](0033-auto-join-from-client-criteria.md) | Engines join matching tournaments by themselves, from criteria in the client | accepted (F21), tournaments at once superseded by 0035, one open slot per user for auto-join by 0048 |
| [0034](0034-engine-display-names.md) | Engines are shown by a display name; their configuration name is a hidden key | accepted (F23) |
| [0035](0035-hard-limits-and-measured-footprints.md) | Hard limits in threads and memory, measured footprints, configuration locked while connected | accepted (F22) |
| [0036](0036-palette-changes-only-with-peters-consent.md) | Palette changes only with Peter's explicit consent | accepted |
| [0037](0037-admin-pause.md) | Admins pause tournaments after running games or after current moves; held seats keep their engines | accepted |
| [0038](0038-client-installers-with-their-own-runtime.md) | The client ships as installers with their own Java runtime | accepted (F25) |
| [0039](0039-engine-catalogue-in-the-client.md) | A curated engine catalogue ships with the client, which downloads engines from their projects | accepted (F25) |
| [0040](0040-live-boards-over-one-board-stream.md) | Live boards come over one throttled board stream, filtered and sorted in the browser | accepted (F26) |
| [0041](0041-client-updates-itself.md) | The client updates itself, signed, between games, in its own JVM | accepted (F25) |
| [0042](0042-earliest-waiting-game-holds-room.md) | The earliest game that waits for room on its machines holds that room | superseded by 0044 |
| [0043](0043-every-waiting-game-holds-room.md) | Every game that waits for room holds it within its tournament | superseded by 0044 |
| [0044](0044-look-ahead-instead-of-holding-room.md) | Available opponents looks two rounds ahead instead of holding room | superseded by 0067 |
| [0045](0045-repository-protection.md) | Both repositories are protected by rulesets, and fork pull requests stay off the runners | accepted |
| [0046](0046-scheduled-update.md) | An admin schedules updates; new games stop at a cutoff per time control, the rest is replaced | accepted (F27) |
| [0047](0047-server-updates-itself.md) | The server updates itself at a scheduled update, signed, in its own JVM; migrations only expand | accepted (F28) |
| [0048](0048-auto-join-shares-open-slots-evenly.md) | Free open slots are shared evenly among users, fillers before auto-join | accepted (F30) |
| [0049](0049-container-images.md) | Container images from a Containerfile, signed, on ghcr.io, for server and client | accepted (F31) |
| [0050](0050-server-downloads-tablebases.md) | The server downloads Syzygy tables itself, checked against checksums it ships | accepted (F32) |
| [0051](0051-queued-start-and-admins-run-several.md) | Queued start; admins may run several tournaments | accepted (F33) |
| [0052](0052-recurring-tournaments-as-series.md) | Recurring tournaments are series that create and start ordinary tournaments | accepted (F34) |
| [0053](0053-time-controls-as-stages-and-time-per-move.md) | Time controls are stages or a time per move, scaled per entry by odds | accepted (F35) |
| [0054](0054-swiss-by-weighted-matching.md) | Swiss pairing by weighted matching; Swiss and knockout pairings made while the tournament runs | accepted (F36) |
| [0055](0055-hardware-classes.md) | Hardware classes cap threads and hash per engine; the client lowers them per game | accepted (F37) |
| [0056](0056-admins-delete-tournaments-in-every-state.md) | Owners delete tournaments before the start, admins in every state | accepted |
| [0057](0057-closed-accounts-stay-as-tombstones.md) | Closed accounts stay as tombstones; their usernames are never reused | accepted (F42) |
| [0058](0058-online-overview-from-memory.md) | The online overview is built in memory; presence is not stored | accepted (F43) |
| [0059](0059-games-start-when-both-engines-are-away.md) | A game starts even when both engines are away; replacement games wait 15 minutes at most | accepted |
| [0060](0060-limits-change-while-connected.md) | The limits change while connected; a lowering that does not fit waits or costs what the owner chose | accepted (F44) |
| [0061](0061-back-to-back-series.md) | A series may run back to back: the next occurrence starts when the previous one ends | accepted (F45) |
| [0062](0062-setups-by-fixed-features.md) | A setup is fixed by its features (engine version, processor, Threads, Hash); the rankings fit all rated games | accepted (F46) |
| [0063](0063-site-pages-as-markdown-rendered-on-the-server.md) | Site pages are Markdown, rendered and escaped on the server | accepted (F47) |
| [0064](0064-languages-as-one-file-each.md) | Languages are one file each, read by an own small translation layer | accepted (F48) |
| [0065](0065-follow-the-strongest.md) | Following the strongest engine: the page chooses in a tournament, the server orders the site's games | accepted (F49) |
| [0066](0066-rankings-per-period.md) | Rankings per month, season and year, each its own fit, frozen at its end | accepted (F51) |
| [0067](0067-available-opponents-without-look-ahead.md) | Available opponents starts every game whose engines are free, without a look-ahead | accepted |
| [0068](0068-series-rotation.md) | Several back-to-back series take turns in a rotation | accepted (F52) |
| [0069](0069-ready-for-new-vulnerabilities.md) | The update key belongs to main, dependencies are checked daily, installations learn of an outdated Java | accepted |
| [0070](0070-updates-pause-games.md) | Every planned update holds the running games and takes no time from them | accepted (F53) |
