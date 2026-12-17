package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.i18n.Text;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import jakarta.mail.MessagingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import reactor.core.publisher.Mono;

/**
 * Sends the account mails over SMTP ({@code spring.mail.*}) on a virtual thread, plain text with a simple HTML
 * part, or with {@code bestnode.mail.log-only} writes them to the log, which is refused on a public https site.
 */
@Component
class Mailer {

	private static final Logger LOG = LoggerFactory.getLogger(Mailer.class);

	private final ObjectProvider<JavaMailSender> sender;

	private final MailingProperties properties;

	private final SiteProperties site;

	private final BlockingEdge edge;

	Mailer(ObjectProvider<JavaMailSender> sender, MailingProperties properties, SiteProperties site, BlockingEdge edge,
			AccountProperties accounts) {
		this.sender = sender;
		this.properties = properties;
		this.site = site;
		this.edge = edge;
		if (properties.logOnly() && site.secure() && !site.local()) {
			throw new IllegalArgumentException("bestnode.mail.log-only must not be set on a public https site ("
					+ site.siteUrl() + "): mails with their links would go to the log instead of their owners");
		}
		if (!accounts.yolo() && !properties.logOnly() && sender.getIfAvailable() == null) {
			LOG.warn("No mail can be sent: spring.mail.host is not set and bestnode.mail.log-only is false");
		}
	}

	/** Whether mails go anywhere: to SMTP, or to the log with {@code bestnode.mail.log-only}. */
	boolean canSend() {
		return properties.logOnly() || sender.getIfAvailable() != null;
	}

	/**
	 * Sends a mail in a language (F48), its subject and text from the keys {@code mail.<name>.subject} and
	 * {@code mail.<name>.body} with the same placeholders; a failure answers 503, so that the user can ask again.
	 */
	Mono<Void> send(String to, String language, String name, Object... params) {
		String subject = Text.of("mail." + name + ".subject", params).in(language);
		String text = Text.of("mail." + name + ".body", params).in(language);
		String fullSubject = site.siteName() + ": " + subject;
		if (properties.logOnly()) {
			return Mono.fromRunnable(() -> LOG.info("Mail to {} (log-only): {}\n{}", to, fullSubject, text));
		}
		JavaMailSender mail = sender.getIfAvailable();
		if (mail == null) {
			return Mono.error(new Refusal(503, null, "server.mailer.thisServerCannotSend"));
		}
		return edge.<Void>blocking(() -> {
			var message = mail.createMimeMessage();
			var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
			helper.setFrom(properties.from());
			helper.setTo(to);
			helper.setSubject(fullSubject);
			helper.setText(text, html(text));
			mail.send(message);
			return null;
		}).onErrorMap(error -> error instanceof MailException || error instanceof MessagingException, error -> {
			LOG.warn("A mail to {} could not be sent: {}", to, error.getMessage());
			return new Refusal(503, null, "server.mailer.mailCouldNotSent");
		});
	}

	/** Whether mails can go out: over SMTP or, for local runs, to the log. */
	boolean sends() {
		return properties.logOnly() || sender.getIfAvailable() != null;
	}

	/**
	 * Sends a contact message (F47) to the recipients, with the visitor's address as {@code Reply-To}; the subject is
	 * sent as given. A failure answers 503.
	 */
	Mono<Void> sendContact(List<String> to, String replyTo, String subject, String text) {
		if (properties.logOnly()) {
			return Mono.fromRunnable(() -> LOG.info("Mail to {} (log-only), reply to {}: {}\n{}", to, replyTo, subject, text));
		}
		JavaMailSender mail = sender.getIfAvailable();
		if (mail == null) {
			return Mono.error(new Refusal(503, null, "server.mailer.thisServerCannotSend"));
		}
		return edge.<Void>blocking(() -> {
			var message = mail.createMimeMessage();
			var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
			helper.setFrom(properties.from());
			helper.setTo(to.toArray(String[]::new));
			helper.setReplyTo(replyTo);
			helper.setSubject(subject);
			helper.setText(text, html(text));
			mail.send(message);
			return null;
		}).onErrorMap(error -> error instanceof MailException || error instanceof MessagingException, error -> {
			LOG.warn("A contact message could not be sent: {}", error.getMessage());
			return new Refusal(503, null, "server.mailer.messageCouldNotSent");
		});
	}

	/** The text as simple HTML: paragraphs, and links made clickable. */
	static String html(String text) {
		var html = new StringBuilder("<html><body style=\"font-family:sans-serif\">");
		for (String paragraph : text.split("\n\n")) {
			html.append("<p>");
			String[] lines = paragraph.split("\n");
			for (int i = 0; i < lines.length; i++) {
				String line = lines[i];
				if (line.startsWith("http://") || line.startsWith("https://")) {
					String escaped = HtmlUtils.htmlEscape(line);
					html.append("<a href=\"").append(escaped).append("\">").append(escaped).append("</a>");
				}
				else {
					html.append(HtmlUtils.htmlEscape(line));
				}
				if (i < lines.length - 1) {
					html.append("<br>");
				}
			}
			html.append("</p>");
		}
		return html.append("</body></html>").toString();
	}
}
