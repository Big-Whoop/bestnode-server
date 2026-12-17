package ch.fahsel.bestnode.server.account;

import io.r2dbc.spi.Readable;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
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

	/** Every page in header order. */
	Flux<Page> all() {
		return database.sql("select * from site_page order by position, title").map(SitePages::page).all();
	}

	/** The published pages in header order. */
	Flux<Page> published() {
		return all().filter(Page::published);
	}

	/** A page by its path name; an unpublished one only for admins. */
	Mono<Page> bySlug(String slug, boolean admin) {
		return database.sql("select * from site_page where slug = :slug")
			.bind("slug", slug == null ? "" : slug)
			.map(SitePages::page)
			.one()
			.filter(page -> admin || page.published())
			.switchIfEmpty(Mono.error(() -> Refusal.notFound("server.pages.noSuchPage")));
	}

	/** The page's Markdown as safe HTML. */
	String html(String body) {
		return markdown.html(body);
	}

	/** Creates an unpublished page at the end of the header. */
	Mono<Page> create(Account admin, PageEdit edit) {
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
							insert into site_page (id, slug, title, body, published, position, privacy, updated_by, updated_at)
							values (:id, :slug, :title, :body, false, :position, false, :by, :at)
							""")
						.bind("id", id).bind("slug", slug).bind("title", title).bind("body", body)
						.bind("position", (int) count[1] + 1).bind("by", admin.id()).bind("at", Instant.now())
						.then()
						.onErrorMap(DataIntegrityViolationException.class, SitePages::slugTaken))
					.then(Mono.fromRunnable(() -> LOG.info("{} created the page /p/{}", admin.username(), slug)))
					.then(byId(id));
			});
	}

	/** Changes what the edit names; a position moves the page there and renumbers the others. */
	Mono<Page> change(Account admin, UUID id, PageEdit edit) {
		return byId(id).flatMap(page -> {
			String title = edit.title() == null ? page.title() : title(edit.title());
			String slug = edit.slug() == null ? page.slug() : slug(edit.slug());
			String body = edit.body() == null ? page.body() : body(edit.body());
			boolean published = edit.published() == null ? page.published() : edit.published();
			boolean privacy = edit.privacy() == null ? page.privacy() : edit.privacy();
			// One statement, so that two admins marking two pages at once cannot both win.
			Mono<Void> mark = privacy == page.privacy() ? Mono.empty()
					: privacy
							? database.sql("update site_page set privacy = (id = :id) where privacy or id = :id")
								.bind("id", id).then()
							: database.sql("update site_page set privacy = false where id = :id").bind("id", id).then();
			Mono<Void> update = database.sql("""
					update site_page set slug = :slug, title = :title, body = :body, published = :published,
					    updated_by = :by, updated_at = :at
					where id = :id
					""")
				.bind("id", id).bind("slug", slug).bind("title", title).bind("body", body).bind("published", published)
				.bind("by", admin.id()).bind("at", Instant.now())
				.then()
				.onErrorMap(DataIntegrityViolationException.class, SitePages::slugTaken);
			Mono<Void> move = edit.position() == null ? Mono.empty() : move(id, edit.position());
			return slugFree(slug, id)
				.then(update).then(mark).then(move)
				.then(Mono.fromRunnable(() -> LOG.info("{} changed the page /p/{}", admin.username(), slug)))
				.then(byId(id));
		});
	}

	/** Deletes the page. */
	Mono<Void> delete(Account admin, UUID id) {
		return byId(id).flatMap(page -> database.sql("delete from site_page where id = :id").bind("id", id).then()
			.then(Mono.fromRunnable(() -> LOG.info("{} deleted the page /p/{}", admin.username(), page.slug()))));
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
		return database.sql("select * from site_page where id = :id")
			.bind("id", id)
			.map(SitePages::page)
			.one()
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

	private static Page page(Readable row) {
		return new Page(row.get("id", UUID.class), row.get("slug", String.class), row.get("title", String.class),
				row.get("body", String.class), Boolean.TRUE.equals(row.get("published", Boolean.class)),
				row.get("position", Integer.class), Boolean.TRUE.equals(row.get("privacy", Boolean.class)),
				row.get("updated_at", Instant.class));
	}

	/**
	 * A page as stored.
	 *
	 * @param id the page
	 * @param slug its path name: {@code /p/<slug>}
	 * @param title shown in the header and above the page
	 * @param body Markdown
	 * @param published whether everyone sees it
	 * @param position its place in the header
	 * @param privacy whether it is the privacy notice
	 * @param updatedAt the last change
	 */
	public record Page(UUID id, String slug, String title, String body, boolean published, int position, boolean privacy,
			Instant updatedAt) {
	}

	/**
	 * A change of a page; a field left out stays.
	 *
	 * @param title the title
	 * @param slug the path name
	 * @param body the Markdown
	 * @param published whether everyone sees it
	 * @param position where in the header, from 0
	 * @param privacy whether it is the privacy notice
	 */
	public record PageEdit(String title, String slug, String body, Boolean published, Integer position, Boolean privacy) {
	}
}
