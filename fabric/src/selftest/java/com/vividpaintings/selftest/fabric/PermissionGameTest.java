// `PermissionGameTest.java`: Checks that mods like LuckPerms can decide about permissions on Fabric
package com.vividpaintings.selftest.fabric;

import com.vividpaintings.server.GameUser;
import com.vividpaintings.server.Permission;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;

import java.util.Collection;
import java.util.List;

public final class PermissionGameTest {
    /**
     * Create the tests for this class
     */
    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return List.of(new TestFunction("vividpaintings_permissions", "vividpaintings.permissions", "vividpaintings_selftest:empty", 100, 0, true,
                PermissionGameTest::decide));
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
}
