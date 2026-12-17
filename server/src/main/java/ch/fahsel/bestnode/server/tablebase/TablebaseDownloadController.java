package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.i18n.Answer;
import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.server.account.Account;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** The server's tables and their download for admins (F32): {@code /api/site/tablebases}. */
@RestController
@RequestMapping("/api/site/tablebases")
class TablebaseDownloadController {

	private final TablebaseDownloads downloads;

	TablebaseDownloadController(TablebaseDownloads downloads) {
		this.downloads = downloads;
	}

	/** The tables that are there, the target and how far its download is. */
	@GetMapping
	Mono<ResponseEntity<Object>> view(@AuthenticationPrincipal Account account) {
		return answer(account, downloads.view());
	}

	/** Chooses the target: 0, 5 or 6 pieces; downloads what is missing, removes what is above. */
	@PutMapping
	Mono<ResponseEntity<Object>> target(@AuthenticationPrincipal Account account, @RequestBody TargetRequest request) {
		Optional<ResponseEntity<Object>> refused = refused(account);
		if (refused.isPresent()) {
			return Mono.just(refused.get());
		}
		if (request == null || request.target() == null || !TablebaseDownloads.validTarget(request.target())) {
			return Mono.just(ResponseEntity.badRequest()
				.body(Answer.of(400, null, Text.of("server.tablebases.target"))));
		}
		return answer(account, Mono.defer(() -> downloads.target(request.target())));
	}

	@PostMapping("/pause")
	Mono<ResponseEntity<Object>> pause(@AuthenticationPrincipal Account account) {
		return answer(account, Mono.defer(downloads::pause));
	}

	@PostMapping("/resume")
	Mono<ResponseEntity<Object>> resume(@AuthenticationPrincipal Account account) {
		return answer(account, Mono.defer(downloads::resume));
	}

	/** Checks the downloaded tables against the list again. */
	@PostMapping("/check")
	Mono<ResponseEntity<Object>> check(@AuthenticationPrincipal Account account) {
		return answer(account, Mono.defer(downloads::check));
	}

	private static Mono<ResponseEntity<Object>> answer(Account account, Mono<TablebaseDownloadView> work) {
		Optional<ResponseEntity<Object>> refused = refused(account);
		if (refused.isPresent()) {
			return Mono.just(refused.get());
		}
		return work.map(view -> ResponseEntity.ok((Object) view))
			.onErrorResume(TablebaseDownloadException.class, error -> Mono.just(ResponseEntity.status(HttpStatus.CONFLICT)
				.body(Answer.of(409, null, Text.of("server.problem", "problem", error.getMessage())))));
	}

	private static Optional<ResponseEntity<Object>> refused(Account account) {
		if (account == null) {
			return Optional.of(ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(Answer.of(401, null, Text.of("server.tournaments.sign"))));
		}
		if (!account.admin()) {
			return Optional.of(ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(Answer.of(403, null, Text.of("server.tablebases.adminsOnly"))));
		}
		return Optional.empty();
	}

	/** @param target 0, 5 or 6 */
	record TargetRequest(Integer target) {
	}
}
