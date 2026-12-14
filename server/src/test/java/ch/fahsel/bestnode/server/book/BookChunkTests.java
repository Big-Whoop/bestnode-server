package ch.fahsel.bestnode.server.book;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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

/** A book of more openings than one chunk holds keeps their numbers across the chunks (F19, amended 2026-12-14). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.books.max-upload-bytes=1MB", "bestnode.books.max-openings=2500" })
class BookChunkTests {

	/** The start position with the move number {@code n}, so that each opening tells its number. */
	private static String fen(int n) {
		return "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 " + n;
	}

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private Books books;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry, "book_chunks");
	}

	@Test
	void storesABookInChunksAndReadsItsOpeningsByNumberAcrossThem() {
		WebTestClient owner = TestAccounts.http(port, database, "chunky");
		String epd = IntStream.rangeClosed(1, 2500).mapToObj(BookChunkTests::fen).collect(Collectors.joining("\n"));

		Map<String, Object> book = upload(owner, "many.epd", epd);

		assertThat(book).containsEntry("openings", 2500);
		UUID id = UUID.fromString((String) book.get("id"));
		assertThat(database.sql("select first, cardinality(fens) as size from book_chunk where book_id = :id order by first")
			.bind("id", id).map(row -> row.get("first", Integer.class) + ":" + row.get("size", Integer.class)).all()
			.collectList().block()).containsExactly("1:1000", "1001:1000", "2001:500");
		owner.get().uri("/api/books/{id}/openings?from=995&limit=10", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.length()").isEqualTo(10)
			.jsonPath("$[0].number").isEqualTo(995)
			.jsonPath("$[0].fen").isEqualTo(fen(995))
			.jsonPath("$[9].number").isEqualTo(1004)
			.jsonPath("$[9].fen").isEqualTo(fen(1004));
		owner.get().uri("/api/books/{id}/openings?from=2499&limit=10", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.length()").isEqualTo(2);
		owner.get().uri("/api/books/{id}/openings?from=2147483647&limit=200", id).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.length()").isEqualTo(0);
		assertThat(books.openings(id, List.of(2500, 1, 1001, 1000, 1)).block())
			.extracting(opening -> opening.number() + ":" + opening.fen())
			.containsExactly("2500:" + fen(2500), "1:" + fen(1), "1001:" + fen(1001), "1000:" + fen(1000),
					"1:" + fen(1));
		assertThat(books.openings(id, List.of(1, 2501)).blockOptional()).isEmpty();
	}

	@Test
	void refusesABookOfMoreOpeningsThanTheLimitAndKeepsNothingOfIt() {
		WebTestClient owner = TestAccounts.http(port, database, "greedy");
		String epd = IntStream.rangeClosed(1, 2501).mapToObj(BookChunkTests::fen).collect(Collectors.joining("\n"));

		owner.post().uri("/api/books").body(BodyInserters.fromMultipartData(parts("too-many.epd", epd))).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.reason").value(reason -> assertThat(reason)
				.asString().contains("2500"));
		assertThat(database.sql("select count(*) as books from opening_book where name = 'too-many'")
			.map(row -> row.get("books", Long.class)).one().block()).isZero();
		assertThat(database.sql("select count(*) as chunks from book_chunk as chunk where not exists "
				+ "(select 1 from opening_book as book where book.id = chunk.book_id)")
			.map(row -> row.get("chunks", Long.class)).one().block()).isZero();
	}

	private static Map<String, Object> upload(WebTestClient http, String file, String content) {
		Map<String, Object> upload = http.post().uri("/api/books")
			.body(BodyInserters.fromMultipartData(parts(file, content))).exchange().expectStatus().isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		@SuppressWarnings("unchecked")
		Map<String, Object> book = (Map<String, Object>) upload.get("book");
		return book;
	}

	private static org.springframework.util.MultiValueMap<String, org.springframework.http.HttpEntity<?>> parts(
			String file, String content) {
		var parts = new MultipartBodyBuilder();
		parts.part("file", new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
			@Override
			public String getFilename() {
				return file;
			}
		});
		return parts.build();
	}
}
