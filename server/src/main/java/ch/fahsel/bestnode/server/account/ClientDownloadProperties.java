package ch.fahsel.bestnode.server.account;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the "Play with your engines" page sends visitors for the client (F25).
 *
 * @param url the page with the client's installers; v1 the client's GitHub releases
 * @param setupUrl the client's setup on the visitor's own computer, which the page opens with {@code ?server=} and
 *        this site's URL
 */
@ConfigurationProperties("bestnode.client-download")
public record ClientDownloadProperties(URI url, URI setupUrl) {

	public ClientDownloadProperties {
		if (!web(url) || !web(setupUrl)) {
			throw new IllegalArgumentException("bestnode.client-download.url and setup-url must be http or https URLs, not "
					+ url + " and " + setupUrl);
		}
	}

	private static boolean web(URI uri) {
		return uri != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()));
	}
}
