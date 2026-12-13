package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * The server's Syzygy tables (F16): listed once, at the start, on a virtual thread, and kept. Until the listing is
 * done, {@link #tables} waits for it and {@link #current} has none.
 */
@Component
public class Tablebases implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(Tablebases.class);

	private final Mono<SyzygyTablebase> tables;

	/** The tables once listed, for the arbiters, which cannot wait for them. */
	private volatile SyzygyTablebase listed = SyzygyTablebase.none();

	private volatile boolean running;

	public Tablebases(TablebaseProperties properties, BlockingEdge edge) {
		tables = properties.syzygyPaths().isEmpty() ? Mono.just(SyzygyTablebase.none())
				: edge.blocking(() -> SyzygyTablebase.open(properties.syzygyPaths(), properties.maxPieces()))
					.onErrorResume(e -> {
						// the site and the tournament form depend on the listing: without it, no tables
						LOG.warn("Listing the Syzygy tables failed, the server has none: {}", e.toString());
						return Mono.just(SyzygyTablebase.none());
					})
					.doOnNext(found -> listed = found)
					.cache();
	}

	/** The tables if they have been listed, else none. */
	public SyzygyTablebase current() {
		return listed;
	}

	/** The tables, once listed. */
	public Mono<SyzygyTablebase> tables() {
		return tables;
	}

	/** The most pieces a position may have to be looked up: 0 without tables. */
	public Mono<Integer> pieces() {
		return tables.map(SyzygyTablebase::pieces);
	}

	@Override
	public void start() {
		// lists the directories now, so that the log says at the start what was found
		tables.subscribe();
		running = true;
	}

	@Override
	public void stop() {
		running = false;
	}

	@Override
	public boolean isRunning() {
		return running;
	}
}
