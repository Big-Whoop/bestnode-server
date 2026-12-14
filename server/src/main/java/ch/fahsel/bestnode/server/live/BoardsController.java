package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The live boards' stream (F26, ADR 0040): every running game the viewer may see, or a tournament's, as mini boards.
 * It takes no viewer id, so that it never holds a game's start (ADR 0025).
 */
@RestController
public class BoardsController {

	private final Boards boards;

	private final TournamentDirector tournaments;

	private final LiveProperties properties;

	public BoardsController(Boards boards, TournamentDirector tournaments, LiveProperties properties) {
		this.boards = boards;
		this.tournaments = tournaments;
		this.properties = properties;
	}

	/** A {@code snapshot}, then {@code board} and {@code removed} events, with a heartbeat. */
	@GetMapping(path = "/api/boards/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Mono<ResponseEntity<Flux<ServerSentEvent<Object>>>> events(@AuthenticationPrincipal Account account,
			@RequestParam(required = false) UUID tournament) {
		Mono<Boolean> scope = tournament == null ? Mono.just(true) : tournaments.view(tournament, account).hasElement();
		return scope.map(visible -> visible
				? ResponseEntity.ok()
					.contentType(MediaType.TEXT_EVENT_STREAM)
					.body(LiveController.withHeartbeat(boards.events(tournament, id -> tournaments.canSee(id, account)),
							properties.heartbeat()))
				: ResponseEntity.notFound().<Flux<ServerSentEvent<Object>>>build());
	}
}
