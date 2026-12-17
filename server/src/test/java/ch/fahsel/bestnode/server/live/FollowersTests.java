package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.live.Followers.Follow;
import ch.fahsel.bestnode.server.live.Followers.Target;
import ch.fahsel.bestnode.server.tournament.RankingsLifecycle;
import ch.fahsel.bestnode.server.tournament.SiteRanking;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

/** Who a game waits for before it starts (ADR 0025). */
class FollowersTests {

	private static final UUID TOURNAMENT = UUID.randomUUID();

	private static final UUID ENDED = UUID.randomUUID();

	private static final Duration TEN = Duration.ofSeconds(10);

	/** The site's ranking: only alpha has a place. */
	private static final SiteRanking RANKS = (variant, entrant, version, features) -> entrant.equals("a/alpha")
			? new RankingsLifecycle.SiteRank(1, false, 1) : null;

	private final GameEvents events = new GameEvents();

	private final LiveGames games = new LiveGames(events, new LiveProperties(Duration.ofSeconds(30), 16, Duration.ofMinutes(1)));

	private final Disposable live = games.follow().subscribe();

	private final Followers followers = followers(Duration.ofSeconds(5));

	private final UUID viewer = UUID.randomUUID();

	/** The viewer's tournament stream, open in every test unless closed. */
	private Disposable tournamentStream;

	private final GameSetup alphaGame = game("a/alpha", "b/beta", null);

	private final GameSetup gammaGame = game("c/gamma", "d/delta", null);

	@org.junit.jupiter.api.BeforeEach
	void open() {
		tournamentStream = followers.watched(viewer, null, Flux.never()).subscribe();
	}

	@AfterEach
	void stop() {
		tournamentStream.dispose();
		live.dispose();
	}

	@Test
	void parsesTheTargetsOfTheGamePage() {
		assertThat(Target.parse("next")).isEqualTo(new Target(Target.Kind.NEXT, null));
		assertThat(Target.parse("any")).isEqualTo(new Target(Target.Kind.ANY, null));
		assertThat(Target.parse("engine:a/alpha")).isEqualTo(new Target(Target.Kind.ENGINE, "a/alpha"));
		assertThat(Target.parse("engine:")).isNull();
		assertThat(Target.parse("engine:" + "x".repeat(Followers.MAX_ENTRANT + 1))).isNull();
		assertThat(Target.parse("other")).isNull();
		assertThat(Target.parse("strongest")).isEqualTo(new Target(Target.Kind.STRONGEST, null));
		assertThat(Target.parse("site:standard")).isEqualTo(new Target(Target.Kind.SITE, null, Variant.STANDARD));
		assertThat(Target.parse("site:chess960")).isEqualTo(new Target(Target.Kind.SITE, null, Variant.CHESS960));
		assertThat(Target.parse("site:dfrc")).isNull();
		assertThat(Target.parse("site:")).isNull();
		assertThat(Target.parse(null)).isNull();
	}

