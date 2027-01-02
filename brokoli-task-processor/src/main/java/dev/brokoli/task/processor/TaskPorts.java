package dev.brokoli.task.processor;

import dev.brokoli.task.Input;

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

record TaskPorts(List<Port> inputs, Optional<TypeElement> outputRecord) {

    enum Kind { ROWS, VALUE, FILE, FILES }

    record Port(String name, TypeMirror type, Kind kind, boolean nullable, Element element) {

        boolean hasRowsOfAnyShape() {
            return TypeMapper.isRows(type);
        }
    }

    TaskPorts {
        inputs = List.copyOf(inputs);
    }

    static TaskPorts of(ExecutableElement method) {
        List<VariableElement> parameters = new ArrayList<>();
        for (VariableElement parameter : method.getParameters()) {
            if (parameters.isEmpty() || isMarked(parameter)) {
                parameters.add(parameter);
            }
        }
        List<Port> inputs = new ArrayList<>();
        for (VariableElement parameter : parameters) {
            String name = parameters.size() == 1 ? Bptd.INPUT_PORT : parameter.getSimpleName().toString();
            inputs.add(new Port(name, parameter.asType(), inputKind(parameter),
                    TypeMapper.isNullable(parameter, parameter.asType()), parameter));
        }
        return new TaskPorts(inputs, recordOf(method.getReturnType()));
    }

    static boolean isMarked(VariableElement parameter) {
        return parameter.getAnnotation(Input.class) != null;
    }

    static boolean isArtifact(TypeMirror type) {
        return TypeMapper.isDeclared(type, TypeMapper.ARTIFACT);
    }

    static boolean isBytes(TypeMirror type) {
        return type.getKind() == TypeKind.ARRAY
                && ((ArrayType) type).getComponentType().getKind() == TypeKind.BYTE;
    }

    List<Port> outputs() {
        List<Port> outputs = new ArrayList<>();
        outputRecord.ifPresent(record -> {
            for (RecordComponentElement component : record.getRecordComponents()) {
                outputs.add(new Port(component.getSimpleName().toString(), component.asType(),
                        outputKind(component.asType()), TypeMapper.isNullable(record, component), component));
            }
        });
        return outputs;
    }

    static Port result(ExecutableElement method) {
        TypeMirror type = method.getReturnType();
        return new Port(Bptd.RESULT_PORT, type, outputKind(type), TypeMapper.isNullable(method, type), method);
    }

    boolean isInput(VariableElement parameter) {
        return inputs.stream().anyMatch(input -> input.element().equals(parameter));
    }

    static boolean isMapOfBytes(TypeMirror type) {
        return isMapOf(type, TaskPorts::isBytes);
    }

    static boolean isMapOfArtifacts(TypeMirror type) {
        return isMapOf(type, TaskPorts::isArtifact);
    }

    private static boolean isMapOf(TypeMirror type, Predicate<TypeMirror> value) {
        return TypeMapper.isDeclared(type, TypeMapper.MAP)
                && ((DeclaredType) type).getTypeArguments().stream().skip(1).anyMatch(value);
    }

    private static Kind inputKind(VariableElement parameter) {
        TypeMirror type = parameter.asType();
        if (!isMarked(parameter) || isRows(type)) {
            return Kind.ROWS;
        }
        if (isMapOfArtifacts(type)) {
            return Kind.FILES;
        }
        return isArtifact(type) ? Kind.FILE : Kind.VALUE;
    }

    private static Kind outputKind(TypeMirror type) {
        if (isRows(type)) {
            return Kind.ROWS;
        }
        if (isMapOfBytes(type)) {
            return Kind.FILES;
        }
        return isBytes(type) ? Kind.FILE : Kind.VALUE;
    }

    private static boolean isRows(TypeMirror type) {
        return TypeMapper.isRows(type) || TypeMapper.listedRecord(type) != null;
    }

    private static Optional<TypeElement> recordOf(TypeMirror type) {
        if (type.getKind() != TypeKind.DECLARED || isArtifact(type)) {
            return Optional.empty();
        }
        return Optional.of((TypeElement) ((DeclaredType) type).asElement())
                .filter(element -> element.getKind() == ElementKind.RECORD);
    }
}
