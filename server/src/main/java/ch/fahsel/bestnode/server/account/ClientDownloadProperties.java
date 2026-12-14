package ch.fahsel.bestnode.server.account;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the "Play with your engines" page sends visitors for the client (F25).
 *
 * @param url the page with the client's installers; v1 the client's GitHub releases
 * @param setupUrl the client's setup on the visitor's own computer, which the page opens with {@code ?server=} and
 *        this site's URL
 * @param sourceUrl where BestNode's source is, linked with the GitHub mark from the landing page's join box
 * @param composeUrl the client's Compose file for Docker and Podman, which names its image (F31)
 * @param containerDocsUrl what the client's README says about Docker and Podman (F31)
 */
@ConfigurationProperties("bestnode.client-download")
public record ClientDownloadProperties(URI url, URI setupUrl, URI sourceUrl, URI composeUrl, URI containerDocsUrl) {

	public ClientDownloadProperties {
		if (!web(url) || !web(setupUrl) || !web(sourceUrl) || !web(composeUrl) || !web(containerDocsUrl)) {
			throw new IllegalArgumentException("bestnode.client-download.url, setup-url, source-url, compose-url and "
					+ "container-docs-url must be http or https URLs, not " + url + ", " + setupUrl + ", " + sourceUrl + ", "
					+ composeUrl + " and " + containerDocsUrl);
		}
	}

	private static boolean web(URI uri) {
		return uri != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()));
	}
}
