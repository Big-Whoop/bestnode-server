package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The running games of a variant that the viewer may see, strongest first by the site's ranking (F49, ADR 0065): what
 * the follow of the strongest engine on the site chooses from. Opened with the tab's viewer id, it counts as one of the
 * tab's streams, so that the games the tab follows into wait for it (ADR 0025).
 */
@RestController
public class StrongestController {

	/** How long a game waits for its followers when its tournament does not say (ADR 0025). */
	static final int DEFAULT_FOLLOW_WAIT_SECONDS = 20;

	/** Every how many ticks the viewer's visible tournaments and their waits are asked again. */
	private static final long RECHECK = 10;

	private final Strongest strongest;

	private final TournamentDirector tournaments;

	private final Followers followers;

	private final LiveProperties properties;

	public StrongestController(Strongest strongest, TournamentDirector tournaments, Followers followers,
			LiveProperties properties) {
		this.strongest = strongest;
		this.tournaments = tournaments;
		this.followers = followers;
		this.properties = properties;
	}

	/**
	 * A game as the page gets it: the game with the wait of its tournament for its followers.
	 *
	 * @param followWaitSeconds how long the game waits for those following into it: 0, or 10 to 30
	 */
	public record StrongGame(Strongest.Game game, int followWaitSeconds) {
	}

	/** The games, strongest first; sent at once and then whenever they change. */
	public record StrongGames(List<StrongGame> games) {
	}

	/** {@code games} events, at most one per board interval, with a heartbeat; 400 for a variant without a ranking. */
	@GetMapping(path = "/api/live/strongest", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Flux<ServerSentEvent<Object>> events(@AuthenticationPrincipal Account account,
			@RequestParam String variant, @RequestParam(required = false) UUID viewer) {
		Variant parsed = switch (variant) {
			case "standard" -> Variant.STANDARD;
			case "chess960" -> Variant.CHESS960;
			default -> null;
		};
		if (parsed == null) {
			return Flux.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "variant must be standard or chess960"));
		}
		Flux<LiveEvent> events = Flux.defer(() -> {
			AtomicLong sequence = new AtomicLong();
			return Flux.interval(Duration.ZERO, properties.boardInterval())
				.onBackpressureDrop()
				// whenever the games change, and every RECHECK ticks, so that a tournament that became hidden drops out
				.map(tick -> Map.entry(tick / RECHECK, strongest.games(parsed)))
				.distinctUntilChanged()
				.concatMap(entry -> visible(account, entry.getValue()), 1)
				.distinctUntilChanged()
				.map(games -> new LiveEvent("games", sequence.incrementAndGet(), new StrongGames(games)));
		});
		return LiveController.withHeartbeat(followers.watched(viewer, null, events), properties.heartbeat());
	}

	/** The games of tournaments the viewer may see, each with its tournament's wait; each tournament asked once. */
	private Mono<List<StrongGame>> visible(Account account, List<Strongest.Game> games) {
		return Flux.fromIterable(games.stream().map(Strongest.Game::tournament).distinct().toList())
			.concatMap(tournament -> tournaments.view(tournament, account)
				.map(view -> Map.entry(tournament, view.settings().followWaitSeconds() == null
						? DEFAULT_FOLLOW_WAIT_SECONDS : view.settings().followWaitSeconds())))
			.collectMap(Map.Entry::getKey, Map.Entry::getValue)
			.map(waits -> games.stream()
				.filter(game -> waits.containsKey(game.tournament()))
				.map(game -> new StrongGame(game, waits.get(game.tournament())))
				.toList());
	}
}
