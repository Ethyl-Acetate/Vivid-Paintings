// `Type.java`: How one kind of value is saved and sent, including the check whether it is allowed
package com.vividpaintings.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Saved data can be edited by hand and packets can be forged, so every value is checked when it is read.
 * <br>Saved values that make no sense are repaired if possible. Packets come from our own code,
 * so a wrong value means that someone forged it, and the whole packet is rejected
 */
public interface Type<V> {
    /**
     * Convert a value to one that a `Tree` can hold
     */
    Object save(V value);

    /**
     * Convert a value of a `Tree` back
     * @return the value, null if it is invalid
     */
    V load(Object saved);

    void write(ByteWriter out, V value);

    V read(ByteReader in) throws IOException;

    /**
     * Something that is either true or false
     */
    static Type<Boolean> bool() {
        return new Type<>() {
            @Override
            public Object save(Boolean value) {
                return value;
            }

            @Override
            public Boolean load(Object saved) {
                if (saved instanceof Boolean value) return value;
                return saved instanceof Number number ? number.intValue() != 0 : null;
            }

            @Override
            public void write(ByteWriter out, Boolean value) {
                out.writeByte(value ? 1 : 0);
            }

            @Override
            public Boolean read(ByteReader in) throws IOException {
                return in.readByte() != 0;
            }
        };
    }

    /**
     * A whole number within a range
     */
    static Type<Integer> integer(int min, int max) {
        Type<Long> type = longInteger(min, max);
        return new Type<>() {
            @Override
            public Object save(Integer value) {
                return value;
            }

            @Override
            public Integer load(Object saved) {
                Long value = type.load(saved);
                return value == null ? null : value.intValue();
            }

            @Override
            public void write(ByteWriter out, Integer value) {
                type.write(out, value.longValue());
            }

            @Override
            public Integer read(ByteReader in) throws IOException {
                return type.read(in).intValue();
            }
        };
    }

    /**
     * A whole number within a range, which can be too big for an `int`
     */
    static Type<Long> longInteger(long min, long max) {
        return new Type<>() {
            @Override
            public Object save(Long value) {
                return value;
            }

            @Override
            public Long load(Object saved) {
                return saved instanceof Number number ? Math.max(min, Math.min(max, number.longValue())) : null;
            }

            @Override
            public void write(ByteWriter out, Long value) {
                // Starts at the smallest value, so negative numbers stay short too
                out.writeNumber(value - min);
            }

            @Override
            public Long read(ByteReader in) throws IOException {
                long value = in.readNumber() + min;
                if (value < min || value > max) throw new IOException("The number is out of range");
                return value;
            }
        };
    }

    /**
     * A text
     * @param max   The largest number of characters
     * @param valid Decides whether a text is allowed
     */
    static Type<String> text(int max, Predicate<String> valid) {
        return new Type<>() {
            @Override
            public Object save(String value) {
                return value;
            }

            @Override
            public String load(Object saved) {
                return saved instanceof String text && text.length() <= max && valid.test(text) ? text : null;
            }

            @Override
            public void write(ByteWriter out, String value) {
                out.writeText(value);
            }

            @Override
            public String read(ByteReader in) throws IOException {
                String text = in.readText(max);
                if (!valid.test(text)) throw new IOException("The text is not allowed");
                return text;
            }
        };
    }

    /**
     * A name that was entered by a player, everything that could cause trouble is removed from it
     */
    static Type<String> name(int max) {
        Type<String> type = text(Integer.MAX_VALUE / 3, text -> true);
        return new Type<>() {
            @Override
            public Object save(String value) {
                return value;
            }

            @Override
            public String load(Object saved) {
                return saved instanceof String text ? Names.clean(text, max) : null;
            }

            @Override
            public void write(ByteWriter out, String value) {
                type.write(out, Names.clean(value, max));
            }

            @Override
            public String read(ByteReader in) throws IOException {
                return Names.clean(in.readText(max), max);
            }
        };
    }

    static Type<byte[]> bytes(int max) {
        return new Type<>() {
            @Override
            public Object save(byte[] value) {
                throw new UnsupportedOperationException("Raw data is only used in packets.");
            }

            @Override
            public byte[] load(Object saved) {
                return null;
            }

            @Override
            public void write(ByteWriter out, byte[] value) {
                out.writeBytes(value);
            }

            @Override
            public byte[] read(ByteReader in) throws IOException {
                return in.readBytes(max);
            }
        };
    }

