package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Held;
import ch.fahsel.bestnode.server.game.Holding;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** An admin pauses one tournament or all of them (F24), on the tournaments as a state machine. */
class PauseTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-14T02:00:00Z");

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	private Effects lastStart;

	@Test
	void afterRunningGamesNoNewGameStartsUntilTheTournamentIsResumed() {
		UUID id = started("drain");
		GameSetup first = lastStart.launches.getFirst().setup();

		Effects paused = tournaments.pause(id, PauseMode.DRAIN, YOLO, T0);

		assertThat(paused.failure()).isNull();
		assertThat(paused.freezes).isEmpty();
		PauseView pause = view(tournaments.view(id)).pause();
		assertThat(pause.mode()).isEqualTo(PauseMode.DRAIN);
		assertThat(pause.scope()).isEqualTo("tournament");
		assertThat(pause.by()).isEqualTo("yolo");
		assertThat(pause.reached()).isFalse();
		assertThat(pause.running()).isEqualTo(1);

		Effects ended = tournaments.gameEnded(played(first), T0);
		assertThat(ended.launches).isEmpty();
		assertThat(view(tournaments.view(id)).pause().reached()).isTrue();

		Effects resumed = tournaments.resume(id, YOLO, T0);
		assertThat(resumed.launches).hasSize(1);
		assertThat(view(tournaments.view(id)).pause()).isNull();
	}

	@Test
	void afterCurrentMovesTheRunningGamesAreFrozenAndHeldUntilTheResume() {
		UUID id = started("freeze");
		UUID game = lastStart.launches.getFirst().setup().id();

		Effects paused = tournaments.pause(id, PauseMode.FREEZE, YOLO, T0);

		assertThat(paused.freezes).containsExactly(new Effects.Freeze(game, Holding.FROZEN));
		assertThat(view(tournaments.view(id)).pause().reached()).isFalse();
		tournaments.held(game, Held.WRITTEN);
		PauseView pause = view(tournaments.view(id)).pause();
		assertThat(pause.reached()).isTrue();
		assertThat(pause.held()).isEqualTo(1);
		assertThat(pause.heldGames()).containsExactly("1.1.1");

		assertThat(tournaments.resume(id, YOLO, T0).freezes).containsExactly(new Effects.Freeze(game, Holding.FREE));
	}

	@Test
	void aStrongerPauseReplacesAWeakerOneAndTheSitesPauseCoversEveryTournament() {
		UUID id = started("site");
		UUID game = lastStart.launches.getFirst().setup().id();
		tournaments.pause(id, PauseMode.DRAIN, YOLO, T0);

		Effects site = tournaments.pause(null, PauseMode.FREEZE, YOLO, T0);

		assertThat(site.freezes).containsExactly(new Effects.Freeze(game, Holding.FROZEN));
		PauseView pause = view(tournaments.view(id)).pause();
		assertThat(pause.mode()).isEqualTo(PauseMode.FREEZE);
		assertThat(pause.scope()).isEqualTo("site");
		// a tournament started while the site is paused starts no game
		UUID later = startedWith("later", "c", "d");
		assertThat(lastStart.launches).isEmpty();
		assertThat(view(tournaments.view(later)).pause().scope()).isEqualTo("site");

		// lifting the site's pause leaves the tournament's own
		Effects resumed = tournaments.resume(null, YOLO, T0);
		assertThat(resumed.freezes).containsExactly(new Effects.Freeze(game, Holding.FREE));
		assertThat(resumed.launches).hasSize(1);
		assertThat(view(tournaments.view(id)).pause().mode()).isEqualTo(PauseMode.DRAIN);
	}

	@Test
	void onlyAdminsPauseARegisteringOrRunningTournament() {
		UUID id = started("rules");

		assertThat(tournaments.pause(id, PauseMode.DRAIN, null, T0).failure().status()).isEqualTo(401);
		assertThat(tournaments.pause(id, PauseMode.DRAIN, BOB, T0).failure().status()).isEqualTo(403);
		assertThat(tournaments.pause(null, PauseMode.DRAIN, BOB, T0).failure().status()).isEqualTo(403);
		assertThat(tournaments.resume(id, BOB, T0).failure().status()).isEqualTo(403);
		assertThat(tournaments.pause(UUID.randomUUID(), PauseMode.DRAIN, YOLO, T0).failure().status()).isEqualTo(404);
		tournaments.cancel(id, YOLO, T0);
		assertThat(tournaments.pause(id, PauseMode.DRAIN, YOLO, T0).failure().status()).isEqualTo(409);
	}

	@Test
	void aGameHeldAcrossAStopStaysTheTournamentsRunningGame() {
		UUID id = started("held");
		GameSetup setup = lastStart.launches.getFirst().setup();
		tournaments.pause(id, PauseMode.FREEZE, YOLO, T0);
		tournaments.held(setup.id(), Held.WRITTEN);

		Effects stopped = tournaments.gameEnded(new FinishedGame(setup, null, Termination.ABORTED, "the server stops",
				List.of(), T0, T0, true, null, List.of(), true), T0);

		assertThat(stopped.launches).isEmpty();
		assertThat(view(tournaments.view(id)).games()).filteredOn(pairing -> setup.id().equals(pairing.gameId()))
			.singleElement()
			.satisfies(pairing -> assertThat(pairing.status()).isEqualTo(Pairing.Status.PLAYING));
	}

	private UUID started(String name) {
		return startedWith(name, "a", "b");
	}

	private UUID startedWith(String name, String... entrants) {
		tournaments.lobby(clients.connect(entrants).lobby(), T0);
		UUID id = view(tournaments.create(new TournamentSettings(name, Format.DOUBLE_ROUND_ROBIN, null, null, null,
				null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		for (String entrant : entrants) {
			assertThat(tournaments.enter(id, YOLO, null, entrant, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, YOLO, T0);
		assertThat(lastStart.failure()).isNull();
		return id;
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
