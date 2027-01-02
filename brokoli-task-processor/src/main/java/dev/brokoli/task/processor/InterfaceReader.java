package dev.brokoli.task.processor;

import dev.brokoli.task.Default;
import dev.brokoli.task.processor.TaskPorts.Kind;
import dev.brokoli.task.processor.TaskPorts.Port;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class InterfaceReader {

    private static final String ROWS_INPUT = "must be Rows or a List of a record, or have @Input if it is one"
            + " value, an Artifact or a Map<String, Artifact>";
    private static final String RESULT = "must be Rows or a List of a record, a byte[] for a file, a"
            + " Map<String, byte[]> for several files, one value, or a record with a component for each output";

    private final TypeMapper types;

    InterfaceReader(TypeMapper types) {
        this.types = types;
    }

    Map<String, Object> read(ExecutableElement method, TaskPorts ports, String label) {
        Map<String, Object> inputs = inputs(ports.inputs(), label);
        Map<String, Object> outputs = ports.outputRecord()
                .map(record -> outputs(record, ports.outputs(), method, label))
                .orElseGet(() -> Map.of(Bptd.RESULT_PORT, resultPort(method, label)));
        if (declaresNothing(method, ports)) {
            return null;
        }
        Map<String, Object> taskInterface = new LinkedHashMap<>();
        taskInterface.put(Bptd.CONTRACT, Bptd.TASK_INTERFACE);
        taskInterface.put(Bptd.INPUTS, inputs);
        taskInterface.put(Bptd.OUTPUTS, outputs);
        return taskInterface;
    }

    private static boolean declaresNothing(ExecutableElement method, TaskPorts ports) {
        return ports.inputs().size() == 1 && ports.inputs().get(0).hasRowsOfAnyShape()
                && TypeMapper.isRows(method.getReturnType());
    }

    private Map<String, Object> inputs(List<Port> ports, String label) {
        boolean named = ports.size() > 1;
        Map<String, Object> inputs = new LinkedHashMap<>();
        for (Port port : ports) {
            String context = label + " input" + (named ? " " + port.name() : "");
            requireNoDefault(port, label, named);
            if (named) {
                requireIdentifier(port.name(), context, port.element());
            } else if (port.kind() == Kind.ROWS && port.nullable()) {
                throw new InvalidTaskException(label + " has @Nullable input rows, which are never null: with no"
                        + " upstream rows the task gets empty rows", port.element());
            } else if (port.kind() == Kind.FILES && port.nullable()) {
                throw new InvalidTaskException(label + " has a @Nullable input Map of files, which is never null: with"
                        + " no files the task gets an empty Map", port.element());
            }
            inputs.put(port.name(), port(port, inputValue(port, context)));
        }
        return inputs;
    }

    private static void requireNoDefault(Port port, String label, boolean named) {
        if (port.element().getAnnotation(Default.class) == null) {
            return;
        }
        if (!named && port.kind() == Kind.ROWS) {
            throw new InvalidTaskException(label + " has @Default on its input rows, which always come from the "
                    + "upstream node", port.element());
        }
        throw new InvalidTaskException(label + " has @Default on its input " + port.element().getSimpleName()
                + ", which comes from another node; make it @Nullable if it may be missing", port.element());
    }

    private Map<String, Object> inputValue(Port port, String context) {
        return switch (port.kind()) {
            case ROWS -> rows(types.datasetRow(port.type(), ROWS_INPUT, context, port.element()));
            case FILE -> file(Optional.empty());
            case FILES -> files(port, Optional.empty(), context, port.element());
            case VALUE -> {
                if (TaskPorts.isBytes(port.type())) {
                    throw new InvalidTaskException(context + " is a byte[]; a file from another node is an Artifact,"
                            + " which says where it is", port.element());
                }
                if (TaskPorts.isMapOfBytes(port.type())) {
                    throw new InvalidTaskException(context + " is a Map of byte[]; files from another node are a"
                            + " Map<String, Artifact>, which says where each one is", port.element());
                }
                yield value(port, context, port.element());
            }
        };
    }

    private Map<String, Object> resultPort(ExecutableElement method, String label) {
        Port result = TaskPorts.result(method);
        String context = label + " result";
        if (result.type().getKind() == TypeKind.VOID) {
            throw new InvalidTaskException(context + " " + RESULT + ", found void", method);
        }
        if (result.nullable()) {
            throw new InvalidTaskException(label + " has a @Nullable result; " + switch (result.kind()) {
                case ROWS -> "return an empty list or Rows.empty() instead of null";
                case FILES -> "return an empty Map instead of null";
                case FILE, VALUE -> "return a record with a @Nullable component for an output that may be left out";
            }, method);
        }
        try {
            return Map.of(Bptd.VALUE, describedOutput(result, context, method));
        } catch (InvalidTaskException refused) {
            throw result.kind() == Kind.VALUE && TypeMapper.isDeclared(result.type(), TypeMapper.LIST)
                    ? new InvalidTaskException(refused.getMessage() + "; for rows, return Rows or a List of a record",
                            method)
                    : refused;
        }
    }

    private Map<String, Object> outputs(TypeElement record, List<Port> ports, ExecutableElement method,
            String label) {
        if (TypeMapper.isNullable(method, method.getReturnType())) {
            throw new InvalidTaskException(label + " has a @Nullable result; return the record of its outputs, with"
                    + " null for a @Nullable component to leave that output out", method);
        }
        MediaTypes.requireNone(method, label + " has @MediaType, but it returns a record; put it on the byte[]"
                + " component that is the file", method);
        TypeMapper.requireConcreteRecord(record, label + " result", method);
        requireNamedOutputs(record, ports, method, label);
        Map<String, Object> outputs = new LinkedHashMap<>();
        for (Port port : ports) {
            try {
                outputs.put(port.name(), port(port, outputValue(port, label + " output " + port.name(), method)));
            } catch (InvalidTaskException refused) {
                throw types.onTheLineOf((RecordComponentElement) port.element(), record, refused, method);
            }
        }
        return outputs;
    }

    private static void requireNamedOutputs(TypeElement record, List<Port> ports, ExecutableElement method,
            String label) {
        String returned = label + " returns record " + record.getSimpleName();
        if (ports.isEmpty()) {
            throw new InvalidTaskException(returned + ", which has no components; give it one for each output",
                    method);
        }
        if (ports.size() == 1 && ports.get(0).name().equals(Bptd.RESULT_PORT)) {
            throw new InvalidTaskException(returned + ", whose only output is named result, as the output of a task"
                    + " that returns no record; return that alone, or give it another name", method);
        }
    }

    private Map<String, Object> outputValue(Port port, String context, Element at) {
        requireIdentifier(port.name(), context, at);
        return describedOutput(port, context, at);
    }

    private Map<String, Object> describedOutput(Port port, String context, Element at) {
        TypeMapper.requireNullableOutsideTheArray(port.type(), port.nullable(), context, at);
        if (port.kind() != Kind.FILE && port.kind() != Kind.FILES) {
            MediaTypes.requireNone(port.element(), context + " has @MediaType, but it is a " + port.type()
                    + "; only a file, which is a byte[], and a Map of files have a media type", at);
        }
        return switch (port.kind()) {
            case ROWS -> rows(types.datasetRow(port.type(), RESULT, context, at));
            case FILE -> file(MediaTypes.of(port.element(), context, at));
            case FILES -> files(port, MediaTypes.of(port.element(), context, at), context, at);
            case VALUE -> value(port, context, at);
        };
    }

    private Map<String, Object> value(Port port, String context, Element at) {
        Map<String, Object> type = types.map(port.type(), port.nullable(), context, at);
        type.remove(Bptd.NULLABLE);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(Bptd.KIND, Bptd.SCALAR);
        value.put(Bptd.TYPE, type);
        return value;
    }

    private static void requireIdentifier(String name, String context, Element at) {
        if (!name.matches(Bptd.IDENTIFIER)) {
            throw new InvalidTaskException(context + " has a name that is not a Brokoli identifier ("
                    + Bptd.IDENTIFIER + ")", at);
        }
    }

    private static Map<String, Object> port(Port port, Map<String, Object> value) {
        Map<String, Object> described = new LinkedHashMap<>();
        described.put(Bptd.VALUE, value);
        if (port.nullable()) {
            described.put(Bptd.CARDINALITY, Bptd.OPTIONAL);
        }
        return described;
    }

    private static Map<String, Object> file(Optional<String> mediaType) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put(Bptd.KIND, Bptd.ARTIFACT);
        mediaType.ifPresent(declared -> file.put(Bptd.MEDIA_TYPES, List.of(declared)));
        return file;
    }

    private static Map<String, Object> files(Port port, Optional<String> mediaType, String context, Element at) {
        TypeMapper.requireFiles(port.type(), context, at);
        Map<String, Object> files = new LinkedHashMap<>();
        files.put(Bptd.KIND, Bptd.COLLECTION);
        files.put(Bptd.ITEMS, file(mediaType));
        files.put(Bptd.ORDERED, false);
        files.put(Bptd.ITEM_KEY, Map.of(Bptd.KIND, Bptd.STRING));
        return files;
    }

    private static Map<String, Object> rows(Map<String, Object> row) {
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put(Bptd.KIND, Bptd.DATASET);
        dataset.put(Bptd.ROW, row == null ? Map.of(Bptd.KIND, Bptd.UNKNOWN) : row);
        return dataset;
    }
}
