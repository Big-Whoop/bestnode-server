package ch.fahsel.bestnode.server.game;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The site this server runs.
 *
 * @param siteName the name in the PGN {@code Site} tag
 */
@ConfigurationProperties("bestnode")
public record SiteProperties(@DefaultValue("BestNode") String siteName) {
}
