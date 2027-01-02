package dev.brokoli.task.processor;

import javax.lang.model.AnnotatedConstruct;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

final class TypeMapper {

    static final String ROWS = "dev.brokoli.task.Rows";
    static final String ARTIFACT = "dev.brokoli.task.Artifact";

    private static final String NULLABLE_ANNOTATION = "Nullable";
    static final String LIST = "java.util.List";
    static final String MAP = "java.util.Map";
    private static final String STRING = "java.lang.String";
    private static final String INTEGER = "java.lang.Integer";
    private static final String FLOAT = "java.lang.Float";
    private static final String PRIVATE_TYPE = " is private; make it package-private or public";
    private static final String NOT_PUBLIC_TYPE = " is not public and is in another package; make it public";
    private static final String SUPPORTED =
            "long, int, double, float, boolean (or their boxed types), String, BigDecimal, LocalDate, Instant, "
                    + "Duration, byte[], an enum, a record, List<T> or Map<String, T>";

    private static final Map<String, String> DECLARED_KINDS = Map.ofEntries(
            Map.entry("java.lang.Long", Bptd.INT64),
            Map.entry("java.lang.Double", Bptd.FLOAT64),
            Map.entry("java.lang.Boolean", Bptd.BOOLEAN),
            Map.entry(STRING, Bptd.STRING),
            Map.entry("java.math.BigDecimal", Bptd.DECIMAL),
            Map.entry("java.time.LocalDate", Bptd.DATE),
            Map.entry("java.time.Instant", Bptd.TIMESTAMP),
            Map.entry("java.time.Duration", Bptd.DURATION));

    private final Predicate<TypeElement> compiledFromSource;

    TypeMapper(Predicate<TypeElement> compiledFromSource) {
        this.compiledFromSource = compiledFromSource;
    }

    Map<String, Object> map(TypeMirror type, boolean nullable, String context, Element at) {
        return map(type, nullable, context, at, new LinkedHashSet<>());
    }

    Map<String, Object> datasetRow(TypeMirror type, String expected, String context, Element at) {
        requireResolved(type);
        if (isRows(type)) {
            return null;
        }
        TypeElement record = listedRecord(type);
        if (record == null) {
            throw new InvalidTaskException(context + " " + expected + ", found " + type, at);
        }
        Map<String, Object> row = describeRecord(record, context, at, new LinkedHashSet<>());
        if (isNullable(((DeclaredType) type).getTypeArguments().get(0))) {
            row.put(Bptd.NULLABLE, true);
        }
        return row;
    }

    static boolean isNullable(AnnotatedConstruct... constructs) {
        for (AnnotatedConstruct construct : constructs) {
            if (construct != null && construct.getAnnotationMirrors().stream()
                    .anyMatch(mirror -> mirror.getAnnotationType().asElement().getSimpleName()
                            .contentEquals(NULLABLE_ANNOTATION))) {
                return true;
            }
        }
        return false;
    }

    static boolean isNullable(TypeElement record, RecordComponentElement component) {
        return isNullable(component, component.getAccessor(), fieldOf(record, component.getSimpleName().toString()),
                component.asType());
    }

    static boolean isRows(TypeMirror type) {
        return isDeclared(type, ROWS);
    }

    static boolean isDeclared(TypeMirror type, String qualifiedName) {
        return type.getKind() == TypeKind.DECLARED && qualifiedName((DeclaredType) type).equals(qualifiedName);
    }

    private Map<String, Object> map(TypeMirror type, boolean nullable, String context, Element at,
            Set<String> enclosingRecords) {
        requireNullableOutsideTheArray(type, nullable, context, at);
        Map<String, Object> mapped = describe(type, context, at, enclosingRecords);
        if (nullable) {
            if (type.getKind().isPrimitive()) {
                throw new InvalidTaskException(context + " is a " + type
                        + ", which cannot be null; use its boxed type to make it nullable", at);
            }
            mapped.put(Bptd.NULLABLE, true);
        }
        return mapped;
    }

