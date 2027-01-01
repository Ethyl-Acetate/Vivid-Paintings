// `NbtConverter.java`: Converts the data of the shared code to the NBT format of this Minecraft version and back
package com.vividpaintings.entity;

import com.vividpaintings.data.Tree;
import net.minecraft.nbt.ByteNBT;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.DoubleNBT;
import net.minecraft.nbt.FloatNBT;
import net.minecraft.nbt.INBT;
import net.minecraft.nbt.IntNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.LongNBT;
import net.minecraft.nbt.NumberNBT;
import net.minecraft.nbt.StringNBT;

import java.util.ArrayList;
import java.util.List;

public final class NbtConverter {
    private NbtConverter() {
    }

    public static CompoundNBT toNbt(Tree tree) {
        CompoundNBT tag = new CompoundNBT();
        tree.values().forEach((name, value) -> tag.put(name, toTag(value)));
        return tag;
    }

    private static INBT toTag(Object value) {
        if (value instanceof Tree tree) return toNbt(tree);
        if (value instanceof Boolean bool) return ByteNBT.valueOf(bool);
        if (value instanceof Long number) return LongNBT.valueOf(number);
        if (value instanceof Float number) return FloatNBT.valueOf(number);
        if (value instanceof Double number) return DoubleNBT.valueOf(number);
        if (value instanceof Number number) return IntNBT.valueOf(number.intValue());
        if (value instanceof List<?> list) {
            ListNBT tag = new ListNBT();
            list.forEach(element -> tag.add(toTag(element)));
            return tag;
        }
        return StringNBT.valueOf(value.toString());
    }

    public static Tree fromNbt(CompoundNBT tag) {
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
    private static Object fromTag(INBT tag) {
        if (tag instanceof CompoundNBT compound) return fromNbt(compound);
        if (tag instanceof NumberNBT number) return number.getAsNumber();
        if (tag instanceof StringNBT text) return text.getAsString();
        if (tag instanceof ListNBT list) {
            List<Object> result = new ArrayList<>();
            for (INBT element : list) {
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
