package ch.fahsel.bestnode.server.account;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Mail (F05). Host, port, user, password and TLS are Spring's {@code spring.mail.*}.
 *
 * @param from the sender
 * @param logOnly write each mail with its link to the log instead of sending it, for local runs; refused on a
 *        public https site
 */
@ConfigurationProperties("bestnode.mail")
public record MailingProperties(@DefaultValue("BestNode <noreply@localhost>") String from,
		@DefaultValue("false") boolean logOnly) {
}
