package ch.fahsel.bestnode.server.tablebase;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The list of tables the server downloads (F32): the one shipped with the release. */
@Configuration(proxyBeanMethods = false)
class TablebaseConfiguration {

	@Bean
	SyzygyFiles syzygyFiles() {
		return SyzygyFiles.shipped();
	}
}
