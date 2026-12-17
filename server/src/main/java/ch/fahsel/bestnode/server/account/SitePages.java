package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Messages;
import io.r2dbc.spi.Readable;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The site's own pages (F47): privacy notice, legal notice, about, written by admins in Markdown, published in the
 * header in their order. One page may be marked as the privacy notice, which the pages where people give their data
 * link.
 */
@Service
class SitePages {

	private static final Logger LOG = LoggerFactory.getLogger(SitePages.class);

	static final int MAX_PAGES = 20;

	static final int MAX_TITLE = 80;

	static final int MAX_BODY = 100_000;

	private static final Pattern SLUG = Pattern.compile("[a-z0-9-]{1,40}");

	private final DatabaseClient database;

	private final PageMarkdown markdown;

	SitePages(DatabaseClient database, PageMarkdown markdown) {
		this.database = database;
		this.markdown = markdown;
	}

	/** Every page in header order, with its texts in every language. */
	Flux<Page> all() {
		return texts(database.sql("select * from site_page order by position, slug").map(SitePages::row).all());
	}

	/** The published pages in header order. */
	Flux<Page> published() {
		return all().filter(Page::published);
	}

	/** A page by its path name; an unpublished one only for admins. */
	Mono<Page> bySlug(String slug, boolean admin) {
		return texts(database.sql("select * from site_page where slug = :slug")
			.bind("slug", slug == null ? "" : slug)
			.map(SitePages::row)
			.all())
			.next()
			.filter(page -> admin || page.published())
			.switchIfEmpty(Mono.error(() -> Refusal.notFound("server.pages.noSuchPage")));
	}

	/** The page's Markdown as safe HTML. */
	String html(String body) {
		return markdown.html(body);
	}

	/** Creates an unpublished page at the end of the header, with its title and text in the edit's language. */
	Mono<Page> create(Account admin, PageEdit edit) {
		String language = language(edit.language() == null ? Messages.ENGLISH : edit.language());
		String title = title(edit.title());
		String slug = slug(edit.slug() == null ? slugOf(title) : edit.slug());
		String body = body(edit.body() == null ? "" : edit.body());
		return database.sql("select count(*) as n, coalesce(max(position), -1) as last from site_page")
			.map(row -> new long[] { row.get("n", Long.class), row.get("last", Integer.class) })
			.one()
			.flatMap(count -> {
				if (count[0] >= MAX_PAGES) {
					return Mono.error(Refusal.invalid("slug", "server.pages.atMostPages", "max", MAX_PAGES));
				}
				UUID id = UUID.randomUUID();
				return slugFree(slug, null)
					.then(database.sql("""
							insert into site_page (id, slug, language, title, body, published, position, privacy, updated_by,
							    updated_at)
							values (:id, :slug, :language, :title, :body, false, :position, false, :by, :at)
							""")
						.bind("id", id).bind("slug", slug).bind("language", language).bind("title", title).bind("body", body)
						.bind("position", (int) count[1] + 1).bind("by", admin.id()).bind("at", Instant.now())
						.then()
						.onErrorMap(DataIntegrityViolationException.class, SitePages::slugTaken))
					.then(write(id, language, new PageText(title, body)))
					.then(Mono.fromRunnable(() -> LOG.info("{} created the page /p/{}", admin.username(), slug)))
					.then(byId(id));
			});
	}

