/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldedit.forge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

import org.lwjgl.input.Keyboard;

import com.sk89q.worldedit.forge.gui.GuiHandler;
import com.sk89q.worldedit.forge.preview.client.ClientPreviewManager;
import com.sk89q.worldedit.session.PreviewSyncHandler;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent.KeyInputEvent;

public class KeyHandler {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final KeyBinding mainKey = new KeyBinding("WorldEdit Reference", Keyboard.KEY_L, "WorldEdit");
    private static final KeyBinding schematicViewerKey = new KeyBinding(
        "Schematic Viewer",
        Keyboard.KEY_V,
        "WorldEdit");
    private static final KeyBinding togglePreviewKey = new KeyBinding(
        "Toggle Schematic Preview",
        Keyboard.KEY_NONE,
        "WorldEdit");

    public KeyHandler() {
        ClientRegistry.registerKeyBinding(mainKey);
        ClientRegistry.registerKeyBinding(schematicViewerKey);
        ClientRegistry.registerKeyBinding(togglePreviewKey);
    }

    public static String getSchematicViewerKeyDisplay() {
        try {
            return GameSettings.getKeyDisplayString(schematicViewerKey.getKeyCode());
        } catch (Throwable ignored) {
            return "V";
        }
    }

    @SubscribeEvent
    public void onKey(KeyInputEvent evt) {
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        if (mainKey.isPressed()) {
            mc.thePlayer.openGui(ForgeWorldEdit.inst, GuiHandler.REFERENCE_ID, mc.theWorld, 0, 0, 0);
        }
        if (schematicViewerKey.isPressed()) {
            boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
            if (shift) {
                ClientPreviewManager.getInstance()
                    .openGui(PreviewSyncHandler.GUI_BROWSER);
            } else {
                ClientPreviewManager.getInstance()
                    .handleSmartKey();
            }
        }
        if (togglePreviewKey.isPressed()) {
            ClientPreviewManager.getInstance()
                .toggleVisibility();
        }
    }

}
