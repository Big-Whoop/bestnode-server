package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Engines that join tournaments by themselves at the start (F21), on the state machine. */
class AutoJoinTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-13T22:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final AutoJoin ANY = new AutoJoin(null, null, null, null, null, null, null, null);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void freeOpenSlotsAreSharedAmongTheUsersAtTheStart() {
		clients.connect("bob/pc", Fakes.limits(2, 2), auto("sf", ANY), auto("lc0", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("dave/pi", Fakes.ONE_GAME, Fakes.engine("sf", "sf 17", 8, true));
		lobby();
		UUID id = create(ALICE, settings("Open", 4, null));

		Effects started = tournaments.start(id, ALICE, T0);

		TournamentView view = view(started);
		assertThat(view.status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(view.entries()).hasSize(3).allSatisfy(entry -> {
			assertThat(entry.auto()).isTrue();
			assertThat(entry.slot()).isEqualTo(Entry.OPEN);
		});
		// each user gets one first; bob's client carries a second (F30)
		assertThat(view.entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("bob/pc/sf", "bob/pc/lc0", "carol/box/sf");
		assertThat(view.entries().subList(0, 2)).extracting(EntryView::client)
			.containsExactlyInAnyOrder("bob/pc", "carol/box");
		// the empty open slot is dropped, the entries stored as auto
		assertThat(view.settings().openSlots()).isEqualTo(3);
		assertThat(started.writes).filteredOn(Effects.SaveEntry.class::isInstance)
			.map(write -> ((Effects.SaveEntry) write).entry())
			.allSatisfy(entry -> assertThat(entry.auto()).isTrue())
			.hasSize(3);
		assertThat(view.autoJoinCandidates()).isEmpty();
	}

	@Test
	void tenOpenSlotsGoFourThreeThreeToThreeUsers() {
		for (String user : List.of("bob", "carol", "dave")) {
			clients.connect(user + "/pc", new Limits(8, 800, 100), auto("a", ANY), auto("b", ANY), auto("c", ANY),
					auto("d", ANY), auto("e", ANY));
		}
		lobby();
		UUID id = create(ALICE, settings("Ten", 10, null));

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		assertThat(view.entries()).hasSize(10);
		assertThat(view.entries().stream()
			.collect(java.util.stream.Collectors.groupingBy(EntryView::client, java.util.stream.Collectors.counting()))
			.values()).containsExactlyInAnyOrder(4L, 3L, 3L);
	}

	@Test
	void entriesMadeByHandComeFirstAndKeepTheirSlots() {
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("dave/pi", Fakes.ONE_GAME, auto("sf", ANY));
		lobby();
		UUID id = create(ALICE, settings("Two open", 2, null));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		assertThat(view.entries()).hasSize(2);
		assertThat(view.entries().getFirst().id()).isEqualTo("bob/pc/sf");
		assertThat(view.entries().getFirst().auto()).isFalse();
		assertThat(view.entries().get(1).auto()).isTrue();
		assertThat(view.entries().get(1).client()).isIn("carol/box", "dave/pi");
	}

	@Test
	void theGamesOfAnEntryThatJoinedByItselfAreMarkedForItsClient() {
		clients.connect("bob/pc", Fakes.ONE_GAME, Fakes.engine("sf", "sf 17", 8, true));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		lobby();
		UUID id = create(ALICE, settings("Mixed", 2, null));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));

		Effects started = tournaments.start(id, ALICE, T0);

		// the assign of carol's seat tells her client to count the game against its auto-join share (F22)
		assertOk(started);
		assertThat(started.launches).singleElement().satisfies(launch -> {
			var players = List.of(launch.setup().white(), launch.setup().black());
			assertThat(players).filteredOn(player -> player.client().equals("carol/box"))
				.singleElement()
				.satisfies(player -> assertThat(player.autoJoined()).isTrue());
			assertThat(players).filteredOn(player -> player.client().equals("bob/pc"))
				.singleElement()
				.satisfies(player -> assertThat(player.autoJoined()).isFalse());
		});
	}

	@Test
	void anInvitedUsersEmptySlotIsFilledWithTheirOwnEngine() {
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("alice/pc", Fakes.ONE_GAME, Fakes.engine("own", "own 1", 8, true));
		lobby();
		UUID id = create(ALICE, new TournamentSettings("Invited", null, null, null, null, null, null,
				List.of(new Slot(null, new Slot.EngineRef("alice/pc", "own"), null), new Slot(null, null, "bob")), 0, null,
				null));

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		assertThat(view.entries()).extracting(EntryView::id).containsExactly("alice/pc/own", "bob/pc/sf");
		assertThat(view.entries().get(1).auto()).isTrue();
		assertThat(view.entries().get(1).slot()).isEqualTo(view.settings().slots().get(1).id());
	}

	@Test
	void aGauntletGetsItsFieldFromAutoJoinAndNeverAChallenger() {
		clients.connect("alice/pc", Fakes.ONE_GAME, Fakes.engine("own", "own 1", 8, true));
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("dave/pi", Fakes.ONE_GAME, auto("sf", ANY));
		lobby();
		// alice's engine is the challenger; bob is invited as a second challenger but enters nothing by hand
		UUID id = create(ALICE, new TournamentSettings("Me against everyone", Format.GAUNTLET, null, null, null, null,
				null, List.of(new Slot(null, new Slot.EngineRef("alice/pc", "own"), null, true),
						new Slot(null, null, "bob", true)),
				2, null, null, null, List.of(), null, null, null, null, null, null, null, null, true));

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		assertThat(view.status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(view.entries()).hasSize(3);
		assertThat(view.entries().getFirst().id()).isEqualTo("alice/pc/own");
		assertThat(view.entries().subList(1, 3)).allSatisfy(entry -> {
			assertThat(entry.auto()).isTrue();
			assertThat(entry.slot()).isEqualTo(Entry.OPEN);
		});
		// bob's challenger slot stays empty and is dropped: an engine that joins by itself is never a challenger
		assertThat(view.settings().slots()).hasSize(1);
		assertThat(view.games()).allSatisfy(pairing -> assertThat(List.of(pairing.white(), pairing.black()))
			.contains("alice/pc/own"));
	}

	@Test
	void anEditThatLeavesOutAutoJoinKeepsItAsStored() {
		UUID off = create(ALICE, settings("Off", 2, false));
		assertThat(view(tournaments.update(off, settings("Still off", 2, null), ALICE, T0)).settings().autoJoin())
			.isFalse();
		UUID on = create(ALICE, settings("On", 2, null));
		assertThat(view(tournaments.update(on, settings("Still on", 2, null), ALICE, T0)).settings().autoJoin())
			.isTrue();
		assertThat(view(tournaments.update(on, settings("Now off", 2, false), ALICE, T0)).settings().autoJoin())
			.isFalse();
	}

	@Test
	void withAutoJoinOffOrWithoutCriteriaTheStartIsAsBefore() {
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("dave/pi", Fakes.ONE_GAME, Fakes.engine("sf", "sf 17", 8, true));
		clients.connect("erin/mac", Fakes.ONE_GAME, Fakes.engine("sf", "sf 17", 8, true));
		lobby();
		UUID off = create(ALICE, settings("Off", 4, false));
		assertThat(view(tournaments.view(off)).autoJoinCandidates()).isEmpty();
		assertRefused(tournaments.start(off, ALICE, T0), 409);

		clients.disconnect("bob/pc").disconnect("carol/box");
		lobby();
		UUID none = create(ALICE, settings("None", 4, null));
		assertOk(tournaments.enter(none, new Account(UUID.randomUUID(), "dave", "d@example.org", false), "open", "dave/pi",
				"sf", T0));
		assertOk(tournaments.enter(none, new Account(UUID.randomUUID(), "erin", "e@example.org", false), "open", "erin/mac",
				"sf", T0));
		TournamentView view = view(tournaments.start(none, ALICE, T0));
		assertThat(view.entries()).noneMatch(EntryView::auto).hasSize(2);
	}

	@Test
	void aStartThatFailsLeavesNoEngineBehind() {
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		lobby();
		UUID id = create(ALICE, settings("Lonely", 4, null));

		Effects refused = tournaments.start(id, ALICE, T0);

		assertRefused(refused, 409);
		assertThat(refused.writes).noneMatch(Effects.SaveEntry.class::isInstance);
		assertThat(view(tournaments.view(id)).entries()).isEmpty();
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::entrant)
			.containsExactly("bob/pc/sf");
	}

	@Test
	void anEngineJoinsAsManyRunningTournamentsAsItsAutoJoinShareCarries() {
		clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY));
		clients.connect("dave/pi", Fakes.limits(2, 2), auto("sf", ANY));
		lobby();
		Account root = new Account(UUID.randomUUID(), "root", "root@example.org", true);
		UUID first = create(ALICE, settings("First", 3, null));
		assertOk(tournaments.start(first, ALICE, T0));

