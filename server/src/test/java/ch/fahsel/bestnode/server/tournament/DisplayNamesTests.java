package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Entries shown by the names their engines announce (F23, ADR 0034), on the state machine. */
class DisplayNamesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-14T10:00:00Z");

	private static final Limits DEFAULTS = Fakes.limits(2, 1);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void anEntryIsShownByTheNameItsEngineAnnounces() {
		tournaments.lobby(clients.connect("peter/ryzen", DEFAULTS, named("k7m2q9xd", "Halogen 16.0.0", null))
			.connect("anna/laptop", DEFAULTS, named("sf", "Stockfish 17.1", "Fishy"))
			.lobby(), T0);
		UUID id = create();
		enter(id, "peter/ryzen", "k7m2q9xd");
		enter(id, "anna/laptop", "sf");

		assertThat(view(tournaments.view(id)).entries()).extracting(EntryView::id, EntryView::displayName)
			.containsExactly(tuple("peter/ryzen/k7m2q9xd", "Halogen 16.0.0"),
					tuple("anna/laptop/sf", "Fishy"));
	}

	@Test
	void aRenamedEngineRenamesItsEntryButKeepsItInTheTournament() {
		tournaments.lobby(clients.connect("peter/ryzen", DEFAULTS, named("k7m2q9xd", "Integral v8", null))
			.connect("anna/laptop", DEFAULTS, named("sf", "Stockfish 17.1", null))
			.lobby(), T0);
		UUID id = create();
		enter(id, "peter/ryzen", "k7m2q9xd");
		enter(id, "anna/laptop", "sf");
		tournaments.start(id, YOLO, T0);

		Effects renamed = tournaments.lobby(
				clients.connect("peter/ryzen", DEFAULTS, named("k7m2q9xd", "Integral v8", "Integral (MultiPV 2)"))
					.lobby(),
				T0.plusSeconds(60));

		assertThat(renamed.writes).anyMatch(write -> write instanceof Effects.SaveEntry(UUID tournament, Entry entry)
				&& entry.id().equals("peter/ryzen/k7m2q9xd") && entry.displayName().equals("Integral (MultiPV 2)"));
		assertThat(renamed.events).anyMatch(event -> event.data() instanceof EntryView entry
				&& entry.id().equals("peter/ryzen/k7m2q9xd") && entry.displayName().equals("Integral (MultiPV 2)")
				&& entry.status().equals("active"));
		assertThat(view(tournaments.view(id)).entries()).filteredOn(entry -> entry.id().equals("peter/ryzen/k7m2q9xd"))
			.singleElement()
			.satisfies(entry -> {
				assertThat(entry.status()).isEqualTo("active");
				assertThat(entry.displayName()).isEqualTo("Integral (MultiPV 2)");
			});
	}

	@Test
	void anEntryFromBeforeTheDisplayNameIsShownByItsIdNameThenItsKey() {
		var withIdName = new Entry("c", "sf", "Stockfish 17", 1, Entry.Status.ACTIVE, null, null, T0, null);
		var withKeyOnly = new Entry("c", "sf", null, 2, Entry.Status.ACTIVE, null, null, T0, null);
		var unbound = new Entry("c", null, null, 3, Entry.Status.ACTIVE, null, null, T0, null);

		assertThat(withIdName.shownName()).isEqualTo("Stockfish 17");
		assertThat(withKeyOnly.shownName()).isEqualTo("sf");
		assertThat(unbound.shownName()).isEqualTo("c");
		assertThat(withIdName.renamed("Fishy").shownName()).isEqualTo("Fishy");
	}

	private static EngineDescription named(String key, String idName, String displayName) {
		EngineDescription engine = Fakes.engine(key, idName, 500, true);
		return new EngineDescription(engine.name(), engine.idName(), engine.idAuthor(), engine.options(), null,
				null, null, displayName, Fakes.FOOTPRINT);
	}

	private void enter(UUID id, String client, String engine) {
		assertThat(tournaments.enter(id, YOLO, null, client, engine, T0).failure()).isNull();
	}

	private UUID create() {
		return view(tournaments.create(new TournamentSettings("t", null, null, null, null, false, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
