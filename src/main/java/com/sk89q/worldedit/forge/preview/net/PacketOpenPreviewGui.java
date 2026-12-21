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

import com.sk89q.worldedit.forge.ForgeWorldEdit;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public class PacketOpenPreviewGui implements IMessage {

    private byte guiMode;

    public PacketOpenPreviewGui() {}

    public PacketOpenPreviewGui(byte guiMode) {
        this.guiMode = guiMode;
    }

    public byte getGuiMode() {
        return guiMode;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        guiMode = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(guiMode);
    }

    public static class Handler implements IMessageHandler<PacketOpenPreviewGui, IMessage> {

        @Override
        public IMessage onMessage(PacketOpenPreviewGui message, MessageContext ctx) {
            ForgeWorldEdit.proxy.onOpenPreviewGuiPacket(message);
            return null;
        }
    }
}