		UUID second = create(root, settings("Second", 3, null));

		// bob's and carol's one thread is reserved for the first tournament, dave has a second (F22)
		assertThat(view(tournaments.view(second)).autoJoinCandidates()).extracting(Candidate::entrant)
			.containsExactly("dave/pi/sf");
	}

	@Test
	void anEntryMadeByHandCountsAgainstTheLimitsButNotAgainstTheShare() {
		// two threads, one of them for auto-join
		clients.connect("bob/pc", new Limits(2, 200, 50), auto("sf", ANY));
		clients.connect("carol/box", Fakes.ONE_GAME, Fakes.engine("sf", "sf 17", 8, true));
		lobby();
		Account root = new Account(UUID.randomUUID(), "root", "root@example.org", true);
		UUID first = create(ALICE, settings("By hand", 2, false));
		assertOk(tournaments.enter(first, BOB, "open", "bob/pc", "sf", T0));
		assertOk(tournaments.enter(first, new Account(UUID.randomUUID(), "carol", "c@example.org", false), "open",
				"carol/box", "sf", T0));
		assertOk(tournaments.start(first, ALICE, T0));

		UUID second = create(root, settings("Second", 3, null));

		assertThat(view(tournaments.view(second)).autoJoinCandidates()).extracting(Candidate::entrant)
			.containsExactly("bob/pc/sf");
	}

	@Test
	void thePickOfAClientDecidesWhichOfItsMatchingEnginesJoins() {
		Account root = new Account(UUID.randomUUID(), "root", "root@example.org", true);
		clients.connect("bob/pc", new Limits(8, 800, 100, Limits.AutoJoinPick.ROUND_ROBIN), auto("sf", ANY),
				auto("lc0", ANY), auto("berserk", ANY));
		clients.connect("carol/box", new Limits(8, 800, 100), auto("sf", ANY), auto("lc0", ANY));
		lobby();
		List<String> bobs = new ArrayList<>();
		List<String> carols = new ArrayList<>();

		for (int round = 0; round < 4; round++) {
			Account owner = round % 2 == 0 ? ALICE : root;
			UUID id = create(owner, settings("Round " + round, 2, null));
			TournamentView view = view(tournaments.start(id, owner, T0));
			view.entries().stream().filter(entry -> entry.client().equals("bob/pc")).forEach(entry -> bobs.add(entry.engine()));
			view.entries().stream().filter(entry -> entry.client().equals("carol/box")).forEach(entry -> carols.add(entry.engine()));
			assertOk(tournaments.cancel(id, owner, T0));
		}

		// bob goes round robin, carol takes her first matching engine every time
		assertThat(bobs).containsExactly("sf", "lc0", "berserk", "sf");
		assertThat(carols).containsOnly("sf").hasSize(4);
	}

	@Test
	void candidatesFollowTheConnectedEnginesOnTheStream() {
		lobby();
		UUID id = create(ALICE, settings("Watched", 4, null));
		assertThat(view(tournaments.view(id)).autoJoinCandidates()).isEmpty();

		Effects connected = tournaments.lobby(clients.connect("bob/pc", Fakes.ONE_GAME, auto("sf", ANY)).lobby(), T0);

		assertThat(connected.events).filteredOn(event -> event.type().equals(TournamentEvent.CANDIDATES))
			.singleElement()
			.satisfies(event -> assertThat(event.data()).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
				.containsExactly(new Candidate("bob", "bob/pc", "sf", "sf 1", "sf 1")));
		// nothing changed, nothing sent
		Effects again = tournaments.lobby(clients.lobby(), T0);
		assertThat(again.events).noneMatch(event -> event.type().equals(TournamentEvent.CANDIDATES));
		// criteria that no longer fit take it out
		Effects changed = tournaments.lobby(clients.connect("bob/pc", Fakes.ONE_GAME,
				auto("sf", new AutoJoin(null, null, 10, null, null, null, null, null))).lobby(), T0);
		assertThat(changed.events).filteredOn(event -> event.type().equals(TournamentEvent.CANDIDATES))
			.singleElement()
			.satisfies(event -> assertThat(event.data()).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
				.isEmpty());
	}

	@Test
	void aCandidateMustBeAbleToEnter() {
		// no MultiPV 4, two engines of a client that plays one at a time, a disconnected client
		clients.connect("bob/pc", Fakes.ONE_GAME, new EngineDescription("weak", "weak 1", "tests", List.of(), null, null, ANY, null, Fakes.FOOTPRINT));
		clients.connect("carol/box", Fakes.ONE_GAME, auto("sf", ANY), auto("lc0", ANY));
		lobby();
		UUID id = create(ALICE, new TournamentSettings("MultiPV", null, null, null, 4, null, null,
				List.of(new Slot(null, null, "carol"), new Slot(null, null, "carol")), 2, null, null));

		assertThat(view(tournaments.view(id)).autoJoinCandidates()).extracting(Candidate::entrant)
			.containsExactly("carol/box/sf", "carol/box/lc0");
		Effects started = tournaments.start(id, ALICE, T0);
		// carol's client lets only one of its engines play, so only one fills her slots: too few to start
		assertRefused(started, 409);
	}

	@Test
	void entriesMadeBeforeAutoJoinReadAsMadeByHand() {
		var entry = new Entry("bob/pc", "sf", "sf 1", 1, Entry.Status.ACTIVE, null, null, T0, Entry.OPEN);
		assertThat(entry.auto()).isFalse();
		assertThat(entry.withdrawn("gone", T0).auto()).isFalse();
		assertThat(new TournamentSettings("Old", null, null, null, null, null, null, List.of(), 2, null, null).autoJoins())
			.isFalse();
	}

	private static EngineDescription auto(String name, AutoJoin criteria) {
		EngineDescription engine = Fakes.engine(name, name + " 1", 8, true);
		return new EngineDescription(engine.name(), engine.idName(), engine.idAuthor(), engine.options(), engine.threads(), engine.hashMb(), criteria, null, Fakes.FOOTPRINT);
	}

	private void lobby() {
		tournaments.lobby(clients.lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		Effects created = tournaments.create(ownEnginesToo(settings), owner, T0);
		assertOk(created);
		return view(created).id();
	}

	private static TournamentSettings settings(String name, int openSlots, Boolean autoJoin) {
		return new TournamentSettings(name, null, null, null, null, null, null, List.of(), openSlots, null, null, null,
				List.of(), null, null, null, null, null, null, null, null, autoJoin);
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

	/** The owner's engines play in the owner's own tournaments here, as before F41. */
	private static TournamentSettings ownEnginesToo(TournamentSettings settings) {
		return settings.engineJoin() == null ? settings.withEngineJoin(EngineJoin.ALL) : settings;
	}

}
