package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PageMarkdownTests {

	private static final Pattern HREF = Pattern.compile("href=\"([^\"]*)\"");

	private final PageMarkdown markdown = new PageMarkdown();

	@Test
	void markdownBecomesHtmlWithTablesAndAutolinks() {
		String html = markdown.html("""
				# Privacy

				We keep **little**. See [contact](/contact) or https://example.org.

				| What | Why |
				|---|---|
				| e-mail | mails |
				""");
		assertThat(html).contains("<h1>Privacy</h1>", "<strong>little</strong>", "href=\"/contact\">contact</a>",
				"<a rel=\"nofollow noopener noreferrer\" href=\"https://example.org\">https://example.org</a>",
				"<table>", "<td>e-mail</td>");
	}

	@Test
	void rawHtmlIsEscaped() {
		String html = markdown.html("<script>alert(1)</script>\n\nText <img src=x onerror=alert(1)> and <b>bold</b>");
		assertThat(html).doesNotContain("<script", "<img", "<b>").contains("&lt;script&gt;", "&lt;img");
	}

	@ParameterizedTest
	@ValueSource(strings = { "javascript:alert(1)", "JaVaScRiPt:alert(1)", "javascript&#58;alert(1)", "vbscript:x",
			"data:text/html,<script>alert(1)</script>", "//evil.example", "/\\evil.example", "\\\\evil.example",
			"java%0ascript:alert(1)", " javascript:alert(1)" })
	void dangerousLinksLoseTheirTarget(String url) {
		String html = markdown.html("[click](<" + url + ">)");
		// either no link at all, or one that leads nowhere
		assertThat(HREF.matcher(html).results().map(found -> found.group(1))).allMatch(String::isEmpty);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://example.org/a?b=c", "http://example.org", "mailto:op@example.org", "/p/about",
			"about", "#rights", "?x=1" })
	void safeLinksStay(String url) {
		assertThat(markdown.html("[x](" + url + ")")).contains("href=\"" + url.replace("&", "&amp;") + "\"");
	}

	@Test
	void imagesShowOnlyTheirAlternativeText() {
		assertThat(markdown.html("![a chess board](https://example.org/board.png)"))
			.doesNotContain("<img", "board.png").contains("a chess board");
	}

	@Test
	void anAutolinkToAScriptIsNoLink() {
		assertThat(markdown.html("<javascript:alert(1)>")).doesNotContain("href=\"javascript");
	}
}
