package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.server.account.AccessProperties;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.UserDirectory;
import ch.fahsel.bestnode.server.book.Book;
import ch.fahsel.bestnode.server.book.Books;
import ch.fahsel.bestnode.server.game.Adjudication;
import ch.fahsel.bestnode.server.tablebase.Tablebases;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
 * Tournaments over HTTP: list, create, change, delete, start, cancel, enter, withdraw, ask for slots, and the PGN.
 * Who may do what is decided by {@link Tournaments} from the signed-in account (F05); the live stream is in
 * {@code live}.
 */
@RestController
@RequestMapping("/api")
public class TournamentController {

	static final MediaType PGN = MediaType.parseMediaType("application/x-chess-pgn");

	/** The most tournaments one page of the list has. */
	static final int MAX_PAGE_SIZE = 100;

	private final TournamentDirector director;

	private final TournamentRepository repository;

	private final UpdateInstaller installer;

	private final UserDirectory users;

	private final AccessProperties access;

	private final Books books;

	private final Tablebases tablebases;

	private final TournamentStarts starts;

	private final SeriesProperties seriesProperties;

	TournamentController(TournamentDirector director, TournamentRepository repository, UserDirectory users,
			AccessProperties access, Books books, Tablebases tablebases, UpdateInstaller installer,
			TournamentStarts starts, SeriesProperties seriesProperties) {
		this.director = director;
		this.seriesProperties = seriesProperties;
		this.starts = starts;
		this.installer = installer;
		this.repository = repository;
		this.users = users;
		this.access = access;
		this.books = books;
		this.tablebases = tablebases;
	}

	/** The signed-in user's own connected clients and their engines. */
	@GetMapping("/clients")
	public Mono<ResponseEntity<Object>> clients(@AuthenticationPrincipal Account account) {
		return answer(tournaments -> tournaments.clients(account), HttpStatus.OK);
	}

	@GetMapping("/tournaments")
	public Mono<ResponseEntity<Object>> tournaments(@AuthenticationPrincipal Account account,
			@RequestParam(required = false) String status) {
		TournamentStatus wanted = null;
		if (status != null) {
			try {
				wanted = TournamentStatus.of(status);
			}
			catch (IllegalStateException e) {
				return Mono.just(ResponseEntity.badRequest()
					.body(Failure.invalid("status", "server.tournaments.registeringRunningFinishedCancelled")));
			}
		}
		TournamentStatus filter = wanted;
		return answer(tournaments -> tournaments.list(filter, account, access.guestSpectating()), HttpStatus.OK);
	}