    static void requireNullableOutsideTheArray(TypeMirror type, boolean nullable, String context, Element at) {
        if (!nullable && type instanceof ArrayType array && array.getComponentType().getKind().isPrimitive()
                && isNullable(array.getComponentType())) {
            String item = array.getComponentType().getKind().name().toLowerCase(Locale.ROOT);
            throw new InvalidTaskException(context + " has @Nullable on the " + item + " of a " + item
                    + "[], which cannot be null; write " + item + " @Nullable [] to make the array nullable", at);
        }
    }

    private Map<String, Object> describe(TypeMirror type, String context, Element at, Set<String> enclosingRecords) {
        return switch (type.getKind()) {
            case LONG -> kind(Bptd.INT64);
            case INT -> intType();
            case DOUBLE -> kind(Bptd.FLOAT64);
            case FLOAT -> floatType();
            case BOOLEAN -> kind(Bptd.BOOLEAN);
            case ARRAY -> describeArray((ArrayType) type, context, at);
            case DECLARED -> describeDeclared((DeclaredType) type, context, at, enclosingRecords);
            case ERROR -> throw new UnresolvedSymbolException(type);
            default -> throw unsupported(type, context, at);
        };
    }

    private static Map<String, Object> intType() {
        Map<String, Object> type = kind(Bptd.INT64);
        type.put(Bptd.MINIMUM, Integer.toString(Integer.MIN_VALUE));
        type.put(Bptd.MAXIMUM, Integer.toString(Integer.MAX_VALUE));
        return type;
    }

    private static Map<String, Object> floatType() {
        Map<String, Object> type = kind(Bptd.FLOAT64);
        type.put(Bptd.MINIMUM, (double) -Float.MAX_VALUE);
        type.put(Bptd.MAXIMUM, (double) Float.MAX_VALUE);
        return type;
    }

    private Map<String, Object> describeArray(ArrayType type, String context, Element at) {
        if (type.getComponentType().getKind() == TypeKind.BYTE) {
            return kind(Bptd.BYTES);
        }
        throw unsupported(type, context, at);
    }

    private Map<String, Object> describeDeclared(DeclaredType type, String context, Element at,
            Set<String> enclosingRecords) {
        String name = qualifiedName(type);
        if (name.equals(INTEGER)) {
            return intType();
        }
        if (name.equals(FLOAT)) {
            return floatType();
        }
        String kind = DECLARED_KINDS.get(name);
        if (kind != null) {
            return kind(kind);
        }
        if (name.equals(LIST)) {
            return describeList(type, context, at, enclosingRecords);
        }
        if (name.equals(MAP)) {
            return describeMap(type, context, at, enclosingRecords);
        }
        TypeElement element = (TypeElement) type.asElement();
        if (element.getKind() == ElementKind.ENUM) {
            return describeEnum(element, context, at);
        }
        if (element.getKind() == ElementKind.RECORD) {
            return describeRecord(element, context, at, enclosingRecords);
        }
        throw unsupported(type, context, at);
    }

    private Map<String, Object> describeList(DeclaredType type, String context, Element at,
            Set<String> enclosingRecords) {
        TypeMirror item = onlyTypeArgument(type, 0, 1, context, at);
        Map<String, Object> array = kind(Bptd.ARRAY);
        array.put(Bptd.ITEMS, map(item, isNullable(item), context + "[]", at, enclosingRecords));
        return array;
    }

    private Map<String, Object> describeMap(DeclaredType type, String context, Element at,
            Set<String> enclosingRecords) {
        TypeMirror value = valueOfMap(type, context, at);
        Map<String, Object> map = kind(Bptd.MAP);
        map.put(Bptd.KEYS, Bptd.STRING);
        map.put(Bptd.VALUES, map(value, isNullable(value), context + "{}", at, enclosingRecords));
        return map;
    }

    static void requireFiles(TypeMirror map, String context, Element at) {
        TypeMirror file = valueOfMap((DeclaredType) map, context, at);
        if (isNullable(file) || file instanceof ArrayType content && isNullable(content.getComponentType())) {
            throw new InvalidTaskException(context + " is a Map with @Nullable files; a file that is not there has no"
                    + " entry in the Map, so remove the annotation", at);
        }
    }

