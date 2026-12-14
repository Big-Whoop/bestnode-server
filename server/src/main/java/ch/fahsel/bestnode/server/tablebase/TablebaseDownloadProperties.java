package ch.fahsel.bestnode.server.tablebase;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Where and how the server downloads Syzygy tables itself (F32, ADR 0050).
 *
 * @param folder where the downloaded tables are kept; blank: downloads are off
 * @param mirrors base URLs, tried in this order; {@code {level}} becomes {@code 3-4-5} or {@code 6}, the file name is
 * appended
 * @param minFree what must stay free on the folder's disk after the download
 * @param maxRate the most bytes per second, {@code null} for as fast as the mirror sends
 * @param retryFor how long a file that fails on every mirror is tried again before the download stops
 * @param retryDelays how long it waits before each new try; the last one repeats
 */
@ConfigurationProperties("bestnode.tablebases.download")
public record TablebaseDownloadProperties(String folder,
		@DefaultValue("https://tablebase.lichess.ovh/tables/standard/{level}-wdl/") List<String> mirrors,
		@DefaultValue("5GB") DataSize minFree, DataSize maxRate, @DefaultValue("1h") Duration retryFor,
		@DefaultValue({ "10s", "30s", "1m", "5m" }) List<Duration> retryDelays) {

	static final String LEVEL = "{level}";

	public TablebaseDownloadProperties {
		mirrors = mirrors == null ? List.of() : mirrors.stream().map(String::strip).filter(m -> !m.isEmpty()).toList();
		for (String mirror : mirrors) {
			URI url = URI.create(mirror.replace(LEVEL, "6"));
			if (url.getHost() == null || !"https".equals(url.getScheme())
					&& !("http".equals(url.getScheme()) && loopback(url.getHost()))) {
				throw new IllegalArgumentException(
						"bestnode.tablebases.download.mirrors takes https URLs (http only to localhost), not " + mirror);
			}
		}
		minFree = minFree == null ? DataSize.ofGigabytes(5) : minFree;
		if (maxRate != null && maxRate.toBytes() <= 0) {
			maxRate = null;
		}
		retryFor = retryFor == null || retryFor.isNegative() ? Duration.ZERO : retryFor;
		retryDelays = retryDelays == null || retryDelays.isEmpty()
				? List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofMinutes(1), Duration.ofMinutes(5))
				: List.copyOf(retryDelays);
	}

	/** The download folder, if downloads are on. */
	Optional<Path> downloadFolder() {
		return folder == null || folder.isBlank() ? Optional.empty() : Optional.of(Path.of(folder.strip()));
	}

	/** The URL of a table's file on a mirror. */
	URI url(String mirror, SyzygyFiles.Entry entry) {
		String base = mirror.replace(LEVEL, entry.level() == 6 ? "6" : "3-4-5");
		return URI.create((base.endsWith("/") ? base : base + "/") + entry.file());
	}

	/** Whether the downloader may connect to the host: one of the mirrors' hosts. */
	boolean allows(URI url) {
		if (url == null || url.getHost() == null) {
			return false;
		}
		String host = url.getHost().toLowerCase(Locale.ROOT);
		boolean scheme = "https".equals(url.getScheme()) || "http".equals(url.getScheme()) && loopback(host);
		return scheme && mirrors.stream()
			.map(mirror -> URI.create(mirror.replace(LEVEL, "6")).getHost().toLowerCase(Locale.ROOT))
			.anyMatch(host::equals);
	}

	static boolean loopback(String host) {
		return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1");
	}
}