    static Type<UUID> uuid() {
        return new Type<>() {
            @Override
            public Object save(UUID value) {
                return value.toString();
            }

            @Override
            public UUID load(Object saved) {
                if (!(saved instanceof String text)) return null;
                try {
                    return UUID.fromString(text);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }

            @Override
            public void write(ByteWriter out, UUID value) {
                out.writeLong(value.getMostSignificantBits());
                out.writeLong(value.getLeastSignificantBits());
            }

            @Override
            public UUID read(ByteReader in) throws IOException {
                return new UUID(in.readLong(), in.readLong());
            }
        };
    }

    /**
     * One of several choices, saved by its name so that new ones can be added anywhere
     */
    static <E extends Enum<E>> Type<E> choice(Class<E> options) {
        return new Type<>() {
            @Override
            public Object save(E value) {
                return value.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public E load(Object saved) {
                for (E option : options.getEnumConstants()) {
                    if (save(option).equals(saved)) return option;
                }
                return null;
            }

            @Override
            public void write(ByteWriter out, E value) {
                out.writeByte(value.ordinal());
            }

            @Override
            public E read(ByteReader in) throws IOException {
                int index = in.readByte();
                if (index >= options.getEnumConstants().length) throw new IOException("Unknown option");
                return options.getEnumConstants()[index];
            }
        };
    }

    /**
     * Any number of different choices
     */
    static <E extends Enum<E>> Type<Set<E>> choices(Class<E> options) {
        Type<List<E>> list = list(choice(options), options.getEnumConstants().length);
        return new Type<>() {
            @Override
            public Object save(Set<E> value) {
                return list.save(new ArrayList<>(value));
            }

            @Override
            public Set<E> load(Object saved) {
                List<E> values = list.load(saved);
                return values == null ? null : toSet(values);
            }

            @Override
            public void write(ByteWriter out, Set<E> value) {
                list.write(out, new ArrayList<>(value));
            }

            @Override
            public Set<E> read(ByteReader in) throws IOException {
                return toSet(list.read(in));
            }

            private Set<E> toSet(Collection<E> values) {
                Set<E> set = EnumSet.noneOf(options);
                set.addAll(values);
                return Collections.unmodifiableSet(set);
            }
        };
    }

    /**
     * A list, invalid elements are left out when loading it
     */
    static <E> Type<List<E>> list(Type<E> element, int max) {
        return new Type<>() {
            @Override
            public Object save(List<E> value) {
                List<Object> saved = new ArrayList<>();
                for (E entry : value) {
                    saved.add(element.save(entry));
                }
                return saved;
            }

            @Override
            public List<E> load(Object saved) {
                if (!(saved instanceof List<?> list)) return null;

                List<E> values = new ArrayList<>();
                for (Object entry : list) {
                    E value = element.load(entry);
                    if (value != null && values.size() < max) {
                        values.add(value);
                    }
                }
                return Collections.unmodifiableList(values);
            }

            @Override
            public void write(ByteWriter out, List<E> value) {
                out.writeNumber(value.size());
                for (E entry : value) {
                    element.write(out, entry);
                }
            }

            @Override
            public List<E> read(ByteReader in) throws IOException {
                long size = in.readNumber();
                if (size < 0 || size > max) throw new IOException("The list is too long");

                List<E> values = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    values.add(element.read(in));
                }
                return Collections.unmodifiableList(values);
            }
        };
    }

    /**
     * Something that can be missing
     */
    static <E> Type<Optional<E>> optional(Type<E> element) {
        Type<List<E>> list = list(element, 1);
        return new Type<>() {
            @Override
            public Object save(Optional<E> value) {
                return list.save(toList(value));
            }

            @Override
            public Optional<E> load(Object saved) {
                List<E> values = list.load(saved);
                return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
            }

            @Override
            public void write(ByteWriter out, Optional<E> value) {
                list.write(out, toList(value));
            }

            @Override
            public Optional<E> read(ByteReader in) throws IOException {
                List<E> values = list.read(in);
                return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
            }

            private List<E> toList(Optional<E> value) {
                return value.isPresent() ? Collections.singletonList(value.get()) : Collections.emptyList();
            }
        };
    }
}
