package ch.fahsel.bestnode.server.game;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The site this server runs.
 *
 * @param siteName the name in the PGN {@code Site} tag and in mails
 * @param siteUrl where browsers reach the site, for the links in mails (F05); never taken from a request's
 *        {@code Host} header, which an attacker controls
 */
@ConfigurationProperties("bestnode")
public record SiteProperties(@DefaultValue("BestNode") String siteName, @DefaultValue("http://localhost:8080") URI siteUrl) {

	public SiteProperties {
		if (siteUrl == null || siteUrl.getHost() == null
				|| !("http".equals(siteUrl.getScheme()) || "https".equals(siteUrl.getScheme()))) {
			throw new IllegalArgumentException("bestnode.site-url must be an http or https URL, not " + siteUrl);
		}
	}

	/** Whether browsers reach the site over HTTPS: cookies are then {@code Secure} with the {@code __Host-} prefix. */
	public boolean secure() {
		return "https".equals(siteUrl.getScheme());
	}

	/** Whether the site is only on this machine. */
	public boolean local() {
		String host = siteUrl.getHost();
		return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
	}

	/** An absolute link into the site's web UI, such as {@code /confirm#token=...}. */
	public String link(String pathAndFragment) {
		String base = siteUrl.toString();
		return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + pathAndFragment;
	}
}
