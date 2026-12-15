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

public class PacketPreviewChunk implements IMessage {

    private int revision;
    private int dimensionId;
    private int chunkIndex;
    private int totalChunks;
    private byte[] data = new byte[0];

    public PacketPreviewChunk() {}

    public PacketPreviewChunk(int revision, int dimensionId, int chunkIndex, int totalChunks, byte[] data) {
        this.revision = revision;
        this.dimensionId = dimensionId;
        this.chunkIndex = chunkIndex;
        this.totalChunks = totalChunks;
        this.data = data != null ? data : new byte[0];
    }

    public int getRevision() {
        return revision;
    }

    public int getDimensionId() {
        return dimensionId;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public int getTotalChunks() {
        return totalChunks;
    }

    public byte[] getData() {
        return data;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        revision = buf.readInt();
        dimensionId = buf.readInt();
        chunkIndex = buf.readInt();
        totalChunks = buf.readInt();
        int len = buf.readInt();
        if (len < 0 || len > 1024 * 1024) {
            data = new byte[0];
            return;
        }
        data = new byte[len];
        buf.readBytes(data);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(revision);
        buf.writeInt(dimensionId);
        buf.writeInt(chunkIndex);
        buf.writeInt(totalChunks);
        buf.writeInt(data.length);
        buf.writeBytes(data);
    }

    public static class Handler implements IMessageHandler<PacketPreviewChunk, IMessage> {

        @Override
        public IMessage onMessage(PacketPreviewChunk message, MessageContext ctx) {
            ForgeWorldEdit.proxy.onPreviewChunkPacket(message);
            return null;
        }
    }
}
