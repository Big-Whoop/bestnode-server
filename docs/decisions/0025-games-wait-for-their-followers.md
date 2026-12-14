# 0025: Games wait for the spectators following into them

- **Status:** accepted
- **Date:** 2026-12-13
- **Decided by:** Peter (follow dialogs, 2026-12-13)

## Context

The game page's Follow switches to another game of the tournament once the game on screen has ended: the next game
that starts, any game being played, or the next game of one engine. Peter found the switch too harsh: the page
jumped away before one could see why the game had ended, and the new game was already under way when it appeared.
He asked for a dialog with the result and why, a second one naming the game the page follows into with a 5 s
countdown, and that a game starts only once everyone following into it is there, waiting at most 10 s (now a tournament setting, see below).

## Decision

- **The browser tells the server what it follows.** A page picks a random id (`viewer`, for as long as it is loaded),
  gives it to its tournament and game streams (`?viewer=`), and sends `PUT /api/follows/{viewer}` with the
  tournament, the target (`next`, `any`, `engine:<entrant>`), the game on screen (`from`) and, once it has chosen
  one, the game it goes to (`to`); `DELETE` when it stops following. It tells only once it has seen the game on
  screen being played or has a game to go to: a page opened on an ended game does not move on its own. A tab counts
  while one of its streams is open, or for `bestnode.live.follow.grace` (5 s) after the last closed, so that
  opening the next game does not lose it; a `PUT` alone does not make it count.
  The registry lives in memory (`live.Followers`); a server restart forgets it, which only means games do not wait.
- **The first `go` waits.** `game` owns a `StartGate`; `GameRunner` holds the arbiter's first `go` until the gate
  opens, as well as until the engines are ready. The game is announced, assigned and shown as before; only its
  clock waits. `Followers` opens the gate once no viewer is expected any more, at most after the tournament's
  `followWaitSeconds`: 0 for no wait, or 10 to 30 s, 20 by default (Peter, 2026-12-13; at first a fixed 10 s).
  Expected is a viewer that has chosen this game (`to`) and does not have it
  open, or one that has not chosen yet, whose game has ended (or that is on the tournament's page) and whose target
  fits this game (a fresh game for
  `next`, every game for `any`, a game of the entrant for an engine). A game outside a tournament never waits.
- **The browser decides where it goes.** The server does not repeat the page's choice among several games; a tab
  names its choice in `to` at once, and from then on only that game waits for it.
- **The page counts down the wait less 5 s**, at least 10 s, so that it is there before the game gives up, but it
  opens the game at the latest 3 s before the wait ends, counted from when it saw the game start: with a wait of 10
  to 12 s the countdown is shorter than 10 s (Peter, 2026-12-14: games started without the follower). A hidden tab
  goes at once, since the browser runs its timers there as rarely as once a minute. With no wait it follows into a
  game that has already begun.
- **Following from the tournament's page.** Before the start or while it runs, the tournament's page has the same
  dropdown; it opens the first game its choice points to as soon as that is played, and that game waits for it.
  Before the start it follows "next" unless the tab unfollowed there, so it opens game 1.1.1 (Peter, 2026-12-13);
  "next" always takes the first fresh game by round, board and game. This follow asks nothing when leaving the page.
- **The OK button of the countdown pulses** between its colours and Unfollow's: once in 5 s, speeding up to once a
  second over the last 5 s, so that it catches the eye.

## Consequences

- A tournament takes up to its wait (20 s by default) longer per game that someone follows into; nobody following costs nothing.
- The ready timeout does not end a game whose engines are ready and that only waits for its followers.
- A spectator can hold a game for at most the tournament's wait, and only with an open stream of a tournament it may see; the
  registry keeps at most `bestnode.live.follow.max-viewers` tabs.
