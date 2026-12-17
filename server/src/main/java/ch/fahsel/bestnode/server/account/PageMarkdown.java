package ch.fahsel.bestnode.server.account;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.stereotype.Component;

/**
 * The site pages' Markdown as HTML (F47, ADR 0063): CommonMark with tables and autolinks; raw HTML in the text is
 * escaped, links keep only {@code http}, {@code https}, {@code mailto} and paths of the site, images are shown as
 * their alternative text. What comes out is safe to insert into a page as it is.
 */
@Component
class PageMarkdown {

	private static final Set<String> SCHEMES = Set.of("http", "https", "mailto");

	private final Parser parser;

	private final HtmlRenderer renderer;

	PageMarkdown() {
		List<Extension> extensions = List.of(TablesExtension.create(), AutolinkExtension.create());
		this.parser = Parser.builder().extensions(extensions).build();
		this.renderer = HtmlRenderer.builder()
			.extensions(extensions)
			.escapeHtml(true)
			.sanitizeUrls(true)
			.urlSanitizer(new SiteUrls())
			.attributeProviderFactory(context -> (node, tagName, attributes) -> {
				if (node instanceof Link && attributes.getOrDefault("href", "").contains(":")) {
					attributes.put("rel", "nofollow noopener noreferrer");
				}
			})
			.build();
	}

	/** The Markdown as safe HTML. */
	String html(String markdown) {
		Node document = parser.parse(markdown == null ? "" : markdown);
		document.accept(new ImagesAsText());
		return renderer.render(document);
	}

	/**
	 * Keeps a link only to the allowed schemes or a path of the site; anything else becomes an empty link.
	 */
	static final class SiteUrls implements org.commonmark.renderer.html.UrlSanitizer {

		@Override
		public String sanitizeLinkUrl(String url) {
			String trimmed = url.strip();
			if (trimmed.startsWith("//") || trimmed.startsWith("/\\") || trimmed.startsWith("\\")) {
				// another host: browsers read a slash and a backslash like two slashes
				return "";
			}
			int colon = trimmed.indexOf(':');
			int path = trimmed.indexOf('/');
			if (colon < 0 || path >= 0 && path < colon || trimmed.startsWith("#") || trimmed.startsWith("?")) {
				return trimmed;
			}
			if (colon > 0 && SCHEMES.contains(trimmed.substring(0, colon).toLowerCase(Locale.ROOT))) {
				return trimmed;
			}
			return "";
		}

		@Override
		public String sanitizeImageUrl(String url) {
			return "";
		}
	}

	/** Replaces every image by its alternative text: pages show no images (F47). */
	private static final class ImagesAsText extends AbstractVisitor {

		@Override
		public void visit(Image image) {
			var alt = new StringBuilder();
			for (Node child = image.getFirstChild(); child != null; child = child.getNext()) {
				if (child instanceof Text text) {
					alt.append(text.getLiteral());
				}
			}
			image.insertBefore(new Text(alt.toString()));
			image.unlink();
		}
	}
}