	/**
	 * Changes what the edit names; a position moves the page there and renumbers the others. The edit's title and body
	 * are those of the main language; its texts add, change or (with {@code null}) remove other languages.
	 */
	Mono<Page> change(Account admin, UUID id, PageEdit edit) {
		return byId(id).flatMap(page -> {
			String slug = edit.slug() == null ? page.slug() : slug(edit.slug());
			boolean published = edit.published() == null ? page.published() : edit.published();
			boolean privacy = edit.privacy() == null ? page.privacy() : edit.privacy();
			Map<String, PageText> texts = new TreeMap<>(page.texts());
			if (edit.texts() != null) {
				edit.texts().forEach((language, text) -> {
					// a language whose file is gone can still be removed
					if (text == null) {
						texts.remove(language);
					}
					else {
						language(language);
						texts.put(language, new PageText(title(text.title()), body(text.body() == null ? "" : text.body())));
					}
				});
			}
			if (edit.title() != null || edit.body() != null) {
				PageText main = texts.getOrDefault(page.language(), page.main());
				texts.put(page.language(), new PageText(edit.title() == null ? main.title() : title(edit.title()),
						edit.body() == null ? main.body() : body(edit.body())));
			}
			String language = edit.language() == null ? page.language() : language(edit.language());
			if (!texts.containsKey(language)) {
				return Mono.error(Refusal.invalid("language", "server.pages.mainLanguageNeedsText"));
			}
			// One statement, so that two admins marking two pages at once cannot both win.
			Mono<Void> mark = privacy == page.privacy() ? Mono.empty()
					: privacy
							? database.sql("update site_page set privacy = (id = :id) where privacy or id = :id")
								.bind("id", id).then()
							: database.sql("update site_page set privacy = false where id = :id").bind("id", id).then();
			Mono<Void> update = database.sql("""
					update site_page set slug = :slug, language = :language, title = :title, body = :body,
					    published = :published, updated_by = :by, updated_at = :at
					where id = :id
					""")
				.bind("id", id).bind("slug", slug).bind("language", language)
				.bind("title", texts.get(language).title()).bind("body", texts.get(language).body())
				.bind("published", published)
				.bind("by", admin.id()).bind("at", Instant.now())
				.then()
				.onErrorMap(DataIntegrityViolationException.class, SitePages::slugTaken);
			Mono<Void> write = Flux.fromIterable(page.texts().keySet())
				.filter(gone -> !texts.containsKey(gone))
				.concatMap(gone -> database.sql("delete from site_page_text where page = :page and language = :language")
					.bind("page", id).bind("language", gone).then())
				// every text, also unchanged ones: one an older release left only in the page's row gets its own (V33)
				.thenMany(Flux.fromIterable(texts.entrySet())
					.concatMap(text -> write(id, text.getKey(), text.getValue())))
				.then();
			Mono<Void> move = edit.position() == null ? Mono.empty() : move(id, edit.position());
			return slugFree(slug, id)
				.then(update).then(write).then(mark).then(move)
				.then(Mono.fromRunnable(() -> LOG.info("{} changed the page /p/{}", admin.username(), slug)))
				.then(byId(id));
		});
	}

	/** Deletes the page. */
	Mono<Void> delete(Account admin, UUID id) {
		return byId(id).flatMap(page -> database.sql("delete from site_page where id = :id").bind("id", id).then()
			.then(Mono.fromRunnable(() -> LOG.info("{} deleted the page /p/{}", admin.username(), page.slug()))));
	}

	private Mono<Void> write(UUID page, String language, PageText text) {
		return database.sql("""
				insert into site_page_text (page, language, title, body) values (:page, :language, :title, :body)
				on conflict (page, language) do update set title = excluded.title, body = excluded.body
				""")
			.bind("page", page).bind("language", language).bind("title", text.title()).bind("body", text.body())
			.then();
	}

