# F52: Rotation of several back-to-back series

- **Status:** built ([verification](verification.md))
- **Repositories:** server (the client and the protocol do not change)
- **Builds on:** F45 (back-to-back series), F34 (series, the scheduler, the series pages), F33 (queued start), F21 and
  F30 (auto-join and fillers at the start). Interacts with F24 (admin pause), F27 (scheduled update).
- **Decision record:** [ADR 0068](../../decisions/0068-series-rotation.md), which amends
  [ADR 0061](../../decisions/0061-back-to-back-series.md): in a rotation, a series' next tournament follows the
  tournament of another series instead of its own.

## Goal

A back-to-back series (F45) repeats one kind of tournament. To play several kinds, an admin today pauses one series and
resumes another by hand; two active ones run beside each other. Afterwards several series can form one **rotation**
(Peter, 2026-12-26): one tournament of "960 Forever", then one of "Unbalanced Forever", then "Swiss Forever", then
"Book 8 Moves Forever", then "960 Forever" again, without a gap and without anyone at the site. Which series take part,
and in which order, can be changed at any time.

## Scope

In:

- A **rotation**: a name, an ordered list of back-to-back series, a tick per series for whether it takes part, a first
  start, a break between tournaments, and the time after which a tournament that cannot start is passed over.
- Which tournament opens and starts next, and what happens when one cannot start, the list changes, or the rotation is
  paused or ended.
- API, storage, a rotation page and form, and what the series and tournament pages show.

Not in:

- Series with days and times or cron in a rotation: they have their own clock.
- A random order, or several tournaments of a series per turn (see the open questions).
- Standings across the tournaments of a rotation.

## Behaviour

### Words

- **Rotation:** the new object. **Member:** a series in its list. **Taking part:** a member whose tick is set.
- **Turn:** one tournament of one member. After the last member that takes part comes the first again.

### The series stay what they are

A member remains an ordinary series: its settings, page, winners and numbering go on, so after "960 Forever #47" the
rotation opens "960 Forever #48". Only its schedule rests:

- While a series is a member, the rotation alone decides when its next tournament opens and starts. Its own first
  start, break, last date and "opens before" do not apply.
- The series' state is stored as `paused`, and its page says "In the rotation Forever Mix" with a link, in place of
  Pause and Resume. Its settings can be changed as before, for its next tournament to open; its schedule cannot.
- A series that leaves the rotation **stays paused**, so that it does not suddenly run beside the rotation. Its owner
  resumes it when wanted.
- A series is in at most one rotation. All members belong to the rotation's owner. Ended series cannot be added; ending
  a member takes it out.

### The settings

| Setting | Values | Default |
|---|---|---|
| Name | as a series' name, unique among rotations | |
| Series | 2 to 20 back-to-back series, in order, each with "takes part" | all take part |
| Starts with | any member that takes part | the first |
| First start | now, a time (1 min to 90 days ahead), or when a running tournament ends | when the running tournament of a member ends, if there is one; else now |
| Break between tournaments | 0 to 30 min | 0 |
| Pass over after | 0 to 60 min, or never | 10 min |
| Opens before | 0 min to 7 days; only where nothing of the rotation runs, as in F45 | 5 min |

"Now" means that the first tournament opens at once and starts after **Opens before**.

### What opens and starts

As in F45, with the rotation in the place of the series:

- When a tournament of the rotation starts, the tournament of the **next** member that takes part opens at once and
  takes entries while the running one plays.
- It starts at the first scheduler tick (5 s) after **no tournament of the rotation runs** and the break has passed,
  with auto-join and fillers as at every start.
- If nothing runs (at the first start, after a pause, or after a cancel), the next one opens with
  `startsAt = now + opens before`.
- With only one member taking part, the rotation behaves like that series alone. With none, nothing opens, and the page
  says so.
- A member whose next tournament cannot be opened (for example, its book was deleted) is passed over, and the rotation
  page shows the reason beside it.

### When a tournament cannot start

F45 lets a tournament with too few entries wait without a limit. In a rotation it would hold up all the others, for
example when no connected engine plays Chess960. So:

- Once a tournament has been refused its start for **Pass over after** minutes, it stays open and waiting, and the next
  member's tournament opens as well.
- From then on the scheduler tries the open tournaments every minute, the longest open one first. The first that can
  start starts.
- A tournament that was passed over is tried again, before all others, each time the running one ends. It opens no
  second one: a series has at most one open tournament, as in F34.
- So when no engine is online, there is at most one waiting tournament per member, and none is cancelled.

### Changing the rotation

Order, ticks, members, break and the other settings can be changed at any time, and a running tournament is never
touched. **Play next** on a member makes it the next turn; the order then goes on from there.

If a change means that the tournament that is already open is no longer the next one:

- **without entries** (and without offered fillers) it is cancelled with the note "The rotation was changed", and the
  right one opens;
- **with entries** it is played first, and the change applies after it. The page says so before saving.

The same rule applies to tournaments that members already have open when they join. A running tournament of a member
counts as the rotation's running one. If several members have one running, the rotation waits for all of them.

### Pause, resume, end

- **Pause:** nothing further opens; an open tournament still starts, as in F45. **Resume:** goes on with the next turn.
- **End:** as Pause, but for good. The members become free and stay paused. An ended rotation remains in the list.
  A running tournament plays on.
