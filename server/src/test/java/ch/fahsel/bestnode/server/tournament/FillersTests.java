package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Engines a user offers for free open slots at the start, before auto-join (F30), on the state machine. */
class FillersTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-14T20:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final AutoJoin ANY = new AutoJoin(null, null, null, null, null, null, null, null);

	private static final Limits ROOMY = new Limits(8, 800, 100);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void onlyAUserWithAnEntryJoinsAsFillerAndOnlyWhereThereAreOpenSlots() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"), plain("berserk"));
		lobby();
		UUID id = create(ALICE, settings("Open", 3, false));

		Effects first = tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0);
		assertRefused(first, 422);
		assertThat(first.failure().reason()).contains("enter an engine first");
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		Effects added = tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0);

		TournamentView view = view(added);
		assertThat(view.fillers()).extracting(Filler::entrant).containsExactly("bob/pc/lc0");
		assertThat(added.writes).filteredOn(Effects.SaveFiller.class::isInstance).hasSize(1);
		assertThat(added.events).filteredOn(event -> event.type().equals(TournamentEvent.FILLERS)).hasSize(1);
		// the same engine twice, an engine already entered, another user's client
		assertRefused(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0), 409);
		assertRefused(tournaments.addFiller(id, BOB, "bob/pc", "sf", T0), 422);
		assertRefused(tournaments.addFiller(id, CAROL, "bob/pc", "berserk", T0), 403);

		// a tournament without open slots keeps Ask
		UUID closed = create(ALICE, new TournamentSettings("Closed", null, null, null, null, null, null,
				List.of(new Slot(null, null, "bob"), new Slot(null, null, "carol")), 0, null, null));
		assertOk(tournaments.enter(closed, BOB, "0", "bob/pc", "sf", T0));
		Effects noOpen = tournaments.addFiller(closed, BOB, "bob/pc", "lc0", T0);
		assertRefused(noOpen, 422);
		assertThat(noOpen.failure().reason()).contains("no open slots");
	}

	@Test
	void aFillerTakesNoSlotBeforeTheStart() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"));
		clients.connect("carol/box", ROOMY, plain("sf"));
		lobby();
		UUID id = create(ALICE, settings("Two open", 2, false));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0));

		assertOk(tournaments.enter(id, CAROL, "open", "carol/box", "sf", T0));
		TournamentView view = view(tournaments.start(id, ALICE, T0));

		// carol took the last open slot by hand: bob's filler is left over and dropped
		assertThat(view.entries()).extracting(EntryView::id).containsExactly("bob/pc/sf", "carol/box/sf");
		assertThat(view.fillers()).isEmpty();
	}

	@Test
	void atTheStartFillersComeBeforeEnginesThatJoinByThemselves() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"), plain("berserk"));
		clients.connect("carol/box", ROOMY, auto("sf", ANY));
		clients.connect("dave/pi", ROOMY, auto("sf", ANY));
		lobby();
		UUID id = create(ALICE, settings("Four open", 4, null));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "berserk", T0));

		Effects started = tournaments.start(id, ALICE, T0);

		TournamentView view = view(started);
		assertThat(view.entries()).hasSize(4);
		// by hand, then the fillers in the order offered, then one engine that joined by itself
		assertThat(view.entries().subList(0, 3)).extracting(EntryView::id)
			.containsExactly("bob/pc/sf", "bob/pc/lc0", "bob/pc/berserk");
		assertThat(view.entries().subList(0, 3)).noneMatch(EntryView::auto);
		assertThat(view.entries().get(3).auto()).isTrue();
		assertThat(view.entries().get(3).client()).isIn("carol/box", "dave/pi");
		assertThat(view.fillers()).isEmpty();
		assertThat(started.writes).filteredOn(Effects.DeleteFiller.class::isInstance).hasSize(2);
	}

	@Test
	void fillersAreSharedEvenlyAndWorkWithAutoJoinOff() {
		clients.connect("bob/pc", ROOMY, plain("b1"), plain("b2"), plain("b3"), plain("b4"));
		clients.connect("carol/box", ROOMY, plain("c1"), plain("c2"), plain("c3"));
		lobby();
		UUID id = create(ALICE, settings("Shared", 6, false));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "b1", T0));
		assertOk(tournaments.enter(id, CAROL, "open", "carol/box", "c1", T0));
		for (String engine : List.of("b2", "b3", "b4")) {
			assertOk(tournaments.addFiller(id, BOB, "bob/pc", engine, T0));
		}
		for (String engine : List.of("c2", "c3")) {
			assertOk(tournaments.addFiller(id, CAROL, "carol/box", engine, T0));
		}

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		// 4 free open slots: two each; bob's b4 is left over
		assertThat(view.entries()).extracting(EntryView::id)
			.containsExactlyInAnyOrder("bob/pc/b1", "carol/box/c1", "bob/pc/b2", "bob/pc/b3", "carol/box/c2",
					"carol/box/c3");
	}

	@Test
	void aFillerWhoseClientIsAwayOrNoLongerFitsIsLeftOut() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"));
		clients.connect("bob/laptop", ROOMY, plain("berserk"));
		clients.connect("carol/box", ROOMY, plain("sf"));
		lobby();
		UUID id = create(ALICE, settings("Away", 4, false));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		assertOk(tournaments.enter(id, CAROL, "open", "carol/box", "sf", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/laptop", "berserk", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0));
		tournaments.lobby(clients.disconnect("bob/laptop").lobby(), T0);

		TournamentView view = view(tournaments.start(id, ALICE, T0));

		assertThat(view.entries()).extracting(EntryView::id)
			.containsExactly("bob/pc/sf", "carol/box/sf", "bob/pc/lc0");
		assertThat(view.fillers()).isEmpty();
	}

	@Test
	void theUserWhoOfferedItOrTheOwnerTakesAFillerBack() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"), plain("berserk"));
		clients.connect("carol/box", ROOMY, plain("sf"));
		lobby();
		UUID id = create(ALICE, settings("Back", 4, false));
		assertOk(tournaments.enter(id, BOB, "open", "bob/pc", "sf", T0));
		assertOk(tournaments.enter(id, CAROL, "open", "carol/box", "sf", T0));
		List<Filler> fillers = view(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0)).fillers();
		fillers = view(tournaments.addFiller(id, BOB, "bob/pc", "berserk", T0)).fillers();

		assertRefused(tournaments.removeFiller(id, fillers.get(0).id(), CAROL), 403);
		Effects taken = tournaments.removeFiller(id, fillers.get(0).id(), BOB);
		assertThat(view(taken).fillers()).extracting(Filler::entrant).containsExactly("bob/pc/berserk");
		assertThat(taken.writes).filteredOn(Effects.DeleteFiller.class::isInstance).hasSize(1);
		assertOk(tournaments.removeFiller(id, fillers.get(1).id(), ALICE));
		assertThat(view(tournaments.view(id)).fillers()).isEmpty();
		assertRefused(tournaments.removeFiller(id, fillers.get(1).id(), ALICE), 404);
	}

	@Test
	void aFillerGoesWhenItsEngineEntersOrTheOpenSlotsGo() {
		clients.connect("bob/pc", ROOMY, plain("sf"), plain("lc0"), plain("berserk"));
		lobby();
		UUID id = create(ALICE, new TournamentSettings("Mixed", null, null, null, null, null, null,
				List.of(new Slot(null, null, "bob"), new Slot(null, null, "bob")), 2, null, null));
		assertOk(tournaments.enter(id, BOB, "0", "bob/pc", "sf", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "lc0", T0));
		assertOk(tournaments.addFiller(id, BOB, "bob/pc", "berserk", T0));

		// lc0 enters bob's second invited slot by hand: it is no longer a filler
		Effects entered = tournaments.enter(id, BOB, "1", "bob/pc", "lc0", T0);
		assertThat(view(entered).fillers()).extracting(Filler::entrant).containsExactly("bob/pc/berserk");
		// the owner takes the open slots away: the fillers go with them
		Effects closed = tournaments.update(id, new TournamentSettings("Mixed", null, null, null, null, null, null,
				view(entered).settings().slots(), 0, null, null), ALICE, T0, null);
		assertThat(view(closed).fillers()).isEmpty();
		assertThat(closed.writes).filteredOn(Effects.DeleteFiller.class::isInstance).hasSize(1);
	}

	private static EngineDescription plain(String name) {
		return Fakes.engine(name, name + " 1", 8, true);
	}

	private static EngineDescription auto(String name, AutoJoin criteria) {
		EngineDescription engine = Fakes.engine(name, name + " 1", 8, true);
		return new EngineDescription(engine.name(), engine.idName(), engine.idAuthor(), engine.options(), engine.threads(),
				engine.hashMb(), criteria, null, Fakes.FOOTPRINT);
	}

	private void lobby() {
		tournaments.lobby(clients.lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		Effects created = tournaments.create(settings, owner, T0);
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
}
