package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Messages;
import ch.fahsel.bestnode.server.i18n.Text;
import ch.fahsel.bestnode.server.i18n.Translatable;
import com.fasterxml.jackson.annotation.JsonIgnore;

import ch.fahsel.bestnode.server.tablebase.Tablebases;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Accounts over HTTP (F05): registration, confirmation, sign-in, passwords, the user's clients, the device
 * authorization of clients, the site settings and the usernames for user slots.
 */
@RestController
@RequestMapping("/api")
public class AccountController {

	private final AccountService accounts;

	private final ClientAccounts clients;

	private final UserDirectory users;

	private final AccountProperties properties;

	private final AccessProperties access;

	private final ch.fahsel.bestnode.server.game.SiteProperties site;

	private final Tablebases tablebases;

	private final ClientDownloadProperties clientDownload;

	private final ClientAddresses addresses;

	private final AdminNotifications notifications;

	private final Mailer mailer;

	AccountController(AccountService accounts, ClientAccounts clients, UserDirectory users, AccountProperties properties,
			AccessProperties access, ch.fahsel.bestnode.server.game.SiteProperties site, Tablebases tablebases,
			ClientDownloadProperties clientDownload, ClientAddresses addresses, AdminNotifications notifications,
			Mailer mailer) {
		this.accounts = accounts;
		this.notifications = notifications;
		this.mailer = mailer;
		this.addresses = addresses;
		this.clientDownload = clientDownload;
		this.tablebases = tablebases;
		this.clients = clients;
		this.users = users;
		this.properties = properties;
		this.access = access;
		this.site = site;
	}

	// The site

	/** What the UI needs before anything else: the site's name and switches. */
	@GetMapping("/site")
	public Mono<SiteView> site() {
		return Mono.zip(accounts.registrationOpen(), tablebases.pieces(), accounts.usersMayCreateSeries())
			.map(all -> new SiteView(site.siteName(), properties.yolo(), all.getT1(), access.guestSpectating(),
					all.getT2(), site.link(""), clientDownload.url().toString(),
					clientDownload.setupUrl().toString(), clientDownload.sourceUrl().toString(),
					clientDownload.composeUrl().toString(), clientDownload.containerDocsUrl().toString(), all.getT3()));
	}

	@GetMapping("/site-settings")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<SiteSettings> siteSettings() {
		return Mono.zip(accounts.registrationOpen(), accounts.usersMayCreateSeries(),
				notifications.address().defaultIfEmpty(""))
			.map(all -> new SiteSettings(all.getT1(), all.getT2(), all.getT3().isEmpty() ? null : all.getT3(),
					mailer.canSend()));
	}

	@PutMapping("/site-settings")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<SiteSettings> changeSiteSettings(@AuthenticationPrincipal Account account,
			@RequestBody SiteSettings settings, ServerWebExchange exchange) {
		if (properties.yolo()) {
			return Mono.error(Refusal.notFound("server.account.thereNoRegistrationYolo"));
		}
		Mono<Void> registration = settings.registrationOpen() == null ? Mono.empty()
				: accounts.setRegistrationOpen(account, settings.registrationOpen());
		Mono<Void> series = settings.usersMayCreateSeries() == null ? Mono.empty()
				: accounts.setUsersMayCreateSeries(account, settings.usersMayCreateSeries());
		Mono<Void> address = settings.adminNotificationAddress() == null ? Mono.empty()
				: notifications.setAddress(account, settings.adminNotificationAddress(),
						Messages.BUNDLED.of(exchange.getRequest()));
		return address.then(registration).then(series).then(siteSettings());
	}

	/** Sends a test mail to the admin notification address (F50). */
	@PostMapping("/site-settings/test-notification")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> testNotification(@AuthenticationPrincipal Account account,
			ServerWebExchange exchange) {
		return notifications.sendTest(account, Messages.BUNDLED.of(exchange.getRequest()))
			.thenReturn(ResponseEntity.noContent().build());
	}

	// Registration

	@PostMapping("/account/registration")
	public Mono<ResponseEntity<Void>> register(@RequestBody Registration registration, ServerWebExchange exchange) {
		return accounts.register(registration.username(), registration.email(), registration.password(),
				registration.connect(), ip(exchange), Messages.BUNDLED.of(exchange.getRequest()))
			.thenReturn(ResponseEntity.accepted().build());
	}

	@PostMapping("/account/confirmation")
	public Mono<Account> confirm(@RequestBody TokenBody body, ServerWebExchange exchange) {
		return accounts.confirm(body.token(), exchange);
	}

