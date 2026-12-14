package ch.fahsel.bestnode.server.update;

import ch.fahsel.bestnode.server.account.Account;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** The server's version and releases for admins (F28): {@code /api/site/release}. */
@RestController
@RequestMapping("/api/site/release")
class ReleaseController {

	private final SelfUpdate update;

	ReleaseController(SelfUpdate update) {
		this.update = update;
	}

	/** The running version, the newest release, self-update and early access. */
	@GetMapping
	Mono<ResponseEntity<Object>> view(@AuthenticationPrincipal Account account) {
		return Mono.just(refused(account).orElseGet(() -> ResponseEntity.ok(update.view())));
	}

	/** Checks for a new release now; the view shows the result. */
	@PostMapping("/check")
	Mono<ResponseEntity<Object>> check(@AuthenticationPrincipal Account account) {
		return Mono.fromSupplier(() -> refused(account).orElseGet(() -> {
			try {
				update.checkNow();
				return ResponseEntity.accepted().body(update.view());
			}
			catch (ReleaseException ex) {
				return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", 409, "reason", ex.getMessage()));
			}
		}));
	}

	private static Optional<ResponseEntity<Object>> refused(Account account) {
		if (account == null) {
			return Optional.of(ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(Map.of("status", 401, "reason", "sign in")));
		}
		if (!account.admin()) {
			return Optional.of(ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(Map.of("status", 403, "reason", "only admins see the server's releases")));
		}
		return Optional.empty();
	}
}
