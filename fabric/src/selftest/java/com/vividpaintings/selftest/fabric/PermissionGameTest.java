// `PermissionGameTest.java`: Checks that mods like LuckPerms can decide about permissions on Fabric
package com.vividpaintings.selftest.fabric;

import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.Permission;
import com.vividpaintings.server.QuotaLimit;
import me.lucko.fabric.api.permissions.v0.Options;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;

import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;

public final class PermissionGameTest {
    /**
     * Create the tests for this class
     */
    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return List.of(
                new TestFunction("vividpaintings_permissions", "vividpaintings.permissions", "vividpaintings_selftest:empty", 100, 0, true, PermissionGameTest::decide),
                new TestFunction("vividpaintings_limits", "vividpaintings.limits", "vividpaintings_selftest:empty", 100, 0, true, PermissionGameTest::limit));
    }

    /**
     * The permission mod decides first, the permission level only matters without an answer
     */
    private static void decide(GameTestHelper helper) {
        GameUser user = new GameUser(helper.makeMockServerPlayerInLevel());
        // 1. Nobody decides, so the level counts
        helper.assertTrue(user.hasPermission(Permission.EDIT_OWN) && !user.hasPermission(Permission.EDIT_OTHERS), "Wrong permissions by default");

        // 2. The opposite of the level
        Permissions.DECIDED.put("vividpaintings.edit.own", TriState.FALSE);
        Permissions.DECIDED.put("vividpaintings.edit.others", TriState.TRUE);
        boolean correct = !user.hasPermission(Permission.EDIT_OWN) && user.hasPermission(Permission.EDIT_OTHERS);
        Permissions.DECIDED.clear();
        helper.assertTrue(correct, "The decision of the other mod is ignored");
        helper.succeed();
    }

    /**
     * The metadata of a player decides how much they can upload
     */
    private static void limit(GameTestHelper helper) {
        GameUser user = new GameUser(helper.makeMockServerPlayerInLevel());
        // 1. Nobody set anything
        for (QuotaLimit limit : QuotaLimit.values()) {
            helper.assertTrue(user.findLimit(limit).isEmpty(), "There is a limit for " + limit);
        }

        // 2. A valid number, and something that is none
        Options.VALUES.put("vividpaintings.max-images", "5000");
        Options.VALUES.put("vividpaintings.max-megabytes", "unlimited");
        OptionalInt images = user.findLimit(QuotaLimit.IMAGES);
        OptionalInt megabytes = user.findLimit(QuotaLimit.MEGABYTES);
        Options.VALUES.clear();
        helper.assertTrue(images.equals(OptionalInt.of(5000)) && megabytes.isEmpty(), "Wrong limits: " + images + ", " + megabytes);
        helper.succeed();
    }
}
