package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * The contact form (F47): a visitor writes to the site's operator; the message goes by mail to the recipients that the
 * admins set on <em>Site settings</em>, with the visitor's address as {@code Reply-To}, and is not stored. The
 * recipients never leave the server except to admins.
 */
@Service
class ContactForm {

	private static final Logger LOG = LoggerFactory.getLogger(ContactForm.class);

	static final String RECIPIENTS = "contact.recipients";

	static final String GUESTS = "contact.guests";

	static final int MAX_RECIPIENTS = 5;

	static final int MAX_NAME = 80;

	static final int MAX_SUBJECT = 120;

	static final int MIN_MESSAGE = 10;

	static final int MAX_MESSAGE = 5000;

	static final int PER_VISITOR = 3;

	static final int PER_SITE = 50;

	static final Duration VISITOR_WINDOW = Duration.ofHours(1);

	static final Duration SITE_WINDOW = Duration.ofDays(1);

	/** A message sent sooner after the form opened is taken for a bot's. */
	static final Duration FASTEST = Duration.ofSeconds(3);

	private final AccountStore store;

	private final Mailer mailer;

	private final Throttle throttle;

	private final SiteProperties site;

	ContactForm(AccountStore store, Mailer mailer, Throttle throttle, SiteProperties site) {
		this.store = store;
		this.mailer = mailer;
		this.throttle = throttle;
		this.site = site;
	}

	/** The settings as admins see them. */
	Mono<Settings> settings() {
		return Mono.zip(recipients(), guests()).map(both -> new Settings(both.getT1(), both.getT2(), mailer.sends()));
	}

	/** Whether the form is on: recipients set and mail going out. */
	Mono<Boolean> open() {
		return recipients().map(to -> !to.isEmpty() && mailer.sends());
	}

	/** Whether guests may write. */
	Mono<Boolean> guests() {
		return store.setting(GUESTS).map(value -> !"no".equals(value)).defaultIfEmpty(true);
	}

	/** Stores what the change names. */
	Mono<Settings> change(Account admin, SettingsChange change) {
		Mono<Void> recipients = Mono.empty();
		if (change.recipients() != null) {
			List<String> addresses = addresses(change.recipients());
			recipients = store.putSetting(RECIPIENTS, String.join(",", addresses), admin.id(), Instant.now())
				.then(Mono.fromRunnable(() -> LOG.info("{} set {} contact recipients", admin.username(), addresses.size())));
		}
		Mono<Void> guests = change.guests() == null ? Mono.empty()
				: store.putSetting(GUESTS, change.guests() ? "yes" : "no", admin.id(), Instant.now());
		return recipients.then(guests).then(settings());
	}

	/** Sends one message to the recipients, so that the admin sees that it arrives. */
	Mono<Void> test(Account admin) {
		return recipients().flatMap(to -> to.isEmpty() ? Mono.error(Refusal.invalid("recipients", "server.contact.setRecipientsFirst"))
				: mailer.sendContact(to, admin.email(), "[" + site.siteName() + "] Contact: test message", """
						This is a test message from the contact form of %s, sent by the admin %s.

						Replies go to %s.
						""".formatted(site.siteUrl(), admin.username(), admin.email())));
	}

