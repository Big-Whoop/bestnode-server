package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.UserDirectory;
import ch.fahsel.bestnode.server.book.Books;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Opens the occurrences of series and starts tournaments at their start time (F34, ADR 0052). Every
 * {@code bestnode.series.tick} it asks the tournaments what is due, looks up each owner's account as it is now, and
 * hands the work back: an occurrence opens as a tournament of its owner, a start runs as if the owner pressed Start.
 * A refused start is reported back, which retries it within its allowance or queues it (F33).
 */
@Component
public class SeriesScheduler implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(SeriesScheduler.class);

	private final TournamentDirector director;

	private final TournamentStarts starts;

	private final UserDirectory users;

	private final Books books;

	private final SeriesProperties properties;

	private Disposable running;

	SeriesScheduler(TournamentDirector director, TournamentStarts starts, UserDirectory users, Books books,
			SeriesProperties properties) {
		this.director = director;
		this.starts = starts;
		this.users = users;
		this.books = books;
		this.properties = properties;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = run().subscribe(nothing -> {
			}, error -> LOG.error("Series and start times stopped: {}", error.getMessage(), error));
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

	/** Does what is due at every tick, one tick after the other; a failure skips only that tick. */
	Flux<Void> run() {
		return Flux.interval(properties.tick(), properties.tick())
			.onBackpressureDrop()
			.concatMap(tick -> once().onErrorResume(error -> {
				LOG.error("Series and start times failed: {}", error.getMessage(), error);
				return Mono.empty();
			}));
	}

	/** Opens and starts what is due now. */
	Mono<Void> once() {
		return director.ask(tournaments -> tournaments.seriesWork(Instant.now()))
			.flatMap(effects -> effects.reply() instanceof SeriesWork work ? Mono.just(work) : Mono.empty())
			.flatMap(work -> Flux.fromIterable(work.opens())
				.concatMap(this::open)
				.thenMany(Flux.fromIterable(work.starts()).concatMap(this::start))
				.then());
	}

	private Mono<Void> open(SeriesWork.Open open) {
		Mono<Optional<Account>> owner = users.account(open.ownerId()).map(Optional::of).defaultIfEmpty(Optional.empty());
		Mono<Optional<ch.fahsel.bestnode.server.book.Book>> book = open.book() == null ? Mono.just(Optional.empty())
				: books.book(open.book()).map(Optional::of).defaultIfEmpty(Optional.empty());
		return Mono.zip(owner, book)
			.flatMap(both -> director.ask(tournaments -> tournaments.openOccurrence(open.seriesId(), open.due(),
					both.getT1().orElse(null), both.getT2().orElse(null), Instant.now())))
			.then();
	}

	private Mono<Void> start(SeriesWork.Start start) {
		return users.account(start.ownerId())
			.map(Optional::of)
			.defaultIfEmpty(Optional.empty())
			.flatMap(owner -> owner.isEmpty()
					? director.ask(tournaments -> tournaments.startRefused(start.tournamentId(),
							"its owner can no longer start it", false, Instant.now()))
					: starts.start(start.tournamentId(), owner.get())
						.flatMap(effects -> effects.failure() == null ? Mono.just(effects)
								: director.ask(tournaments -> tournaments.startRefused(start.tournamentId(),
										effects.failure().reason(), owner.get().admin(), Instant.now()))))
			.then();
	}
}
