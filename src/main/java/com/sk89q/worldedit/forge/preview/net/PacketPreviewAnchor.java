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

public class PacketPreviewAnchor implements IMessage {

    private int revision;
    private int dimensionId;
    private int anchorX;
    private int anchorY;
    private int anchorZ;
    private boolean active;

    public PacketPreviewAnchor() {}

    public PacketPreviewAnchor(int revision, int dimensionId, int anchorX, int anchorY, int anchorZ, boolean active) {
        this.revision = revision;
        this.dimensionId = dimensionId;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
        this.active = active;
    }

    public int getRevision() {
        return revision;
    }

    public int getDimensionId() {
        return dimensionId;
    }

    public int getAnchorX() {
        return anchorX;
    }

    public int getAnchorY() {
        return anchorY;
    }

    public int getAnchorZ() {
        return anchorZ;
    }

    public boolean isActive() {
        return active;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        revision = buf.readInt();
        dimensionId = buf.readInt();
        anchorX = buf.readInt();
        anchorY = buf.readInt();
        anchorZ = buf.readInt();
        active = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(revision);
        buf.writeInt(dimensionId);
        buf.writeInt(anchorX);
        buf.writeInt(anchorY);
        buf.writeInt(anchorZ);
        buf.writeBoolean(active);
    }

    public static class Handler implements IMessageHandler<PacketPreviewAnchor, IMessage> {

        @Override
        public IMessage onMessage(PacketPreviewAnchor message, MessageContext ctx) {
            ForgeWorldEdit.proxy.onPreviewAnchorPacket(message);
            return null;
        }
    }
}
