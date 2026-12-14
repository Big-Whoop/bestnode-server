package ch.fahsel.bestnode.server.account;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the "Play with your engines" page sends visitors for the client (F25).
 *
 * @param url the page with the client's installers; v1 the client's GitHub releases
 */
@ConfigurationProperties("bestnode.client-download")
public record ClientDownloadProperties(URI url) {

	public ClientDownloadProperties {
		if (url == null || !("https".equals(url.getScheme()) || "http".equals(url.getScheme()))) {
			throw new IllegalArgumentException("bestnode.client-download.url must be an http or https URL, not " + url);
		}
	}
}
