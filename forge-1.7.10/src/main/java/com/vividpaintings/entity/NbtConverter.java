// `NbtConverter.java`: Converts the data of the shared code to the NBT format of this Minecraft version and back
package com.vividpaintings.entity;

import com.vividpaintings.data.Tree;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagByte;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagString;
import net.minecraftforge.common.util.Constants;

import java.util.ArrayList;
import java.util.List;

public final class NbtConverter {
    private NbtConverter() {
    }

    public static NBTTagCompound toNbt(Tree tree) {
        NBTTagCompound tag = new NBTTagCompound();
        tree.values().forEach((name, value) -> tag.setTag(name, toTag(value)));
        return tag;
    }

    private static NBTBase toTag(Object value) {
        if (value instanceof Tree tree) return toNbt(tree);
        if (value instanceof Boolean bool) return new NBTTagByte((byte) (bool ? 1 : 0));
        if (value instanceof Long number) return new NBTTagLong(number);
        if (value instanceof Float number) return new NBTTagFloat(number);
        if (value instanceof Double number) return new NBTTagDouble(number);
        if (value instanceof Number number) return new NBTTagInt(number.intValue());
        if (value instanceof List<?> list) {
            NBTTagList tag = new NBTTagList();
            list.forEach(element -> tag.appendTag(toTag(element)));
            return tag;
        }
        return new NBTTagString(value.toString());
    }

    public static Tree fromNbt(NBTTagCompound tag) {
        Tree tree = new Tree();
        for (Object name : tag.func_150296_c()) {
            Object value = fromTag(tag.getTag((String) name));
            if (value != null) {
                tree.put((String) name, value);
            }
        }
        return tree;
    }

    /**
     * A helper function to convert a single value
     * @return the value, null if we never use this type
     */
    private static Object fromTag(NBTBase tag) {
        if (tag instanceof NBTTagCompound compound) return fromNbt(compound);
        if (tag instanceof NBTTagString text) return text.func_150285_a_();
        // All of these extend `NBTPrimitive`, but it does not tell which kind of number it is
        if (tag instanceof NBTTagLong number) return number.func_150291_c();
        if (tag instanceof NBTTagFloat number) return number.func_150288_h();
        if (tag instanceof NBTTagDouble number) return number.func_150286_g();
        if (tag instanceof NBTBase.NBTPrimitive number) return number.func_150287_d();
        if (tag instanceof NBTTagList list) {
            // Lists only give access to some types, but we do not use any other ones
            List<Object> result = new ArrayList<>();
            for (int i = 0; i < list.tagCount(); i++) {
                if (list.func_150303_d() == Constants.NBT.TAG_COMPOUND) {
                    result.add(fromNbt(list.getCompoundTagAt(i)));
                } else if (list.func_150303_d() == Constants.NBT.TAG_STRING) {
                    result.add(list.getStringTagAt(i));
                }
            }
            return result;
        }
        return null;
    }
}