- An admin pause (F24) or an update cutoff (F27) holds the running tournament, so the rotation waits. Their dialogs
  list a rotation where they list back-to-back series.
- A server restart opens nothing twice and keeps the turn. The time towards **Pass over after** starts again.

### Who may

Whoever may create series (F34): admins, and users when "Users may create series" is on. The same limits hold; the
rotation itself does not count as a series. Its owner and admins change it; everyone who may see the series may see it.
A user's tournaments go through F33's queue as in F45.

### HTTP API

- `GET /api/rotations`, `GET /api/rotations/{id}`: settings, members (series id, name, `active`, last tournament,
  `problem`), `running`, `open`, `next`.
- `POST /api/rotations`, `PUT /api/rotations/{id}`: `{name, members: [{seriesId, active}], startWith, firstStart |
  firstAfter, breakMinutes, passOverMinutes, opensBeforeMinutes}`. A problem is a 400 naming the field; a series that is
  in another rotation is a 409.
- `POST /api/rotations/{id}/next` `{seriesId}`, and `/pause`, `/resume`, `/end`.
- Series views gain `rotation: {id, name}`. `resume` and a changed `rule` on a member answer 409. A tournament's
  `start` gains `rotationId` and `rotationName`; `afterId` and `afterName` name the tournament it waits for, now also
  one of another series.

### Storage

Next free migration, expanding only: tables `rotation` and `rotation_member` (`series_id` unique, position, active), and
a column `tournament.rotation_id`. The next member is stored in `rotation`. Numbers stay in `series_due` (F45). A server
version from before this feature sees the members as paused series.

### Web UI (server)

- **Series page `/series`:** a card "Rotations" above the series, with "New rotation" for whoever may create one.
  Members show "in Forever Mix" in place of "paused".
- **Rotation page `/rotations/{id}`:** at the top what runs now and what comes next, with the way in. Below it the
  members in order, each with its tick, its last winner and "Play next"; the running and the next one are marked. Then
  the last tournaments of all members, newest first. Buttons Change, Pause or Resume, End.
- **Rotation form:** the settings above. Series are picked from the owner's back-to-back series and moved up and down
  with buttons, which also work by keyboard and on a phone.
- **Tournament page:** "Starts when Unbalanced Forever #189 ends", as in F45, and a link to the rotation.
- Texts in every language file; in German "Rotation". Only existing named colour tokens.

### Client

No change. Auto-join criteria apply to each tournament, so an engine that does not play Chess960 sits out those turns.

## Example

Peter's four series on play.bestnode.org, on 2026-12-26: "Unbalanced Forever" is active, the other three are paused.

1. New rotation "Forever Mix": 960 Forever, Unbalanced Forever, Swiss Forever, Book 8 Moves Forever; starts with 960
   Forever, first start when "Unbalanced Forever #189" ends.
2. On saving, the open "Unbalanced Forever #190" has no entries and is cancelled; the next "960 Forever" opens.
3. #189 ends, 960 Forever starts, and "Unbalanced Forever #191" opens. Then Swiss, Book 8 Moves, and 960 again.
4. Swiss is to be left out for a week: untick it. The other three go on in turn.

## Acceptance criteria

1. Four members play in the given order and start again with the first; each keeps its own name and numbering (fixed
   clock).
2. When a tournament of the rotation starts, the next member's opens at once; it starts at the first tick after the
   running one finished, was cancelled or was deleted, and after the break.
3. Two tournaments of a rotation never run at once unless someone presses Start by hand.
4. A member without the tick is left out from the next turn on and comes back at its place when ticked again.
5. Changing the order, the members or "Play next" replaces an open tournament without entries; one with entries is
   played first. A running one is never touched.
6. A tournament refused for the set time stays open while the next member's opens; the first that can start starts; the
   one passed over is tried first after that; no member ever has two open, and none is cancelled for waiting.
7. Creating the rotation from an active series with a running and an open tournament behaves as in the example.
8. A series leaving the rotation, and every member after End, is paused; a member cannot be resumed by itself.
9. Pause, resume and a server restart keep the turn and open nothing twice.
10. An admin pause or update cutoff on the running tournament holds up the next one.
11. Series outside a rotation behave as before (the tests of F34 and F45 pass unchanged).
12. All texts exist in every language file; `palette.test.ts` and the ArchUnit rules pass unchanged.

## Decisions

- **An object above the series, not a series with several templates.** The four series exist, with their settings,
  winners and numbers, and stay usable alone. ADR 0068.
- **Members are paused series.** Leaving a rotation can then never start a second stream beside it.
- **A waiting tournament is passed over, not cancelled.** F45 decided against a stream of cancelled tournaments on a
  quiet night; the rotation keeps to that.
- **Entries protect an open tournament.** Whoever entered by hand gets to play it.

## Open questions

1. **Pass over:** should the rotation move on when a tournament cannot start, for example for want of Chess960 engines?
   Recommended: yes, after 10 minutes by default.
2. **Several per turn:** should a series be able to play more than one tournament per turn, such as 2 × Unbalanced,
   then 1 × Swiss? Recommended: not now, each once per turn; it can be added later.
3. **Tournaments already open:** may the rotation cancel an open tournament that has no entries when it no longer comes
   next, such as "Unbalanced Forever #190" in the example? Recommended: yes.
