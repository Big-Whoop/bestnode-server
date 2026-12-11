package ch.fahsel.bestnode.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The BestNode server: tournaments, games, clocks and live spectating for engines that play remotely. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class BestNodeServerApplication {

	public static void main(String[] args) {
		SpringApplication.run(BestNodeServerApplication.class, args);
	}
}
