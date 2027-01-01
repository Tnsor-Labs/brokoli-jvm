package dev.brokoli.task.processor;

import dev.brokoli.task.Default;
import dev.brokoli.task.processor.TaskPorts.Kind;
import dev.brokoli.task.processor.TaskPorts.Port;

import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class InterfaceReader {

    private static final String ROWS_INPUT = "must be Rows or a List of a record, or have @Input if it is one value"
            + " or an Artifact";
    private static final String RESULT = "must be Rows, a List of a record, or a record with a component for each"
            + " output";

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
            case FILE -> file();
            case VALUE -> {
                if (TaskPorts.isBytes(port.type())) {
                    throw new InvalidTaskException(context + " is a byte[]; a file from another node is an Artifact,"
                            + " which says where it is", port.element());
                }
                yield value(port, context, port.element());
            }
        };
    }

    private Map<String, Object> resultPort(ExecutableElement method, String label) {
        TypeMirror result = method.getReturnType();
        if (TypeMapper.isNullable(method, result)) {
            throw new InvalidTaskException(label + " has a @Nullable result; return an empty list or Rows.empty()"
                    + " instead of null", method);
        }
        return Map.of(Bptd.VALUE, rows(types.datasetRow(result, RESULT, label + " result", method)));
    }

    private Map<String, Object> outputs(TypeElement record, List<Port> ports, ExecutableElement method,
            String label) {
        if (TypeMapper.isNullable(method, method.getReturnType())) {
            throw new InvalidTaskException(label + " has a @Nullable result; return the record of its outputs, with"
                    + " null for a @Nullable component to leave that output out", method);
        }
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
                    + " that returns no record; give it another name", method);
        }
    }

    private Map<String, Object> outputValue(Port port, String context, Element at) {
        requireIdentifier(port.name(), context, at);
        TypeMapper.requireNullableOutsideTheArray(port.type(), port.nullable(), context, at);
        return switch (port.kind()) {
            case ROWS -> rows(types.datasetRow(port.type(), RESULT, context, at));
            case FILE -> file();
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

    private static Map<String, Object> file() {
        return Map.of(Bptd.KIND, Bptd.ARTIFACT);
    }

    private static Map<String, Object> rows(Map<String, Object> row) {
        Map<String, Object> dataset = new LinkedHashMap<>();
        dataset.put(Bptd.KIND, Bptd.DATASET);
        dataset.put(Bptd.ROW, row == null ? Map.of(Bptd.KIND, Bptd.UNKNOWN) : row);
        return dataset;
    }
}
