package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The site's own pages and the contact form over HTTP (F47). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org" })
@ExtendWith(OutputCaptureExtension.class)
class SitePagesApiTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private Throttle throttle;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry, "pages");
	}

	@BeforeEach
	void clean() {
		throttle.clear();
		TestAccounts.user(database, "root");
		database.sql("update app_user set email = 'root@example.org' where username = 'root'").then().block(WAIT);
		database.sql("delete from site_page").then().block(WAIT);
		database.sql("delete from site_setting where key like 'contact.%'").then().block(WAIT);
	}

	@Test
	void anAdminWritesPreviewsAndPublishesAPageThatEveryoneThenSees() {
		WebTestClient admin = admin();
		String id = create(admin, Map.of("title", "About us", "body", "We play **engines**."));
		admin.get().uri("/api/admin/pages").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[0].slug").isEqualTo("about-us").jsonPath("$[0].published").isEqualTo(false);
		admin.post().uri("/api/admin/pages/preview").bodyValue(Map.of("body", "*hi*")).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.html").isEqualTo("<p><em>hi</em></p>\n");

		// unpublished: not listed, 404 for others, shown to admins
		guest().get().uri("/api/pages").exchange().expectStatus().isOk().expectBody().jsonPath("$.pages.length()").isEqualTo(0);
		guest().get().uri("/api/pages/about-us").exchange().expectStatus().isNotFound();
		TestAccounts.http(port, database, "reader").get().uri("/api/pages/about-us").exchange().expectStatus().isNotFound();
		admin.get().uri("/api/pages/about-us").exchange().expectStatus().isOk();

		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("published", true)).exchange().expectStatus().isOk();
		guest().get().uri("/api/pages").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.pages[0].slug").isEqualTo("about-us").jsonPath("$.pages[0].title").isEqualTo("About us")
			.jsonPath("$.contact").isEqualTo(false);
		guest().get().uri("/api/pages/about-us").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.html").isEqualTo("<p>We play <strong>engines</strong>.</p>\n")
			.jsonPath("$.body").doesNotExist();
	}

	@Test
	void aPageHasATextPerLanguageAndVisitorsReadTheirsElseTheMainOne() {
		WebTestClient admin = admin();
		String id = create(admin, Map.of("title", "About us", "body", "We play *engines*.", "language", "en"));
		var german = new HashMap<String, Object>();
		german.put("de", Map.of("title", "Über uns", "body", "Wir spielen *Engines*."));
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("texts", german, "published", true)).exchange()
			.expectStatus().isOk().expectBody()
			.jsonPath("$.language").isEqualTo("en")
			.jsonPath("$.texts.en.title").isEqualTo("About us")
			.jsonPath("$.texts.de.title").isEqualTo("Über uns");

		guest().get().uri("/api/pages").header("Accept-Language", "de-CH, de;q=0.9").exchange().expectBody()
			.jsonPath("$.pages[0].title").isEqualTo("Über uns");
		guest().get().uri("/api/pages/about-us").header("Accept-Language", "de").exchange().expectBody()
			.jsonPath("$.language").isEqualTo("de").jsonPath("$.title").isEqualTo("Über uns")
			.jsonPath("$.html").isEqualTo("<p>Wir spielen <em>Engines</em>.</p>\n");
		// a language the page has no text in (or no file at all) gets the main one
		guest().get().uri("/api/pages/about-us").header("Accept-Language", "fr").exchange().expectBody()
			.jsonPath("$.language").isEqualTo("en").jsonPath("$.title").isEqualTo("About us");

		guest().get().uri("/api/pages/about-us").header("Accept-Language", "fr, de;q=0.8").exchange().expectBody()
			.jsonPath("$.language").isEqualTo("de");

		// German becomes the main language; then English can go, but never the main language's text
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("language", "de")).exchange().expectStatus().isOk();
		var noEnglish = new HashMap<String, Object>();
		noEnglish.put("en", null);
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("texts", noEnglish)).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.texts.en").doesNotExist().jsonPath("$.texts.de.title").isEqualTo("Über uns");
		guest().get().uri("/api/pages/about-us").header("Accept-Language", "en").exchange().expectBody()
			.jsonPath("$.language").isEqualTo("de").jsonPath("$.title").isEqualTo("Über uns");
		guest().get().uri("/api/pages/about-us").header("Accept-Language", "fr").exchange().expectBody()
			.jsonPath("$.language").isEqualTo("de");
		var noGerman = new HashMap<String, Object>();
		noGerman.put("de", null);
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("texts", noGerman)).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("language");
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("language", "en")).exchange()
			.expectStatus().isBadRequest();
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("texts", Map.of("xx", Map.of("title", "X"))))
			.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("language");
		admin.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("texts", Map.of("en", Map.of("title", " "))))
			.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("title");
	}

	@Test
	void aLinkStraightToAPageOrTheFormOpensTheApp() {
		for (String path : List.of("/p/about-us", "/contact", "/admin/users", "/admin/users/someone",
				"/rankings/standard/month/2026-12", "/rankings/standard/season/2026-winter/setups")) {
			guest().get().uri(path).exchange().expectStatus().isOk();
		}
	}

	@Test
	void onlyAdminsChangePages() {
		String id = create(admin(), Map.of("title", "Rules"));
		WebTestClient user = TestAccounts.http(port, database, "player");
		user.get().uri("/api/admin/pages").exchange().expectStatus().isForbidden();
		user.post().uri("/api/admin/pages").bodyValue(Map.of("title", "Mine")).exchange().expectStatus().isForbidden();
		user.put().uri("/api/admin/pages/{id}", id).bodyValue(Map.of("published", true)).exchange().expectStatus().isForbidden();
		user.delete().uri("/api/admin/pages/{id}", id).exchange().expectStatus().isForbidden();
		user.post().uri("/api/admin/pages/preview").bodyValue(Map.of("body", "x")).exchange().expectStatus().isForbidden();
		user.get().uri("/api/admin/contact").exchange().expectStatus().isForbidden();
		guest().get().uri("/api/admin/pages").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void pagesKeepTheirOrderAndPathsStayUnique() {
		WebTestClient admin = admin();
		String first = create(admin, Map.of("title", "Privacy notice"));
		create(admin, Map.of("title", "Legal notice"));
		String third = create(admin, Map.of("title", "About", "slug", "about"));
		admin.post().uri("/api/admin/pages").bodyValue(Map.of("title", "Other", "slug", "about")).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.field").isEqualTo("slug");
		admin.post().uri("/api/admin/pages").bodyValue(Map.of("title", "Contact", "slug", "contact")).exchange()
			.expectStatus().isBadRequest();
		admin.post().uri("/api/admin/pages").bodyValue(Map.of("title", "Bad", "slug", "Bad Path")).exchange()
			.expectStatus().isBadRequest();

		admin.put().uri("/api/admin/pages/{id}", third).bodyValue(Map.of("position", 0)).exchange().expectStatus().isOk();
		admin.get().uri("/api/admin/pages").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[0].slug").isEqualTo("about").jsonPath("$[1].slug").isEqualTo("privacy-notice")
			.jsonPath("$[2].slug").isEqualTo("legal-notice");

		admin.delete().uri("/api/admin/pages/{id}", first).exchange().expectStatus().isNoContent();
		admin.get().uri("/api/admin/pages").exchange().expectStatus().isOk().expectBody().jsonPath("$.length()").isEqualTo(2);
	}

	@Test
	void atMostTwentyPages() {
		WebTestClient admin = admin();
		for (int i = 1; i <= SitePages.MAX_PAGES; i++) {
			create(admin, Map.of("title", "Page " + i));
		}
		admin.post().uri("/api/admin/pages").bodyValue(Map.of("title", "One too many")).exchange().expectStatus().isBadRequest();
	}

	@Test
	void onePageIsThePrivacyNoticeAndItIsLinkedOnlyWhenPublished() {
		WebTestClient admin = admin();
		String first = create(admin, Map.of("title", "Privacy"));
		String second = create(admin, Map.of("title", "Datenschutz"));
		admin.put().uri("/api/admin/pages/{id}", first).bodyValue(Map.of("privacy", true)).exchange().expectStatus().isOk();
		guest().get().uri("/api/pages").exchange().expectBody().jsonPath("$.privacy").doesNotExist();

		admin.put().uri("/api/admin/pages/{id}", second).bodyValue(Map.of("privacy", true, "published", true)).exchange()
			.expectStatus().isOk();
		admin.get().uri("/api/admin/pages").exchange().expectBody()
			.jsonPath("$[?(@.slug == 'privacy')].privacy").isEqualTo(List.of(false))
			.jsonPath("$[?(@.slug == 'datenschutz')].privacy").isEqualTo(List.of(true));
		guest().get().uri("/api/pages").exchange().expectBody().jsonPath("$.privacy").isEqualTo("datenschutz");
	}

	@Test
	void aGuestWritesToTheRecipientsWhoStayHidden(CapturedOutput output) {
		WebTestClient admin = admin();
		guest().get().uri("/api/contact").exchange().expectBody().jsonPath("$.open").isEqualTo(false);
		send(guest(), "198.51.100.1", "guest@example.org").expectStatus().isEqualTo(503);

		admin.put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org, helper@example.org"))
			.exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.recipients.length()").isEqualTo(2).jsonPath("$.mail").isEqualTo(true);
		guest().get().uri("/api/pages").exchange().expectBody().jsonPath("$.contact").isEqualTo(true);
		String state = guest().get().uri("/api/contact").exchange().expectStatus().isOk().expectBody(String.class)
			.returnResult().getResponseBody();
		assertThat(state).contains("\"open\":true").doesNotContain("op@example.org");

		send(guest(), "198.51.100.1", "guest@example.org").expectStatus().isAccepted();
		assertThat(output.getAll()).contains("Mail to [op@example.org, helper@example.org] (log-only), reply to "
				+ "guest@example.org: [BestNode] Contact: A question", "Hello, how do I join a tournament?");
	}

	@Test
	void theFourthMessageOfAVisitorWithinAnHourIsRefused() {
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org")).exchange()
			.expectStatus().isOk();
		for (int i = 1; i <= ContactForm.PER_VISITOR; i++) {
			send(guest(), "203.0.113.9", "sender" + i + "@example.org").expectStatus().isAccepted();
		}
		send(guest(), "203.0.113.9", "sender9@example.org").expectStatus().isEqualTo(429).expectHeader()
			.exists("Retry-After");
		send(guest(), "203.0.113.10", "other@example.org").expectStatus().isAccepted();
	}

	@Test
	void theFourthMessageFromOneAddressWithinAnHourIsRefusedFromAnyVisitor() {
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org")).exchange()
			.expectStatus().isOk();
		for (int i = 1; i <= ContactForm.PER_VISITOR; i++) {
			send(guest(), "192.0.2." + i, "same@example.org").expectStatus().isAccepted();
		}
		send(guest(), "192.0.2.99", "Same@Example.org").expectStatus().isEqualTo(429);
	}

	@Test
	void twoPagesCannotTakeOnePath() {
		WebTestClient admin = admin();
		String first = create(admin, Map.of("title", "First"));
		create(admin, Map.of("title", "Second"));
		admin.put().uri("/api/admin/pages/" + first).bodyValue(Map.of("slug", "second")).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.field").isEqualTo("slug");
	}

	@Test
	void botsAreAnsweredButNothingIsSent(CapturedOutput output) {
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org")).exchange()
			.expectStatus().isOk();
		var trap = message("bot@example.org");
		trap.put("website", "http://spam.example");
		guest().post().uri("/api/contact").bodyValue(trap).exchange().expectStatus().isAccepted();
		var fast = message("fast@example.org");
		fast.put("openedAt", System.currentTimeMillis());
		guest().post().uri("/api/contact").bodyValue(fast).exchange().expectStatus().isAccepted();
		assertThat(output.getAll()).doesNotContain("reply to bot@example.org", "reply to fast@example.org");
	}

	@Test
	void lineBreaksInTheHeaderFieldsAreRefused() {
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org")).exchange()
			.expectStatus().isOk();
		for (String field : List.of("name", "subject")) {
			var message = message("guest@example.org");
			message.put(field, "Hi\r\nBcc: victim@example.org");
			guest().post().uri("/api/contact").bodyValue(message).exchange().expectStatus().isBadRequest()
				.expectBody().jsonPath("$.field").isEqualTo(field);
		}
		guest().post().uri("/api/contact").bodyValue(message("guest@example.org\nBcc: victim@example.org")).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("email");
	}

	@Test
	void withGuestsOffOnlySignedInUsersWrite() {
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org", "guests", false))
			.exchange().expectStatus().isOk();
		guest().get().uri("/api/contact").exchange().expectBody().jsonPath("$.allowed").isEqualTo(false);
		send(guest(), "198.51.100.2", "guest@example.org").expectStatus().isUnauthorized();
		send(TestAccounts.http(port, database, "member"), "198.51.100.2", "member@example.org").expectStatus().isAccepted();
	}

	@Test
	void anAdminSendsATestMessage(CapturedOutput output) {
		admin().post().uri("/api/admin/contact/test").exchange().expectStatus().isBadRequest();
		admin().put().uri("/api/admin/contact").bodyValue(Map.of("recipients", "op@example.org")).exchange()
			.expectStatus().isOk();
		admin().post().uri("/api/admin/contact/test").exchange().expectStatus().isAccepted();
		assertThat(output.getAll()).contains("Mail to [op@example.org] (log-only), reply to root@example.org");
	}

	private WebTestClient.ResponseSpec send(WebTestClient http, String visitor, String email) {
		return http.post().uri("/api/contact").header("X-Forwarded-For", visitor).bodyValue(message(email)).exchange();
	}

	private static Map<String, Object> message(String email) {
		var message = new HashMap<String, Object>();
		message.put("name", "Visitor");
		message.put("email", email);
		message.put("subject", "A question");
		message.put("message", "Hello, how do I join a tournament?");
		message.put("openedAt", System.currentTimeMillis() - 60_000);
		return message;
	}

	private static String create(WebTestClient admin, Map<String, Object> page) {
		Map<String, Object> created = admin.post().uri("/api/admin/pages").bodyValue(page).exchange().expectStatus().isOk()
			.expectBody(JSON).returnResult().getResponseBody();
		return (String) created.get("id");
	}

	private WebTestClient admin() {
		return TestAccounts.http(port, database, "root");
	}

	private WebTestClient guest() {
		return TestAccounts.http(port, database, null);
	}
}
