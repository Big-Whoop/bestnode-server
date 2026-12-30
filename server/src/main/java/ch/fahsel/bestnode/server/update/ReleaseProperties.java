package ch.fahsel.bestnode.server.update;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code bestnode.update.*} of the self-update (F28, ADR 0047); the updates' timing ({@code hold-limit},
 * {@code reconnect-delay}) is in the tournaments' own properties under the same prefix.
 *
 * @param check whether the server checks for releases at all
 * @param url the latest release's signed {@code update.json}
 * @param releases the GitHub REST list of the server's releases, pre-releases included (early access)
 * @param publicKey BestNode's public update keys, separated by commas, each Base64 of its X.509 form or PEM (the
 *        client's keys, ADR 0041, 0069)
 * @param allowedHosts the hosts manifests, release lists and jars may come from, also after a redirect
 * @param folder the app folder; self-update is on only when it is set (F28 §3)
 * @param interval how long between two checks
 * @param earlyAccessInterval how long between two checks of the release list in early access mode
 * @param mode {@code scheduled} (installs only an update an admin scheduled) or {@code early-access}
 * @param downloadTimeout the longest a download of a server jar may take
 */
@ConfigurationProperties("bestnode.update")
public record ReleaseProperties(@DefaultValue("true") boolean check,
		@DefaultValue("https://github.com/Big-Whoop/bestnode-server/releases/latest/download/update.json") URI url,
		@DefaultValue("https://api.github.com/repos/Big-Whoop/bestnode-server/releases") URI releases,
		@DefaultValue(BESTNODE_KEYS) String publicKey,
		@DefaultValue({ "github.com", "api.github.com", "objects.githubusercontent.com",
				"release-assets.githubusercontent.com" }) List<String> allowedHosts,
		Path folder, @DefaultValue("24h") Duration interval, @DefaultValue("15m") Duration earlyAccessInterval,
		@DefaultValue("scheduled") String mode, @DefaultValue("10m") Duration downloadTimeout) {

	/**
	 * BestNode's public update keys, those compiled into the client (ADR 0041), separated by commas: a manifest counts
	 * when one of them signed it (ADR 0069). The first signs releases; the second is the backup key, kept offline.
	 */
	public static final String BESTNODE_KEYS = "MCowBQYDK2VwAyEAIerYLyjUOWRrRbHD2Xt1E7pGYScfqUGqUCzLK92JNcQ=,"
			+ "MCowBQYDK2VwAyEAawYny9Gb1DbFsp5s1fzPQdEkKosz/bEBWvwaiBqeR/E=";

	static final String SCHEDULED = "scheduled";

	static final String EARLY_ACCESS = "early-access";

	public ReleaseProperties {
		mode = mode == null ? SCHEDULED : mode.strip().toLowerCase(Locale.ROOT);
		if (!mode.equals(SCHEDULED) && !mode.equals(EARLY_ACCESS)) {
			throw new IllegalArgumentException("bestnode.update.mode is scheduled or early-access, not " + mode);
		}
		allowedHosts = allowedHosts == null ? List.of()
				: allowedHosts.stream().map(host -> host.strip().toLowerCase(Locale.ROOT)).toList();
		if (interval == null || interval.isNegative() || interval.isZero() || earlyAccessInterval == null
				|| earlyAccessInterval.isNegative() || earlyAccessInterval.isZero()) {
			throw new IllegalArgumentException("bestnode.update intervals must be positive");
		}
	}

	/** Whether early access takes every release by itself (F28 §7). */
	boolean earlyAccess() {
		return EARLY_ACCESS.equals(mode);
	}

	/** Whether a host may be asked: one of the allowed ones, case ignored. */
	boolean allows(String host) {
		return host != null && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
	}
}
