package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Whose engines may join a tournament by auto-join (F41): the owner's from the same client, from others, other users'. */
class EngineJoinTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-15T08:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final AutoJoin ANY = new AutoJoin(null, null, null, null, null, null, null, null);

	private static final List<EngineJoin> SAME_CLIENT = List.of(EngineJoin.SAME_CLIENT, EngineJoin.OTHER_USERS);

	private static final List<EngineJoin> OTHER_CLIENTS = List.of(EngineJoin.OTHER_CLIENTS, EngineJoin.OTHER_USERS);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void aNewTournamentLetsInOnlyOtherUsersAndOneStoredBeforeLetsInEveryone() {
		assertThat(settings("New", List.of(), 2, null).withDefaults(PROPERTIES).engineJoin())
			.containsExactly(EngineJoin.OTHER_USERS);
		assertThat(settings("Old", List.of(), 2, null).engineJoins()).containsExactlyElementsOf(EngineJoin.ALL);
		// the order and repeats of a request do not matter
		assertThat(settings("Both", List.of(), 2,
				List.of(EngineJoin.OTHER_USERS, EngineJoin.SAME_CLIENT, EngineJoin.OTHER_USERS))
			.withDefaults(PROPERTIES)
			.engineJoin()).containsExactly(EngineJoin.SAME_CLIENT, EngineJoin.OTHER_USERS);
		Effects empty = tournaments.create(settings("Nobody", List.of(), 2, List.of()), ALICE, T0);
		assertRefused(empty, 400);
		assertThat(empty.failure().field()).isEqualTo("engineJoin");
	}

	@Test
	void byDefaultAutoJoinLeavesTheOwnersEnginesOutButTheOwnerAddsThemByHand() {
		clients.connect("alice/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("alice/laptop", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("bob/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf"));
		lobby();

		// an engine slot, an entry and a filler of the owner are never refused for the choice
		UUID id = create(ALICE, settings("Mine", List.of(engine("alice/pc", "sf")), 5, null));
		assertOk(tournaments.enter(id, ALICE, "open", "alice/laptop", "sf", T0));
		assertOk(tournaments.addFiller(id, ALICE, "alice/laptop", "lc0", T0));
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::client)
			.containsOnly("bob/pc", "carol/box");
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		// a user other than the owner still brings several engines (F30)
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0));

		TournamentView started = view(tournaments.start(id, ALICE, T0));

		assertThat(started.entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("alice/pc/sf", "alice/laptop/sf", "alice/laptop/lc0", "bob/pc/sf", "bob/pc/lc0",
					"carol/box/sf");
	}

	@Test
	void sameClientLetsAutoJoinAddTheOwnersEnginesOnlyFromTheClientAlreadyIn() {
		clients.connect("alice/pc", Fakes.limits(3, 3), auto("sf"), auto("lc0"), auto("komodo"));
		clients.connect("alice/laptop", Fakes.ONE_GAME, auto("sf"));
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf"));
		lobby();

		UUID id = create(ALICE, settings("One machine", List.of(engine("alice/pc", "sf")), 3, SAME_CLIENT));

		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::client)
			.containsOnly("alice/pc", "bob/pc");
		TournamentView started = view(tournaments.start(id, ALICE, T0));
		assertThat(started.entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("alice/pc/sf", "alice/pc/lc0", "alice/pc/komodo", "bob/pc/sf");
	}

	@Test
	void sameClientKeepsTheDrawOnTheClientOfTheOwnersFirstDrawnEngine() {
		clients.connect("alice/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("alice/laptop", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		lobby();

		UUID id = create(ALICE, settings("Test", List.of(), 4, List.of(EngineJoin.SAME_CLIENT)));

		TournamentView started = view(tournaments.start(id, ALICE, T0));
		assertThat(started.entries()).hasSize(2);
		assertThat(started.entries()).extracting(EntryView::client).containsOnly(started.entries().get(0).client());
	}

	@Test
	void theOwnersFillerCountsAsAlreadyInForAutoJoin() {
		clients.connect("alice/pc", Fakes.ONE_GAME, auto("sf"));
		clients.connect("alice/pi", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		lobby();
		UUID id = create(ALICE, settings("Machines", List.of(engine("alice/pc", "sf")), 3, OTHER_CLIENTS));
		assertOk(tournaments.addFiller(id, ALICE, "alice/pi", "sf", T0));

		// the filler itself may stay listed; a second engine of its client is not
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::engine).doesNotContain("lc0");
		assertThat(view(tournaments.start(id, ALICE, T0)).entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("alice/pc/sf", "alice/pi/sf");
	}

	@Test
	void otherClientsLetsAutoJoinAddOneOfTheOwnersEnginesPerFurtherClient() {
		clients.connect("alice/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("alice/laptop", Fakes.ONE_GAME, auto("sf"));
		clients.connect("alice/pi", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf"));
		lobby();

		UUID id = create(ALICE, settings("Machines", List.of(engine("alice/pc", "sf")), 5, OTHER_CLIENTS));
		assertOk(tournaments.enter(id, ALICE, "open", "alice/laptop", "sf", T0));
		// a second engine of a client by hand is the owner's choice
		assertOk(tournaments.addFiller(id, ALICE, "alice/pc", "lc0", T0));
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::client)
			.containsOnly("alice/pi", "bob/pc");

		TournamentView started = view(tournaments.start(id, ALICE, T0));

		// the draw takes only one of alice/pi's two engines and leaves the last open slot free
		assertThat(started.entries()).extracting(EntryView::client)
			.containsExactlyInAnyOrder("alice/pc", "alice/pc", "alice/laptop", "alice/pi", "bob/pc");
	}

	@Test
	void theOwnersFillersAllEnterWhateverTheChoice() {
		clients.connect("alice/pc", Fakes.ONE_GAME, auto("sf"));
		clients.connect("alice/laptop", Fakes.ONE_GAME, Fakes.engine("sf", "sf 1", 8, true));
		clients.connect("alice/pi", Fakes.ONE_GAME, Fakes.engine("sf", "sf 1", 8, true));
		lobby();
		UUID id = create(ALICE, settings("Fillers", List.of(engine("alice/pc", "sf")), 4, null));
		assertOk(tournaments.addFiller(id, ALICE, "alice/laptop", "sf", T0));
		assertOk(tournaments.addFiller(id, ALICE, "alice/pi", "sf", T0));

		TournamentView started = view(tournaments.start(id, ALICE, T0));

		assertThat(started.entries()).extracting(EntryView::client)
			.containsExactlyInAnyOrder("alice/pc", "alice/laptop", "alice/pi");
	}

	@Test
	void withoutOtherUsersAutoJoinTakesOnlyTheOwnersEnginesAndOthersStillEnterByHand() {
		clients.connect("alice/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("alice/laptop", Fakes.ONE_GAME, auto("sf"));
		clients.connect("bob/pc", Fakes.limits(2, 2), auto("sf"), auto("lc0"));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf"));
		lobby();
		List<EngineJoin> mine = List.of(EngineJoin.SAME_CLIENT, EngineJoin.OTHER_CLIENTS);

		// open and invited slots stay possible: the choice binds only auto-join
		assertOk(tournaments.create(settings("Invited", List.of(user("bob")), 2, mine), ALICE, T0));
		UUID id = create(ALICE, settings("Test", List.of(), 4, mine));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::client)
			.containsOnly("alice/pc", "alice/laptop");

		assertThat(view(tournaments.start(id, ALICE, T0)).entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("bob/pc/sf", "alice/pc/sf", "alice/pc/lc0", "alice/laptop/sf");
	}

	@Test
	void aChangeIsNeverRefusedForTheEntriesAndAChangeWithoutTheChoiceKeepsIt() {
		clients.connect("alice/pc", Fakes.ONE_GAME, auto("sf"));
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf"));
		lobby();
		UUID id = create(ALICE, settings("Mixed", List.of(), 2, EngineJoin.ALL));
		assertOk(tournaments.enter(id, ALICE, "open", "alice/pc", "sf", T0));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));

		assertOk(tournaments.update(id, settings("Mixed", List.of(), 2, EngineJoin.DEFAULT), ALICE, T0));
		Effects onlyMine = tournaments.update(id, settings("Mixed", List.of(), 2, List.of(EngineJoin.SAME_CLIENT)),
				ALICE, T0);
		assertThat(view(onlyMine).entries()).hasSize(2);

		Effects renamed = tournaments.update(id, settings("Mixed cup", List.of(), 2, null), ALICE, T0);
		assertThat(view(renamed).settings().engineJoin()).containsExactly(EngineJoin.SAME_CLIENT);
		assertThat(view(renamed).entries()).hasSize(2);
	}

	@Test
	void anInvitedSlotForTheOwnerIsLeftToTheOwnerByDefault() {
		clients.connect("alice/pc", Fakes.ONE_GAME, auto("sf"));
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf"));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf"));
		lobby();
		UUID id = create(ALICE, settings("Me too", List.of(user("alice")), 2, null));

		TournamentView started = view(tournaments.start(id, ALICE, T0));

		assertThat(started.entries()).extracting(EntryView::client).containsExactlyInAnyOrder("bob/pc", "carol/box");
	}

	@Test
	void yoloModeHasNoOwnerToKeepOut() {
		clients.connect("yolo/a", Fakes.ONE_GAME, Fakes.engine("sf", "sf 1", 8, true));
		clients.connect("yolo/b", Fakes.ONE_GAME, Fakes.engine("sf", "sf 1", 8, true));
		lobby();
		UUID id = create(Account.YOLO, settings("Yolo", List.of(), 2, null));

		assertOk(tournaments.enter(id, Account.YOLO, "open", "yolo/a", "sf", T0));
		assertOk(tournaments.enter(id, Account.YOLO, "open", "yolo/b", "sf", T0));
	}

	private static EngineDescription auto(String name) {
		EngineDescription engine = Fakes.engine(name, name + " 1", 8, true);
		return new EngineDescription(engine.name(), engine.idName(), engine.idAuthor(), engine.options(),
				engine.threads(), engine.hashMb(), ANY, null, Fakes.FOOTPRINT);
	}

	private void lobby() {
		tournaments.lobby(clients.lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		Effects created = tournaments.create(settings, owner, T0);
		assertOk(created);
		return view(created).id();
	}

	private static TournamentSettings settings(String name, List<Slot> slots, int openSlots, List<EngineJoin> join) {
		return new TournamentSettings(name, null, null, null, null, null, null, slots, openSlots, null, null, null,
				List.of(), null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
				null, join);
	}

	private static Slot engine(String client, String engine) {
		return new Slot(null, new Slot.EngineRef(client, engine), null);
	}

	private static Slot user(String name) {
		return new Slot(null, null, name);
	}

	private static TournamentView view(Effects effects) {
		assertOk(effects);
		return (TournamentView) effects.reply();
	}

	private static void assertOk(Effects effects) {
		assertThat(effects.failure()).as("no failure").isNull();
	}

	private static void assertRefused(Effects effects, int status) {
		assertThat(effects.failure()).as("a failure").isNotNull();
		assertThat(effects.failure().status()).as(effects.failure().reason()).isEqualTo(status);
	}

}
