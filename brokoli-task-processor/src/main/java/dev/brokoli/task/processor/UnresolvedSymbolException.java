package dev.brokoli.task.processor;

import javax.lang.model.type.TypeMirror;
import java.lang.annotation.AnnotationTypeMismatchException;

final class UnresolvedSymbolException extends RuntimeException {

    UnresolvedSymbolException(TypeMirror type) {
        super(type + " does not resolve yet");
    }

    UnresolvedSymbolException(AnnotationTypeMismatchException unresolvedValue) {
        super("the value of " + unresolvedValue.element() + " does not resolve yet", unresolvedValue);
    }
}