	/** One page of the tournaments of one status, with how many there are; the tournaments page pages through them. */
	@GetMapping("/tournaments/page")
	public Mono<ResponseEntity<Object>> page(@AuthenticationPrincipal Account account, @RequestParam String status,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		TournamentStatus wanted;
		try {
			wanted = TournamentStatus.of(status);
		}
		catch (IllegalStateException e) {
			return Mono.just(ResponseEntity.badRequest()
				.body(Failure.invalid("status", "server.tournaments.registeringRunningFinishedCancelled")));
		}
		if (page < 0) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("page", "server.tournaments.notNegative")));
		}
		if (size < 1 || size > MAX_PAGE_SIZE) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("size", "server.tournaments.between", "max", MAX_PAGE_SIZE)));
		}
		return answer(tournaments -> tournaments.page(wanted, account, access.guestSpectating(), page, size),
				HttpStatus.OK);
	}

	@PostMapping("/tournaments")
	public Mono<ResponseEntity<Object>> create(@AuthenticationPrincipal Account account,
			@RequestBody TournamentSettings settings) {
		return knownUsers(settings).switchIfEmpty(Mono.defer(() -> tablebaseRefusal(settings)))
			.switchIfEmpty(Mono.defer(() -> book(settings).flatMap(book -> answer(
				tournaments -> tournaments.create(settings, account, Instant.now(), book.orElse(null)), HttpStatus.CREATED))));
	}

	@GetMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> tournament(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.view(id, account, access.guestSpectating()), HttpStatus.OK);
	}

	@PutMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> update(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody TournamentSettings settings) {
		return knownUsers(settings).switchIfEmpty(Mono.defer(() -> tablebaseRefusal(settings)))
			.switchIfEmpty(Mono.defer(() -> book(settings).flatMap(book -> answer(
				tournaments -> tournaments.update(id, settings, account, Instant.now(), book.orElse(null)), HttpStatus.OK))));
	}

	@DeleteMapping("/tournaments/{id}")
	public Mono<ResponseEntity<Object>> delete(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.delete(id, account), HttpStatus.NO_CONTENT);
	}

	/**
	 * Starts a tournament. One with an opening book (F19) has its openings read first, for as many position numbers as
	 * its entries make; should its settings or entries change in between, the start is refused (409).
	 */
	@PostMapping("/tournaments/{id}/start")
	public Mono<ResponseEntity<Object>> start(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return starts.start(id, account).map(effects -> response(effects, HttpStatus.OK));
	}

	/** Queues a tournament to start by itself once its owner's running tournament ends (F33). */
	@PostMapping("/tournaments/{id}/queue")
	public Mono<ResponseEntity<Object>> queue(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.queue(id, account, Instant.now()), HttpStatus.OK);
	}

	/** Takes away a tournament's start time (F34); an edit that leaves it out keeps it. */
	@DeleteMapping("/tournaments/{id}/starts-at")
	public Mono<ResponseEntity<Object>> clearStartsAt(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.clearStartsAt(id, account), HttpStatus.OK);
	}

	/** Takes a tournament out of its owner's queue (F33). */
	@DeleteMapping("/tournaments/{id}/queue")
	public Mono<ResponseEntity<Object>> unqueue(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.unqueue(id, account), HttpStatus.OK);
	}

	/** The book the settings name (F19), if they name one and it exists. */
	private Mono<Optional<Book>> book(TournamentSettings settings) {
		if (settings.openings() == null || settings.openings().book() == null) {
			return Mono.just(Optional.empty());
		}
		return books.book(settings.openings().book()).map(Optional::of).defaultIfEmpty(Optional.empty());
	}

	@PostMapping("/tournaments/{id}/cancel")
	public Mono<ResponseEntity<Object>> cancel(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.cancel(id, account, Instant.now()), HttpStatus.OK);
	}

	// Series (F34)

	@GetMapping("/series")
	public Mono<ResponseEntity<Object>> series(@AuthenticationPrincipal Account account) {
		return answer(tournaments -> tournaments.seriesList(account, access.guestSpectating(), Instant.now()),
				HttpStatus.OK);
	}

	@GetMapping("/series/{id}")
	public Mono<ResponseEntity<Object>> seriesOne(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.seriesOne(id, account, access.guestSpectating(), Instant.now()),
				HttpStatus.OK);
	}

	@PostMapping("/series")
	public Mono<ResponseEntity<Object>> createSeries(@AuthenticationPrincipal Account account,
			@RequestBody SeriesRequest request) {
		if (request == null || request.settings() == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("settings", "server.tournaments.settingsAreMissing")));
		}
		Mono<Integer> limit = account == null || account.admin() ? Mono.just(0)
				: users.usersMayCreateSeries().map(may -> may ? seriesProperties.maxPerUser() : 0);
		return knownUsers(request.settings()).switchIfEmpty(Mono.defer(() -> tablebaseRefusal(request.settings())))
			.switchIfEmpty(Mono.defer(() -> limit.zipWith(book(request.settings()))
				.flatMap(both -> answer(tournaments -> tournaments.createSeries(request, account, both.getT1(),
						Instant.now(), both.getT2().orElse(null)), HttpStatus.CREATED))));
	}

	@PutMapping("/series/{id}")
	public Mono<ResponseEntity<Object>> updateSeries(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody SeriesRequest request) {
		if (request == null || request.settings() == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("settings", "server.tournaments.settingsAreMissing")));
		}
		return knownUsers(request.settings()).switchIfEmpty(Mono.defer(() -> tablebaseRefusal(request.settings())))
			.switchIfEmpty(Mono.defer(() -> book(request.settings()).flatMap(book -> answer(
					tournaments -> tournaments.updateSeries(id, request, account, Instant.now(), book.orElse(null)),
					HttpStatus.OK))));
	}

	@DeleteMapping("/series/{id}")
	public Mono<ResponseEntity<Object>> deleteSeries(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.deleteSeries(id, account), HttpStatus.NO_CONTENT);
	}

	@PutMapping("/series/{id}/pause")
	public Mono<ResponseEntity<Object>> pauseSeries(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.pauseSeries(id, true, account, Instant.now()), HttpStatus.OK);
	}

	@DeleteMapping("/series/{id}/pause")
	public Mono<ResponseEntity<Object>> resumeSeries(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.pauseSeries(id, false, account, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/series/{id}/end")
	public Mono<ResponseEntity<Object>> endSeries(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.endSeries(id, account, Instant.now()), HttpStatus.OK);
	}

	@PutMapping("/series/{id}/skips/{due}")
	public Mono<ResponseEntity<Object>> skip(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable Instant due) {
		return answer(tournaments -> tournaments.skip(id, due, true, account, Instant.now()), HttpStatus.OK);
	}

	@DeleteMapping("/series/{id}/skips/{due}")
	public Mono<ResponseEntity<Object>> unskip(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable Instant due) {
		return answer(tournaments -> tournaments.skip(id, due, false, account, Instant.now()), HttpStatus.OK);
	}

	// Rotations of series (F52)

	@GetMapping("/rotations")
	public Mono<ResponseEntity<Object>> rotations(@AuthenticationPrincipal Account account) {
		return answer(tournaments -> tournaments.rotationList(account, access.guestSpectating()), HttpStatus.OK);
	}

	@GetMapping("/rotations/{id}")
	public Mono<ResponseEntity<Object>> rotation(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.rotationOne(id, account, access.guestSpectating()), HttpStatus.OK);
	}

	@PostMapping("/rotations")
	public Mono<ResponseEntity<Object>> createRotation(@AuthenticationPrincipal Account account,
			@RequestBody RotationRequest request) {
		Mono<Integer> limit = account == null || account.admin() ? Mono.just(0)
				: users.usersMayCreateSeries().map(may -> may ? seriesProperties.maxPerUser() : 0);
		return limit.flatMap(most -> answer(
				tournaments -> tournaments.createRotation(request, account, most, Instant.now()), HttpStatus.CREATED));
	}

	@PutMapping("/rotations/{id}")
	public Mono<ResponseEntity<Object>> updateRotation(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody RotationRequest request) {
		return answer(tournaments -> tournaments.updateRotation(id, request, account, Instant.now()), HttpStatus.OK);
	}

	/** Makes a member's tournament the next one. */
	@PostMapping("/rotations/{id}/next")
	public Mono<ResponseEntity<Object>> playNext(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody RotationRequest.Next request) {
		return answer(tournaments -> tournaments.playNext(id, request.seriesId(), account, Instant.now()),
				HttpStatus.OK);
	}

	@PostMapping("/rotations/{id}/pause")
	public Mono<ResponseEntity<Object>> pauseRotation(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.pauseRotation(id, true, account, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/rotations/{id}/resume")
	public Mono<ResponseEntity<Object>> resumeRotation(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.pauseRotation(id, false, account, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/rotations/{id}/end")
	public Mono<ResponseEntity<Object>> endRotation(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.endRotation(id, account, Instant.now()), HttpStatus.OK);
	}

	/** The next start times of a rule, with when each opens; nothing is stored. */
	@PostMapping("/series/preview")
	public Mono<ResponseEntity<Object>> previewSeries(@AuthenticationPrincipal Account account,
			@RequestBody SeriesRequest request) {
		if (account == null) {
			return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Failure.unauthorized("server.account.signFirst")));
		}
		if (request == null || request.rule() == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("rule", "server.tournaments.daysTimesZoneFirst")));
		}
		Optional<Failure> problem = request.rule().problem();
		if (problem.isPresent()) {
			return Mono.just(ResponseEntity.badRequest().body(problem.get()));
		}
		int opensBefore = request.opensBeforeMinutes() == null ? 60 : request.opensBeforeMinutes();
		if (request.rule().runsBackToBack()) {
			// only the first start is known; the later ones depend on how long each tournament runs (F45)
			Instant first = request.rule().firstStart();
			return Mono.just(ResponseEntity.ok(first == null ? List.of()
					: List.of(new SeriesView.Upcoming(first, first.minus(Duration.ofMinutes(opensBefore)), false, null,
							request.name() == null ? null : request.name().strip() + " #1"))));
		}
		Instant now = Instant.now();
		Instant from = request.rule().firstDay().minusSeconds(1);
		List<SeriesView.Upcoming> upcoming = request.rule()
			.upcoming(from.isAfter(now) ? from : now, 5)
			.stream()
			.map(due -> new SeriesView.Upcoming(due, due.minus(Duration.ofMinutes(opensBefore)), false, null,
					null))
			.toList();
		return Mono.just(ResponseEntity.ok(upcoming));
	}

	/** The occurrences that start before {@code until} plus 30 minutes, for the update card (F27, F34). */
	@GetMapping("/series/occurrences")
	public Mono<ResponseEntity<Object>> occurrences(@AuthenticationPrincipal Account account,
			@RequestParam Instant until) {
		if (account == null || !account.admin()) {
			return Mono.just(ResponseEntity.status(HttpStatus.FORBIDDEN).body(Failure.forbidden("server.tournaments.adminsOnly")));
		}
		return director.ask(tournaments -> new Effects()
			.reply(tournaments.occurrencesBefore(Instant.now(), until.plus(Duration.ofMinutes(30)))))
			.map(effects -> ResponseEntity.ok(effects.reply()));
	}

	/** The site's pause (F24), for everyone: {@code {"pause": null}} when there is none. */
	@GetMapping("/site/pause")
	public Mono<ResponseEntity<Object>> sitePause() {
		return answer(Tournaments::sitePause, HttpStatus.OK);
	}

	/** An admin pauses every tournament, after running games or after current moves (F24). */
	@PutMapping("/site/pause")
	public Mono<ResponseEntity<Object>> pauseSite(@AuthenticationPrincipal Account account,
			@RequestBody PauseRequest request) {
		return request.mode() == null ? Mono.just(ResponseEntity.badRequest().body(Failure.invalid("mode", "server.tournaments.drainFreeze")))
				: answer(tournaments -> tournaments.pause(null, request.mode(), account, Instant.now()), HttpStatus.OK);
	}

	/** An admin lifts the site's pause (F24). */
	@DeleteMapping("/site/pause")
	public Mono<ResponseEntity<Object>> resumeSite(@AuthenticationPrincipal Account account) {
		return answer(tournaments -> tournaments.resume(null, account, Instant.now()), HttpStatus.OK);
	}

	/** The scheduled update (F27), for everyone: {@code {"update": null}} when there is none. */
	@GetMapping("/site/update")
	public Mono<ResponseEntity<Object>> siteUpdate() {
		return answer(tournaments -> tournaments.siteUpdate(Instant.now()), HttpStatus.OK);
	}

	/** An admin schedules the update for T, or changes it (F27). */
	@PutMapping("/site/update")
	public Mono<ResponseEntity<Object>> scheduleUpdate(@AuthenticationPrincipal Account account,
			@RequestBody UpdateRequest request) {
		if (request == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("at", "server.tournaments.missing")));
		}
		if (account == null || !account.admin() || request.serverVersion() == null || request.serverVersion().isBlank()) {
			return answer(tournaments -> tournaments.scheduleUpdate(request.at(), request.serverVersion(),
					request.clientVersion(), account, Instant.now()), HttpStatus.OK);
		}
		// with self-update the version's jar is downloaded and verified first (F28 §4.1); its manifest names the
		// client version, unless the admin gave one
		String serverVersion = request.serverVersion().strip();
		return installer.prepare(serverVersion)
			.flatMap(client -> answer(tournaments -> tournaments.scheduleUpdate(request.at(), serverVersion,
					request.clientVersion() != null && !request.clientVersion().isBlank() ? request.clientVersion()
							: client.orElse(null),
					account, Instant.now()), HttpStatus.OK))
			.onErrorResume(UpdateInstaller.UpdateRefusedException.class, refused -> Mono
				.just(ResponseEntity.badRequest().body(Failure.invalid("serverVersion", "server.problem", "problem", refused.getMessage()))));
	}

	/**
	 * An admin leaves the version early access is installing out (F28 §7): the pending update is cancelled and the
	 * version is skipped until a newer one comes.
	 */
	@PostMapping("/site/update/skip")
	public Mono<ResponseEntity<Object>> skipUpdate(@AuthenticationPrincipal Account account) {
		if (account == null || !account.admin()) {
			return answer(tournaments -> tournaments.cancelUpdate(account, Instant.now()), HttpStatus.OK);
		}
		return pendingEarlyAccess().flatMap(version -> version.isEmpty()
				? Mono.just(ResponseEntity.status(HttpStatus.CONFLICT)
					.<Object>body(Failure.conflict("server.tournaments.earlyAccessInstallsNo")))
				: installer.skip(version.get())
					.then(answer(tournaments -> tournaments.cancelUpdate(account, Instant.now()), HttpStatus.OK)));
	}

	/** The version early access waits to install, if it does. */
	private Mono<Optional<String>> pendingEarlyAccess() {
		return director.siteUpdate()
			.map(view -> Optional.ofNullable(((UpdateView) view).update())
				.filter(update -> update.earlyAccess() && update.state() == SiteUpdate.State.SCHEDULED)
				.map(UpdateView.Update::serverVersion));
	}

	/** An admin cancels the scheduled update (F27); one early access started is skipped (F28). */
	@DeleteMapping("/site/update")
	public Mono<ResponseEntity<Object>> cancelUpdate(@AuthenticationPrincipal Account account) {
		if (account == null || !account.admin()) {
			return answer(tournaments -> tournaments.cancelUpdate(account, Instant.now()), HttpStatus.OK);
		}
		// cancelling what early access waits for leaves that version out, else it would come back at the next look
		return pendingEarlyAccess().flatMap(version -> version.map(installer::skip).orElse(Mono.empty())
			.then(answer(tournaments -> tournaments.cancelUpdate(account, Instant.now()), HttpStatus.OK)));
	}

	/** For an admin, the cutoffs an update at {@code at} would give (F27). */
	@GetMapping("/site/update/preview")
	public Mono<ResponseEntity<Object>> updatePreview(@AuthenticationPrincipal Account account,
			@RequestParam(required = false) Instant at) {
		return answer(tournaments -> tournaments.updatePreview(at, account, Instant.now()), HttpStatus.OK);
	}

	/**
	 * @param at T
	 * @param serverVersion the server version it installs, or {@code null}
	 * @param clientVersion the client version it needs, or {@code null}
	 */
	record UpdateRequest(Instant at, String serverVersion, String clientVersion) {
	}

	/** An admin pauses one tournament (F24). */
	@PutMapping("/tournaments/{id}/pause")
	public Mono<ResponseEntity<Object>> pause(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody PauseRequest request) {
		return request.mode() == null ? Mono.just(ResponseEntity.badRequest().body(Failure.invalid("mode", "server.tournaments.drainFreeze")))
				: answer(tournaments -> tournaments.pause(id, request.mode(), account, Instant.now()), HttpStatus.OK);
	}

	/** An admin lifts a tournament's own pause (F24). */
	@DeleteMapping("/tournaments/{id}/pause")
	public Mono<ResponseEntity<Object>> resume(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return answer(tournaments -> tournaments.resume(id, account, Instant.now()), HttpStatus.OK);
	}

	/** @param mode {@code drain} or {@code freeze} */
	record PauseRequest(PauseMode mode) {
	}

	/** Fills a user slot ({@code slot} its index or id) or an open slot ({@code open}, the default). */
	@PostMapping("/tournaments/{id}/entries")
	public Mono<ResponseEntity<Object>> enter(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody EntryRequest request) {
		Optional<ResponseEntity<Object>> invalid = invalid(request == null ? null : request.client(),
				request == null ? null : request.engine());
		if (invalid.isPresent()) {
			return Mono.just(invalid.get());
		}
		return answer(tournaments -> tournaments.enter(id, account, request.slot(), request.client(), request.engine(),
				Instant.now()), HttpStatus.OK);
	}

	/** Withdraws the entry {@code user/client/engine}. */
	@DeleteMapping("/tournaments/{id}/entries/{user}/{client}/{engine}")
	public Mono<ResponseEntity<Object>> remove(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable String user, @PathVariable String client, @PathVariable String engine) {
		return answer(tournaments -> tournaments.remove(id, Entry.id(user + "/" + client, engine), account, Instant.now()),
				HttpStatus.OK);
	}

	/** Sets the time odds of the entry {@code user/client/engine} in percent, before the start (F35). */
	@PutMapping("/tournaments/{id}/entries/{user}/{client}/{engine}/odds")
	public Mono<ResponseEntity<Object>> odds(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable String user, @PathVariable String client, @PathVariable String engine,
			@RequestBody OddsRequest request) {
		if (request == null || request.percent() == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid("percent", "server.tournaments.wholePercentage")));
		}
		return answer(tournaments -> tournaments.setOdds(id, Entry.id(user + "/" + client, engine), request.percent(),
				account), HttpStatus.OK);
	}

	/**
	 * Time odds for an entry (F35).
	 *
	 * @param percent 25 to 400; 100 for none
	 */
	public record OddsRequest(Integer percent) {
	}

	/** An entry from before F05, whose client has no user: {@code client/engine}. */
	@DeleteMapping("/tournaments/{id}/entries/{client}/{engine}")
	public Mono<ResponseEntity<Object>> removeWithoutUser(@AuthenticationPrincipal Account account,
			@PathVariable UUID id, @PathVariable String client, @PathVariable String engine) {
		return answer(tournaments -> tournaments.remove(id, Entry.id(client, engine), account, Instant.now()),
				HttpStatus.OK);
	}

	/** An entry from before F09 that is not bound to an engine yet, by its client alone. */
	@DeleteMapping("/tournaments/{id}/entries/{client}")
	public Mono<ResponseEntity<Object>> removeUnbound(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable String client) {
		return answer(tournaments -> tournaments.remove(id, Entry.id(client, null), account, Instant.now()),
				HttpStatus.OK);
	}

	/** A user who has a slot asks the owner for another, for one more engine. */
	@PostMapping("/tournaments/{id}/requests")
	public Mono<ResponseEntity<Object>> request(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody EntryRequest request) {
		Optional<ResponseEntity<Object>> invalid = invalid(request == null ? null : request.client(),
				request == null ? null : request.engine());
		if (invalid.isPresent()) {
			return Mono.just(invalid.get());
		}
		return answer(tournaments -> tournaments.request(id, account, request.client(), request.engine(), Instant.now()),
				HttpStatus.OK);
	}

	/** The open requests; the tournament's view carries them too. */
	@GetMapping("/tournaments/{id}/requests")
	public Mono<ResponseEntity<Object>> requests(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return director.view(id, account)
			.<ResponseEntity<Object>>map(view -> ResponseEntity.ok(view.requests()))
			.defaultIfEmpty(ResponseEntity.status(HttpStatus.NOT_FOUND).body(Failure.unknown("server.tournaments.tournamentUnknown")));
	}

	@PostMapping("/tournaments/{id}/requests/{requestId}/accept")
	public Mono<ResponseEntity<Object>> accept(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable UUID requestId) {
		return answer(tournaments -> tournaments.accept(id, requestId, account, Instant.now()), HttpStatus.OK);
	}

	@PostMapping("/tournaments/{id}/requests/{requestId}/decline")
	public Mono<ResponseEntity<Object>> decline(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable UUID requestId) {
		return answer(tournaments -> tournaments.decline(id, requestId, account), HttpStatus.OK);
	}

	/** The user who asked takes the request back. */
	@DeleteMapping("/tournaments/{id}/requests/{requestId}")
	public Mono<ResponseEntity<Object>> withdrawRequest(@AuthenticationPrincipal Account account,
			@PathVariable UUID id, @PathVariable UUID requestId) {
		return answer(tournaments -> tournaments.decline(id, requestId, account), HttpStatus.OK);
	}

	/** A user who has an entry offers one more engine for a free open slot at the start (F30). */
	@PostMapping("/tournaments/{id}/fillers")
	public Mono<ResponseEntity<Object>> addFiller(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody EntryRequest request) {
		Optional<ResponseEntity<Object>> invalid = invalid(request == null ? null : request.client(),
				request == null ? null : request.engine());
		if (invalid.isPresent()) {
			return Mono.just(invalid.get());
		}
		return answer(tournaments -> tournaments.addFiller(id, account, request.client(), request.engine(), Instant.now()),
				HttpStatus.OK);
	}

	/** The user who offered a filler takes it back, or the owner or an admin removes it (F30). */
	@DeleteMapping("/tournaments/{id}/fillers/{fillerId}")
	public Mono<ResponseEntity<Object>> removeFiller(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@PathVariable UUID fillerId) {
		return answer(tournaments -> tournaments.removeFiller(id, fillerId, account), HttpStatus.OK);
	}

	/** An invited user declines their empty user slots. */
	@DeleteMapping("/tournaments/{id}/invitation")
	public Mono<ResponseEntity<Object>> declineInvitation(@AuthenticationPrincipal Account account,
			@PathVariable UUID id) {
		return answer(tournaments -> tournaments.declineInvitation(id, account), HttpStatus.OK);
	}

	@GetMapping("/tournaments/{id}/pgn")
	public Mono<ResponseEntity<String>> pgn(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return director.view(id, account)
			.flatMap(view -> repository.pgns(id)
				.collectList()
				.map(pgns -> ResponseEntity.ok()
					.contentType(PGN)
					.header("Content-Disposition", "attachment; filename=\"tournament-" + id + ".pgn\"")
					.body(String.join("\n", pgns))))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/** A 400 for user slots that name no confirmed user, or empty. */
	private Mono<ResponseEntity<Object>> knownUsers(TournamentSettings settings) {
		if (settings == null) {
			return Mono.just(ResponseEntity.badRequest().body(Failure.invalid(null, "server.tournaments.settingsAreMissing")));
		}
		List<String> names = settings.slots().stream().map(Slot::user).filter(Objects::nonNull).map(String::strip).toList();
		if (names.isEmpty()) {
			return Mono.empty();
		}
		return users.unknown(names)
			.flatMap(unknown -> unknown.isEmpty() ? Mono.empty()
					: Mono.just(ResponseEntity.badRequest()
						.body((Object) Failure.invalid("slots", "server.tournaments.noSuchUser", "unknown", String.join(", ", unknown)))));
	}

	/**
	 * A refusal when the settings ask for more tablebase pieces than this server has (F16); the range itself is checked
	 * with the other settings.
	 */
	private Mono<ResponseEntity<Object>> tablebaseRefusal(TournamentSettings settings) {
		Adjudication.TablebaseRule rule = settings.adjudication() == null ? null : settings.adjudication().tablebase();
		if (rule == null || rule.maxPieces() == null) {
			return Mono.empty();
		}
		return tablebases.pieces()
			.filter(pieces -> rule.maxPieces() > pieces)
			.map(pieces -> ResponseEntity.badRequest()
				.body((Object) Failure.invalid("adjudication.tablebase.maxPieces", pieces == 0
						? Text.of("server.tournaments.noTablebases")
						: Text.of("server.tournaments.tablebasesUpTo", "pieces", pieces))));
	}

	private static Optional<ResponseEntity<Object>> invalid(String client, String engine) {
		if (client == null || client.isBlank()) {
			return Optional.of(ResponseEntity.badRequest().body(Failure.invalid("client", "server.tournaments.clientSNameNeeded")));
		}
		if (engine == null || engine.isBlank()) {
			return Optional.of(ResponseEntity.badRequest().body(Failure.invalid("engine", "server.tournaments.engineSNameNeeded")));
		}
		return Optional.empty();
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
			.body(Failure.invalid(field, field == null ? Text.of("server.tournaments.unreadable")
					: Text.of("server.tournaments.invalidValue", "field", field)));
	}

	private Mono<ResponseEntity<Object>> answer(Function<Tournaments, Effects> request, HttpStatus success) {
		return director.ask(request).map(effects -> response(effects, success));
	}

	private static ResponseEntity<Object> response(Effects effects, HttpStatus success) {
		Failure failure = effects.failure();
		if (failure != null) {
			return ResponseEntity.status(failure.status()).body(failure);
		}
		if (success == HttpStatus.NO_CONTENT) {
			return ResponseEntity.noContent().build();
		}
		return ResponseEntity.status(success).body(effects.reply());
	}

	/**
	 * An engine of a client to enter, or to ask a slot for.
	 *
	 * @param slot the index or id of a user slot, or {@code open} (the default) for an open slot
	 * @param client the client's name, {@code username/client}
	 * @param engine the engine's name in the client's configuration
	 */
	public record EntryRequest(String slot, String client, String engine) {
	}
}
