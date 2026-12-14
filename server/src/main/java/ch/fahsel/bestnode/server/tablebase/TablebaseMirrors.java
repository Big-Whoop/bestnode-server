package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import io.netty.channel.ChannelOption;
import io.netty.handler.codec.http.HttpHeaderNames;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.HttpClientResponse;
import reactor.netty.http.client.PrematureCloseException;

/**
 * The server's requests for Syzygy tables (F32, ADR 0050): one file from one mirror, written to its partial file as it
 * arrives, continued where an earlier transfer stopped ({@code Range}), at most its listed size, and only from or
 * redirected to the hosts of the configured mirrors, over HTTPS (plain HTTP only to a loopback host, for tests).
 */
@Component
public class TablebaseMirrors {

	private static final Duration CONNECT = Duration.ofSeconds(30);

	/** How long the mirror may send nothing before the transfer counts as broken. */
	private static final Duration IDLE = Duration.ofSeconds(60);

	private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

	/** How much is gathered before it is written, at most. */
	private static final long WRITE_BYTES = 1 << 20;

	private final TablebaseDownloadProperties properties;

	private final BlockingEdge edge;

	private final HttpClient http;

	TablebaseMirrors(TablebaseDownloadProperties properties, BlockingEdge edge) {
		this.properties = properties;
		this.edge = edge;
		this.http = HttpClient.create()
			.proxyWithSystemProperties()
			.headers(headers -> headers.set(HttpHeaderNames.USER_AGENT, "BestNode-server"))
			.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) CONNECT.toMillis())
			.responseTimeout(IDLE)
			.followRedirect((request, response) -> REDIRECTS.contains(response.status().code())
					&& allowedRedirect(response));
	}

	/**
	 * Brings the partial file up to the table's size from the mirror: asks for the rest when {@code begun} bytes are
	 * there, and starts over when the mirror sends the whole file anyway. {@code received} is told how much of the file
	 * is there, as it grows.
	 */
	Mono<Void> fetch(String mirror, SyzygyFiles.Entry entry, Path partial, long begun, LongConsumer received) {
		return Mono.defer(() -> {
			URI url = properties.url(mirror, entry);
			if (!properties.allows(url)) {
				return Mono.error(mirror(url.getHost() + " is not a host of the configured mirrors"));
			}
			received.accept(begun);
			if (begun == entry.size()) {
				return Mono.empty();
			}
			AtomicLong written = new AtomicLong(begun);
			// where this transfer began in the file: 0 once the mirror sends the whole file
			AtomicLong base = new AtomicLong(begun);
			AtomicLong gathered = new AtomicLong();
			long started = System.nanoTime();
			long batch = batch();
			return http.headers(headers -> {
				if (begun > 0) {
					headers.set(HttpHeaderNames.RANGE, "bytes=" + begun + "-");
				}
			}).get().uri(url).response((response, body) -> {
				int code = response.status().code();
				if (code == 206 && begun > 0) {
					return body.asByteArray();
				}
				if (code == 200) {
					// the whole file, also when the rest was asked for: it replaces what was begun
					return edge.blocking(() -> unlessCancelled(() -> {
						Files.write(partial, new byte[0], StandardOpenOption.CREATE,
								StandardOpenOption.TRUNCATE_EXISTING);
						written.set(0);
						base.set(0);
						received.accept(0);
						return partial;
					}, partial)).thenMany(body.asByteArray());
				}
				if (code == 416) {
					// the mirror has no such rest: what was begun is not this file
					return edge.blocking(() -> unlessCancelled(() -> Files.deleteIfExists(partial), false))
						.thenMany(Flux.error(mirror(url.getHost() + " answered 416 to the rest of " + entry.file())));
				}
				return Flux.error(refused(url, response));
			}).materialize().bufferUntil(signal -> {
				// what arrived before the transfer broke is written too: the next attempt asks only for the rest
				if (!signal.isOnNext()) {
					return true;
				}
				if (gathered.addAndGet(signal.get().length) >= batch) {
					gathered.set(0);
					return true;
				}
				return false;
			}).concatMap(signals -> {
				List<byte[]> chunks = signals.stream().filter(Signal::isOnNext).map(Signal::get).toList();
				Mono<Void> stored = chunks.isEmpty() ? Mono.empty()
						: edge.blocking(() -> unlessCancelled(() -> write(partial, chunks, entry, written, url), written.get()))
							.doOnNext(received::accept)
							.then(Mono.defer(() -> slowDown(written.get() - base.get(), started)));
				Signal<byte[]> last = signals.getLast();
				return last.isOnError() ? stored.then(Mono.<Void>error(last.getThrowable())) : stored;
			}, 1)
				.then(Mono.defer(() -> written.get() == entry.size() ? Mono.<Void>empty()
						: Mono.error(mirror(url.getHost() + " sent " + written.get() + " of the " + entry.size()
								+ " bytes of " + entry.file()))))
				.onErrorMap(error -> !(error instanceof TablebaseDownloadException),
						error -> mirror(url.getHost() + ": " + reason(error), error));
		});
	}

	/**
	 * Runs file work that a cancel may interrupt (a pause, another target, the stop of the server): the interrupt closes
	 * the file under it, and that is no error to report to a stream nobody listens to any more.
	 */
	static <T> T unlessCancelled(Callable<T> work, T cancelled) throws Exception {
		try {
			return work.call();
		}
		catch (IOException | UncheckedIOException | TablebaseDownloadException e) {
			if (Thread.currentThread().isInterrupted()) {
				return cancelled;
			}
			throw e;
		}
	}

	private static long write(Path partial, List<byte[]> chunks, SyzygyFiles.Entry entry, AtomicLong written, URI url) {
		for (byte[] chunk : chunks) {
			if (written.get() + chunk.length > entry.size()) {
				throw new TablebaseDownloadException(TablebaseDownloadException.Kind.CONTENT,
						url.getHost() + " sends more than the " + entry.size() + " bytes of " + entry.file());
			}
			try {
				Files.write(partial, chunk, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			}
			catch (IOException e) {
				if (Thread.currentThread().isInterrupted()) {
					throw new UncheckedIOException(e);
				}
				throw new TablebaseDownloadException(TablebaseDownloadException.Kind.SPACE,
						"writing " + partial + " failed: " + reason(e), e);
			}
			written.addAndGet(chunk.length);
		}
		return written.get();
	}

	/** Lets the stream wait when it is ahead of the rate limit; no thread waits. */
	private Mono<Void> slowDown(long bytes, long startedNanos) {
		if (properties.maxRate() == null) {
			return Mono.empty();
		}
		long dueNanos = (long) (bytes * 1e9 / properties.maxRate().toBytes());
		long ahead = dueNanos - (System.nanoTime() - startedNanos);
		return ahead <= 0 ? Mono.empty() : Mono.delay(Duration.ofNanos(ahead)).then();
	}

	/** With a rate limit, small writes, so that the stream is slowed evenly. */
	private long batch() {
		return properties.maxRate() == null ? WRITE_BYTES
				: Math.clamp(properties.maxRate().toBytes() / 4, 1 << 12, WRITE_BYTES);
	}

	private boolean allowedRedirect(HttpClientResponse response) {
		String location = response.responseHeaders().get(HttpHeaderNames.LOCATION);
		try {
			return location != null && properties.allows(URI.create(response.resourceUrl()).resolve(location));
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

	private static TablebaseDownloadException refused(URI url, HttpClientResponse response) {
		if (REDIRECTS.contains(response.status().code())) {
			return mirror(url.getHost() + " redirects to a host that is not a configured mirror: "
					+ response.responseHeaders().get(HttpHeaderNames.LOCATION));
		}
		return mirror(url.getHost() + " answered " + response.status().code() + " for " + url.getPath());
	}

	private static TablebaseDownloadException mirror(String message) {
		return new TablebaseDownloadException(TablebaseDownloadException.Kind.MIRROR, message);
	}

	private static TablebaseDownloadException mirror(String message, Throwable cause) {
		return new TablebaseDownloadException(TablebaseDownloadException.Kind.MIRROR, message, cause);
	}

	/** Why something failed, in words an admin reads on the card. */
	static String reason(Throwable error) {
		for (Throwable cause = error; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConnectException) {
				return "connection refused";
			}
			if (cause instanceof UnknownHostException) {
				return "unknown host";
			}
			if (cause instanceof PrematureCloseException) {
				return "the connection broke";
			}
		}
		String message = error.getMessage();
		return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
	}
}