	@PostMapping("/account/confirmation/resend")
	public Mono<ResponseEntity<Void>> resend(@RequestBody EmailBody body, ServerWebExchange exchange) {
		return accounts.resend(body.email(), ip(exchange), Messages.BUNDLED.of(exchange.getRequest())).thenReturn(ResponseEntity.accepted().build());
	}

	// Sign-in

	@PostMapping("/session")
	public Mono<ResponseEntity<Void>> signIn(@RequestBody SignIn signIn, ServerWebExchange exchange) {
		return accounts.signIn(signIn.login(), signIn.password(), signIn.staySignedIn() == null || signIn.staySignedIn(),
				ip(exchange), exchange)
			.thenReturn(ResponseEntity.noContent().build());
	}

	/** The signed-in user, or 401 for a guest; in yolo mode the yolo admin. */
	@GetMapping("/account")
	public Mono<ResponseEntity<AccountView>> account() {
		return ReactiveSecurityContextHolder.getContext()
			.mapNotNull(context -> context.getAuthentication() instanceof AccountAuthentication authentication
					? authentication : null)
			.map(authentication -> {
				Account account = authentication.getPrincipal();
				return ResponseEntity.ok(new AccountView(account.username(), account.email(), account.admin(),
						account.yolo(), authentication.setupRequired(), account.language()));
			})
			.defaultIfEmpty(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
	}

	/** The initial admin's setup at its first sign-in (F13). */
	@PutMapping("/account/setup")
	public Mono<Account> setUp(@RequestBody Setup body) {
		return accountsOn().then(ReactiveSecurityContextHolder.getContext())
			.mapNotNull(context -> context.getAuthentication() instanceof AccountAuthentication authentication
					? authentication : null)
			.switchIfEmpty(Mono.error(Refusal.unauthorized("server.account.signFirst")))
			.flatMap(authentication -> accounts.setUp(authentication.getPrincipal(), authentication.sessionId(),
					body.username(), body.email(), body.password()));
	}

	/** Sets the signed-in user's language (F48): a language there is a file for, or {@code null} for the browser's. */
	@PutMapping("/account/language")
	public Mono<ResponseEntity<Void>> setLanguage(@AuthenticationPrincipal Account account,
			@RequestBody LanguageChoice body) {
		return signedIn(account).then(Mono.defer(() -> accounts.setLanguage(account, body.language())))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@DeleteMapping("/account/sessions")
	public Mono<ResponseEntity<Void>> signOutEverywhere(@AuthenticationPrincipal Account account,
			ServerWebExchange exchange) {
		return signedIn(account).then(Mono.defer(() -> accounts.signOutEverywhere(account, exchange)))
			.thenReturn(ResponseEntity.noContent().build());
	}

	// Passwords

	@PostMapping("/account/password-reset")
	public Mono<ResponseEntity<Void>> requestReset(@RequestBody EmailBody body, ServerWebExchange exchange) {
		return accounts.requestReset(body.email(), ip(exchange), Messages.BUNDLED.of(exchange.getRequest()))
			.thenReturn(ResponseEntity.accepted().build());
	}

	@PutMapping("/account/password-reset")
	public Mono<Account> reset(@RequestBody PasswordReset body, ServerWebExchange exchange) {
		return accounts.reset(body.token(), body.password(), exchange);
	}

	@PutMapping("/account/password")
	public Mono<ResponseEntity<Void>> changePassword(@AuthenticationPrincipal Account account,
			@RequestBody PasswordChange body) {
		return signedIn(account).then(ReactiveSecurityContextHolder.getContext())
			.mapNotNull(context -> context.getAuthentication() instanceof AccountAuthentication authentication
					? authentication.sessionId() : null)
			.switchIfEmpty(Mono.error(Refusal.unauthorized("server.account.signFirst")))
			.flatMap(session -> accounts.changePassword(account, session, body.current(), body.password()))
			.thenReturn(ResponseEntity.noContent().build());
	}

	// Clients

	@GetMapping("/account/clients")
	public Mono<List<ClientAccounts.ClientView>> clients(@AuthenticationPrincipal Account account) {
		return signedIn(account).then(Mono.defer(() -> clients.list(account)));
	}

	@PostMapping("/account/clients")
	public Mono<ResponseEntity<ClientAccounts.NewToken>> createClient(@AuthenticationPrincipal Account account,
			@RequestBody NameBody body) {
		return signedIn(account).then(Mono.defer(() -> clients.create(account, body.name())))
			.map(token -> ResponseEntity.status(HttpStatus.CREATED).body(token));
	}

	@PostMapping("/account/clients/{name}/token")
	public Mono<ClientAccounts.NewToken> newToken(@AuthenticationPrincipal Account account, @PathVariable String name) {
		return signedIn(account).then(Mono.defer(() -> clients.newToken(account, name)));
	}

	@PutMapping("/account/clients/{name}")
	public Mono<ResponseEntity<Void>> renameClient(@AuthenticationPrincipal Account account, @PathVariable String name,
			@RequestBody NameBody body) {
		return signedIn(account).then(Mono.defer(() -> clients.rename(account, name, body.name())))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@PutMapping("/account/clients/{name}/machine")
	public Mono<ResponseEntity<Void>> clientMachine(@AuthenticationPrincipal Account account, @PathVariable String name,
			@RequestBody MachineBody body) {
		return signedIn(account).then(Mono.defer(() -> clients.machine(account, name, body.machine())))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@DeleteMapping("/account/clients/{name}")
	public Mono<ResponseEntity<Void>> deleteClient(@AuthenticationPrincipal Account account, @PathVariable String name) {
		return signedIn(account).then(Mono.defer(() -> clients.delete(account, name))).thenReturn(ResponseEntity.noContent().build());
	}

	// Device authorization of clients (RFC 8628)

	@PostMapping("/client-authorizations")
	public Mono<ClientAccounts.DeviceAuthorization> startAuthorization(@RequestBody AuthorizationRequest request,
			ServerWebExchange exchange) {
		return accountsOn().then(clients.startAuthorization(request.name(), request.software(), ip(exchange)));
	}

	@PostMapping("/client-authorizations/token")
	public Mono<ResponseEntity<Object>> token(@RequestBody DeviceCodeBody body) {
		return accountsOn().then(clients.poll(body.deviceCode()))
			.<ResponseEntity<Object>>map(ResponseEntity::ok)
			.onErrorResume(ClientAccounts.DeviceError.class,
					error -> Mono.just(ResponseEntity.badRequest().body(Map.of("error", error.getMessage()))));
	}

	@GetMapping("/client-authorizations/{userCode}")
	public Mono<ClientAccounts.PendingAuthorization> pendingAuthorization(@AuthenticationPrincipal Account account,
			@PathVariable String userCode) {
		return accountsOn().then(signedIn(account)).then(clients.pending(account, userCode));
	}

	@PostMapping("/client-authorizations/{userCode}/approve")
	public Mono<ResponseEntity<Void>> approve(@AuthenticationPrincipal Account account, @PathVariable String userCode,
			@RequestBody NameBody body) {
		return accountsOn().then(signedIn(account))
			.then(clients.approve(account, userCode, body.name()))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@PostMapping("/client-authorizations/{userCode}/deny")
	public Mono<ResponseEntity<Void>> deny(@AuthenticationPrincipal Account account, @PathVariable String userCode) {
		return accountsOn().then(signedIn(account))
			.then(clients.deny(account, userCode))
			.thenReturn(ResponseEntity.noContent().build());
	}

	// Users

	@GetMapping("/users")
	public Mono<List<String>> users(@AuthenticationPrincipal Account account, @RequestParam(defaultValue = "") String prefix) {
		return signedIn(account).then(prefix.isBlank() ? Mono.just(List.of()) : users.startingWith(prefix.strip()));
	}

	@ExceptionHandler(Refusal.class)
	public ResponseEntity<Failure> refused(Refusal refusal) {
		return answer(refusal);
	}

	/** A refusal as JSON in the shape of the tournaments' failures, with Retry-After for a 429. */
	public static ResponseEntity<Failure> answer(Refusal refusal) {
		var builder = ResponseEntity.status(refusal.status());
		if (refusal.retryAfter() != null) {
			builder.header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, refusal.retryAfter().toSeconds())));
		}
		return builder.body(new Failure(refusal.status(), refusal.field(), refusal.getMessage(), refusal.text()));
	}

	private Mono<Void> accountsOn() {
		return properties.yolo() ? Mono.error(Refusal.notFound("server.account.thereAreNoAccounts")) : Mono.empty();
	}

	/**
	 * Refuses a request without an account. What follows it reads the account, so it is built inside
	 * {@link Mono#defer}: built right away it would fail with a null account before this refusal is seen.
	 */
	private static Mono<Void> signedIn(Account account) {
		if (account == null) {
			return Mono.error(Refusal.unauthorized("server.account.signFirst"));
		}
		return account.yolo() ? Mono.error(Refusal.notFound("server.account.thereAreNoAccounts")) : Mono.empty();
	}

	private String ip(ServerWebExchange exchange) {
		return addresses.of(exchange.getRequest());
	}

	/**
	 * A refused request.
	 *
	 * @param status the HTTP status
	 * @param field the request field, or {@code null}
	 * @param reason in words: English, or the request's language once answered (F48)
	 * @param text the reason by key
	 */
	public record Failure(int status, String field, String reason, @JsonIgnore Text text) implements Translatable {

		@Override
		public Failure in(String language) {
			return new Failure(status, field, text.in(language), text);
		}
	}

	/**
	 * What the UI needs to know about the site.
	 *
	 * @param name the site's name
	 * @param yolo whether everyone is the one admin
	 * @param registrationOpen whether anyone may register
	 * @param guestSpectating whether guests see public tournaments
	 * @param tablebasePieces the most pieces of the server's Syzygy tables, 0 without (F16)
	 * @param siteUrl where browsers reach the site, which the client's setup is filled in with (F25)
	 * @param clientDownloadUrl where the client's installers are (F25)
	 * @param clientSetupUrl the client's setup on the visitor's computer (F25)
	 * @param sourceUrl where BestNode's source is, for the landing page
	 * @param clientComposeUrl the client's Compose file for Docker and Podman (F31)
	 * @param clientContainerDocsUrl what the client's README says about Docker and Podman (F31)
	 * @param usersMayCreateSeries whether users who are no admins may create series (F34)
	 */
	public record SiteView(String name, boolean yolo, boolean registrationOpen, boolean guestSpectating,
			int tablebasePieces, String siteUrl, String clientDownloadUrl, String clientSetupUrl, String sourceUrl,
			String clientComposeUrl, String clientContainerDocsUrl, boolean usersMayCreateSeries) {
	}

	/**
	 * The admins' switches; a change may leave one out to keep it.
	 *
	 * @param registrationOpen whether anyone may register
	 * @param usersMayCreateSeries whether users who are no admins may create series (F34)
	 * @param adminNotificationAddress where admin notifications go (F50); {@code null} for none, and in a change
	 *     {@code null} keeps it and {@code ""} clears it
	 * @param mailWorks whether the server can send mail; ignored in a change
	 */
	public record SiteSettings(Boolean registrationOpen, Boolean usersMayCreateSeries, String adminNotificationAddress,
			Boolean mailWorks) {
	}

	/**
	 * The signed-in user.
	 *
	 * @param username public
	 * @param email private
	 * @param admin whether an admin
	 * @param yolo whether the site runs in yolo mode
	 * @param setupRequired whether this is the initial admin, which must set itself up before anything else (F13)
	 * @param language the language the user chose, or {@code null} for the browser's (F48)
	 */
	public record AccountView(String username, String email, boolean admin, boolean yolo, boolean setupRequired,
			String language) {
	}

	/**
	 * A user's choice of language (F48).
	 *
	 * @param language a language file's subtag, or {@code null} for the browser's
	 */
	public record LanguageChoice(String language) {
	}

	/** The initial admin's setup (F13). */
	public record Setup(String username, String email, String password) {

		@Override
		public String toString() {
			return "Setup[username=" + username + ", email=" + email + "]";
		}
	}

	/** @param connect a device authorization's user code that the confirmation link carries back, or {@code null} */
	public record Registration(String username, String email, String password, String connect) {

		@Override
		public String toString() {
			return "Registration[username=" + username + ", email=" + email + "]";
		}
	}

	public record TokenBody(String token) {
	}

	public record EmailBody(String email) {
	}

	public record NameBody(String name) {
	}

	public record MachineBody(String machine) {
	}

	public record DeviceCodeBody(String deviceCode) {
	}

	public record AuthorizationRequest(String name, String software) {
	}

	public record SignIn(String login, String password, Boolean staySignedIn) {

		@Override
		public String toString() {
			return "SignIn[login=" + login + "]";
		}
	}

	public record PasswordReset(String token, String password) {

		@Override
		public String toString() {
			return "PasswordReset[***]";
		}
	}

	public record PasswordChange(String current, String password) {

		@Override
		public String toString() {
			return "PasswordChange[***]";
		}
	}
}