	@Test
	void aGameWaitsForTheFollowersOfItsEnginesWhoseGameHasEnded() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("engine:a/alpha"), ENDED, null));

		assertThat(followers.expected(alphaGame, Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(gammaGame, Instant.now())).isEmpty();
		assertThat(followers.expected(game("a/alpha", "b/beta", null, UUID.randomUUID()), Instant.now())).isEmpty();
	}

	@Test
	void nextWaitsForAFreshGameButNotForAReplacement() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("next"), ENDED, null));

		assertThat(followers.expected(gammaGame, Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(game("c/gamma", "d/delta", UUID.randomUUID()), Instant.now())).isEmpty();
	}

	@Test
	void aFollowerWhoseGameIsStillPlayedIsNotWaitedFor() {
		UUID running = UUID.randomUUID();
		GameFixtures.publish(events, new GameEvent.GameStarted(running, GameFixtures.header(running, Instant.now())));
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("any"), running, null));

		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
	}

	@Test
	void aFollowerThatChoseAGameIsWaitedForThereUntilItHasItOpen() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("next"), ENDED, gammaGame.id()));

		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
		assertThat(followers.expected(gammaGame, Instant.now())).containsExactly(viewer);

		Disposable open = followers.watched(viewer, gammaGame.id(), Flux.never()).subscribe();
		assertThat(followers.expected(gammaGame, Instant.now())).isEmpty();
		open.dispose();
		assertThat(followers.expected(gammaGame, Instant.now())).containsExactly(viewer);
	}

	@Test
	void aFollowerWithoutStreamsCountsOnlyForItsGrace() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("next"), ENDED, null));

		assertThat(followers.expected(gammaGame, Instant.now().plusSeconds(60))).containsExactly(viewer);
		tournamentStream.dispose();
		assertThat(followers.expected(gammaGame, Instant.now().plusSeconds(4))).containsExactly(viewer);
		assertThat(followers.expected(gammaGame, Instant.now().plusSeconds(6))).isEmpty();
	}

	@Test
	void aFollowAloneWithoutAStreamHoldsNothing() {
		UUID stranger = UUID.randomUUID();
		followers.follow(stranger, new Follow(TOURNAMENT, Target.parse("any"), ENDED, null));

		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
	}

	@Test
	void aFollowerOnTheTournamentPageIsWaitedForAtTheFirstGame() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("engine:a/alpha"), null, null));

		assertThat(followers.expected(alphaGame, Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(gammaGame, Instant.now())).isEmpty();
	}

	@Test
	void aTournamentWithoutWaitOpensAtOnce() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("any"), ENDED, null));

		StepVerifier.create(followers.open(alphaGame, Duration.ZERO)).verifyComplete();
	}

	@Test
	void anEngineTargetAlsoMatchesAnOlderEntryOfTheClientAlone() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("engine:a/alpha"), ENDED, null));
		assertThat(followers.expected(game("a/other", "b/beta", null), Instant.now())).isEmpty();
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("engine:a"), ENDED, null));
		assertThat(followers.expected(game("a/other", "b/beta", null), Instant.now())).containsExactly(viewer);
	}

	@Test
	void anUnfollowedViewerAndAnotherTournamentAreNotWaitedFor() {
		followers.follow(viewer, new Follow(UUID.randomUUID(), Target.parse("any"), ENDED, null));
		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();

		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("any"), ENDED, null));
		followers.unfollow(viewer);
		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
	}

	@Test
	void opensWhenTheFollowersAreThereOrAfterTheLongestWait() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("next"), ENDED, null));
		Sinks.Empty<Void> page = Sinks.empty();

		StepVerifier.withVirtualTime(() -> followers.open(gammaGame, TEN))
			.thenAwait(Duration.ofSeconds(3))
			.expectNoEvent(Duration.ofMillis(100))
			.then(() -> followers.watched(viewer, gammaGame.id(), page.asMono().flux()).subscribe())
			.thenAwait(Duration.ofMillis(200))
			.verifyComplete();
		page.tryEmitEmpty();

		StepVerifier.withVirtualTime(() -> followers.open(game("a/alpha", "c/gamma", null), TEN))
			.thenAwait(Duration.ofSeconds(9))
			.expectNoEvent(Duration.ofMillis(500))
			.thenAwait(Duration.ofMillis(500))
			.verifyComplete();
	}

	@Test
	void aGameWithoutFollowersOrOutsideATournamentOpensAtOnce() {
		StepVerifier.withVirtualTime(() -> followers.open(alphaGame, TEN)).thenAwait(Duration.ZERO).verifyComplete();
		GameSetup alone = new GameSetup(UUID.randomUUID(), null, null, "1", alphaGame.white(), alphaGame.black(),
				alphaGame.startFen(), alphaGame.timeControl(), 1, false, null, null, null);
		StepVerifier.create(followers.open(alone, TEN)).verifyComplete();
	}

	@Test
	void theStrongestOfTheTournamentWaitsLikeAnyUntilThePageNamesItsGame() {
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("strongest"), ENDED, null));

		assertThat(followers.expected(alphaGame, Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(game("c/gamma", "d/delta", UUID.randomUUID()), Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(game("a/alpha", "b/beta", null, UUID.randomUUID()), Instant.now())).isEmpty();

		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("strongest"), ENDED, gammaGame.id()));
		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
		assertThat(followers.expected(gammaGame, Instant.now())).containsExactly(viewer);
	}

	@Test
	void theStrongestOfTheSiteWaitsInEveryVisibleTournamentOfItsVariant() {
		UUID other = UUID.randomUUID();
		UUID hidden = UUID.randomUUID();
		followers.follow(viewer, new Follow(TOURNAMENT, Target.parse("site:standard"), ENDED, null, Set.of(TOURNAMENT, other)));

		assertThat(followers.expected(alphaGame, Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(game("a/alpha", "b/beta", null, other), Instant.now())).containsExactly(viewer);
		assertThat(followers.expected(game("a/alpha", "b/beta", null, hidden), Instant.now())).isEmpty();
		GameSetup chess960 = new GameSetup(UUID.randomUUID(), other, "Cup", "1.1.1", alphaGame.white(), alphaGame.black(),
				alphaGame.startFen(), alphaGame.timeControl(), 1, false, null, null, null, Variant.CHESS960);
		assertThat(followers.expected(chess960, Instant.now())).isEmpty();
		assertThat(followers.expected(gammaGame, Instant.now())).as("no side ranked: never chosen, so never waits")
			.isEmpty();
	}

	@Test
	void aFollowOfTheSiteWithoutVisibleTournamentsHoldsNothing() {
		followers.follow(viewer, new Follow(null, Target.parse("site:standard"), null, null, null));

		assertThat(followers.expected(alphaGame, Instant.now())).isEmpty();
	}

	@Test
	void keepsNoMoreViewersThanItMay() {
		Followers few = new Followers(games, RANKS, new FollowProperties(Duration.ofMillis(200),
				Duration.ofSeconds(5), 1));
		Follow follow = new Follow(TOURNAMENT, Target.parse("any"), ENDED, null);
		few.watched(viewer, null, Flux.never()).subscribe();

		assertThat(few.follow(viewer, follow)).isTrue();
		assertThat(few.follow(viewer, follow)).isTrue();
		assertThat(few.follow(UUID.randomUUID(), follow)).isFalse();
	}

	private Followers followers(Duration grace) {
		return new Followers(games, RANKS, new FollowProperties(Duration.ofMillis(200), grace, 100));
	}

	private static GameSetup game(String white, String black, UUID continues) {
		return GameFixtures.setup(UUID.randomUUID(), TOURNAMENT, white, black, continues);
	}

	private static GameSetup game(String white, String black, UUID continues, UUID tournament) {
		return GameFixtures.setup(UUID.randomUUID(), tournament, white, black, continues);
	}
}
