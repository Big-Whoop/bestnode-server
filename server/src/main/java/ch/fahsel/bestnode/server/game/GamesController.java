package ch.fahsel.bestnode.server.game;

import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The stored games. Public in F02; F04 adds sign-in. */
@RestController
@RequestMapping("/api/games")
public class GamesController {

	static final MediaType PGN = MediaType.parseMediaType("application/x-chess-pgn");

	private final GameStore store;

	public GamesController(GameStore store) {
		this.store = store;
	}

	@GetMapping
	public Flux<GameSummary> games() {
		return store.games();
	}

	@GetMapping("/{id}/pgn")
	public Mono<ResponseEntity<String>> pgn(@PathVariable UUID id) {
		return store.pgn(id)
			.map(pgn -> ResponseEntity.ok().contentType(PGN).body(pgn))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}
}
