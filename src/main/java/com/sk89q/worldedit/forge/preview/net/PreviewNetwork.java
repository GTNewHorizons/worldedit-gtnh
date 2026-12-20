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

package com.sk89q.worldedit.forge.preview.net;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

/**
 * Registers all client-server packets for the schematic preview system.
 */
public final class PreviewNetwork {

    public static final String CHANNEL_NAME = "WEPreview";
    public static final int PROTOCOL_VERSION = 2;
    public static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(CHANNEL_NAME);

    private static boolean initialized;

    private PreviewNetwork() {}

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        CHANNEL.registerMessage(PacketPreviewHello.Handler.class, PacketPreviewHello.class, 0, Side.SERVER);
        CHANNEL.registerMessage(
            PacketRequestSchematicList.Handler.class,
            PacketRequestSchematicList.class,
            1,
            Side.SERVER);
        CHANNEL.registerMessage(PacketSchematicList.Handler.class, PacketSchematicList.class, 2, Side.CLIENT);
        CHANNEL.registerMessage(PacketLoadSchematic.Handler.class, PacketLoadSchematic.class, 3, Side.SERVER);
        CHANNEL.registerMessage(PacketPreviewChunk.Handler.class, PacketPreviewChunk.class, 4, Side.CLIENT);
        CHANNEL.registerMessage(PacketPreviewAnchor.Handler.class, PacketPreviewAnchor.class, 5, Side.CLIENT);
        CHANNEL.registerMessage(PacketPreviewAction.Handler.class, PacketPreviewAction.class, 6, Side.SERVER);
        CHANNEL.registerMessage(PacketOpenPreviewGui.Handler.class, PacketOpenPreviewGui.class, 7, Side.CLIENT);
    }
}
