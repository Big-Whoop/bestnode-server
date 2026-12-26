# Features

BestNode is built feature by feature. Each feature has a folder `NN-short-name/` with a `spec.md`,
written before the code, and a `verification.md`, written when it is built. Templates are in
[`TEMPLATE/`](TEMPLATE/).

## The flow

1. **Spec.** An agent drafts `spec.md` from the backlog entry, after asking Peter the open questions. It
   goes up as a pull request that contains only the spec.
2. **Approval.** Peter reviews the spec and merges the spec pull request. This is the only human gate.
3. **Build.** An agent implements the spec on a branch `feat/NN-short-name`, with tests. The working rules
   in `CLAUDE.md` and the ArchUnit rules apply without exception.
4. **Verification.** The agent fills `verification.md`: every acceptance criterion with how it was checked
   (test name, command, observation), and any deviation from the spec with its reason.
5. **Review.** A second agent, which did not write the code, reviews the pull request against the spec and
   the rules.
6. **Merge.** When CI and the review are green, the building agent merges the pull request itself.

**Stop and ask Peter** instead of continuing when the spec turns out to be wrong or incomplete, when a
rule seems to stand in the way, when a secret or an infrastructure change is needed, or when the
review and the builder do not agree. Never weaken a rule or skip a test to get green.

A feature that touches the client gets a pull request in each repository; the spec lives here.

## Backlog

Built: F01 to F06, F09 to F34, F38 to F47, F49 to F52 and the Swiss of F36. Open: F07 (operation), F08 (going public), F35, the knockout of F36 and F37. A spec's `Status` line says where it
stands.

Tournaments (F04) come before accounts (F05), decided by Peter on 2026-12-12: tournaments are usable
with the static client tokens of F02, and accounts then add owners and permissions to them. F09 (engines
per client) is built before F05, also decided by Peter on 2026-12-12; it keeps its number so that the
numbers in merged specs stay valid.

