package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The online overview (F43): who is connected and what their engines do, cut to what the viewer may see. Guests see
 * it when the site lets them spectate.
 */
@RestController
public class OnlineController {

	static final String ONLINE = "online";

	private final Online online;

	private final TournamentDirector tournaments;

	private final LiveProperties properties;

	public OnlineController(Online online, TournamentDirector tournaments, LiveProperties properties) {
		this.online = online;
		this.tournaments = tournaments;
		this.properties = properties;
	}

	/** The overview as it is now. */
	@GetMapping("/api/online")
	public Mono<OnlineView> online(@AuthenticationPrincipal Account account) {
		return online.latest().flatMap(state -> view(state, account));
	}

	/** A {@code snapshot}, then the whole overview again as {@code online} after each change, with a heartbeat. */
	@GetMapping(path = "/api/online/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Flux<ServerSentEvent<Object>> events(@AuthenticationPrincipal Account account) {
		Flux<LiveEvent> events = online.updates()
			.concatMap(state -> view(state, account), 1)
			.index()
			.map(each -> new LiveEvent(each.getT1() == 0 ? LiveEvent.SNAPSHOT : ONLINE, each.getT1(), each.getT2()));
		return LiveController.withHeartbeat(events, properties.heartbeat());
	}

	private Mono<OnlineView> view(Online.State state, Account account) {
		return tournaments.visible(account)
			.defaultIfEmpty(Set.<UUID>of())
			.map(visible -> Online.view(state, account, visible));
	}
}
