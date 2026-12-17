package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Messages;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * The site's own pages and the contact form over HTTP (F47). Everyone reads the published pages and may write through
 * the form (guests unless the admins turned that off); only admins see and change unpublished pages and the form's
 * recipients.
 */
@RestController
@RequestMapping("/api")
public class PageController {

	private final SitePages pages;

	private final ContactForm contact;

	private final ClientAddresses addresses;

	PageController(SitePages pages, ContactForm contact, ClientAddresses addresses) {
		this.pages = pages;
		this.contact = contact;
		this.addresses = addresses;
	}

	// Pages for everyone

	/** The header's links: the published pages in order, whether the contact form is on, the privacy notice. */
	@GetMapping("/pages")
	public Mono<Header> header(ServerWebExchange exchange) {
		List<String> language = Messages.wanted(exchange.getRequest());
		return pages.published().collectList().zipWith(contact.open()).map(both -> new Header(
				both.getT1().stream()
					.map(page -> new PageLink(page.slug(), page.texts().get(page.shownIn(language)).title()))
					.toList(),
				both.getT2(),
				both.getT1().stream().filter(SitePages.Page::privacy).map(SitePages.Page::slug).findFirst().orElse(null)));
	}

	/**
	 * A published page as HTML, in the request's language if the page has it, else in its main language; an
	 * unpublished one only for admins.
	 */
	@GetMapping("/pages/{slug}")
	public Mono<PageView> page(@AuthenticationPrincipal Account account, @PathVariable String slug,
			ServerWebExchange exchange) {
		List<String> visitor = Messages.wanted(exchange.getRequest());
		return pages.bySlug(slug, account != null && account.admin()).map(page -> {
			String language = page.shownIn(visitor);
			SitePages.PageText text = page.texts().get(language);
			return new PageView(page.slug(), language, text.title(), pages.html(text.body()), page.updatedAt());
		});
	}

	// Pages for admins

	@GetMapping("/admin/pages")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<List<SitePages.Page>> allPages() {
		return pages.all().collectList();
	}

	@PostMapping("/admin/pages")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<SitePages.Page> createPage(@AuthenticationPrincipal Account account, @RequestBody SitePages.PageEdit edit) {
		return pages.create(account, edit);
	}

	@PutMapping("/admin/pages/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<SitePages.Page> changePage(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody SitePages.PageEdit edit) {
		return pages.change(account, id, edit);
	}

	@DeleteMapping("/admin/pages/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> deletePage(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return pages.delete(account, id).thenReturn(ResponseEntity.noContent().build());
	}

	/** Markdown in, HTML out, nothing stored. */
	@PostMapping("/admin/pages/preview")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<Preview> preview(@RequestBody Preview markdown) {
		String body = markdown.body() == null ? "" : markdown.body();
		if (body.length() > SitePages.MAX_BODY) {
			return Mono.error(Refusal.invalid("body", "server.clients.atMostCharacters", "max", SitePages.MAX_BODY));
		}
		return Mono.fromSupplier(() -> new Preview(null, pages.html(body)));
	}

	// The contact form

	@GetMapping("/admin/contact")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ContactForm.Settings> contactSettings() {
		return contact.settings();
	}

	@PutMapping("/admin/contact")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ContactForm.Settings> changeContactSettings(@AuthenticationPrincipal Account account,
			@RequestBody ContactForm.SettingsChange change) {
		return contact.change(account, change);
	}

	@PostMapping("/admin/contact/test")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> testContact(@AuthenticationPrincipal Account account) {
		return contact.test(account).thenReturn(ResponseEntity.accepted().build());
	}

	/** Whether the form is on and whether the visitor may use it. */
	@GetMapping("/contact")
	public Mono<ContactState> contactState(@AuthenticationPrincipal Account account) {
		return contact.open().zipWith(contact.guests())
			.map(both -> new ContactState(both.getT1(), account != null || both.getT2()));
	}

	@PostMapping("/contact")
	public Mono<ResponseEntity<Void>> sendContact(@AuthenticationPrincipal Account account,
			@RequestBody ContactForm.Message message, ServerWebExchange exchange) {
		return contact.send(account, message, addresses.of(exchange.getRequest()))
			.thenReturn(ResponseEntity.accepted().build());
	}

	@ExceptionHandler(Refusal.class)
	public ResponseEntity<AccountController.Failure> refused(Refusal refusal) {
		return AccountController.answer(refusal);
	}

	/**
	 * The header's links.
	 *
	 * @param pages the published pages in order
	 * @param contact whether the contact form is on
	 * @param privacy the path name of the published privacy notice, or {@code null}
	 */
	public record Header(List<PageLink> pages, boolean contact, String privacy) {
	}

	/**
	 * A link to a page.
	 *
	 * @param slug its path name: {@code /p/<slug>}
	 * @param title its title
	 */
	public record PageLink(String slug, String title) {
	}

	/**
	 * A page to show.
	 *
	 * @param slug its path name
	 * @param language the language of the title and text shown
	 * @param title its title
	 * @param html its text as safe HTML
	 * @param updatedAt the last change
	 */
	public record PageView(String slug, String language, String title, String html, Instant updatedAt) {
	}

	/**
	 * Markdown for the preview, or its HTML.
	 *
	 * @param body the Markdown
	 * @param html the HTML
	 */
	public record Preview(String body, String html) {
	}

	/**
	 * The contact form for one visitor.
	 *
	 * @param open whether it is on
	 * @param allowed whether this visitor may write (guests may be turned away)
	 */
	public record ContactState(boolean open, boolean allowed) {
	}
}
