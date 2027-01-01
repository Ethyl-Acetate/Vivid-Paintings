// `NbtConverter.java`: Converts the data of the shared code to the NBT format of this Minecraft version and back
package com.vividpaintings.entity;

import com.vividpaintings.data.Tree;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

public final class NbtConverter {
    private NbtConverter() {
    }

    public static CompoundTag toNbt(Tree tree) {
        CompoundTag tag = new CompoundTag();
        tree.values().forEach((name, value) -> tag.put(name, toTag(value)));
        return tag;
    }

    private static Tag toTag(Object value) {
        if (value instanceof Tree tree) return toNbt(tree);
        if (value instanceof Boolean bool) return ByteTag.valueOf(bool);
        if (value instanceof Long number) return LongTag.valueOf(number);
        if (value instanceof Float number) return FloatTag.valueOf(number);
        if (value instanceof Double number) return DoubleTag.valueOf(number);
        if (value instanceof Number number) return IntTag.valueOf(number.intValue());
        if (value instanceof List<?> list) {
            ListTag tag = new ListTag();
            list.forEach(element -> tag.add(toTag(element)));
            return tag;
        }
        return StringTag.valueOf(value.toString());
    }

    public static Tree fromNbt(CompoundTag tag) {
        Tree tree = new Tree();
        for (String name : tag.getAllKeys()) {
            Object value = fromTag(tag.get(name));
            if (value != null) {
                tree.put(name, value);
            }
        }
        return tree;
    }

    /**
     * A helper function to convert a single value
     * @return the value, null if we never use this type
     */
    private static Object fromTag(Tag tag) {
        if (tag instanceof CompoundTag compound) return fromNbt(compound);
        if (tag instanceof NumericTag number) return number.getAsNumber();
        if (tag instanceof StringTag text) return text.getAsString();
        if (tag instanceof ListTag list) {
            List<Object> result = new ArrayList<>();
            for (Tag element : list) {
                Object value = fromTag(element);
                if (value != null) {
                    result.add(value);
                }
            }
            return result;
        }
        return null;
    }
}
