package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * What a browser tab follows (ADR 0025), so that a game waits for the spectators following into it. The tab names
 * itself by a random id, the {@code viewer} it also gives its streams.
 */
@RestController
public class FollowController {

	private final Followers followers;

	private final TournamentDirector tournaments;

	public FollowController(Followers followers, TournamentDirector tournaments) {
		this.followers = followers;
		this.tournaments = tournaments;
	}

	/**
	 * What the tab follows.
	 *
	 * @param tournament the tournament
	 * @param target {@code next}, {@code any} or {@code engine:<entrant>}
	 * @param from the game on screen, or {@code null}
	 * @param to the game the tab goes to once {@code from} has ended, or {@code null}
	 */
	public record FollowRequest(UUID tournament, String target, UUID from, UUID to) {
	}

	/** Keeps what the tab follows; 404 for a tournament the viewer may not see. */
	@PutMapping("/api/follows/{viewer}")
	public Mono<ResponseEntity<Void>> follow(@AuthenticationPrincipal Account account, @PathVariable UUID viewer,
			@RequestBody FollowRequest request) {
		Followers.Target target = Followers.Target.parse(request.target());
		if (request.tournament() == null || target == null) {
			return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"tournament and a target (next, any or engine:<entrant>) are required"));
		}
		return tournaments.canSee(request.tournament(), account).map(visible -> {
			if (!visible) {
				return ResponseEntity.notFound().<Void>build();
			}
			var follow = new Followers.Follow(request.tournament(), target, request.from(), request.to());
			return followers.follow(viewer, follow) ? ResponseEntity.noContent().<Void>build()
					: ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).<Void>build();
		});
	}

	/** The tab follows nothing any more. */
	@DeleteMapping("/api/follows/{viewer}")
	public Mono<ResponseEntity<Void>> unfollow(@PathVariable UUID viewer) {
		return Mono.fromRunnable(() -> followers.unfollow(viewer)).thenReturn(ResponseEntity.noContent().build());
	}
}
