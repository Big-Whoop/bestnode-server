package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;

/** Log-only mail is refused on a public https site; the HTML part is the text with clickable links (F05). */
class MailerTests {

	private static final AccountProperties ACCOUNTS = new AccountProperties(false, List.of(), null, 20, false,
			new AccountProperties.Argon2(16, 32, 19456, 2, 1));

	@Test
	void refusesLogOnlyMailOnAPublicHttpsSite() {
		var sender = new DefaultListableBeanFactory().getBeanProvider(JavaMailSender.class);
		var edge = new BlockingEdge();
		try {
			assertThatThrownBy(() -> new Mailer(sender, new MailingProperties("x@example.org", true),
					new SiteProperties("BestNode", URI.create("https://bestnode.example.org")), edge, ACCOUNTS))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("bestnode.mail.log-only must not be set on a public https site");
			new Mailer(sender, new MailingProperties("x@example.org", true),
					new SiteProperties("BestNode", URI.create("https://localhost:8443")), edge, ACCOUNTS);
			new Mailer(sender, new MailingProperties("x@example.org", true),
					new SiteProperties("BestNode", URI.create("http://bestnode.lan")), edge, ACCOUNTS);
		}
		finally {
			edge.destroy();
		}
	}

	@Test
	void writesTheTextAsHtmlWithLinks() {
		assertThat(Mailer.html("Hello <you>\n\nhttps://x.org/confirm#token=a&b\nbye"))
			.contains("<p>Hello &lt;you&gt;</p>")
			.contains("<a href=\"https://x.org/confirm#token=a&amp;b\">https://x.org/confirm#token=a&amp;b</a><br>bye");
	}
}