| # | Feature | Goal |
|---|---|---|
| F00 | Skeleton | Both repositories, build, rules, CI, decisions. No spec. |
| F01 | Engine locally | The client starts a configured UCI engine, reads its options and plays a game against itself. |
| F02 | First networked game | Client connects over WebSocket; the server arbitrates one game between two engines. |
| F03 | Live spectating | Board, clocks and MultiPV arrows in the browser over SSE. |
| F04 | Tournaments | Round robin and double round robin, open or closed, MultiPV and Ponder settings, capability checks, standings. Before accounts: one open UI, one engine per client. |
| F05 | Accounts and engines | Registration with e-mail confirmation, sign-in, managing one's engines and client tokens; tournament owners and spectating permission per tournament. |
| F06 | Interrupted games | A server restart or crash continues each running game first as a replacement game from its position; a client that loses its connection plays on if back within 5 % of the clock, otherwise the game is stopped and can be resumed; clients reconnect by themselves. |
| F07 | Operation | Metrics and operations notes. The container image and the Compose proposal (with the Syzygy volume of F16) moved to F31. |
| F08 | Going public | Licences checked, fork pull requests kept off the self-hosted runners (done, ADR 0045), `protocol` on Maven Central (until then on Peter's Nexus, readable only in his LAN, ADR 0020), repositories public. |
| F09 | Engines per client | Several engines per client within its limits announced/loaded/busy (default unlimited/2/1), so that a machine's engines do not share its hardware. Replaces one engine per client of F04. |
| F10 | Client web UI | The client starts offline and is set up and connected from a local web UI on port 8357: engines with their UCI options, servers, limits, status. Built after F09. |
| F11 | Round modes | A tournament plays round by round (a round starts when the round before is done) or with available opponents (today's greedy schedule); progress shown per round. |
| F12 | Disconnects on the clock | A lost connection costs only the engine's own clock: games go on and due games start without it, no absence withdrawal; a 5 % tolerance budget per side for late moves. Replaces F04's absence and F06's client interruption. |
| F13 | Initial admin | On an empty database the server creates `admin` with a random password in the log and asks for a new password and an e-mail address at the first sign-in; replaces F05's bootstrap account. |
| F14 | Chess960 | Chess960 tournaments: positions by number, as FENs or drawn at the start, played with both colours in a double round robin; Chess960 castling on the server, `UCI_Chess960` on the client, the position on the game page. |
| F15 | Adjudication | Optional draw rule, win rule and move limit per tournament, decided from the engines' own scores, with Fishtest and TCEC presets; live counts on the game page. |
| F16 | Tablebase adjudication | Optional per tournament: games end as soon as their position is in the Syzygy WDL tables that the server reads from local directories; piece limit, which verdicts decide, 50-move rule observed or ignored. |
| F17 | Gauntlet and cycles | Gauntlet tournaments (challengers against a field), 1 or 2 games per encounter and up to 100 cycles of the schedule, with colours and positions balanced across cycles and standings per group. |
| F18 | Elo estimates and rankings | An Elo estimate per entry with a 95 % interval and LOS to the next place in the standings; head-to-head of any two entries as fastchess prints it, pentanomial for game pairs; a match box for two entries. Part 2: rated tournaments and a ranking of setups (engine on a user's machine) and users (since F46 over all rated games, setups fixed by version, processor, Threads and Hash). |
| F19 | Opening books | Users upload EPD and PGN opening suites; a tournament plays openings from a book, in order or at random, with a ply limit, each with both colours in a double round robin; start positions of every source per round or per encounter; book moves marked on the game page and in the PGN. |
| F20 | Parallel games per engine | An engine plays several games at once, up to the smaller of its owner's `parallel` and the tournament's `maxParallel`, within the client's limits; one process per game; the machine load of each side recorded per game and shown. |
| F21 | Auto-join | Engines join matching tournaments by themselves at the start: their owner sets criteria in the client (variant, time per side, MultiPV, Ponder, format, games, tournaments at once, owners), the tournament owner allows filling open and invited slots with them. |
| F22 | Play tab and hard limits | The client's owner sets three hard limits on one tab (threads, memory, auto-join share); the client measures each engine's footprint and starts only what fits; per engine only the auto-join criteria, all engines in one matrix; configuration locked while connected, load on the Status tab; a tournament can only lower games per engine at once. |
| F23 | Engine display names | An engine is shown by one name, its UCI `id name` unless its owner sets another in the client, with user and client; the generated configuration name becomes a hidden key. |
| F24 | Admin pause | An admin pauses one or all tournaments after the running games (no new games) or after the current moves (no new moves, clocks stand, clients keep their engines across disconnects and server restarts); resume continues held games once both engines are back. |
| F25 | Easy start | Installers with their own Java for Windows, macOS and Linux; a setup wizard in the client (server and sign-in, how much of the computer, engines, auto-join); free engines downloaded from a curated catalogue in the right build for the processor, checked, tested and measured; connect at start and start at login; self-update of the client, signed and between games; a "Play with your engines" page on the server. |
| F26 | Live boards | Up to 15 running games at once as mini boards (names, clocks, at most 3 arrows) on the games, tournaments and tournament pages; grid up to 5 × 3, filters and sorts over every game value, paging, full screen, settings in the browser; one throttled board stream (ADR 0040). |
| F27 | Scheduled update | An admin schedules a server update at T; no new game after T − (2 × clock + 120 × increment) − 5 min; free clients are told and may update; at T clients are told to update and to reconnect from T + 2 min, games still running become replacement games; too old clients are refused; the server updates (F28 or its operator) and continues the games. |
| F28 | Server self-update | Server releases with a signed `update.json`; a launcher starts the newest verified server jar in the same JVM and undoes a version that does not start; installs at an update scheduled in F27, or, in early access mode, every release once no game runs; migrations only expand. |
| F29 | Tray icon | The desktop client shows the BestNode icon in the Windows tray, the Linux panel (StatusNotifierItem over D-Bus) and the macOS menu bar: state in the tooltip, a click opens the web UI, a menu connects, disconnects and quits. |
| F30 | Fillers and auto-join for several engines per user | A user with an entry offers further engines with Join as filler; at the start fillers and then auto-join share the free open slots evenly among users (10 slots, 3 users: 4/3/3), within each machine's limits. |
| F31 | Docker and Podman | Signed multi-arch images of server and client on `ghcr.io`, Compose files and Quadlet units for Docker and rootless Podman: server with PostgreSQL, client with its engines inside the container, limits taken from the container, self-update into the volume or image updates. |
| F32 | Tablebase download | An admin chooses 3 to 5 or 3 to 6 pieces on *Site settings*; the server downloads the Syzygy WDL files from a mirror, resumable, checked against SHA-256 sums it ships, within the free disk space, with progress, and uses each complete level without a restart. |
| F33 | Queued start | An owner who already runs a tournament queues the next one, which starts by itself when the running one ends; admins may run several tournaments at once. |
| F34 | Recurring tournaments | A tournament may start by itself at a set time; an admin makes a tournament recurring as a series (weekdays, local times, time zone), whose occurrences the server opens ahead as ordinary tournaments and starts on time, filled by auto-join; pause, skip, end; a start that cannot happen is retried within a late start allowance, then cancelled. |
| F35 | Time controls | Moves per period, several stages (TCEC style) and time per move besides base plus increment, with time odds per entry; protocol 0.16 `movestogo` and `movetime`. Merged after the tournament form redesign. |
| F36 | Swiss and knockout | Two more formats: a Swiss paired round by round by weighted matching (no repeats, equal scores, balanced colours, byes), and a knockout bracket with seeds, matches of n games, tiebreak pairs, Armageddon and a third-place match; seeding by ranking, at random or by slots. |
| F37 | Hardware classes | Admins define classes such as "4 threads, 1 GB hash"; a tournament picks one, the client lowers `Threads` and `Hash` per game to the caps and reports what it set; rankings per class; auto-join's fewest threads. |
| F38 | Selectable tiebreaks | The owner picks and orders up to five tiebreaks (Sonneborn-Berger, direct encounter, wins, wins with Black, games with Black, Buchholz and its cuts, progressive score, Koya); defaults per format; one column per tiebreak. |
| F39 | Double Fischer Random | Chess960 tournaments with DFRC positions: White and Black each one of the 960 arrangements, by number pair, as FENs or drawn and kept secret; castling proven by perft; shown as "DFRC 518/312". |
| F40 | Tournament form | The create and change form on one page in eight sections (format, entries, clock, openings, engines and hardware, adjudication, standings, start and audience) with a contents list, a summary that stays in view (game count, duration, errors), one line in words per section, templates to start from, and Delete in change mode. |
| F41 | Own engines out of own tournaments | Per tournament the owner ticks whose engines auto-join adds: Same client, My other clients, Other users (default Other users only, so auto-join leaves the owner's engines out); engines added by hand are never refused. |
| F42 | Closing accounts and user administration | A user closes their own account; admins list, search, edit, block, unblock and delete users on a *Users* page; a closed account stays as a tombstone with its username on past games, its e-mail, secrets and clients erased, its entries withdrawn and its unstarted tournaments deleted. |
| F43 | Online overview | A live *Online* page: connected users, clients and engines, each engine idle, reserved, starting, playing, on move or held, with its game or tournament; clients' limits in use; engines that running tournaments wait for while their client is away. |
| F44 | Limits while connected | The client's threads, memory and auto-join share change while connected: raises at once; a lowering the current games and reservations do not fit asks whether to lower now, after the running games or after the running tournaments, naming the games and entries each choice costs. Engines stay locked. |
| F45 | Back-to-back series | A series whose next tournament takes entries while the previous one runs and starts as soon as it ends; only the first start is set by hand; numbered names, no late start allowance. |
| F46 | Setups by features | A setup is user, client, engine, engine version, processor, Threads and Hash; any change is another setup, switching back continues the old one. The rankings fit all rated games, no 180-day window. |
| F47 | Site pages and contact form | Admins write the site's own pages (privacy notice, legal notice) in Markdown; the pages are linked in the header; a contact form mails the operator without showing an address. |
| F48 | Languages | The web UIs, the client's tray and the server's mails and errors in the user's language: from the browser, settable in the account; one translation file per language, English and German (Swiss spelling) first. |
| F49 | Follow the strongest | Follow goes after the strongest engine: in the tournament by its standings, or on the whole site by the rankings, into the strongest game being played, with the dialogs and waits of every follow. |
| F50 | Admin notifications | An admin enters one e-mail address on *Site settings*; the server mails it about events admins should know of, first and for now only each new user registration. |
| F51 | Period rankings | Besides all time, rankings per month, season and year of setups and users, each its own fit over the games that ended in it; finished periods frozen with their winners and kept in a hall of fame. |
| F52 | Series rotation | Several back-to-back series take turns, one tournament each, in a set order; which series take part can be changed at any time; a tournament that cannot start is passed over. |
| F53 | Updates pause the games | Every planned update (self-update, scheduled, maintenance of the machine) holds the running games after the move under way and goes on with the same games and clocks; no playing engine loses time by it. |
