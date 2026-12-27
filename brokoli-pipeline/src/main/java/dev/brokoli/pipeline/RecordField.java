package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * A field of a {@link DataType#record(RecordField...) record} type, open or not. A field is required unless
 * {@link #optional()} makes it optional:
 *
 * <pre>{@code
 * RecordField.of("city", DataType.string())
 * RecordField.of("zip", DataType.string()).optional()
 * RecordField.of("street", DataType.string()).description("With the house number")
 * }</pre>
 *
 * <p>A required field is always in the record and an optional one may be left out. Whether its value can be null
 * is up to its type: {@link DataType#nullable()}.
 *
 * @param name the field's name
 * @param type the field's type
 * @param required whether the field is always in the record
 * @param description a text for people that says what the field is, if set
 */
public record RecordField(String name, DataType type, boolean required, Optional<String> description) {

    /**
     * Creates the field.
     *
     * @param name the field's name
     * @param type the field's type
     * @param required whether the field is always in the record
     * @param description a text for people that says what the field is, if set
     * @throws IllegalArgumentException if the name is empty
     * @throws NullPointerException if a value is {@code null}
     */
    public RecordField {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(description, "description");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a record field needs a name");
        }
    }

    /**
     * A required field with no description.
     *
     * @param name the field's name, such as {@code "city"}
     * @param type the field's type, such as {@code DataType.string()}
     * @return the field
     * @throws IllegalArgumentException if the name is empty
     */
    public static RecordField of(String name, DataType type) {
        return new RecordField(name, type, true, Optional.empty());
    }

    /**
     * This field, which the record may leave out.
     *
     * @return the optional field
     */
    public RecordField optional() {
        return new RecordField(name, type, false, description);
    }

    /**
     * This field, with a text for people that says what it is. It is the field's own, next to the one its type can
     * have ({@link DataType#description(String)}). The server keeps the text and does not use it.
     *
     * @param description the text, such as {@code "With the house number"}
     * @return the field with the description
     * @throws NullPointerException if the text is {@code null}
     */
    public RecordField description(String description) {
        return new RecordField(name, type, required, Optional.of(Objects.requireNonNull(description, "description")));
    }
}
