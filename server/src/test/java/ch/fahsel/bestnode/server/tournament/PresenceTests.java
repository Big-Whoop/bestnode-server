package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** What the tournaments hold of the engines for the online overview (F43). */
class PresenceTests {

	private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), new TournamentProperties(64),
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients().connect("a", "b", "c");

	@Test
	void entriesBeforeTheStartReserveNothing() {
		tournaments.lobby(clients.lobby(), T0);
		UUID id = tournament("Sunday Rapid");

		Presence presence = presence();

		assertThat(presence.reservations()).isEmpty();
		assertThat(presence.entered()).extracting(entry -> entry.tournament().name(), Presence.Entered::client)
			.containsExactlyInAnyOrder(tuple("Sunday Rapid", "a"), tuple("Sunday Rapid", "b"), tuple("Sunday Rapid", "c"));
		assertThat(presence.entered()).allSatisfy(entry -> assertThat(entry.tournament().id()).isEqualTo(id));
	}

	@Test
	void anEntryWithoutAGameReservesOneGameOnItsClientAndSaysWhatItWaitsFor() {
		tournaments.lobby(clients.lobby(), T0);
		UUID id = tournament("Blitz Cup");

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(start.launches).hasSize(1);
		GameSetup game = start.launches.getFirst().setup();
		String waiting = List.of("a", "b", "c")
			.stream()
			.filter(client -> !client.equals(game.white().client()) && !client.equals(game.black().client()))
			.findFirst()
			.orElseThrow();
		Presence presence = presence();
		assertThat(presence.reservations()).singleElement().satisfies(reservation -> {
			assertThat(reservation.client()).isEqualTo(waiting);
			assertThat(reservation.tournament().name()).isEqualTo("Blitz Cup");
			assertThat(reservation.footprint()).isEqualTo(Fakes.FOOTPRINT);
			assertThat(reservation.waitsFor()).isEqualTo("opponent-playing");
		});
		assertThat(presence.used().get(game.white().client())).isEqualTo(Fakes.FOOTPRINT);
		assertThat(presence.used().get(waiting)).isEqualTo(new Footprint(0, 0));
		assertThat(presence.entered()).isEmpty();
		assertThat(presence.absences()).isEmpty();
	}

	@Test
	void anEntryWhoseClientIsGoneIsAwayWithTheGamesItPlaysWithoutIt() {
		tournaments.lobby(clients.lobby(), T0);
		UUID id = tournament("Blitz Cup");
		GameSetup game = tournaments.start(id, YOLO, T0).launches.getFirst().setup();
		String gone = game.white().client();

		tournaments.lobby(clients.disconnect(gone).lobby(), T0.plusSeconds(60));

		Presence presence = presence();
		assertThat(presence.absences()).singleElement().satisfies(absence -> {
			assertThat(absence.client()).isEqualTo(gone);
			assertThat(absence.tournament().id()).isEqualTo(id);
			assertThat(absence.games()).containsExactly(game.id());
			assertThat(absence.since()).isEqualTo(T0.plusSeconds(60));
		});
		assertThat(presence.reservations()).noneMatch(reservation -> reservation.client().equals(gone));
	}

	private UUID tournament(String name) {
		var settings = new TournamentSettings(name, null, null, null, null, false, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, null);
		var created = tournaments.create(settings, YOLO, T0);
		assertThat(created.failure()).isNull();
		UUID id = ((TournamentView) created.reply()).id();
		for (String client : List.of("a", "b", "c")) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}
		return id;
	}

	private Presence presence() {
		return (Presence) tournaments.presence().reply();
	}
}
