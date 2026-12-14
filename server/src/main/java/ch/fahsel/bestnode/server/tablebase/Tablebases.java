package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * The server's Syzygy tables (F16): the operator's directories and the download folder (F32), listed at the start, on a
 * virtual thread, and again whenever the downloader completes or removes a level, without a restart. Until the first
 * listing is done, {@link #tables} waits for it and {@link #current} has none.
 */
@Component
public class Tablebases implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(Tablebases.class);

	private final TablebaseProperties properties;

	private final Optional<Path> downloadFolder;

	private final BlockingEdge edge;

	private final Mono<SyzygyTablebase> first;

	/** The tables of the latest listing, once there is one; the first listing until then. */
	private volatile Mono<SyzygyTablebase> latest;

	/** The tables once listed, for the arbiters, which cannot wait for them. */
	private volatile SyzygyTablebase listed = SyzygyTablebase.none();

	private volatile boolean running;

	public Tablebases(TablebaseProperties properties, TablebaseDownloadProperties download, BlockingEdge edge) {
		this.properties = properties;
		this.downloadFolder = download.downloadFolder();
		this.edge = edge;
		this.first = listing(SyzygyTablebase::none).cache();
		this.latest = first;
	}

	/** Tables without a download folder, as F16 had them (tests). */
	public static Tablebases withoutDownloads(TablebaseProperties properties, BlockingEdge edge) {
		return new Tablebases(properties, new TablebaseDownloadProperties("", List.of(), null, null, null, null), edge);
	}

	private Mono<SyzygyTablebase> listing(Supplier<SyzygyTablebase> otherwise) {
		return Mono.defer(() -> {
			List<Path> directories = new ArrayList<>(properties.syzygyPaths());
			if (directories.isEmpty() && downloadFolder.isEmpty()) {
				return Mono.just(SyzygyTablebase.none());
			}
			return edge.blocking(() -> {
				downloadFolder.filter(Files::isDirectory).ifPresent(directories::add);
				return directories.isEmpty() ? SyzygyTablebase.none()
						: SyzygyTablebase.open(directories, properties.maxPieces());
			});
		}).onErrorResume(e -> {
			// the site and the tournament form depend on the listing: without a first one, no tables; a later one that
			// fails leaves the tables as they were
			LOG.warn("Listing the Syzygy tables failed: {}", e.toString());
			return Mono.just(otherwise.get());
		}).doOnNext(found -> listed = found);
	}

	/**
	 * Lists the directories again and uses what is there from the next probe on (F32): a level completed or removed by
	 * the downloader. The tables of the previous listing are released once no probe holds them (automatic arenas).
	 */
	public Mono<SyzygyTablebase> relist() {
		// after the first listing, so that the older one never replaces the newer
		return first.then(listing(() -> listed)).doOnNext(found -> latest = Mono.just(found));
	}

	/** The tables if they have been listed, else none. */
	public SyzygyTablebase current() {
		return listed;
	}

	/** The tables, once listed. */
	public Mono<SyzygyTablebase> tables() {
		return Mono.defer(() -> latest);
	}

	/** The most pieces a position may have to be looked up: 0 without tables. */
	public Mono<Integer> pieces() {
		return tables().map(SyzygyTablebase::pieces);
	}

	@Override
	public void start() {
		// lists the directories now, so that the log says at the start what was found
		first.subscribe();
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
