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

import net.minecraft.entity.player.EntityPlayerMP;

import com.sk89q.worldedit.forge.preview.ForgePreviewSyncHandler;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public class PacketPreviewAction implements IMessage {

    public static final byte ACTION_SET_ANCHOR = 0;
    public static final byte ACTION_MOVE_DELTA = 1;
    public static final byte ACTION_MOVE_HERE = 2;
    public static final byte ACTION_ROTATE_Y = 3;
    public static final byte ACTION_FLIP = 4;
    public static final byte ACTION_RESET_TRANSFORM = 5;
    public static final byte ACTION_BUILD = 6;
    public static final byte ACTION_CLEAR = 7;
    public static final byte ACTION_ACTIVATE_CLIPBOARD = 8;
    public static final byte ACTION_SMART_OPEN = 9;
    public static final byte ACTION_COPY_SELECTION = 10;

    public static final byte BUILD_FLAG_IGNORE_AIR = 1;
    public static final byte BUILD_FLAG_SELECT_PASTED = 2;

    private byte action;
    private int x;
    private int y;
    private int z;
    private byte flags;

    public PacketPreviewAction() {}

    public PacketPreviewAction(byte action, int x, int y, int z, byte flags) {
        this.action = action;
        this.x = x;
        this.y = y;
        this.z = z;
        this.flags = flags;
    }

    public byte getAction() {
        return action;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getZ() {
        return z;
    }

    public byte getFlags() {
        return flags;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        action = buf.readByte();
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        flags = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(action);
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(flags);
    }

    public static class Handler implements IMessageHandler<PacketPreviewAction, IMessage> {

        @Override
        public IMessage onMessage(PacketPreviewAction message, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player != null) {
                ForgePreviewSyncHandler.handleAction(player, message);
            }
            return null;
        }
    }
}
