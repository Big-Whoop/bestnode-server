package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;

/**
 * Tournaments over HTTP: list, create, change, delete, start, cancel, enter and withdraw, and the PGN. Open to
 * anyone until accounts (F05); the live stream is in {@code live}.
 */
@RestController
@RequestMapping("/api")
public class TournamentController {

	static final MediaType PGN = MediaType.parseMediaType("application/x-chess-pgn");

	private final TournamentDirector director;

	private final TournamentRepository repository;

	TournamentController(TournamentDirector director, TournamentRepository repository) {
		this.director = director;
		this.repository = repository;
	}

	@GetMapping("/clients")
	public Mono<ResponseEntity<Object>> clients() {
		return answer(Tournaments::clients, HttpStatus.OK);
	}

	@GetMapping("/tournaments")
	public Mono<ResponseEntity<Object>> tournaments(@RequestParam(required = false) String status) {
		TournamentStatus wanted = null;
		if (status != null) {
			try {
				wanted = TournamentStatus.of(status);
			}
			catch (IllegalStateException e) {
				return Mono.just(ResponseEntity.badRequest()
					.body(Failure.invalid("status", "registering, running, finished or cancelled")));
			}
		}
		TournamentStatus filter = wanted;
		return answer(tournaments -> tournaments.list(filter), HttpStatus.OK);
	}

	@PostMapping("/tournaments")
	public Mono<ResponseEntity<Object>> create(@RequestBody TournamentSettings settings) {
		return answer(tournaments -> tournaments.create(settings, Instant.now()), HttpStatus.CREATED);
	}

	@GetMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> tournament(@PathVariable UUID id) {
		return answer(tournaments -> tournaments.view(id), HttpStatus.OK);
	}

	@PutMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> update(@PathVariable UUID id, @RequestBody TournamentSettings settings) {
		return answer(tournaments -> tournaments.update(id, settings, Instant.now()), HttpStatus.OK);
	}

	@DeleteMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> delete(@PathVariable UUID id) {
		return answer(tournaments -> tournaments.delete(id), HttpStatus.NO_CONTENT);
	}

	@PostMapping("/tournaments/{id}/start")
	public Mono<ResponseEntity<Object>> start(@PathVariable UUID id) {
		return answer(tournaments -> tournaments.start(id, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/tournaments/{id}/cancel")
	public Mono<ResponseEntity<Object>> cancel(@PathVariable UUID id) {
		return answer(tournaments -> tournaments.cancel(id, Instant.now()), HttpStatus.OK);
	}

	/** Resumes an interrupted game (F06): a replacement game continues it from where it stopped. */
	@PostMapping("/tournaments/{id}/pairings/{label}/resume")
	public Mono<ResponseEntity<Object>> resume(@PathVariable UUID id, @PathVariable String label) {
		return answer(tournaments -> tournaments.resume(id, label, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/tournaments/{id}/entries")
	public Mono<ResponseEntity<Object>> enter(@PathVariable UUID id, @RequestBody EntryRequest request) {
		if (request == null || request.client() == null || request.client().isBlank()) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("client", "the client's name is needed")));
		}
		if (request.engine() == null || request.engine().isBlank()) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("engine", "the engine's name is needed")));
		}
		return answer(tournaments -> tournaments.enter(id, request.client(), request.engine(), Instant.now()),
				HttpStatus.OK);
	}

	@DeleteMapping("/tournaments/{id}/entries/{client}/{engine}")
	public Mono<ResponseEntity<Object>> remove(@PathVariable UUID id, @PathVariable String client,
			@PathVariable String engine) {
		return answer(tournaments -> tournaments.remove(id, Entry.id(client, engine), Instant.now()), HttpStatus.OK);
	}

	/** An entry from before F09 that is not bound to an engine yet, by its client alone. */
	@DeleteMapping("/tournaments/{id}/entries/{client}")
	public Mono<ResponseEntity<Object>> removeUnbound(@PathVariable UUID id, @PathVariable String client) {
		return answer(tournaments -> tournaments.remove(id, Entry.id(client, null), Instant.now()), HttpStatus.OK);
	}

	@GetMapping("/tournaments/{id}/pgn")
	public Mono<ResponseEntity<String>> pgn(@PathVariable UUID id) {
		return director.view(id)
			.flatMap(view -> repository.pgns(id)
				.collectList()
				.map(pgns -> ResponseEntity.ok()
					.contentType(PGN)
					.header("Content-Disposition", "attachment; filename=\"tournament-" + id + ".pgn\"")
					.body(String.join("\n", pgns))))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/**
	 * A body that cannot be read, such as an unknown value for {@code format} or {@code roundMode}: a 400 that
	 * names the field, like every other invalid setting (F11).
	 */
	@ExceptionHandler(ServerWebInputException.class)
	public ResponseEntity<Failure> unreadable(ServerWebInputException exception) {
		String field = null;
		for (Throwable cause = exception; cause != null && field == null; cause = cause.getCause()) {
			if (cause instanceof JacksonException jackson) {
				// the innermost named field, also for a bad element of a list such as startFens
				field = jackson.getPath()
					.reversed()
					.stream()
					.map(JacksonException.Reference::getPropertyName)
					.filter(Objects::nonNull)
					.findFirst()
					.orElse(null);
			}
		}
		return ResponseEntity.badRequest()
			.body(Failure.invalid(field, field == null ? "the request cannot be read" : "an invalid value for " + field));
	}

	private Mono<ResponseEntity<Object>> answer(Function<Tournaments, Effects> request, HttpStatus success) {
		return director.ask(request).map(effects -> {
			Failure failure = effects.failure();
			if (failure != null) {
				return ResponseEntity.status(failure.status()).body(failure);
			}
			if (success == HttpStatus.NO_CONTENT) {
				return ResponseEntity.noContent().build();
			}
			return ResponseEntity.status(success).body(effects.reply());
		});
	}

	/**
	 * An engine of a client to enter.
	 *
	 * @param client the client's name
	 * @param engine the engine's name in the client's configuration
	 */
	public record EntryRequest(String client, String engine) {
	}
}
