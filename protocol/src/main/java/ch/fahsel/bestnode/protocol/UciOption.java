package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;

/** A UCI option as an engine reported it, typed by its UCI type. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({ @JsonSubTypes.Type(value = UciOption.Check.class, name = "check"),
		@JsonSubTypes.Type(value = UciOption.Spin.class, name = "spin"),
		@JsonSubTypes.Type(value = UciOption.Combo.class, name = "combo"),
		@JsonSubTypes.Type(value = UciOption.Button.class, name = "button"),
		@JsonSubTypes.Type(value = UciOption.Text.class, name = "string") })
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface UciOption {

	/** The option's name; it may contain spaces. */
	String name();

	/**
	 * {@code type check}.
	 *
	 * @param name the option's name
	 * @param defaultValue the default
	 */
	record Check(String name, @JsonProperty("default") boolean defaultValue) implements UciOption {
	}

	/**
	 * {@code type spin}.
	 *
	 * @param name the option's name
	 * @param defaultValue the default
	 * @param min the smallest value
	 * @param max the largest value
	 */
	record Spin(String name, @JsonProperty("default") long defaultValue, long min, long max) implements UciOption {
	}

	/**
	 * {@code type combo}.
	 *
	 * @param name the option's name
	 * @param defaultValue the default
	 * @param vars the allowed values
	 */
	record Combo(String name, @JsonProperty("default") String defaultValue, List<String> vars) implements UciOption {

		public Combo {
			vars = vars == null ? List.of() : List.copyOf(vars);
		}
	}

	/**
	 * {@code type button}.
	 *
	 * @param name the option's name
	 */
	record Button(String name) implements UciOption {
	}

	/**
	 * {@code type string}.
	 *
	 * @param name the option's name
	 * @param defaultValue the default
	 */
	record Text(String name, @JsonProperty("default") String defaultValue) implements UciOption {
	}
}
