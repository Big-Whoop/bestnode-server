package ch.fahsel.bestnode.server.book;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import ch.fahsel.bestnode.server.support.PlayingClient;
import ch.fahsel.bestnode.server.support.TestClient;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;

/** Uploading, listing, previewing, sharing and deleting opening books over the HTTP API (F19). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=librarian@example.org", "bestnode.books.max-upload-bytes=4KB" })
class BookApiTests {

	private static final String TOKEN = "book-book-book-book-book-book-book-";

	private static final String EPD = """
			# two openings and a bad line
			rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - id "1. e4";
			not a position
			rnbqkbnr/pppppppp/8/8/3P4/8/PPP1PPPP/RNBQKBNR b KQkq - 0 1
			""";

	private static final String PGN = """
			[Event "?"]
			[Opening "Sicilian"]

			1. e4 c5 2. Nf3 *

			[Event "?"]
			[ECO "C20"]

			1. e4 e5 2. Ke3?? *

			[Event "?"]

			1. d4 d5 *
			""";

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void uploadsAnEpdBookAndReportsTheSkippedLines() {
		WebTestClient owner = TestAccounts.http(port, database, "reader");

		Map<String, Object> upload = upload(owner, "openings.epd", bytes(EPD), Map.of());

		Map<String, Object> book = book(upload);
		assertThat(book).containsEntry("name", "openings").containsEntry("format", "epd")
			.containsEntry("variant", "standard").containsEntry("openings", 2).containsEntry("skipped", 1)
			.containsEntry("mine", true).containsEntry("shared", false);
		assertThat((List<?>) upload.get("problems")).singleElement().asString().contains("line 3");
		owner.get().uri("/api/books/{id}/openings?from=1&limit=10", book.get("id")).exchange().expectStatus().isOk()
			.expectBody()
			.jsonPath("$.length()").isEqualTo(2)
			.jsonPath("$[0].name").isEqualTo("1. e4")
			.jsonPath("$[1].number").isEqualTo(2)
			.jsonPath("$[1].fen").isEqualTo("rnbqkbnr/pppppppp/8/8/3P4/8/PPP1PPPP/RNBQKBNR b KQkq - 0 1");
		owner.get().uri("/api/books").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[?(@.id == '" + book.get("id") + "')].openings").isEqualTo(List.of(2));
	}

	@Test
	void uploadsPgnPlainGzippedAndZippedAndRefusesBadFiles() throws IOException {
		long tempsBefore = temporaryFiles();
		WebTestClient owner = TestAccounts.http(port, database, "packer");

		Map<String, Object> plain = book(upload(owner, "lines.pgn", bytes(PGN), Map.of("name", "My lines")));
		assertThat(plain).containsEntry("name", "My lines").containsEntry("format", "pgn").containsEntry("openings", 2)
			.containsEntry("skipped", 1);
		owner.get().uri("/api/books/{id}/openings", plain.get("id")).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[0].name").isEqualTo("Sicilian")
			.jsonPath("$[0].moves").isEqualTo(List.of("e2e4", "c7c5", "g1f3"))
			.jsonPath("$[0].san").isEqualTo(List.of("e4", "c5", "Nf3"))
			.jsonPath("$[1].moves").isEqualTo(List.of("d2d4", "d7d5"));
		assertThat(book(upload(owner, "lines.pgn.gz", gzip(bytes(PGN)), Map.of()))).containsEntry("openings", 2)
			.containsEntry("name", "lines");
		assertThat(book(upload(owner, "pack.zip", zip(Map.of("inside.epd", EPD)), Map.of())))
			.containsEntry("format", "epd").containsEntry("openings", 2);

		refused(owner, "two.zip", zip(Map.of("a.epd", EPD, "b.epd", EPD)), Map.of(), 400, "file");
		refused(owner, "notes.txt", bytes(EPD), Map.of(), 400, "file");
		refused(owner, "empty.epd", bytes("# nothing\n"), Map.of(), 400, "file");
		refused(owner, "big.epd", bytes(EPD.repeat(40)), Map.of(), 400, "file");
		// a file beyond the in-memory size of a part is stopped by the multipart reader when it switches to disk
		refused(owner, "huge.epd", bytes(EPD.repeat(3_000)), Map.of(), 400, "file");
		refused(owner, "x.epd", bytes(EPD), Map.of("variant", "atomic"), 400, "variant");
		// a small archive of one endless line fails at the line limit, not after holding it
		refused(owner, "endless.epd.gz", gzip(bytes("r".repeat(70 * 1024))), Map.of(), 400, "file");
		// what macOS Finder adds to a zip is passed over
		assertThat(book(upload(owner, "finder.zip", zip(Map.of("__MACOSX/._inside.epd", "junk", "inside.epd", EPD,
				".DS_Store", "junk")), Map.of()))).containsEntry("openings", 2);
		// the packed files went through a temporary file each, deleted afterwards, also after a refusal
		assertThat(temporaryFiles()).isEqualTo(tempsBefore);
	}

	private static long temporaryFiles() throws IOException {
		try (var files = java.nio.file.Files.list(java.nio.file.Path.of(System.getProperty("java.io.tmpdir")))) {
			return files.filter(file -> file.getFileName().toString().startsWith("bestnode-book-")).count();
		}
	}

	@Test
	void onlyTheOwnerAndAnAdminChangeABookAndOnlyAnAdminSharesIt() {
		TestAccounts.user(database, "librarian");
		database.sql("update app_user set email = 'librarian@example.org' where username = 'librarian'").then()
			.block();
		WebTestClient owner = TestAccounts.http(port, database, "lender");
		WebTestClient other = TestAccounts.http(port, database, "borrower");
		WebTestClient admin = TestAccounts.http(port, database, "librarian");
		String id = (String) book(upload(owner, "mine.epd", bytes(EPD), Map.of())).get("id");

		other.get().uri("/api/books/{id}/openings", id).exchange().expectStatus().isNotFound();
		other.patch().uri("/api/books/{id}", id).bodyValue(Map.of("name", "Taken")).exchange().expectStatus()
			.isNotFound();
		owner.patch().uri("/api/books/{id}", id).bodyValue(Map.of("shared", true)).exchange().expectStatus()
			.isForbidden();
		owner.patch().uri("/api/books/{id}", id).bodyValue(Map.of("name", "Renamed")).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.name").isEqualTo("Renamed");

		admin.patch().uri("/api/books/{id}", id).bodyValue(Map.of("shared", true)).exchange().expectStatus().isOk();

		// shared: listed and usable for everyone, its lines stay the owner's
		other.get().uri("/api/books").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[?(@.id == '" + id + "')].mine").isEqualTo(List.of(false));
		other.get().uri("/api/books/{id}/openings", id).exchange().expectStatus().isForbidden();
		other.delete().uri("/api/books/{id}", id).exchange().expectStatus().isForbidden();
		TestAccounts.http(port, database, null).get().uri("/api/books").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void aBookUsedByATournamentThatHasNotStartedCannotBeDeleted() {
		WebTestClient owner = TestAccounts.http(port, database, "organiser");
		String id = (String) book(upload(owner, "used.pgn", bytes(PGN), Map.of())).get("id");
		String name = "Book cup " + UUID.randomUUID();
		Map<String, Object> tournament = owner.post().uri("/api/tournaments")
			.bodyValue(Map.of("name", name, "openings", Map.of("book", id, "order", "random", "plies", 8)))
			.exchange().expectStatus().isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		assertThat(tournament).extractingByKey("settings").asInstanceOf(
				org.assertj.core.api.InstanceOfAssertFactories.MAP).extractingByKey("openings")
			.asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
			.containsEntry("book", id).containsEntry("bookName", "used").containsEntry("order", "random")
			.containsEntry("plies", 8);
		owner.get().uri("/api/books").exchange().expectBody()
			.jsonPath("$[?(@.id == '" + id + "')].usedBy[0]").isEqualTo(List.of(name));
		// someone else's book that is not shared is not one to choose
		TestAccounts.http(port, database, "outsider").post().uri("/api/tournaments")
			.bodyValue(Map.of("name", "Not mine " + UUID.randomUUID(), "openings", Map.of("book", id)))
			.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("openings.book");

		owner.delete().uri("/api/books/{id}", id).exchange().expectStatus().isEqualTo(409);
		owner.delete().uri("/api/tournaments/{id}", tournament.get("id")).exchange().expectStatus().is2xxSuccessful();
		owner.delete().uri("/api/books/{id}", id).exchange().expectStatus().isNoContent();
		owner.get().uri("/api/books/{id}/openings", id).exchange().expectStatus().isNotFound();
	}

	@Test
	void playsATournamentFromABookWithTheBookMovesMarked() throws Exception {
		TestAccounts.client(database, "bookworm", "b1", TOKEN);
		WebTestClient http = TestAccounts.http(port, database, "bookworm");
		String book = (String) book(upload(http, "sicilian.pgn", bytes("[Opening \"Sicilian\"]\n\n1. e4 c5 2. Nf3 d6 *\n"),
				Map.of())).get("id");
		TestClient client = TestClient.connect(URI.create("ws://localhost:" + port + "/ws/client"),
				new PlayingClient(List.of("one", "two"), PlayingClient.limits(2, 2), 1));
		try {
			client.send(PlayingClient.hello(TOKEN));
			awaitEngines(http);
			Map<String, Object> created = http.post().uri("/api/tournaments")
				.bodyValue(Map.of("name", "Book cup " + UUID.randomUUID(), "format", "double-round-robin", "initialMs", 30_000, "incrementMs", 0,
						"openings", Map.of("book", book, "plies", 3), "slots",
						List.of(Map.of("engine", Map.of("client", "bookworm/b1", "engine", "one")),
								Map.of("engine", Map.of("client", "bookworm/b1", "engine", "two"))),
						// the owner's two engines on one client play each other (F41)
						"engineJoin", List.of("same-client")))
				.exchange().expectStatus().isCreated()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				}).returnResult().getResponseBody();
			Object id = created.get("id");

			http.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isOk();
			awaitFinished(http, id);

			http.get().uri("/api/tournaments/{id}", id).exchange().expectBody()
				.jsonPath("$.games.length()").isEqualTo(2)
				.jsonPath("$.games[0].opening.name").isEqualTo("Sicilian")
				.jsonPath("$.games[1].opening.moves").isEqualTo(List.of("e2e4", "c7c5", "g1f3"));
			Map<String, Object> view = http.get().uri("/api/tournaments/{id}", id).exchange()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				}).returnResult().getResponseBody();
			Object game = ((Map<?, ?>) ((List<?>) view.get("games")).getFirst()).get("gameId");
			http.get().uri("/api/games/{id}", game).exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.header.opening.number").isEqualTo(1)
				.jsonPath("$.moves[0].book").isEqualTo(true)
				.jsonPath("$.moves[2].book").isEqualTo(true)
				.jsonPath("$.moves[2].san").isEqualTo("Nf3")
				.jsonPath("$.moves[3].book").doesNotExist();
			String pgn = http.get().uri("/api/tournaments/{id}/pgn", id).exchange().expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
			assertThat(pgn).contains("[Opening \"Sicilian\"]").contains("1. e4 {book} c5 {book} 2. Nf3 {book} ");
			assertThat(pgn.split("\\{book\\}", -1)).hasSize(7);
			// a started tournament has its openings in its pairings: the book can go
			http.delete().uri("/api/books/{id}", book).exchange().expectStatus().isNoContent();
			http.get().uri("/api/tournaments/{id}", id).exchange().expectBody()
				.jsonPath("$.games[1].opening.name").isEqualTo("Sicilian");
			http.get().uri("/api/tournaments/{id}/pgn", id).exchange().expectStatus().isOk().expectBody(String.class)
				.value(again -> assertThat(again).isEqualTo(pgn));
		}
		finally {
			client.close();
		}
	}

	private static void awaitEngines(WebTestClient http) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			List<Map<String, Object>> clients = http.get().uri("/api/clients").exchange()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				}).returnResult().getResponseBody();
			if (clients != null && clients.stream().anyMatch(client -> ((List<?>) client.get("engines")).size() == 2)) {
				return;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the client did not connect");
	}

	private static void awaitFinished(WebTestClient http, Object id) throws InterruptedException {
		for (int attempt = 0; attempt < 1200; attempt++) {
			Map<String, Object> tournament = http.get().uri("/api/tournaments/{id}", id).exchange().expectStatus().isOk()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				}).returnResult().getResponseBody();
			if ("finished".equals(tournament.get("status"))) {
				return;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the tournament did not finish");
	}

	private static Map<String, Object> upload(WebTestClient http, String file, byte[] content,
			Map<String, String> fields) {
		return http.post().uri("/api/books").body(BodyInserters.fromMultipartData(parts(file, content, fields)))
			.exchange().expectStatus().isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
	}

	private static void refused(WebTestClient http, String file, byte[] content, Map<String, String> fields,
			int status, String field) {
		http.post().uri("/api/books").body(BodyInserters.fromMultipartData(parts(file, content, fields))).exchange()
			.expectStatus().isEqualTo(status).expectBody().jsonPath("$.field").isEqualTo(field);
	}

	private static org.springframework.util.MultiValueMap<String, org.springframework.http.HttpEntity<?>> parts(
			String file, byte[] content, Map<String, String> fields) {
		var parts = new MultipartBodyBuilder();
		parts.part("file", new ByteArrayResource(content) {
			@Override
			public String getFilename() {
				return file;
			}
		});
		fields.forEach(parts::part);
		return parts.build();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> book(Map<String, Object> upload) {
		return (Map<String, Object>) upload.get("book");
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] gzip(byte[] content) {
		var out = new ByteArrayOutputStream();
		try (var gzip = new GZIPOutputStream(out)) {
			gzip.write(content);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}

	private static byte[] zip(Map<String, String> files) {
		var out = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(out)) {
			for (var file : files.entrySet()) {
				zip.putNextEntry(new ZipEntry(file.getKey()));
				zip.write(bytes(file.getValue()));
				zip.closeEntry();
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}
}