    private static TypeMirror valueOfMap(DeclaredType type, String context, Element at) {
        TypeMirror key = onlyTypeArgument(type, 0, 2, context, at);
        TypeMirror value = onlyTypeArgument(type, 1, 2, context, at);
        if (key.getKind() != TypeKind.DECLARED || !qualifiedName((DeclaredType) key).equals(STRING)) {
            throw new InvalidTaskException(context + " is a Map with " + key
                    + " keys; a Brokoli map has String keys", at);
        }
        if (isNullable(key)) {
            throw new InvalidTaskException(context + " is a Map with @Nullable String keys; a Brokoli map's keys"
                    + " are never null, so remove the annotation from the key", at);
        }
        return value;
    }

    private static Map<String, Object> describeEnum(TypeElement element, String context, Element at) {
        requireReachable(element, context, at);
        List<String> constants = new ArrayList<>();
        for (Element enclosed : element.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM_CONSTANT) {
                constants.add(enclosed.getSimpleName().toString());
            }
        }
        if (constants.isEmpty()) {
            throw new InvalidTaskException(context + " is enum " + element.getQualifiedName()
                    + ", which has no constants; a Brokoli enum needs at least one value", at);
        }
        Map<String, Object> enumeration = kind(Bptd.ENUM);
        enumeration.put(Bptd.VALUES, constants);
        return enumeration;
    }

    private Map<String, Object> describeRecord(TypeElement record, String context, Element at,
            Set<String> enclosingRecords) {
        if (record.getQualifiedName().contentEquals(ARTIFACT)) {
            throw new InvalidTaskException(context + " is an Artifact, which only an @Input can be, alone or in a"
                    + " Map<String, Artifact>; return the content of a file as a byte[]", at);
        }
        requireConcreteRecord(record, context, at);
        String recordName = record.getQualifiedName().toString();
        if (enclosingRecords.contains(recordName)) {
            throw new InvalidTaskException(context + " makes record " + record.getSimpleName()
                    + " contain itself; a row schema cannot be recursive", at);
        }
        Set<String> nested = new LinkedHashSet<>(enclosingRecords);
        nested.add(recordName);
        List<Map<String, Object>> fields = new ArrayList<>();
        for (RecordComponentElement component : record.getRecordComponents()) {
            try {
                fields.add(describeField(record, component, context, at, nested));
            } catch (InvalidTaskException refused) {
                throw onTheLineOf(component, record, refused, at);
            }
        }
        Map<String, Object> described = kind(Bptd.RECORD);
        described.put(Bptd.FIELDS, fields);
        described.put(Bptd.ADDITIONAL_FIELDS, false);
        return described;
    }

    static void requireConcreteRecord(TypeElement record, String context, Element at) {
        requireReachable(record, context, at);
        if (!record.getTypeParameters().isEmpty()) {
            throw new InvalidTaskException(context + " is record " + record.getQualifiedName()
                    + ", which has type parameters; a Brokoli record has no type parameters, so declare one whose"
                    + " components have concrete types", at);
        }
    }

    private Map<String, Object> describeField(TypeElement record, RecordComponentElement component, String context,
            Element at, Set<String> enclosingRecords) {
        String name = component.getSimpleName().toString();
        String fieldContext = context + "." + name;
        if (!name.matches(Bptd.IDENTIFIER)) {
            throw new InvalidTaskException(fieldContext + " has a name that is not a Brokoli identifier ("
                    + Bptd.IDENTIFIER + ")", at);
        }
        MediaTypes.requireNone(component, fieldContext + " has @MediaType, which is only for a file that a task"
                + " returns; here the component is a part of a row or of a value", at);
        Map<String, Object> field = new LinkedHashMap<>();
        field.put(Bptd.NAME, name);
        field.put(Bptd.TYPE, map(component.asType(), isNullable(record, component), fieldContext, at,
                enclosingRecords));
        field.put(Bptd.REQUIRED, true);
        return field;
    }

    InvalidTaskException onTheLineOf(RecordComponentElement component, TypeElement record,
            InvalidTaskException refused, Element at) {
        boolean alreadyOnADeeperField = refused.getElement() != at;
        if (alreadyOnADeeperField || !compiledFromSource.test(record)) {
            return refused;
        }
        return new InvalidTaskException(refused.getMessage(), fieldOf(record, component.getSimpleName().toString()));
    }

    static TypeElement listedRecord(TypeMirror type) {
        if (type.getKind() != TypeKind.DECLARED || !qualifiedName((DeclaredType) type).equals(LIST)) {
            return null;
        }
        List<? extends TypeMirror> arguments = ((DeclaredType) type).getTypeArguments();
        if (arguments.size() != 1 || arguments.get(0).getKind() != TypeKind.DECLARED) {
            return null;
        }
        TypeElement element = (TypeElement) ((DeclaredType) arguments.get(0)).asElement();
        return element.getKind() == ElementKind.RECORD ? element : null;
    }

    private static Element fieldOf(TypeElement record, String name) {
        for (Element enclosed : record.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.FIELD && enclosed.getSimpleName().contentEquals(name)) {
                return enclosed;
            }
        }
        return null;
    }

    private static TypeMirror onlyTypeArgument(DeclaredType type, int index, int expected, String context,
            Element at) {
        List<? extends TypeMirror> arguments = type.getTypeArguments();
        if (arguments.size() != expected) {
            throw new InvalidTaskException(context + " is a raw " + qualifiedName(type)
                    + "; give it its type arguments", at);
        }
        TypeMirror argument = arguments.get(index);
        requireResolved(argument);
        if (argument.getKind() == TypeKind.WILDCARD || argument.getKind() == TypeKind.TYPEVAR) {
            throw new InvalidTaskException(context + " is a " + type
                    + "; a Brokoli type needs concrete type arguments, not wildcards or type variables", at);
        }
        return argument;
    }

    private static void requireResolved(TypeMirror type) {
        if (type.getKind() == TypeKind.ERROR) {
            throw new UnresolvedSymbolException(type);
        }
        if (type instanceof DeclaredType declared) {
            declared.getTypeArguments().forEach(TypeMapper::requireResolved);
        }
    }

    private static void requireReachable(TypeElement type, String context, Element at) {
        PackageElement generatedPackage = packageOf(at);
        for (Element enclosing = type; enclosing instanceof TypeElement nested;
                enclosing = enclosing.getEnclosingElement()) {
            Optional<String> hidden = hiddenFrom(generatedPackage, nested);
            if (hidden.isPresent()) {
                throw new InvalidTaskException(context + " is " + type.getQualifiedName()
                        + ", which the generated task class in " + packageLabel(generatedPackage) + " cannot reach: "
                        + nested.getQualifiedName() + hidden.get(), at);
            }
        }
    }

    private static Optional<String> hiddenFrom(PackageElement generatedPackage, TypeElement type) {
        Set<Modifier> modifiers = type.getModifiers();
        if (modifiers.contains(Modifier.PRIVATE)) {
            return Optional.of(PRIVATE_TYPE);
        }
        boolean samePackage = packageOf(type).getQualifiedName().contentEquals(generatedPackage.getQualifiedName());
        if (!modifiers.contains(Modifier.PUBLIC) && !samePackage) {
            return Optional.of(NOT_PUBLIC_TYPE);
        }
        return Optional.empty();
    }

    private static String packageLabel(PackageElement element) {
        return element.isUnnamed() ? "the unnamed package" : "package " + element.getQualifiedName();
    }

    static PackageElement packageOf(Element element) {
        Element enclosing = element;
        while (!(enclosing instanceof PackageElement)) {
            enclosing = enclosing.getEnclosingElement();
        }
        return (PackageElement) enclosing;
    }

    private static String qualifiedName(DeclaredType type) {
        return ((TypeElement) type.asElement()).getQualifiedName().toString();
    }

    private static Map<String, Object> kind(String kind) {
        Map<String, Object> type = new LinkedHashMap<>();
        type.put(Bptd.KIND, kind);
        return type;
    }

    private static InvalidTaskException unsupported(TypeMirror type, String context, Element at) {
        return new InvalidTaskException(context + " is a " + type + ", which has no Brokoli type; use "
                + SUPPORTED, at);
    }
}
