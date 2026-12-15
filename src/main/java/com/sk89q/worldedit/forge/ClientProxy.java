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

import net.minecraftforge.common.MinecraftForge;

import com.sk89q.worldedit.forge.preview.client.ClientPreviewManager;
import com.sk89q.worldedit.forge.preview.client.PreviewRenderer;
import com.sk89q.worldedit.forge.preview.net.PacketOpenPreviewGui;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewAnchor;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewChunk;
import com.sk89q.worldedit.forge.preview.net.PacketSchematicList;

import cpw.mods.fml.common.FMLCommonHandler;

public class ClientProxy extends CommonProxy {

    @Override
    public void registerHandlers() {
        super.registerHandlers();
        FMLCommonHandler.instance()
            .bus()
            .register(new KeyHandler());
        FMLCommonHandler.instance()
            .bus()
            .register(ClientPreviewManager.getInstance());
        MinecraftForge.EVENT_BUS.register(new PreviewRenderer());
    }

    @Override
    public void onSchematicListPacket(PacketSchematicList packet) {
        ClientPreviewManager.getInstance()
            .handleSchematicList(packet);
    }

    @Override
    public void onPreviewChunkPacket(PacketPreviewChunk packet) {
        ClientPreviewManager.getInstance()
            .handlePreviewChunk(packet);
    }

    @Override
    public void onPreviewAnchorPacket(PacketPreviewAnchor packet) {
        ClientPreviewManager.getInstance()
            .handlePreviewAnchor(packet);
    }

    @Override
    public void onOpenPreviewGuiPacket(PacketOpenPreviewGui packet) {
        ClientPreviewManager.getInstance()
            .handleOpenGui(packet.getGuiMode());
    }

}
