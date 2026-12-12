package ch.fahsel.bestnode.server.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** The rules for the main code. */
@AnalyzeClasses(packages = "ch.fahsel.bestnode.server", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTests {

	@ArchTest
	static final ArchRule NOTHING_WAITS = ReactiveRules.NOTHING_WAITS;

	@ArchTest
	static final ArchRule ONLY_REACTOR_IS_ASYNCHRONOUS = ReactiveRules.ONLY_REACTOR_IS_ASYNCHRONOUS;

	@ArchTest
	static final ArchRule NO_ASYNC_OR_SCHEDULED = ReactiveRules.NO_ASYNC_OR_SCHEDULED;

	@ArchTest
	static final ArchRule NO_ASYNC_OR_SCHEDULED_CLASSES = ReactiveRules.NO_ASYNC_OR_SCHEDULED_CLASSES;

	@ArchTest
	static final ArchRule HANDS_OFF_ONLY_IN_WRAPPERS = ReactiveRules.HANDS_OFF_ONLY_IN_WRAPPERS;

	@ArchTest
	static final ArchRule SUBSCRIBED_ONLY_IN_THE_START_OF_A_LIFECYCLE = ReactiveRules.SUBSCRIBED_ONLY_IN_THE_START_OF_A_LIFECYCLE;

	/** The server starts no process: engines run on their owners' machines. */
	@ArchTest
	static final ArchRule NO_PROCESSES = noClasses().should()
		.dependOnClassesThat()
		.areAssignableTo(ProcessBuilder.class)
		.orShould()
		.callMethodWhere(DescribedPredicate.describe("Runtime.exec",
				call -> call.getTargetOwner().isEquivalentTo(Runtime.class) && call.getName().equals("exec")))
		.because("the server never runs an engine or any other program");

	/** The connections of the clients live in one package. */
	@ArchTest
	static final ArchRule ONLY_LINK_TALKS_TO_CLIENTS = noClasses().that()
		.resideOutsideOfPackage("ch.fahsel.bestnode.server.link..")
		.should()
		.dependOnClassesThat()
		.resideInAnyPackage("org.springframework.web.reactive.socket..")
		.because("one place owns the client sessions, their authentication and their messages");

	/** The rules of a game do not know how clients are connected; link implements game's interfaces. */
	@ArchTest
	static final ArchRule GAME_DOES_NOT_DEPEND_ON_LINK = noClasses().that()
		.resideInAPackage("ch.fahsel.bestnode.server.game..")
		.should()
		.dependOnClassesThat()
		.resideInAPackage("ch.fahsel.bestnode.server.link..")
		.because("link hands moves to game and takes its messages through interfaces that game owns");

	/** Spectators are fed by the games, never by the clients' connections (F03). */
	@ArchTest
	static final ArchRule LIVE_DOES_NOT_DEPEND_ON_LINK = noClasses().that()
		.resideInAPackage("ch.fahsel.bestnode.server.live..")
		.should()
		.dependOnClassesThat()
		.resideInAPackage("ch.fahsel.bestnode.server.link..")
		.because("live builds the spectators' view from the events of game, which is the only authority");

	/** The rules of a game know nothing about who watches it. */
	@ArchTest
	static final ArchRule GAME_DOES_NOT_DEPEND_ON_LIVE = noClasses().that()
		.resideInAPackage("ch.fahsel.bestnode.server.game..")
		.should()
		.dependOnClassesThat()
		.resideInAPackage("ch.fahsel.bestnode.server.live..")
		.because("game publishes its events; live follows them");

	/** Tournaments learn about clients and their engines through game's interfaces (F04). */
	@ArchTest
	static final ArchRule TOURNAMENT_DOES_NOT_DEPEND_ON_LINK = noClasses().that()
		.resideInAPackage("ch.fahsel.bestnode.server.tournament..")
		.should()
		.dependOnClassesThat()
		.resideInAPackage("ch.fahsel.bestnode.server.link..")
		.because("the lobby of game tells tournament which clients are connected and what their engines can do");

	/** A game is played as it is set up, whoever set it up (F04). */
	@ArchTest
	static final ArchRule GAME_DOES_NOT_DEPEND_ON_TOURNAMENT = noClasses().that()
		.resideInAPackage("ch.fahsel.bestnode.server.game..")
		.should()
		.dependOnClassesThat()
		.resideInAPackage("ch.fahsel.bestnode.server.tournament..")
		.because("tournament gives game a setup and follows the games' ends");

	/** JDBC is on the classpath for Flyway only (ADR 0008). */
	@ArchTest
	static final ArchRule NO_JDBC = noClasses().should()
		.dependOnClassesThat()
		.resideInAnyPackage("java.sql..", "javax.sql..", "org.springframework.jdbc..", "org.postgresql..")
		.because("the database is reached through R2DBC; JDBC is used by Flyway alone (ADR 0008)");

	@ArchTest
	static final ArchRule CONSTRUCTOR_INJECTION_ONLY = ConventionRules.CONSTRUCTOR_INJECTION_ONLY;

	@ArchTest
	static final ArchRule NO_VALUE_ON_A_MEMBER = ConventionRules.NO_VALUE_ON_A_MEMBER;

	@ArchTest
	static final ArchRule NO_VALUE_ON_A_PARAMETER = ConventionRules.NO_VALUE_ON_A_PARAMETER;

	@ArchTest
	static final ArchRule CONFIGURATION_PROPERTIES_ARE_RECORDS_NAMED_PROPERTIES = ConventionRules.CONFIGURATION_PROPERTIES_ARE_RECORDS_NAMED_PROPERTIES;

	@ArchTest
	static final ArchRule NO_DEPRECATED_API = ConventionRules.NO_DEPRECATED_API;

	@ArchTest
	static final ArchRule NO_GENERIC_EXCEPTIONS = ConventionRules.NO_GENERIC_EXCEPTIONS;

	@ArchTest
	static final ArchRule NO_STANDARD_STREAMS = ConventionRules.NO_STANDARD_STREAMS;

	@ArchTest
	static final ArchRule NO_JAVA_UTIL_LOGGING = ConventionRules.NO_JAVA_UTIL_LOGGING;

	@ArchTest
	static final ArchRule LOGGERS_ARE_NAMED_LOG = ConventionRules.LOGGERS_ARE_NAMED_LOG;
}
