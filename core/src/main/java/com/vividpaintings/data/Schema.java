// `Schema.java`: The list of all values that belong to an object, each with its name, type and default.
// Saving, loading, sending and receiving all follow from this list
package com.vividpaintings.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * To add a value to an object, add it to the record and to its schema at the same position, nothing else has to change
 */
public final class Schema<T> implements Type<T> {
    private final List<Field<T, ?>> fields;
    private final Function<Values, T> constructor;

    /**
     * One value of an object
     * @param fallback Used if the value is missing or invalid, null if the object is useless without it
     */
    private record Field<T, V>(String name, Type<V> type, V fallback, Function<T, V> getter) {
        private void save(T object, Tree tree) {
            tree.put(name, type.save(getter.apply(object)));
        }

        private V load(Tree tree) {
            V value = type.load(tree.get(name));
            return value != null ? value : fallback;
        }

        private void write(ByteWriter out, T object) {
            type.write(out, getter.apply(object));
        }
    }

    /**
     * The values of an object that is being created, in the order of the schema
     */
    public static final class Values {
        private final List<Object> values = new ArrayList<>();
        private int pos;

        /**
         * Get the next value, its type is the one from the schema
         */
        @SuppressWarnings("unchecked")
        public <V> V next() {
            return (V) values.get(pos++);
        }
    }

    /**
     * Collects the fields of a schema
     */
    public static final class Builder<T> {
        private final List<Field<T, ?>> fields = new ArrayList<>();

        private Builder() {
        }

        /**
         * Add a value
         * @param fallback Used if the value is missing or invalid
         */
        public <V> Builder<T> add(String name, Type<V> type, V fallback, Function<T, V> getter) {
            fields.add(new Field<>(name, type, fallback, getter));
            return this;
        }

        /**
         * Add a value the object can not exist without
         */
        public <V> Builder<T> require(String name, Type<V> type, Function<T, V> getter) {
            return add(name, type, null, getter);
        }

        /**
         * Finish the schema
         * @param constructor Creates an object from its values, which have to be taken in the same order as they were added
         */
        public Schema<T> build(Function<Values, T> constructor) {
            return new Schema<>(fields, constructor);
        }
    }

    private Schema(List<Field<T, ?>> fields, Function<Values, T> constructor) {
        this.fields = fields;
        this.constructor = constructor;
    }

    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    @Override
    public Tree save(T object) {
        Tree tree = new Tree();
        for (Field<T, ?> field : fields) {
            field.save(object, tree);
        }
        return tree;
    }

    /**
     * Create an object from saved data
     * @return the object, null if a required value is missing
     */
    @Override
    public T load(Object saved) {
        if (!(saved instanceof Tree tree)) return null;

        Values values = new Values();
        for (Field<T, ?> field : fields) {
            Object value = field.load(tree);
            if (value == null) return null;
            values.values.add(value);
        }
        return constructor.apply(values);
    }

    @Override
    public void write(ByteWriter out, T object) {
        for (Field<T, ?> field : fields) {
            field.write(out, object);
        }
    }

    @Override
    public T read(ByteReader in) throws IOException {
        Values values = new Values();
        for (Field<T, ?> field : fields) {
            values.values.add(field.type.read(in));
        }
        return constructor.apply(values);
    }
}
