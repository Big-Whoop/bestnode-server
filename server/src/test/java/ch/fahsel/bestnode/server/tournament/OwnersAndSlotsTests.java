package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Owners, slots, requests and visibility of tournaments (F05), on the state machine. */
class OwnersAndSlotsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-13T10:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void onlyTheOwnerOrAnAdminChangesStartsCancelsAndDeletes() {
		connect("alice/pc", "bob/pc", "carol/pc");
		assertRefused(tournaments.create(settings("Guests", List.of(), 2), null, T0), 401);
		UUID id = create(ALICE, settings("Cup", List.of(), 2));
		assertThat(view(tournaments.view(id)).owner()).isEqualTo("alice");

		assertRefused(tournaments.update(id, settings("Bob's", List.of(), 2), BOB, T0), 403);
		assertRefused(tournaments.delete(id, BOB), 403);
		assertRefused(tournaments.start(id, BOB, T0), 403);
		assertOk(tournaments.update(id, settings("Cup 2", List.of(), 2), ADMIN, T0));

		enter(id, BOB, "open", "bob/pc");
		enter(id, CAROL, "open", "carol/pc");
		assertOk(tournaments.start(id, ALICE, T0));
		assertRefused(tournaments.cancel(id, BOB, T0), 403);
		assertOk(tournaments.cancel(id, ADMIN, T0));
		UUID other = create(ALICE, settings("Other", List.of(), 0));
		assertOk(tournaments.delete(other, ADMIN));
	}

	@Test
	void ownersDeleteTournamentsBeforeTheStartAdminsInEveryState() {
		connect("alice/pc", "bob/pc", "carol/pc");
		UUID waiting = create(ALICE, settings("Waiting", List.of(), 2));
		assertOk(tournaments.delete(waiting, ALICE));

		UUID running = create(ALICE, settings("Running", List.of(), 2));
		enter(running, BOB, "open", "bob/pc");
		enter(running, CAROL, "open", "carol/pc");
		Effects started = tournaments.start(running, ALICE, T0);
		assertOk(started);
		assertThat(started.launches).isNotEmpty();
		Effects refused = tournaments.delete(running, ALICE);
		assertRefused(refused, 409);
		assertThat(refused.failure().reason()).contains("only an admin");
		assertRefused(tournaments.delete(running, BOB), 403);

		Effects deleted = tournaments.delete(running, ADMIN);
		assertOk(deleted);
		assertThat(deleted.aborts).as("its running games are stopped")
			.extracting(Effects.AbortGame::gameId)
			.containsExactlyInAnyOrderElementsOf(started.launches.stream().map(launch -> launch.setup().id()).toList());
		assertThat(deleted.writes).contains(new Effects.DeleteTournament(running));
		assertThat(deleted.events).anyMatch(event -> event.type().equals(TournamentEvent.DELETED));
		assertRefused(tournaments.view(running), 404);
		for (Effects.Launch launch : started.launches) {
			Effects ended = tournaments.gameEnded(new FinishedGame(launch.setup(), null, Termination.ABANDONED,
					"the tournament was deleted", List.of(), T0, T0, false), T0);
			assertThat(ended.writes).as("a stopped game of a deleted tournament is not stored").isEmpty();
		}

		UUID cancelled = create(ALICE, settings("Cancelled", List.of(), 2));
		enter(cancelled, BOB, "open", "bob/pc");
		enter(cancelled, CAROL, "open", "carol/pc");
		assertOk(tournaments.start(cancelled, ALICE, T0));
		assertOk(tournaments.cancel(cancelled, ALICE, T0));
		assertRefused(tournaments.delete(cancelled, ALICE), 409);
		assertOk(tournaments.delete(cancelled, ADMIN));
		assertThat(visible(ALICE)).isEmpty();
	}

	@Test
	void aStoppingGameOfADeletedTournamentHoldsItsClientsUntilItEnds() {
		Account dave = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);
		Account erin = new Account(UUID.randomUUID(), "erin", "erin@example.org", false);
		// room for two games each
		for (String name : List.of("dave/pc", "erin/pc")) {
			clients.connect(name, Fakes.limits(2, 2), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		UUID first = create(ADMIN, settings("First", List.of(), 2));
		UUID second = create(ADMIN, settings("Second", List.of(), 2));
		for (UUID id : List.of(first, second)) {
			enter(id, dave, "open", "dave/pc");
			enter(id, erin, "open", "erin/pc");
		}
		Effects started = tournaments.start(first, ADMIN, T0);
		assertThat(started.launches).hasSize(1);
		assertThat(tournaments.start(second, ADMIN, T0).launches).hasSize(1);
		assertOk(tournaments.delete(first, ADMIN));

		UUID third = create(ADMIN, settings("Third", List.of(), 2));
		enter(third, dave, "open", "dave/pc");
		enter(third, erin, "open", "erin/pc");
		Effects waiting = tournaments.start(third, ADMIN, T0.plusSeconds(1));
		assertOk(waiting);
		assertThat(waiting.launches).as("not while the stopped game still runs").isEmpty();
		assertThat(tournaments.tick(T0.plusSeconds(2)).launches).isEmpty();

		Effects ended = tournaments.gameEnded(new FinishedGame(started.launches.getFirst().setup(), null,
				Termination.ABANDONED, "the tournament was deleted", List.of(), T0, T0, false), T0.plusSeconds(3));
		assertThat(ended.launches).as("the clients are free once it has stopped").hasSize(1);
	}

	@Test
	void anOwnerRunsOneTournamentAtATimeAdminsToo() {
		connect("alice/pc", "bob/pc", "carol/pc", "root/pc");
		UUID first = create(ALICE, settings("First", List.of(), 2));
		UUID second = create(ALICE, settings("Second", List.of(), 2));
		UUID admins = create(ADMIN, settings("Admin's", List.of(), 2));
		for (UUID id : List.of(first, second, admins)) {
			enter(id, BOB, "open", "bob/pc");
			enter(id, CAROL, "open", "carol/pc");
		}
		assertOk(tournaments.start(first, ALICE, T0));

		Effects refused = tournaments.start(second, ALICE, T0);
		assertRefused(refused, 409);
		assertThat(refused.failure().reason()).contains("one tournament at a time");
		assertOk(tournaments.start(admins, ADMIN, T0));
		assertOk(tournaments.cancel(first, ALICE, T0));
		assertOk(tournaments.start(second, ALICE, T0));
	}

	@Test
	void engineSlotsAreTheOwnersEnginesAndEntriesAtOnce() {
		clients.connect("alice/pc", Fakes.limits(2, 1), Fakes.engine("sf", "sf 17", 8, true),
				Fakes.engine("lc0", "lc0 1", 8, true));
		connect("bob/pc");
		assertRefused(tournaments.create(settings("Bob's engine", List.of(engine("bob/pc", "engine")), 0), ALICE, T0),
				400);
		assertRefused(tournaments.create(settings("Missing", List.of(engine("alice/pc", "komodo")), 0), ALICE, T0), 422);

		UUID id = create(ALICE, settings("Mine", List.of(engine("alice/pc", "sf"), engine("alice/pc", "lc0")), 0));

		TournamentView view = view(tournaments.view(id));
		assertThat(view.entries()).extracting(EntryView::id).containsExactly("alice/pc/sf", "alice/pc/lc0");
		assertThat(view.settings().slots()).allSatisfy(slot -> assertThat(slot.id()).isNotNull());
		// without user and open slots, only the owner's engines play
		assertRefused(tournaments.enter(id, BOB, "open", "bob/pc", "engine", T0), 409);
		assertRefused(tournaments.request(id, BOB, "bob/pc", "engine", T0), 422);

		// withdrawing an engine slot's entry removes the slot
		assertOk(tournaments.remove(id, "alice/pc/lc0", ALICE, T0));
		assertThat(view(tournaments.view(id)).settings().slots()).hasSize(1);
	}

	@Test
	void anEngineSlotRefusalNamesEveryEngineThatCannotPlay() {
		clients.connect("alice/pc", Fakes.limits(3, 3), Fakes.engine("sf", "sf 17", 8, true),
				Fakes.engine("lc0", "lc0 1", 0, true), Fakes.engine("old", "old 1", 2, true));
		connect();
		var slots = List.of(engine("alice/pc", "sf"), engine("alice/pc", "lc0"), engine("alice/pc", "old"));

		Effects refused = tournaments.create(
				ownEnginesToo(new TournamentSettings("MultiPV", null, null, null, 4, null, null, slots, 0, null, null)), ALICE,
				T0);

		assertRefused(refused, 422);
		assertThat(refused.failure().field()).isEqualTo("slots");
		assertThat(refused.failure().reason()).isEqualTo("alice/pc/lc0: the engine has no MultiPV option; "
				+ "alice/pc/old: the engine offers MultiPV up to 2, the tournament needs 4");
		// a client that is away is named once, not once per engine
		Effects away = tournaments.create(ownEnginesToo(new TournamentSettings("Away", null, null, null, null, null, null,
				List.of(engine("alice/laptop", "sf"), engine("alice/laptop", "lc0")), 0, null, null)), ALICE, T0);
		assertThat(away.failure().reason()).isEqualTo("alice/laptop is not connected");
	}

	@Test
	void aUserSlotIsFilledOnlyByItsUserWithTheirOwnEngine() {
		connect("alice/pc", "bob/pc", "bob/laptop", "carol/pc");
		UUID id = create(ALICE, settings("Invitational", List.of(user("bob"), user("bob")), 0));

		assertRefused(tournaments.enter(id, CAROL, "0", "carol/pc", "engine", T0), 403);
		assertRefused(tournaments.enter(id, BOB, "0", "carol/pc", "engine", T0), 403);
		assertOk(tournaments.enter(id, BOB, "0", "bob/pc", "engine", T0));
		assertRefused(tournaments.enter(id, BOB, "0", "bob/laptop", "engine", T0), 409);
		assertOk(tournaments.enter(id, BOB, "1", "bob/laptop", "engine", T0));

		// a withdrawn user slot waits for its user again
		assertOk(tournaments.remove(id, "bob/pc/engine", BOB, T0));
		assertThat(view(tournaments.view(id)).settings().slots()).hasSize(2);
		assertOk(tournaments.enter(id, BOB, "0", "bob/pc", "engine", T0));
	}

	@Test
	void openSlotsTakeOneEngineOfEachUserFirstComeFirstServed() {
		connect("alice/pc", "bob/pc", "bob/laptop", "carol/pc", "root/pc");
		UUID id = create(ALICE, settings("Open", List.of(), 2));

		assertOk(tournaments.enter(id, BOB, null, "bob/pc", "engine", T0));
		Effects second = tournaments.enter(id, BOB, "open", "bob/laptop", "engine", T0);
		assertRefused(second, 422);
		assertThat(second.failure().reason()).contains("join as filler");
		assertOk(tournaments.enter(id, CAROL, "open", "carol/pc", "engine", T0));
		assertRefused(tournaments.enter(id, ADMIN, "open", "root/pc", "engine", T0), 409);
		assertRefused(tournaments.update(id, settings("Open", List.of(), 1), ALICE, T0), 400);
	}

	@Test
	void aUserWithASlotAsksAndTheOwnerAcceptsOrDeclines() {
		connect("alice/pc", "bob/pc", "bob/laptop", "bob/server", "carol/pc", "dave/pc");
		UUID id = create(ALICE, settings("Requests", List.of(user("carol")), 1));
		enter(id, BOB, "open", "bob/pc");

		Account dave = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);
		assertRefused(tournaments.request(id, dave, "dave/pc", "engine", T0), 422);
		assertRefused(tournaments.request(id, BOB, "carol/pc", "engine", T0), 403);
		assertOk(tournaments.request(id, BOB, "bob/laptop", "engine", T0));
		assertOk(tournaments.request(id, BOB, "bob/server", "engine", T0));
		// carol was invited and has not filled her slot yet; she may ask too
		assertOk(tournaments.request(id, CAROL, "carol/pc", "engine", T0));

		List<SlotRequest> requests = view(tournaments.view(id)).requests();
		assertThat(requests).extracting(SlotRequest::client).containsExactly("bob/laptop", "bob/server", "carol/pc");
		assertRefused(tournaments.accept(id, requests.get(0).id(), BOB, T0), 403);
		assertOk(tournaments.accept(id, requests.get(0).id(), ALICE, T0));
		assertOk(tournaments.decline(id, requests.get(1).id(), ALICE));

		TournamentView view = view(tournaments.view(id));
		assertThat(view.entries()).extracting(EntryView::id).containsExactly("bob/pc/engine", "bob/laptop/engine");
		assertThat(view.settings().slots()).extracting(Slot::user).containsExactly("carol", "bob");
		assertThat(view.requests()).extracting(SlotRequest::client).containsExactly("carol/pc");

		// at the start the open request is declined, the empty user slot dropped
		Effects started = tournaments.start(id, ALICE, T0);
		assertOk(started);
		view = view(started);
		assertThat(view.requests()).isEmpty();
		assertThat(view.settings().slots()).extracting(Slot::user).containsExactly("bob");
		assertThat(view.settings().openSlots()).isEqualTo(1);
		assertThat(view.games()).flatExtracting(Pairing::white, Pairing::black)
			.filteredOn(java.util.Objects::nonNull)
			.containsOnly("bob/pc/engine", "bob/laptop/engine");
	}

	@Test
	void anInvitedUserDeclinesAndTheRequesterTakesARequestBack() {
		connect("alice/pc", "bob/pc", "bob/laptop");
		UUID id = create(ALICE, settings("Decline", List.of(user("bob")), 0));
		assertThat(summaries(BOB)).filteredOn(TournamentSummary::invited).extracting(TournamentSummary::id).containsExactly(id);

		enter(id, BOB, "0", "bob/pc");
		assertThat(summaries(BOB)).noneMatch(TournamentSummary::invited);
		assertOk(tournaments.request(id, BOB, "bob/laptop", "engine", T0));
		UUID request = view(tournaments.view(id)).requests().getFirst().id();
		assertRefused(tournaments.decline(id, request, CAROL), 403);
		assertOk(tournaments.decline(id, request, BOB));

		UUID other = create(ALICE, settings("Other", List.of(user("bob")), 0));
		assertOk(tournaments.declineInvitation(other, BOB));
		assertThat(view(tournaments.view(other)).settings().slots()).isEmpty();
	}

	@Test
	void namesAreUniquePerOwner() {
		create(ALICE, settings("Weekly", List.of(), 2));
		assertThat(tournaments.create(settings("weekly", List.of(), 2), ALICE, T0).failure().reason())
			.isEqualTo("you have another tournament called weekly");
		assertOk(tournaments.create(settings("Weekly", List.of(), 2), BOB, T0));
	}

	@Test
	void participantsTournamentsAreSeenOnlyByOwnerAdminsAndParticipants() {
		connect("alice/pc", "bob/pc");
		UUID hidden = create(ALICE, new TournamentSettings("Hidden", null, null, null, null, null, Visibility.PARTICIPANTS,
				List.of(user("carol")), 0, null, null));
		UUID users = create(ALICE, new TournamentSettings("Users", null, null, null, null, null, Visibility.USERS,
				List.of(), 0, null, null));
		UUID open = create(ALICE, settings("Public", List.of(), 0));
		Account dave = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);

		assertThat(visible(dave)).containsExactlyInAnyOrder(users, open);
		assertThat(visible(null, true)).containsExactly(open);
		assertThat(visible(null, false)).isEmpty();
		assertThat(visible(ALICE)).containsExactlyInAnyOrder(hidden, users, open);
		assertThat(visible(ADMIN)).containsExactlyInAnyOrder(hidden, users, open);
		assertThat(visible(CAROL)).as("invited").contains(hidden);
		assertThat(visible(BOB)).doesNotContain(hidden);
		assertRefused(tournaments.view(hidden, BOB, true), 404);
		assertRefused(tournaments.enter(hidden, BOB, "open", "bob/pc", "engine", T0), 404);

		// bob enters through a slot he can see only once he is a participant: here the owner invites him
		assertOk(tournaments.update(hidden, new TournamentSettings("Hidden", null, null, null, null, null,
				Visibility.PARTICIPANTS, List.of(user("carol"), user("bob")), 0, null, null), ALICE, T0));
		assertOk(tournaments.enter(hidden, BOB, "1", "bob/pc", "engine", T0));
		assertRefused(tournaments.update(hidden, new TournamentSettings("Hidden", null, null, null, null, null,
				Visibility.PARTICIPANTS, List.of(user("carol"), user("bob")), 1, null, null), ALICE, T0), 400);
		assertThat(visible(BOB)).contains(hidden);
		assertThat(summaries(dave)).extracting(summary -> summary.settings().name()).doesNotContain("Hidden");
	}

	/** Clients with one engine and room for four games, so that they can be in several running tournaments. */
	private void connect(String... names) {
		for (String name : names) {
			clients.connect(name, Fakes.limits(4, 4), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		Effects created = tournaments.create(ownEnginesToo(settings), owner, T0);
		assertOk(created);
		return view(created).id();
	}

	private void enter(UUID id, Account account, String slot, String client) {
		assertOk(tournaments.enter(id, account, slot, client, "engine", T0));
	}

	private List<UUID> visible(Account viewer) {
		return visible(viewer, true);
	}

	@SuppressWarnings("unchecked")
	private List<UUID> visible(Account viewer, boolean guests) {
		return List.copyOf((java.util.Set<UUID>) tournaments.visible(viewer, guests).reply());
	}

	@SuppressWarnings("unchecked")
	private List<TournamentSummary> summaries(Account viewer) {
		return (List<TournamentSummary>) tournaments.list(null, viewer, true).reply();
	}

	private static TournamentSettings settings(String name, List<Slot> slots, int openSlots) {
		return ownEnginesToo(new TournamentSettings(name, null, null, null, null, null, null, slots, openSlots, null, null));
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

	/** The owner's engines play in the owner's own tournaments here, as before F41. */
	private static TournamentSettings ownEnginesToo(TournamentSettings settings) {
		return settings.engineJoin() == null ? settings.withEngineJoin(EngineJoin.ALL) : settings;
	}

}
