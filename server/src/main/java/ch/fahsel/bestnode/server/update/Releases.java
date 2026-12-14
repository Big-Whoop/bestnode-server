package ch.fahsel.bestnode.server.update;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import io.netty.channel.ChannelOption;
import io.netty.handler.codec.http.HttpHeaderNames;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.HttpClientResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The server's requests for its own releases (F28, ADR 0047): manifests, the list of releases and server jars, over
 * HTTPS only from and redirected to {@code bestnode.update.allowed-hosts} (plain HTTP only to a loopback host, for
 * tests). A download is written as it arrives, at most its size, checked against its SHA-256, and leaves no file when
 * it fails.
 */
@Component
class Releases {

	private static final Duration CONNECT = Duration.ofSeconds(30);

	private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

	/** The most the list of releases may have. */
	private static final int MAX_LIST_BYTES = 4 * 1024 * 1024;

	/** How much is gathered before it is written. */
	private static final long WRITE_BYTES = 1 << 20;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ReleaseProperties properties;

	private final BlockingEdge edge;

	private final HttpClient http;

	Releases(ReleaseProperties properties, BlockingEdge edge) {
		this.properties = properties;
		this.edge = edge;
		this.http = HttpClient.create()
			.proxyWithSystemProperties()
			.headers(headers -> headers.set(HttpHeaderNames.USER_AGENT, "BestNode-server"))
			.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) CONNECT.toMillis())
			.responseTimeout(CONNECT)
			.followRedirect((request, response) -> REDIRECTS.contains(response.status().code())
					&& allowedRedirect(response));
	}

	/** The body of a small file, such as a manifest: from an allowed host, at most {@code maxBytes}. */
	Mono<byte[]> fetch(URI url, int maxBytes) {
		return Mono.defer(() -> {
			if (!allowed(url)) {
				return Mono.error(notAllowed(url));
			}
			AtomicLong received = new AtomicLong();
			return http.get()
				.uri(url)
				.response((response, body) -> response.status().code() == 200 ? body.asByteArray()
						: Flux.error(refused(url, response)))
				.doOnNext(chunk -> {
					if (received.addAndGet(chunk.length) > maxBytes) {
						throw new ReleaseException(url + " sends more than " + maxBytes + " bytes");
					}
				})
				.reduceWith(ByteArrayOutputStream::new, (out, chunk) -> {
					out.writeBytes(chunk);
					return out;
				})
				.map(ByteArrayOutputStream::toByteArray)
				.timeout(CONNECT.multipliedBy(2),
						Mono.error(() -> new ReleaseException(url + " took longer than " + CONNECT.multipliedBy(2))));
		});
	}

	/**
	 * The releases on the server's GitHub Releases page, pre-releases included (early access, F28 §7), each with its
	 * {@code update.json}; drafts are not listed by GitHub, a release without a version tag or manifest is left out.
	 */
	Mono<List<Release>> list() {
		return fetch(properties.releases(), MAX_LIST_BYTES).map(Releases::releases);
	}

	static List<Release> releases(byte[] body) {
		JsonNode root;
		try {
			root = JSON.readTree(body);
		}
		catch (JacksonException ex) {
			throw new ReleaseException("the list of releases is no JSON: " + ex.getOriginalMessage(), ex);
		}
		List<Release> found = new ArrayList<>();
		if (root == null || !root.isArray()) {
			return found;
		}
		for (JsonNode release : root) {
			String tag = release.path("tag_name").asString("");
			String version = tag.startsWith("v") ? tag.substring(1) : tag;
			if (release.path("draft").asBoolean(false) || !Versions.valid(version)) {
				continue;
			}
			for (JsonNode asset : release.path("assets")) {
				if ("update.json".equals(asset.path("name").asString(""))) {
					found.add(new Release(version, release.path("prerelease").asBoolean(false),
							URI.create(asset.path("browser_download_url").asString(""))));
				}
			}
		}
		return found;
	}

	/** Downloads a jar pinned by its SHA-256 and size into the file, replacing it, and emits the file once both match. */
	Mono<Path> download(Manifest.Download jar, Path file) {
		return Mono.defer(() -> {
			URI url = jar.url();
			if (!allowed(url)) {
				return Mono.error(notAllowed(url));
			}
			MessageDigest digest = sha256();
			AtomicLong received = new AtomicLong();
			AtomicLong gathered = new AtomicLong();
			Mono<Path> downloaded = http.get()
				.uri(url)
				.response((response, body) -> response.status().code() == 200 ? body.asByteArray()
						: Flux.error(refused(url, response)))
				.doOnNext(chunk -> {
					digest.update(chunk);
					if (received.addAndGet(chunk.length) > jar.size()) {
						throw new ReleaseException(url + " sends more than the expected " + jar.size() + " bytes");
					}
				})
				.bufferUntil(chunk -> {
					if (gathered.addAndGet(chunk.length) >= WRITE_BYTES) {
						gathered.set(0);
						return true;
					}
					return false;
				})
				.concatMap(batch -> edge.blocking(() -> {
					for (byte[] chunk : batch) {
						Files.write(file, chunk, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
					}
					return file;
				}))
				.then(Mono.fromCallable(() -> {
					if (received.get() != jar.size()) {
						throw new ReleaseException(url + " sent " + received.get() + " bytes instead of " + jar.size());
					}
					if (!HexFormat.of().formatHex(digest.digest()).equals(jar.sha256())) {
						throw new ReleaseException(url + " did not match its checksum; nothing was kept");
					}
					return file;
				}));
			Mono<Path> fresh = edge.blocking(() -> {
				Files.createDirectories(file.getParent());
				Files.deleteIfExists(file);
				return file;
			});
			return fresh.then(downloaded)
				.timeout(properties.downloadTimeout(), Mono.error(
						() -> new ReleaseException(url + " took longer than " + properties.downloadTimeout())))
				.onErrorResume(error -> edge.blocking(() -> Files.deleteIfExists(file))
					.onErrorResume(ignored -> Mono.just(false))
					.then(Mono.error(error)));
		});
	}

	/** Whether a request may go to the URL: HTTPS to an allowed host, or plain HTTP to an allowed loopback host. */
	boolean allowed(URI url) {
		return url != null && url.getHost() != null && properties.allows(url.getHost())
				&& ("https".equals(url.getScheme()) || "http".equals(url.getScheme()) && loopback(url.getHost()));
	}

	private static boolean loopback(String host) {
		return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
	}

	private boolean allowedRedirect(HttpClientResponse response) {
		String location = response.responseHeaders().get(HttpHeaderNames.LOCATION);
		try {
			return location != null && allowed(URI.create(response.resourceUrl()).resolve(location));
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

	private ReleaseException notAllowed(URI url) {
		return new ReleaseException(url + " is not on an allowed host (" + String.join(", ", properties.allowedHosts())
				+ ")");
	}

	private static ReleaseException refused(URI url, HttpClientResponse response) {
		if (REDIRECTS.contains(response.status().code())) {
			return new ReleaseException(url + " redirects to a host that is not allowed: "
					+ response.responseHeaders().get(HttpHeaderNames.LOCATION));
		}
		return new ReleaseException(url + " answered " + response.status().code());
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("this Java has no SHA-256", ex);
		}
	}

	/**
	 * A release on the Releases page.
	 *
	 * @param version its version, from its tag {@code v0.11.0}
	 * @param prerelease whether GitHub marks it a pre-release
	 * @param manifest its {@code update.json}
	 */
	record Release(String version, boolean prerelease, URI manifest) {
	}
}
