package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.tablebase.TablebaseDownloadException.Kind;
import ch.fahsel.bestnode.server.tablebase.TablebaseDownloadStore.Download;
import ch.fahsel.bestnode.server.tablebase.TablebaseDownloadStore.State;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.retry.Retry;

/**
 * The server downloads Syzygy tables itself (F32, ADR 0050): an admin chooses a target, 3 to 5 or 3 to 6 pieces, and
 * this downloads the WDL files that are missing, one at a time, level 5 before level 6, each checked against the
 * shipped list, and has {@link Tablebases} list the directories again when a level is complete, so that games use it
 * without a restart. The target and the state are in the database; the files are the progress, so that a restart, or
 * a newer version after a self-update, continues where this one stopped.
 * <p>
 * One stream does the work, subscribed at the start: every change an admin makes is stored and then signalled to it,
 * and the signal replaces whatever it was doing (a transfer is cancelled; its partial file stays).
 */
@Component
public class TablebaseDownloads implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(TablebaseDownloads.class);

	/** How often one mirror is asked again for a file whose size or checksum was wrong. */
	private static final int CONTENT_ATTEMPTS = 3;

	/** Over how long the rate on the card is measured. */
	private static final long RATE_WINDOW_NANOS = Duration.ofSeconds(2).toNanos();

	private final TablebaseDownloadProperties properties;

	private final TablebaseDownloadStore store;

	private final Tablebases tablebases;

	private final TablebaseMirrors mirrors;

	private final BlockingEdge edge;

	private final SyzygyFiles files;

	private final Optional<TablebaseFolder> folder;

	/** Signals that the stored download changed; the stream reads it again. */
	private final Sinks.Many<Boolean> changes = Sinks.many().multicast().directBestEffort();

	/** What the stream is doing right now, for the card; {@code null} when it does nothing. */
	private final AtomicReference<TablebaseDownloadView.Current> current = new AtomicReference<>();

	private final AtomicLong rate = new AtomicLong();

	private final AtomicLong windowStart = new AtomicLong(System.nanoTime());

	private final AtomicLong windowBytes = new AtomicLong();

	private volatile Disposable work;

	public TablebaseDownloads(TablebaseDownloadProperties properties, TablebaseProperties tables,
			TablebaseDownloadStore store,
			Tablebases tablebases, TablebaseMirrors mirrors, BlockingEdge edge, SyzygyFiles files) {
		this.properties = properties;
		this.store = store;
		this.tablebases = tablebases;
		this.mirrors = mirrors;
		this.edge = edge;
		this.files = files;
		this.folder = properties.downloadFolder().map(path -> new TablebaseFolder(path, tables.syzygyPaths(), files));
	}

	// The stream

	@Override
	public void start() {
		if (folder.isEmpty()) {
			return;
		}
		work = changes.asFlux()
			.map(change -> false)
			.startWith(true)
			.switchMap(atStart -> run(atStart).onErrorResume(error -> {
				LOG.warn("The tablebase download stopped: {}", error.toString());
				return Mono.empty();
			}))
			.subscribe();
	}

	@Override
	public void stop() {
		Disposable running = work;
		if (running != null) {
			// cancels the transfer; the partial file stays and the next start continues it
			running.dispose();
			work = null;
		}
	}

	@Override
	public boolean isRunning() {
		return work != null;
	}

	/**
	 * Does what the stored download asks for: finishes a removal (the tables an admin took out were set aside when
	 * the target was lowered; here they go out of use and are deleted), then downloads what is missing.
	 */
	private Mono<Void> run(boolean atStart) {
		TablebaseFolder at = folder.orElseThrow();
		return edge.blocking(at::off).flatMap(off -> off.isPresent() ? Mono.<Void>empty()
				: store.load().flatMap(download -> tidy(at, download.target()).then(Mono.defer(() -> {
					if (download.state() == State.DOWNLOADING) {
						return download(at, download.target());
					}
					// a release that ships a corrected list checks the files against it at its first start
					if (atStart && download.state() == State.DONE) {
						return edge.blocking(at::checkedAgainstAnotherList)
							.filter(another -> another)
							.flatMap(another -> store
								.save(new Download(download.target(), State.DOWNLOADING, null, Instant.now()))
								.then(download(at, download.target())));
					}
					return Mono.empty();
				}))));
	}

	/**
	 * Finishes a removal an admin asked for by lowering the target: here, after the signal has cancelled whatever the
	 * stream was downloading, the tables above the stored target are set aside, go out of use and are deleted.
	 */
	private Mono<Void> tidy(TablebaseFolder at, int target) {
		return edge.blocking(() -> TablebaseMirrors.unlessCancelled(() -> {
			if (!at.hasRemoved()) {
				return false;
			}
			at.setAside(target);
			return true;
		}, false))
			.filter(removing -> removing)
			.flatMap(removing -> tablebases.relist())
			.flatMap(listed -> edge.blocking(() -> TablebaseMirrors.unlessCancelled(() -> {
				at.deleteRemoved();
				return true;
			}, false)))
			.filter(deleted -> deleted)
			.doOnNext(deleted -> LOG.info("Removed the downloaded Syzygy tables above {} pieces", target))
			.then();
	}

	private Mono<Void> download(TablebaseFolder at, int target) {
		return Flux.fromIterable(SyzygyFiles.LEVELS)
			.filter(level -> level <= target)
			.concatMap(level -> Flux.fromIterable(files.level(level))
				.concatMap(entry -> ensure(at, entry, target), 1)
				.then(tablebases.relist())
				.doOnNext(found -> LOG.info("{}, downloaded", found.summary())), 1)
			.then(Mono.defer(() -> store.end(target, State.DONE, null, Instant.now())))
			.onErrorResume(TablebaseDownloadException.class, error -> {
				LOG.warn("The tablebase download failed: {}", error.getMessage());
				return store.end(target, State.FAILED, error.getMessage(), Instant.now());
			})
			.doFinally(signal -> {
				current.set(null);
				rate.set(0);
			});
	}

	/** Makes sure one table is there: checks the file that is, or downloads the one that is missing. */
	private Mono<Void> ensure(TablebaseFolder at, SyzygyFiles.Entry entry, int target) {
		return edge.blocking(() -> TablebaseMirrors.unlessCancelled(() -> {
			if (at.unchecked(entry)) {
				current.set(new TablebaseDownloadView.Current(entry.file(), entry.size(), entry.size(), true));
			}
			return at.present(entry);
		}, true)).onErrorMap(error -> !(error instanceof TablebaseDownloadException),
				error -> new TablebaseDownloadException(Kind.SPACE,
						"checking " + entry.file() + " failed: " + TablebaseMirrors.reason(error), error))
			.flatMap(present -> present ? Mono.empty() : fetch(at, entry, target));
	}

	/**
	 * Downloads one table: from the first mirror that delivers it, and when none does, again after a while, for as
	 * long as {@code retry-for} since the last progress. A file that no mirror delivers with the right checksum, and a
	 * disk without room, end the download at once.
	 */
	private Mono<Void> fetch(TablebaseFolder at, SyzygyFiles.Entry entry, int target) {
		return Mono.defer(() -> {
			AtomicReference<Instant> failingSince = new AtomicReference<>();
			AtomicLong retries = new AtomicLong();
			AtomicLong best = new AtomicLong(-1);
			return fromMirrors(at, entry, target).retryWhen(Retry.from(failures -> failures.concatMap(failure -> {
				Throwable error = failure.failure();
				if (!(error instanceof TablebaseDownloadException failed) || failed.kind() != Kind.MIRROR) {
					return Mono.error(error);
				}
				TablebaseDownloadView.Current now = current.get();
				long received = now == null ? 0 : now.received();
				if (received > best.getAndSet(Math.max(received, best.get()))) {
					// the transfer got further than before: the hour starts again
					failingSince.set(Instant.now());
					retries.set(0);
				}
				failingSince.compareAndSet(null, Instant.now());
				List<Duration> delays = properties.retryDelays();
				Duration delay = delays.get((int) Math.min(retries.getAndIncrement(), delays.size() - 1));
				Duration failing = Duration.between(failingSince.get(), Instant.now());
				if (failing.plus(delay).compareTo(properties.retryFor()) > 0) {
					return Mono.error(new TablebaseDownloadException(Kind.MIRROR, properties.retryFor().isZero()
							? failed.getMessage() : failed.getMessage() + ", retried for " + words(properties.retryFor()),
							failed));
				}
				LOG.info("Tablebase download: {}; trying again in {}", failed.getMessage(), words(delay));
				return Mono.delay(delay);
			})));
		});
	}

	/** One try of every mirror in turn; the error of the last one if none delivers the table. */
	private Mono<Void> fromMirrors(TablebaseFolder at, SyzygyFiles.Entry entry, int target) {
		return Mono.defer(() -> {
			AtomicReference<TablebaseDownloadException> last = new AtomicReference<>();
			return Flux.fromIterable(properties.mirrors())
				.concatMap(mirror -> fromMirror(at, mirror, entry, target).thenReturn(true)
					.onErrorResume(TablebaseDownloadException.class, error -> {
						if (error.kind() == Kind.SPACE) {
							return Mono.error(error);
						}
						// a mirror with a wrong file weighs more than one that could not be reached
						if (last.get() == null || last.get().kind() != Kind.CONTENT || error.kind() == Kind.CONTENT) {
							last.set(error);
						}
						return Mono.just(false);
					}), 1)
				.filter(delivered -> delivered)
				.next()
				.switchIfEmpty(Mono.defer(() -> Mono.error(last.get() != null ? last.get()
						: new TablebaseDownloadException(Kind.REFUSED, "no mirror is configured"))))
				.then();
		});
	}

	/** The table from one mirror: room on the disk, the transfer, the checksum, the move into the folder. */
	private Mono<Void> fromMirror(TablebaseFolder at, String mirror, SyzygyFiles.Entry entry, int target) {
		Mono<Void> once = edge.blocking(() -> TablebaseMirrors.unlessCancelled(() -> {
			room(at, target).ifPresent(shortage -> {
				throw new TablebaseDownloadException(Kind.SPACE, shortage);
			});
			return at.begun(entry);
		}, 0L))
			.flatMap(begun -> mirrors.fetch(mirror, entry, at.partial(entry), begun, received -> received(entry, received))
				.then(edge.blocking(() -> TablebaseMirrors.unlessCancelled(() -> {
					at.accept(entry);
					return true;
				}, false))))
			.onErrorMap(error -> !(error instanceof TablebaseDownloadException),
					error -> new TablebaseDownloadException(Kind.SPACE,
							"storing " + entry.file() + " failed: " + TablebaseMirrors.reason(error), error))
			.then();
		return once.retryWhen(Retry.max(CONTENT_ATTEMPTS - 1)
			.filter(error -> error instanceof TablebaseDownloadException failed && failed.kind() == Kind.CONTENT)
			.onRetryExhaustedThrow((spec, signal) -> signal.failure()));
	}

	private void received(SyzygyFiles.Entry entry, long received) {
		TablebaseDownloadView.Current before = current
			.getAndSet(new TablebaseDownloadView.Current(entry.file(), entry.size(), received, false));
		long now = System.nanoTime();
		long gained = before != null && before.name().equals(entry.file()) && !before.checking()
				? Math.max(received - before.received(), 0) : 0;
		long bytes = windowBytes.addAndGet(gained);
		long since = now - windowStart.get();
		if (since >= RATE_WINDOW_NANOS) {
			rate.set((long) (bytes * 1e9 / since));
			windowStart.set(now);
			windowBytes.set(0);
		}
	}

	/** Why the target does not fit on the disk, if it does not: what it still needs plus what must stay free. */
	private Optional<String> room(TablebaseFolder at, int target) {
		long remaining = at.remaining(target);
		long free = at.free();
		long keep = properties.minFree().toBytes();
		if (remaining == 0 || free < 0 || remaining + keep <= free) {
			return Optional.empty();
		}
		return Optional.of("Needs " + size(remaining) + " plus " + size(keep) + " to stay free, " + size(free)
				+ " are free.");
	}

	// What an admin asks for

	/** The download and the tables, for the card. */
	public Mono<TablebaseDownloadView> view() {
		return store.load().flatMap(download -> edge.blocking(() -> view(download)));
	}

	private TablebaseDownloadView view(Download download) {
		int available = tablebases.current().pieces();
		String off = folder.isEmpty() ? "no download folder is configured" : folder.get().off().orElse(null);
		List<TablebaseDownloadView.Level> levels = new ArrayList<>();
		for (int level : SyzygyFiles.LEVELS) {
			long bytes = 0;
			long presentBytes = 0;
			int present = 0;
			int downloaded = 0;
			long downloadedBytes = 0;
			List<SyzygyFiles.Entry> entries = files.level(level);
			for (SyzygyFiles.Entry entry : entries) {
				bytes += entry.size();
				TablebaseFolder.Place place = folder.map(at -> at.place(entry)).orElse(TablebaseFolder.Place.MISSING);
				if (place != TablebaseFolder.Place.MISSING) {
					present++;
					presentBytes += entry.size();
				}
				if (place == TablebaseFolder.Place.DOWNLOADED) {
					downloaded++;
					downloadedBytes += entry.size();
				}
			}
			levels.add(new TablebaseDownloadView.Level(level, entries.size(), bytes, present, presentBytes, downloaded,
					downloadedBytes, available >= level));
		}
		boolean working = download.state() == State.DOWNLOADING;
		return new TablebaseDownloadView(available, folder.map(at -> at.folder().toString()).orElse(null), off == null,
				off, folder.filter(at -> off == null).map(TablebaseFolder::free).filter(free -> free >= 0).orElse(null),
				properties.minFree().toBytes(), download.target(), download.state().value(), download.error(),
				download.changedAt(), levels, working ? current.get() : null, working ? rate.get() : 0);
	}

	/**
	 * An admin chooses the target: 0 removes every downloaded table, 5 keeps or downloads 3 to 5 pieces, 6 also the
	 * 6-piece tables. Refused when downloads are off or the target does not fit on the disk.
	 */
	public Mono<TablebaseDownloadView> target(int target) {
		if (!validTarget(target)) {
			return Mono.error(new TablebaseDownloadException(Kind.REFUSED, "the target is 0, 5 or 6 pieces"));
		}
		return change((at, before) -> {
			if (target > 0) {
				room(at, target).ifPresent(shortage -> {
					throw new TablebaseDownloadException(Kind.SPACE, shortage);
				});
			}
			if (target < before.target()) {
				// only a lowered target removes tables: marked here, done by the stream once it has stopped downloading
				at.markRemoval();
			}
			return true;
		}, download -> new Download(target, target == 0 ? State.IDLE : State.DOWNLOADING, null, Instant.now()));
	}

	/** Stops the transfer; what was begun stays. */
	public Mono<TablebaseDownloadView> pause() {
		return change((at, before) -> true, download -> {
			if (download.state() != State.DOWNLOADING) {
				throw new TablebaseDownloadException(Kind.REFUSED, "no download is running");
			}
			return new Download(download.target(), State.PAUSED, null, Instant.now());
		});
	}

	/** Continues a paused or failed download. */
	public Mono<TablebaseDownloadView> resume() {
		return change((at, before) -> true, download -> {
			if (download.state() != State.PAUSED && download.state() != State.FAILED) {
				throw new TablebaseDownloadException(Kind.REFUSED, "no download is paused or failed");
			}
			return new Download(download.target(), State.DOWNLOADING, null, Instant.now());
		});
	}

	/** Checks every downloaded table against the list again, and downloads again what does not match. */
	public Mono<TablebaseDownloadView> check() {
		return change((at, before) -> {
			at.forgetVerified();
			return true;
		}, download -> {
			if (download.target() == 0) {
				throw new TablebaseDownloadException(Kind.REFUSED, "no tables were downloaded");
			}
			return new Download(download.target(), State.DOWNLOADING, null, Instant.now());
		});
	}

	private Mono<TablebaseDownloadView> change(FolderCheck check, UnaryOperator<Download> next) {
		if (folder.isEmpty()) {
			return Mono.error(new TablebaseDownloadException(Kind.REFUSED,
					"downloads are off: no download folder is configured"));
		}
		TablebaseFolder at = folder.get();
		return store.load().flatMap(download -> {
			Download changed = next.apply(download);
			return edge.blocking(() -> {
				at.off().ifPresent(off -> {
					throw new TablebaseDownloadException(Kind.REFUSED, "downloads are off: " + off);
				});
				return check.check(at, download);
			}).then(store.save(changed));
		}).then(Mono.fromRunnable(() -> changes.emitNext(true, Sinks.EmitFailureHandler.busyLooping(Duration.ofSeconds(1)))))
			.then(view());
	}

	/** A check or a change in the folder before the download is stored. */
	@FunctionalInterface
	private interface FolderCheck {

		boolean check(TablebaseFolder at, Download before) throws IOException;

	}

	/** Whether a target can be chosen: none, or one of the levels. */
	public static boolean validTarget(int target) {
		return target == 0 || SyzygyFiles.LEVELS.contains(target);
	}

	static String size(long bytes) {
		double gib = bytes / (double) (1L << 30);
		if (gib >= 1) {
			return String.format(Locale.ROOT, "%.1f GiB", gib);
		}
		return bytes >= 1L << 20 ? String.format(Locale.ROOT, "%.0f MiB", bytes / (double) (1L << 20))
				: String.format(Locale.ROOT, "%.0f KiB", bytes / 1024.0);
	}

	private static String words(Duration duration) {
		if (duration.toHours() >= 1 && duration.toMinutesPart() == 0) {
			return duration.toHours() == 1 ? "1 hour" : duration.toHours() + " hours";
		}
		if (duration.toMinutes() >= 1 && duration.toSecondsPart() == 0) {
			return duration.toMinutes() == 1 ? "1 minute" : duration.toMinutes() + " minutes";
		}
		return duration.toSeconds() == 1 ? "1 second" : duration.toSeconds() + " seconds";
	}
}
