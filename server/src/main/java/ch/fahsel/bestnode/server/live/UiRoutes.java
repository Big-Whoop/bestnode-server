package ch.fahsel.bestnode.server.live;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.HandlerFunction;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;

/**
 * The web UI's own routes: the browser handles them, so the server answers each with {@code index.html}. The
 * start page {@code /} and the assets are served as static resources.
 */
@Configuration(proxyBeanMethods = false)
class UiRoutes {

	@Bean
	RouterFunction<ServerResponse> uiRouterFunction() {
		Resource index = new ClassPathResource("static/index.html");
		HandlerFunction<ServerResponse> page = request -> index.exists()
				? ServerResponse.ok().contentType(MediaType.TEXT_HTML).bodyValue(index)
				: ServerResponse.notFound().build();
		return RouterFunctions.route()
			.GET("/games", page)
			.GET("/games/{id}", page)
			.GET("/tournaments", page)
			.GET("/tournaments/new", page)
			.GET("/tournaments/{id}", page)
			.GET("/tournaments/{id}/edit", page)
			.GET("/tournaments/{id}/clone", page)
			// recurring tournaments (F34)
			.GET("/tournaments/{id}/recurring", page)
			.GET("/series", page)
			.GET("/series/{id}", page)
			.GET("/series/{id}/edit", page)
			// rotations of series (F52)
			.GET("/rotations/new", page)
			.GET("/rotations/{id}", page)
			.GET("/rotations/{id}/edit", page)
			// accounts (F05)
			.GET("/sign-in", page)
			.GET("/register", page)
			.GET("/confirm", page)
			.GET("/password-forgotten", page)
			.GET("/reset", page)
			.GET("/account", page)
			.GET("/connect", page)
			.GET("/site-settings", page)
			// opening books (F19)
			.GET("/opening-books", page)
			// the client's download and setup (F25)
			.GET("/play", page)
			// who is connected (F43)
			.GET("/online", page)
			// rankings and a setup's page (F18), by its id (F46) or, from older links, by its engine
			.GET("/rankings", page)
			.GET("/rankings/{variant}", page)
			.GET("/rankings/{variant}/{tab}", page)
			.GET("/rankings/{variant}/setups/{id}", page)
			.GET("/rankings/{variant}/setups/{user}/{client}/{engine}", page)
			// a month's, season's or year's ranking (F51)
			.GET("/rankings/{variant}/{kind}/{key}", page)
			.GET("/rankings/{variant}/{kind}/{key}/{tab}", page)
			// the site's own pages and the contact form (F47)
			.GET("/p/{slug}", page)
			.GET("/contact", page)
			// users, for admins (F42)
			.GET("/admin/users", page)
			.GET("/admin/users/{id}", page)
			.build();
	}
}
