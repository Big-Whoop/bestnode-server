package ch.fahsel.bestnode.server.tournament;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * The pause for an update of the machine (F53 §6): its updater holds the running games, asks whether all are held,
 * restarts what it must and lifts the pause. Not for browsers: it needs the token of {@link MaintenanceProperties} in
 * the header {@value #TOKEN}, and without one configured the paths do not exist.
 */
@RestController
@RequestMapping("/api/site/maintenance")
public class MaintenanceController {

	/** The header with the token. */
	static final String TOKEN = "X-Maintenance-Token";

	private final MaintenanceProperties properties;

	private final TournamentDirector director;

	MaintenanceController(MaintenanceProperties properties, TournamentDirector director) {
		this.properties = properties;
		this.director = director;
	}

	/** Holds the running games until {@code until}, or moves that moment. */
	@PutMapping
	Mono<ResponseEntity<Object>> hold(@RequestHeader(name = TOKEN, required = false) String token,
			@RequestBody(required = false) MaintenanceRequest request) {
		return answer(token, tournaments -> tournaments.maintenance(request == null ? null : request.until(), Instant.now()));
	}

	/** Whether every running game is held. */
	@GetMapping
	Mono<ResponseEntity<Object>> state(@RequestHeader(name = TOKEN, required = false) String token) {
		return answer(token, Tournaments::maintenance);
	}

	/** Lets the games go on. */
	@DeleteMapping
	Mono<ResponseEntity<Object>> lift(@RequestHeader(name = TOKEN, required = false) String token) {
		return answer(token, tournaments -> tournaments.maintenanceOver(Instant.now()));
	}

	private Mono<ResponseEntity<Object>> answer(String token, Function<Tournaments, Effects> request) {
		if (properties.token() == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		if (token == null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
				properties.token().getBytes(StandardCharsets.UTF_8))) {
			return Mono.just(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
		}
		return director.ask(request).map(effects -> effects.failure() == null ? ResponseEntity.ok(effects.reply())
				: ResponseEntity.status(effects.failure().status()).body(effects.failure()));
	}

	/**
	 * @param until when the server lifts the pause by itself
	 */
	record MaintenanceRequest(Instant until) {
	}
}
