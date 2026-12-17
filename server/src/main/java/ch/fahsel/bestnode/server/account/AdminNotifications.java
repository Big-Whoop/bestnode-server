package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.i18n.Messages;
import ch.fahsel.bestnode.server.i18n.Text;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Mails the admins' notification address, a site setting, about events they should know of (F50); the first and
 * only one is a newly confirmed registration. The mails go out on one stream, subscribed at the start, so that a
 * slow or failing mail never holds up or fails what caused it.
 */
@Component
class AdminNotifications implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(AdminNotifications.class);

	/** The site setting with the address. */
	static final String ADDRESS = "admin-notifications";

	/** The site setting with the language the notifications are written in (F48): the one of the admin who set the address. */
	static final String LANGUAGE = "admin-notifications-language";

	static final String FIELD = "adminNotificationAddress";

	private static final int WAITING = 256;

	private static final int SPINS = 10_000;

	private final AccountStore store;

	private final Mailer mailer;

	private final SiteProperties site;

	/** The notifications to send, in order; buffered until the stream subscribes. */
	private final Sinks.Many<Notification> notifications = Sinks.many().multicast().onBackpressureBuffer(WAITING, false);

	private volatile Disposable work;

	AdminNotifications(AccountStore store, Mailer mailer, SiteProperties site) {
		this.store = store;
		this.mailer = mailer;
		this.site = site;
	}

	// The setting

	/** The address, empty when none is set. */
	Mono<String> address() {
		return store.setting(ADDRESS).filter(address -> !address.isBlank());
	}

	/** The language of the notifications (F48), English when none is stored. */
	Mono<String> language() {
		return store.setting(LANGUAGE).filter(Messages.BUNDLED::has).defaultIfEmpty(Messages.ENGLISH);
	}

	/**
	 * Sets the address; blank clears it, anything else must be an e-mail address. The notifications are written in
	 * {@code language}, the language of the admin who sets it (F48).
	 */
	Mono<Void> setAddress(Account admin, String address, String language) {
		return Mono.defer(() -> {
			String normal = Usernames.normalEmail(address);
			if (normal == null || normal.isEmpty()) {
				LOG.info("{} cleared the admin notification address", admin.username());
				return store.deleteSetting(ADDRESS);
			}
			if (!Usernames.validEmail(normal)) {
				return Mono.error(Refusal.invalid(FIELD, "server.account.eMailAddress"));
			}
			LOG.info("{} set the admin notification address", admin.username());
			Instant now = Instant.now();
			return store.putSetting(ADDRESS, normal, admin.id(), now)
				.then(store.putSetting(LANGUAGE, language, admin.id(), now));
		});
	}

	/** Sends a test mail to the address in {@code language}; 409 without one, 503 when mail cannot be sent. */
	Mono<Void> sendTest(Account admin, String language) {
		return address()
			.switchIfEmpty(Mono.error(Refusal.conflict(FIELD, "server.notifications.noAddress")))
			.flatMap(address -> mailer.send(address, language, "testNotification", "username", admin.username(),
					"link", site.link("")))
			.doOnSuccess(done -> LOG.info("{} sent a test admin notification", admin.username()));
	}

	// The notifications

	/** Notifies the admins that a user confirmed the address of a new account; sent later, never fails. */
	Mono<Void> registrationConfirmed(AccountStore.StoredUser user, Instant confirmedAt) {
		return Mono.fromRunnable(() -> {
			var notification = new Notification("newRegistration", new Object[] {"username", user.username(), "email",
					user.email(), "registered", utc(user.createdAt()), "confirmed", utc(confirmedAt), "link",
					site.link("/admin/users/" + user.id())});
			Sinks.EmitResult result = notifications.tryEmitNext(notification);
			// a concurrent emission is the only failure worth a retry; it lasts no longer than the other's onNext
			for (int tries = 0; result == Sinks.EmitResult.FAIL_NON_SERIALIZED && tries < SPINS; tries++) {
				result = notifications.tryEmitNext(notification);
			}
			if (result.isFailure()) {
				LOG.warn("The admin notification about {} was dropped: {}", user.username(), result);
			}
		});
	}

	private static String utc(Instant at) {
		return at == null ? "unknown" : at.truncatedTo(ChronoUnit.SECONDS).toString();
	}

	// The stream

	@Override
	public void start() {
		work = notifications.asFlux()
			.concatMap(notification -> Mono.zip(address(), language())
				.flatMap(both -> mailer.send(both.getT1(), both.getT2(), notification.mail(), notification.params()))
				.timeout(Duration.ofMinutes(1))
				.onErrorResume(error -> {
					LOG.warn("An admin notification ({}) could not be sent: {}", notification.subject(),
							error.getMessage());
					return Mono.empty();
				}))
			.subscribe(null, error -> LOG.warn("The admin notifications stopped: {}", error.toString()));
	}

	@Override
	public void stop() {
		Disposable running = work;
		if (running != null) {
			running.dispose();
			work = null;
		}
	}

	@Override
	public boolean isRunning() {
		return work != null;
	}

	/** A mail by its name, {@code mail.<name>.subject} and {@code .body}, with its placeholders in pairs. */
	private record Notification(String mail, Object[] params) {

		/** The subject in English, for the log. */
		String subject() {
			return Text.of("mail." + mail + ".subject", params).english();
		}
	}
}