	/** The pages with their texts. */
	private Flux<Page> texts(Flux<Page> pages) {
		return pages.collectList().flatMapMany(list -> list.isEmpty() ? Flux.empty()
				: database.sql("select * from site_page_text where page in (:pages)")
					.bind("pages", list.stream().map(Page::id).toList())
					.map(row -> Map.entry(row.get("page", UUID.class),
							Map.entry(row.get("language", String.class),
									new PageText(row.get("title", String.class), row.get("body", String.class)))))
					.all()
					.collectMultimap(Map.Entry::getKey, Map.Entry::getValue)
					.flatMapIterable(texts -> list.stream()
						.map(page -> {
							Map<String, PageText> own = texts.getOrDefault(page.id(), List.of()).stream()
								.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, TreeMap::new));
							// the main text from the page's row, which an older release also writes (V33)
							own.put(page.language(), page.main());
							return page.with(own);
						})
						.toList()));
	}

	private Mono<Void> move(UUID id, int position) {
		return all().collectList().flatMap(pages -> {
			List<UUID> order = new ArrayList<>(pages.stream().map(Page::id).toList());
			order.remove(id);
			order.add(Math.clamp(position, 0, order.size()), id);
			return Flux.range(0, order.size())
				.concatMap(index -> database.sql("update site_page set position = :position where id = :id")
					.bind("position", index).bind("id", order.get(index)).then())
				.then();
		});
	}

	private Mono<Page> byId(UUID id) {
		return texts(database.sql("select * from site_page where id = :id")
			.bind("id", id)
			.map(SitePages::row)
			.all())
			.next()
			.switchIfEmpty(Mono.error(() -> Refusal.notFound("server.pages.noSuchPage")));
	}

	private Mono<Void> slugFree(String slug, UUID except) {
		return database.sql("select id from site_page where slug = :slug")
			.bind("slug", slug)
			.map(row -> row.get("id", UUID.class))
			.all()
			.filter(other -> !other.equals(except))
			.hasElements()
			.flatMap(taken -> taken ? Mono.error(slugTaken(null)) : Mono.empty());
	}

	/** A slug taken between the check and the write: the unique index refuses it. */
	private static Refusal slugTaken(Throwable cause) {
		return Refusal.conflict("slug", "server.pages.anotherPageHasThis");
	}

	private static String title(String title) {
		String text = title == null ? "" : title.strip();
		if (text.isEmpty() || text.length() > MAX_TITLE) {
			throw Refusal.invalid("title", "server.pages.titleCharacters", "max", MAX_TITLE);
		}
		return text;
	}

	private static String slug(String slug) {
		String text = slug == null ? "" : slug.strip();
		if (!SLUG.matcher(text).matches() || text.equals("contact")) {
			throw Refusal.invalid("slug", "server.pages.pathSmallLettersDigits");
		}
		return text;
	}

	/** A language there is a language file for. */
	private static String language(String language) {
		if (!Messages.BUNDLED.has(language)) {
			throw Refusal.invalid("language", "server.pages.noSuchLanguage", "languages",
					String.join(", ", Messages.BUNDLED.languages()));
		}
		return language;
	}

	private static String body(String body) {
		if (body.length() > MAX_BODY) {
			throw Refusal.invalid("body", "server.clients.atMostCharacters", "max", MAX_BODY);
		}
		return body;
	}

	/** A path name from a title: "Privacy notice" becomes "privacy-notice". */
	static String slugOf(String title) {
		String slug = Normalizer.normalize(title, Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^a-z0-9]+", "-")
			.replaceAll("^-+|-+$", "");
		slug = slug.length() > 40 ? slug.substring(0, 40).replaceAll("-+$", "") : slug;
		return slug.isEmpty() ? "page" : slug;
	}

	/** A page with only its main language's text, as its row keeps a copy of it, until its texts are read. */
	private static Page row(Readable row) {
		String language = row.get("language", String.class);
		return new Page(row.get("id", UUID.class), row.get("slug", String.class), language,
				Map.of(language, new PageText(row.get("title", String.class), row.get("body", String.class))),
				Boolean.TRUE.equals(row.get("published", Boolean.class)), row.get("position", Integer.class),
				Boolean.TRUE.equals(row.get("privacy", Boolean.class)), row.get("updated_at", Instant.class));
	}

	/**
	 * A page as stored.
	 *
	 * @param id the page
	 * @param slug its path name: {@code /p/<slug>}
	 * @param language its main language, the one visitors see when there is no text in theirs
	 * @param texts its title and Markdown by language, the main one among them
	 * @param published whether everyone sees it
	 * @param position its place in the header
	 * @param privacy whether it is the privacy notice
	 * @param updatedAt the last change
	 */
	public record Page(UUID id, String slug, String language, Map<String, PageText> texts, boolean published,
			int position, boolean privacy, Instant updatedAt) {

		Page with(Map<String, PageText> texts) {
			return new Page(id, slug, language, Collections.unmodifiableMap(texts), published, position, privacy,
					updatedAt);
		}

		/** The text in the main language. */
		PageText main() {
			return texts.getOrDefault(language, new PageText("", ""));
		}

		/** The language a visitor reads the page in: the first of theirs the page has a text in, else the main one. */
		String shownIn(List<String> visitor) {
			return visitor.stream().filter(texts::containsKey).findFirst().orElse(language);
		}
	}

	/**
	 * A page's title and text in one language.
	 *
	 * @param title shown in the header and above the page
	 * @param body Markdown
	 */
	public record PageText(String title, String body) {
	}

	/**
	 * A change of a page; a field left out stays.
	 *
	 * @param title the title in the main language (on creating: in {@code language})
	 * @param slug the path name
	 * @param body the Markdown in the main language (on creating: in {@code language})
	 * @param published whether everyone sees it
	 * @param position where in the header, from 0
	 * @param privacy whether it is the privacy notice
	 * @param language the main language, which must have a text
	 * @param texts titles and Markdown by language to add or change; {@code null} for a language removes its text
	 */
	public record PageEdit(String title, String slug, String body, Boolean published, Integer position, Boolean privacy,
			String language, Map<String, PageText> texts) {
	}
}