	/**
	 * Sends a visitor's message. A filled trap field or a message sent within {@link #FASTEST} of opening the form is
	 * answered as sent and dropped.
	 */
	Mono<Void> send(Account sender, Message message, String ip) {
		return Mono.zip(recipients(), guests()).flatMap(both -> {
			List<String> to = both.getT1();
			if (to.isEmpty() || !mailer.sends()) {
				return Mono.error(new Refusal(503, null, "server.contact.contactFormOff"));
			}
			if (sender == null && !both.getT2()) {
				return Mono.error(Refusal.unauthorized("server.contact.signWriteOperator"));
			}
			String name = line("name", message.name(), 0, MAX_NAME);
			String subject = line("subject", message.subject(), 1, MAX_SUBJECT);
			String address = message.email() == null ? "" : message.email().strip();
			if (!Usernames.validEmail(address) || address.indexOf('\r') >= 0 || address.indexOf('\n') >= 0) {
				return Mono.error(Refusal.invalid("email", "server.contact.eMailAddressSo"));
			}
			String text = message.message() == null ? "" : message.message().strip();
			if (text.length() < MIN_MESSAGE || text.length() > MAX_MESSAGE) {
				return Mono.error(Refusal.invalid("message", "server.contact.characters", "min", MIN_MESSAGE, "max", MAX_MESSAGE));
			}
			Instant now = Instant.now();
			if (message.website() != null && !message.website().isBlank() || message.openedAt() == null
					|| Duration.between(Instant.ofEpochMilli(message.openedAt()), now).compareTo(FASTEST) < 0) {
				LOG.info("A contact message from {} looked automatic and was dropped", ip);
				return Mono.empty();
			}
			// A speed bump, not a quota: a message counts once it passed the checks, even if the mail then fails.
			throttle.check("contact:ip:" + ip, PER_VISITOR, VISITOR_WINDOW, now);
			throttle.check("contact:email:" + Usernames.normalEmail(address), PER_VISITOR, VISITOR_WINDOW, now);
			throttle.check("contact:site", PER_SITE, SITE_WINDOW, now);
			throttle.record("contact:ip:" + ip, VISITOR_WINDOW, now);
			throttle.record("contact:email:" + Usernames.normalEmail(address), VISITOR_WINDOW, now);
			throttle.record("contact:site", SITE_WINDOW, now);
			String body = """
					From: %s <%s>%s
					Sent: %s UTC

					%s
					""".formatted(name.isEmpty() ? "(no name)" : name, address,
					sender == null ? "" : "\nSigned in as: " + sender.username(),
					DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(now.atOffset(ZoneOffset.UTC)), text);
			return mailer.sendContact(to, address, "[" + site.siteName() + "] Contact: " + subject, body);
		});
	}

	private Mono<List<String>> recipients() {
		return store.setting(RECIPIENTS)
			.map(value -> Arrays.stream(value.split(",")).map(String::strip).filter(part -> !part.isEmpty()).toList())
			.defaultIfEmpty(List.of());
	}

	private static List<String> addresses(String text) {
		var addresses = new LinkedHashSet<String>();
		for (String part : text.split("[,;\\s]+")) {
			String address = part.strip();
			if (address.isEmpty()) {
				continue;
			}
			if (!Usernames.validEmail(address)) {
				throw Refusal.invalid("recipients", "server.contact.notEMailAddress", "address", address);
			}
			addresses.add(address);
		}
		if (addresses.size() > MAX_RECIPIENTS) {
			throw Refusal.invalid("recipients", "server.contact.atMostAddresses", "max", MAX_RECIPIENTS);
		}
		return List.copyOf(addresses);
	}

	/** One line of text: no line breaks, which would end up in the mail's header. */
	private static String line(String field, String value, int min, int max) {
		String text = value == null ? "" : value.strip();
		if (text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
			throw Refusal.invalid(field, "server.contact.oneLineWithoutLine");
		}
		if (text.length() < min || text.length() > max) {
			throw min == 0 ? Refusal.invalid(field, "server.contact.atMost", "max", max)
					: Refusal.invalid(field, "server.contact.characters", "min", min, "max", max);
		}
		return text;
	}

	/**
	 * The contact form's settings.
	 *
	 * @param recipients the addresses that get the messages; empty: the form is off
	 * @param guests whether guests may write, or only signed-in users
	 * @param mail whether this server sends mail at all
	 */
	public record Settings(List<String> recipients, boolean guests, boolean mail) {
	}

	/**
	 * A change of the settings; a field left out stays.
	 *
	 * @param recipients addresses, separated by commas or spaces
	 * @param guests whether guests may write
	 */
	public record SettingsChange(String recipients, Boolean guests) {
	}

	/**
	 * A visitor's message.
	 *
	 * @param name optional
	 * @param email where the operator answers
	 * @param subject one line
	 * @param message the text
	 * @param website a trap: people leave it empty
	 * @param openedAt when the form was opened, epoch milliseconds
	 */
	public record Message(String name, String email, String subject, String message, String website, Long openedAt) {
	}
}
