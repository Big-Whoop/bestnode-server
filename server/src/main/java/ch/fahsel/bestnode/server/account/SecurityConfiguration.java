package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.config.annotation.method.configuration.EnableReactiveMethodSecurity;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint;
import org.springframework.security.web.server.authentication.logout.HttpStatusReturningServerLogoutSuccessHandler;
import org.springframework.security.web.server.authorization.HttpStatusServerAccessDeniedHandler;
import org.springframework.security.web.server.csrf.CookieServerCsrfTokenRepository;
import org.springframework.security.web.server.csrf.CsrfToken;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.server.header.ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;

import reactor.core.publisher.Mono;

/**
 * Spring Security for WebFlux (F05, ADR 0023): sessions from {@link Sessions}, CSRF through the {@code XSRF-TOKEN}
 * cookie and the {@code X-XSRF-TOKEN} header, the default security headers with a Content-Security-Policy, sign-out
 * with {@code DELETE /api/session}, and the authentication manager over our users with Argon2id on the hashing
 * scheduler. Who may do what is decided where the data is: owners and visibility in {@code tournament} and
 * {@code live}.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
@EnableReactiveMethodSecurity
class SecurityConfiguration {

	/** The bundled UI loads only its own scripts; chessground sets inline styles. */
	static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
			+ "img-src 'self' data:; font-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'self'; "
			+ "form-action 'self'; frame-ancestors 'none'";

	/** Called by clients, which have neither a cookie nor a session: no CSRF there. */
	private static final ServerWebExchangeMatcher CLIENT_ENDPOINTS = ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST,
			"/api/client-authorizations", "/api/client-authorizations/token");

	@Bean
	SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, Sessions sessions, AccessProperties access,
			SiteProperties site) {
		var csrfTokens = CookieServerCsrfTokenRepository.withHttpOnlyFalse();
		csrfTokens.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(site.secure()));
		http.securityContextRepository(sessions)
			.httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
			.formLogin(ServerHttpSecurity.FormLoginSpec::disable)
			.csrf(csrf -> csrf.csrfTokenRepository(csrfTokens)
				// the plain token from the cookie, as a single-page app sends it back
				.csrfTokenRequestHandler(new ServerCsrfTokenRequestAttributeHandler())
				.requireCsrfProtectionMatcher(SecurityConfiguration::needsCsrfToken))
			.logout(logout -> logout.requiresLogout(ServerWebExchangeMatchers.pathMatchers(HttpMethod.DELETE, "/api/session"))
				.logoutHandler((exchange, authentication) -> sessions.end(exchange.getExchange()))
				.logoutSuccessHandler(new HttpStatusReturningServerLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
			.exceptionHandling(exceptions -> exceptions
				.authenticationEntryPoint(new HttpStatusServerEntryPoint(HttpStatus.UNAUTHORIZED))
				.accessDeniedHandler(new HttpStatusServerAccessDeniedHandler(HttpStatus.FORBIDDEN)))
			.headers(headers -> headers
				.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
				.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
			.authorizeExchange(exchanges -> {
				if (!access.guestSpectating()) {
					// a guest sees only the sign-in page
					exchanges.pathMatchers(HttpMethod.GET, "/api/games/**", "/api/tournaments/**", "/api/clients")
						.authenticated();
				}
				exchanges.anyExchange().permitAll();
			})
			.addFilterAfter(csrfCookie(), SecurityWebFiltersOrder.CSRF);
		return http.build();
	}

	/**
	 * Writes the CSRF cookie on every response that has none yet: Spring Security makes the token only when someone
	 * asks for it, and a single-page app reads it from the cookie.
	 */
	private static WebFilter csrfCookie() {
		return (exchange, chain) -> {
			Mono<CsrfToken> token = exchange.getAttribute(CsrfToken.class.getName());
			return (token == null ? Mono.<CsrfToken>empty() : token).then(chain.filter(exchange));
		};
	}

	/** Every request that changes something, except the clients' own. */
	private static Mono<ServerWebExchangeMatcher.MatchResult> needsCsrfToken(ServerWebExchange exchange) {
		HttpMethod method = exchange.getRequest().getMethod();
		if (method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS
				|| method == HttpMethod.TRACE) {
			return ServerWebExchangeMatcher.MatchResult.notMatch();
		}
		return CLIENT_ENDPOINTS.matches(exchange)
			.flatMap(client -> client.isMatch() ? ServerWebExchangeMatcher.MatchResult.notMatch()
					: ServerWebExchangeMatcher.MatchResult.match());
	}

	@Bean
	ReactiveAuthenticationManager authenticationManager(AccountDetailsService details, Passwords passwords,
			BlockingEdge edge) {
		var manager = new UserDetailsRepositoryReactiveAuthenticationManager(details);
		manager.setPasswordEncoder(passwords.encoder());
		manager.setScheduler(edge.hashing());
		manager.setUserDetailsPasswordService(details);
		manager.setPostAuthenticationChecks(user -> {
			if (user instanceof AccountDetails account && !account.user().confirmed()) {
				throw new NotConfirmedException();
			}
		});
		return manager;
	}
}
