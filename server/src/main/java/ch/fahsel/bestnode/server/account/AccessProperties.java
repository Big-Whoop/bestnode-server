package ch.fahsel.bestnode.server.account;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * What guests may do (F05).
 *
 * @param guestSpectating whether guests see public tournaments and their games; without it a guest sees only the
 *        account pages (sign in, register, connect a client) and "Play with your engines" (F25)
 */
@ConfigurationProperties("bestnode.access")
public record AccessProperties(@DefaultValue("true") boolean guestSpectating) {
}
