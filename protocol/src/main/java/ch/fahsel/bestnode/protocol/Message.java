package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * One message over the WebSocket between a client and the server. Its JSON form is an object with a
 * {@code type} field naming the record. Unknown fields are ignored, so that a minor version can add fields;
 * an unknown {@code type} is rejected.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({ @JsonSubTypes.Type(value = Hello.class, name = "hello"),
		@JsonSubTypes.Type(value = Engines.class, name = "engines"),
		@JsonSubTypes.Type(value = Assign.class, name = "assign"),
		@JsonSubTypes.Type(value = Ready.class, name = "ready"), @JsonSubTypes.Type(value = Go.class, name = "go"),
		@JsonSubTypes.Type(value = Info.class, name = "info"),
		@JsonSubTypes.Type(value = BestMove.class, name = "bestmove"),
		@JsonSubTypes.Type(value = Stop.class, name = "stop"),
		@JsonSubTypes.Type(value = Hold.class, name = "hold"), @JsonSubTypes.Type(value = End.class, name = "end"),
		@JsonSubTypes.Type(value = Ping.class, name = "ping"), @JsonSubTypes.Type(value = Pong.class, name = "pong"),
		@JsonSubTypes.Type(value = Maintenance.class, name = "maintenance"),
		@JsonSubTypes.Type(value = LimitsCheck.class, name = "limitsCheck"),
		@JsonSubTypes.Type(value = LimitsChange.class, name = "limitsChange"),
		@JsonSubTypes.Type(value = LimitsImpact.class, name = "limitsImpact"),
		@JsonSubTypes.Type(value = LimitsState.class, name = "limitsState") })
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface Message permits Hello, Engines, SeatMessage, Ping, Pong, Maintenance, LimitsCheck, LimitsChange,
		LimitsImpact, LimitsState {
}
