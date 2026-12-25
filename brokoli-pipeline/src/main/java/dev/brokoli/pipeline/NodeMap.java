package dev.brokoli.pipeline;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The collection a {@code code}, {@code source_db}, {@code source_api}, {@code task} or sink node runs once per item
 * of, instead of once over its whole input: each item is one row of another node's output, and runs as its own
 * instance with its own status. Start from the collection:
 *
 * <pre>{@code
 * NodeMap.over(customers).key("id").maxParallel(8)
 * NodeMap.zip("customer", customers).and("region", regions).onItemFailure(OnItemFailure.SKIP)
 * NodeMap.over(orders).groupBy("region", "day")
 * }</pre>
 *
 * <p>A {@code source_db} query and a {@code source_api} request read the item's columns as {@code ${item.id}}; a
 * request reads them only in the path or query of a full URL, a header or parameter value or a value of a JSON body,
 * where the server encodes them for their place, and the other places are refused. Zipped collections give one item per
 * position, that position's row of each, merged, and must have the same number of rows. The node gets an edge from each
 * collection, in the order the collections are given. The server decides how many items a node may fan out into and how
 * many run at once unless {@link #maxItems(int)} and {@link #maxParallel(int)} say otherwise, up to limits it sets, and
 * refuses a map above them when the pipeline is saved.
 *
 * <p>A {@code sink_file}, {@code sink_db} or {@code sink_api} writes the rows of its map's collection, in parts. With
 * {@link #groupBy(String...)}, each distinct value of those columns is an item, which writes all of its rows; without
 * it, each row is an item. A server older than 0.29.0 refuses a sink with a map when the pipeline is saved.
 *
 * @param collection the one collection the items come from, unless the collections are zipped
 * @param zipped the zipped collections, in the order given, unless the map is over one collection
 * @param key the item column whose value names the item, so a retry runs the same items; without it, items are
 *        named by position
 * @param groupBy the columns whose values split a sink's input into items, and name them, which only a sink has;
 *        empty unless set
 * @param maxItems the most items the node may fan out into, unless empty
 * @param maxParallel how many items run at once, unless empty
 * @param onItemFailure what a failed item does to the node, {@link OnItemFailure#FAIL} on the server unless set
 */
public record NodeMap(Optional<NodeRef> collection, List<Zipped> zipped, Optional<String> key, List<String> groupBy,
        OptionalInt maxItems, OptionalInt maxParallel, Optional<OnItemFailure> onItemFailure) {

    private static final int MIN_COUNT = 1;

    /**
     * Creates the map, with a copy of the zipped collections and of the columns.
     *
     * @param collection the one collection, if not zipped
     * @param zipped the zipped collections, if not over one collection
     * @param key the item column that names the item, if set
     * @param groupBy the columns that split a sink's input into items, if any
     * @param maxItems the most items, if set
     * @param maxParallel how many items run at once, if set
     * @param onItemFailure what a failed item does, if set
     * @throws IllegalArgumentException if there is both one collection and zipped collections or neither, two zipped
     *         collections have the same name, the key or a column is blank, a column is given twice, there are both a
     *         key and columns, or the max items or the max parallel is less than 1
     * @throws NullPointerException if a value, a zipped collection or a column is {@code null}
     */
    public NodeMap {
        Objects.requireNonNull(collection, "collection");
        zipped = List.copyOf(zipped);
        Objects.requireNonNull(key, "key");
        groupBy = List.copyOf(groupBy);
        Objects.requireNonNull(maxItems, "maxItems");
        Objects.requireNonNull(maxParallel, "maxParallel");
        Objects.requireNonNull(onItemFailure, "onItemFailure");
        if (collection.isPresent() == !zipped.isEmpty()) {
            throw new IllegalArgumentException(collection.isPresent()
                    ? "a map runs over one collection or over zipped collections, not both"
                    : "a map needs the collection its items come from");
        }
        Set<String> names = new HashSet<>();
        for (Zipped entry : zipped) {
            if (!names.add(entry.name())) {
                throw new IllegalArgumentException("the zipped collections have the name " + entry.name() + " twice");
            }
        }
        key.filter(String::isBlank).ifPresent(blank -> {
            throw new IllegalArgumentException("the item key \"" + blank + "\" is blank");
        });
        requireColumnsOnce(groupBy);
        if (key.isPresent() && !groupBy.isEmpty()) {
            throw new IllegalArgumentException("a map has the key " + key.get() + " or the groupBy columns " + groupBy
                    + ", not both, because the values of the columns name the items");
        }
        maxItems.ifPresent(count -> requireAtLeastOne("max items", count));
        maxParallel.ifPresent(count -> requireAtLeastOne("max parallel", count));
    }

    /**
     * A map over the rows of one node's output.
     *
     * @param collection the node, such as a {@code source_db} that reads the customers
     * @return the map
     */
    public static NodeMap over(NodeRef collection) {
        return new NodeMap(Optional.of(Objects.requireNonNull(collection, "collection")), List.of(), Optional.empty(),
                List.of(), OptionalInt.empty(), OptionalInt.empty(), Optional.empty());
    }

    /**
     * A map over zipped collections, starting with this one; {@link #and(String, NodeRef)} adds the others.
     *
     * @param name the name the item gives this collection's row, such as {@code "customer"}
     * @param collection the node whose rows the collection is
     * @return the map
     */
    public static NodeMap zip(String name, NodeRef collection) {
        return new NodeMap(Optional.empty(), List.of(new Zipped(name, collection)), Optional.empty(),
                List.of(), OptionalInt.empty(), OptionalInt.empty(), Optional.empty());
    }

    /**
     * This map with another zipped collection, after the ones it has.
     *
     * @param name the name the item gives this collection's row, such as {@code "region"}
     * @param collection the node whose rows the collection is
     * @return the new map
     * @throws IllegalArgumentException if this map is over one collection, which {@link #zip(String, NodeRef)}
     *         replaces, or has a collection of that name
     */
    public NodeMap and(String name, NodeRef collection) {
        if (this.collection.isPresent()) {
            throw new IllegalArgumentException("a map over one collection zips no other; start from"
                    + " NodeMap.zip(name, collection) to zip collections");
        }
        List<Zipped> more = new ArrayList<>(zipped);
        more.add(new Zipped(name, collection));
        return new NodeMap(this.collection, more, key, groupBy, maxItems, maxParallel, onItemFailure);
    }

    /**
     * This map with the item column whose value names the item. Its values must be present and unique.
     *
     * @param key the column, such as {@code "id"}
     * @return the new map
     */
    public NodeMap key(String key) {
        return new NodeMap(collection, zipped, Optional.of(Objects.requireNonNull(key, "key")), groupBy, maxItems,
                maxParallel, onItemFailure);
    }

    /**
     * This map with the columns whose values split a sink's input into items: each distinct value, or combination of
     * values, is one item, which writes all of its rows. The values name the item, so a map has these columns or a
     * {@link #key(String)}, not both. A row with no value in one of them fails the node. Any other node than a sink
     * is refused with such a map when it is added to the pipeline.
     *
     * @param columns the columns, such as {@code "region"}
     * @return the new map
     * @throws IllegalArgumentException if there is no column, a column is blank or given twice, or the map has a key
     * @throws NullPointerException if a column is {@code null}
     */
    public NodeMap groupBy(String... columns) {
        if (columns.length == 0) {
            throw new IllegalArgumentException("groupBy needs a column to split the input by");
        }
        return new NodeMap(collection, zipped, key, List.of(columns), maxItems, maxParallel, onItemFailure);
    }

    /**
     * This map with the most items the node may fan out into; more fail the node.
     *
     * @param maxItems the number of items, at least 1
     * @return the new map
     */
    public NodeMap maxItems(int maxItems) {
        return new NodeMap(collection, zipped, key, groupBy, OptionalInt.of(maxItems), maxParallel, onItemFailure);
    }

    /**
     * This map with how many items run at once.
     *
     * @param maxParallel the number of items, at least 1
     * @return the new map
     */
    public NodeMap maxParallel(int maxParallel) {
        return new NodeMap(collection, zipped, key, groupBy, maxItems, OptionalInt.of(maxParallel), onItemFailure);
    }

    /**
     * This map with what a failed item does to the node.
     *
     * @param onItemFailure what a failed item does, such as {@link OnItemFailure#CONTINUE}
     * @return the new map
     */
    public NodeMap onItemFailure(OnItemFailure onItemFailure) {
        return new NodeMap(collection, zipped, key, groupBy, maxItems, maxParallel,
                Optional.of(Objects.requireNonNull(onItemFailure, "onItemFailure")));
    }

    List<NodeRef> collections() {
        return Stream.concat(collection.stream(), zipped.stream().map(Zipped::collection)).toList();
    }

    private static void requireColumnsOnce(List<String> columns) {
        Set<String> given = new HashSet<>();
        for (String column : columns) {
            if (column.isBlank()) {
                throw new IllegalArgumentException("the groupBy column \"" + column + "\" is blank");
            }
            if (!given.add(column)) {
                throw new IllegalArgumentException("the groupBy columns have " + column + " twice");
            }
        }
    }

    private static void requireAtLeastOne(String setting, int count) {
        if (count < MIN_COUNT) {
            throw new IllegalArgumentException("the " + setting + " " + count + " is not at least 1");
        }
    }

    /**
     * One of the collections a {@link NodeMap} zips.
     *
     * @param name the name the item gives this collection's row, such as {@code "customer"}
     * @param collection the node whose rows the collection is
     */
    public record Zipped(String name, NodeRef collection) {

        /**
         * Creates the zipped collection.
         *
         * @param name the name
         * @param collection the node
         * @throws IllegalArgumentException if the name is empty
         * @throws NullPointerException if a value is {@code null}
         */
        public Zipped {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(collection, "collection");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("the name of a zipped collection is empty");
            }
        }
    }
}
