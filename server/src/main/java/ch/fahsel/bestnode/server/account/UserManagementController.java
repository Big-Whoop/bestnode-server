package ch.fahsel.bestnode.server.account;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Closing one's own account and the admins' users page over HTTP (F42). None of it exists in yolo mode. */
@RestController
@RequestMapping("/api")
public class UserManagementController {

	private final UserManagement users;

	private final AccountProperties properties;

	UserManagementController(UserManagement users, AccountProperties properties) {
		this.users = users;
		this.properties = properties;
	}

	// Closing one's own account

	@GetMapping("/account/closure")
	public Mono<UserManagement.Closure> closure(@AuthenticationPrincipal Account account) {
		return signedIn(account).then(Mono.defer(() -> users.closure(account.id())));
	}

	@PostMapping("/account/closure")
	public Mono<ResponseEntity<Void>> close(@AuthenticationPrincipal Account account, @RequestBody PasswordBody body,
			ServerWebExchange exchange) {
		return signedIn(account).then(Mono.defer(() -> users.close(account, body.password(), exchange)))
			.thenReturn(ResponseEntity.noContent().build());
	}

	// The users page

	@GetMapping("/admin/users")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<UserManagement.UserPage> list(@RequestParam(defaultValue = "") String query,
			@RequestParam(defaultValue = "") String state, @RequestParam(required = false) Boolean admin,
			@RequestParam(defaultValue = "username") String sort, @RequestParam(defaultValue = "false") boolean descending,
			@RequestParam(defaultValue = "0") int page) {
		return accountsOn().then(Mono.defer(() -> users.list(query, state, admin, sort, descending, page)));
	}

	@GetMapping("/admin/users/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<UserManagement.UserDetail> detail(@PathVariable UUID id) {
		return accountsOn().then(Mono.defer(() -> users.detail(id)));
	}

	@PutMapping("/admin/users/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<UserManagement.UserDetail> edit(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody UserManagement.UserEdit edit) {
		return accountsOn().then(Mono.defer(() -> users.edit(account, id, edit)));
	}

	@PostMapping("/admin/users/{id}/password-reset")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> sendReset(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return accountsOn().then(Mono.defer(() -> users.sendReset(account, id)))
			.thenReturn(ResponseEntity.accepted().build());
	}

	@DeleteMapping("/admin/users/{id}/sessions")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> signOut(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return accountsOn().then(Mono.defer(() -> users.signOut(account, id)))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@PostMapping("/admin/users/{id}/block")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<UserManagement.UserDetail> block(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody(required = false) NoteBody body) {
		return accountsOn().then(Mono.defer(() -> users.block(account, id, body == null ? null : body.note())));
	}

	@PostMapping("/admin/users/{id}/unblock")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<UserManagement.UserDetail> unblock(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return accountsOn().then(Mono.defer(() -> users.unblock(account, id)));
	}

	@DeleteMapping("/admin/users/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	public Mono<ResponseEntity<Void>> delete(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return accountsOn().then(Mono.defer(() -> users.delete(account, id)))
			.thenReturn(ResponseEntity.noContent().build());
	}

	@ExceptionHandler(Refusal.class)
	public ResponseEntity<AccountController.Failure> refused(Refusal refusal) {
		return AccountController.answer(refusal);
	}

	private Mono<Void> accountsOn() {
		return properties.yolo() ? Mono.error(Refusal.notFound("server.account.thereAreNoAccounts")) : Mono.empty();
	}

	private Mono<Void> signedIn(Account account) {
		if (properties.yolo() || account != null && account.yolo()) {
			return Mono.error(Refusal.notFound("server.account.thereAreNoAccounts"));
		}
		return account == null ? Mono.error(Refusal.unauthorized("server.account.signFirst")) : Mono.empty();
	}

	public record PasswordBody(String password) {

		@Override
		public String toString() {
			return "PasswordBody[***]";
		}
	}

	public record NoteBody(String note) {
	}
}
