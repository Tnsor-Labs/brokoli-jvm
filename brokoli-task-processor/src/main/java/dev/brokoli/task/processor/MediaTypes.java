package dev.brokoli.task.processor;

import dev.brokoli.task.MediaType;

import javax.lang.model.element.Element;
import javax.lang.model.element.RecordComponentElement;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class MediaTypes {

    private static final String NAME = "[A-Za-z0-9][A-Za-z0-9!#$&^_.+-]{0,126}";
    private static final String PARAMETER_VALUE = "(?:[A-Za-z0-9!#$%&'*+.^_`|~-]+|\"[ !#-\\[\\]-~]*\")";
    private static final Pattern MEDIA_TYPE = Pattern.compile(
            NAME + "/" + NAME + "(?: ?; ?" + NAME + "=" + PARAMETER_VALUE + ")*");

    private MediaTypes() {
    }

    static Optional<String> of(Element output, String context, Element at) {
        Optional<MediaType> declared = on(output);
        if (declared.isEmpty()) {
            return Optional.empty();
        }
        String mediaType = TaskReader.text(declared.get()::value);
        if (!MEDIA_TYPE.matcher(mediaType).matches()) {
            throw new InvalidTaskException(context + " has @MediaType(\"" + mediaType + "\"), which is not a media"
                    + " type; write a type and a subtype, such as \"application/pdf\"", at);
        }
        return Optional.of(mediaType);
    }

    static void requireNone(Element element, String refusal, Element at) {
        if (on(element).isPresent()) {
            throw new InvalidTaskException(refusal, at);
        }
    }

    private static Optional<MediaType> on(Element element) {
        Stream<? extends Element> declarations = element instanceof RecordComponentElement component
                ? Stream.of(component, component.getAccessor())
                : Stream.of(element);
        return declarations.filter(Objects::nonNull).map(declaration -> declaration.getAnnotation(MediaType.class))
                .filter(Objects::nonNull).findFirst();
    }
}
