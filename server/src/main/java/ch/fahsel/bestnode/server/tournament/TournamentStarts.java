package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.book.Books;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Starts tournaments: those a user starts, and the queued ones whose owner's running tournament has ended (F33),
 * one at a time in the order the director asks for them. A tournament with an opening book (F19) has its openings
 * read first, for as many position numbers as its entries make.
 */
@Component
public class TournamentStarts implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(TournamentStarts.class);

	private final TournamentDirector director;

	private final Books books;

	private Disposable running;

	TournamentStarts(TournamentDirector director, Books books) {
		this.director = director;
		this.books = books;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = run().subscribe(nothing -> {
			}, error -> LOG.error("Queued tournaments no longer start: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	/** Starts each queued tournament the director asks for, one after the other; a failure skips only that one. */
	Flux<Effects> run() {
		return director.queuedStarts()
			.concatMap(id -> startQueued(id).onErrorResume(error -> {
				LOG.error("The queued tournament {} could not be started: {}", id, error.getMessage(), error);
				return Mono.empty();
			}));
	}

	/**
	 * Starts a tournament for the actor. Should its settings or entries change while its openings are read, the
	 * start is refused (409).
	 */
	Mono<Effects> start(UUID id, Account actor) {
		return director.ask(tournaments -> tournaments.bookPlan(id, actor))
			.flatMap(effects -> effects.reply() instanceof Tournaments.BookPlan plan
					? openings(plan).flatMap(
							book -> director.ask(tournaments -> tournaments.start(id, actor, Instant.now(), plan, book)))
					: director.ask(tournaments -> tournaments.start(id, actor, Instant.now())));
	}

	/** Starts the first queued tournament of its owner, as if the owner started it now (F33). */
	Mono<Effects> startQueued(UUID id) {
		return director.ask(tournaments -> tournaments.queuedBookPlan(id))
			.flatMap(effects -> effects.reply() instanceof Tournaments.BookPlan plan
					? openings(plan).flatMap(book -> director
						.ask(tournaments -> tournaments.startQueued(id, Instant.now(), plan, book)))
					: director.ask(tournaments -> tournaments.startQueued(id, Instant.now(), null, List.of())));
	}

	/** The start positions a tournament's book gives its position numbers; empty when the book cannot be read. */
	private Mono<List<StartPosition>> openings(Tournaments.BookPlan plan) {
		Openings openings = plan.openings();
		return books.book(openings.book())
			.filter(book -> book.openings() > 0)
			.flatMap(book -> books
				.openings(book.id(), BookDraw.numbers(openings, book.openings(), plan.positions(), new SecureRandom()))
				.map(chosen -> chosen.stream().map(opening -> BookDraw.start(opening, openings, book.name())).toList()))
			.defaultIfEmpty(List.of());
	}
}
