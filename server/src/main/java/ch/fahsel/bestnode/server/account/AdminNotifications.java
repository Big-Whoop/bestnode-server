package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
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

	/** Sets the address; blank clears it, anything else must be an e-mail address. */
	Mono<Void> setAddress(Account admin, String address) {
		return Mono.defer(() -> {
			String normal = Usernames.normalEmail(address);
			if (normal == null || normal.isEmpty()) {
				LOG.info("{} cleared the admin notification address", admin.username());
				return store.deleteSetting(ADDRESS);
			}
			if (!Usernames.validEmail(normal)) {
				return Mono.error(Refusal.invalid(FIELD, "an e-mail address"));
			}
			LOG.info("{} set the admin notification address", admin.username());
			return store.putSetting(ADDRESS, normal, admin.id(), Instant.now());
		});
	}

	/** Sends a test mail to the address; 409 without one, 503 when mail cannot be sent. */
	Mono<Void> sendTest(Account admin) {
		return address()
			.switchIfEmpty(Mono.error(Refusal.conflict(FIELD, "no notification address is set")))
			.flatMap(address -> mailer.send(address, "test notification", """
					This is a test notification, sent by %s from the site settings.

					New confirmed registrations on %s are mailed to this address.""".formatted(admin.username(),
					site.link(""))))
			.doOnSuccess(done -> LOG.info("{} sent a test admin notification", admin.username()));
	}

	// The notifications

	/** Notifies the admins that a user confirmed the address of a new account; sent later, never fails. */
	Mono<Void> registrationConfirmed(AccountStore.StoredUser user, Instant confirmedAt) {
		return Mono.fromRunnable(() -> {
			String text = """
					A new user registered:

					Username: %s
					E-mail: %s
					Registered: %s
					Confirmed: %s

					See the user:
					%s""".formatted(user.username(), user.email(), utc(user.createdAt()), utc(confirmedAt),
					site.link("/admin/users/" + user.id()));
			var notification = new Notification("new registration: " + user.username(), text);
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
			.concatMap(notification -> address()
				.flatMap(address -> mailer.send(address, notification.subject(), notification.text()))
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

	private record Notification(String subject, String text) {
	}
}
