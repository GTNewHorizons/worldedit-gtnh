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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.sk89q.worldedit.forge.ForgeWorldEdit;
import com.sk89q.worldedit.forge.preview.SchematicFileEntry;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public class PacketSchematicList implements IMessage {

    private static final int MAX_WIRE_BYTES = 28 * 1024;

    private boolean permitted;
    private String saveDirHint = "";
    private List<SchematicFileEntry> entries = Collections.emptyList();
    private boolean hasClipboard;
    private String currentClipboardName = "";
    private boolean hasSelection;

    public PacketSchematicList() {}

    public PacketSchematicList(boolean permitted, String saveDirHint, List<SchematicFileEntry> entries,
        boolean hasClipboard, String currentClipboardName, boolean hasSelection) {
        this.permitted = permitted;
        this.saveDirHint = saveDirHint != null ? saveDirHint : "";
        this.entries = entries != null ? entries : Collections.emptyList();
        this.hasClipboard = hasClipboard;
        this.currentClipboardName = currentClipboardName != null ? currentClipboardName : "";
        this.hasSelection = hasSelection;
    }

    public boolean isPermitted() {
        return permitted;
    }

    public String getSaveDirHint() {
        return saveDirHint;
    }

    public List<SchematicFileEntry> getEntries() {
        return entries;
    }

    public boolean hasClipboard() {
        return hasClipboard;
    }

    public String getCurrentClipboardName() {
        return currentClipboardName;
    }

    public boolean hasSelection() {
        return hasSelection;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        permitted = buf.readBoolean();
        saveDirHint = ByteBufUtils.readUTF8String(buf);
        hasClipboard = buf.readBoolean();
        currentClipboardName = ByteBufUtils.readUTF8String(buf);
        hasSelection = buf.readBoolean();
        int count = buf.readInt();
        if (count <= 0) {
            entries = Collections.emptyList();
            return;
        }
        List<SchematicFileEntry> list = new ArrayList<SchematicFileEntry>(Math.min(count, 512));
        for (int i = 0; i < count; i++) {
            String name = ByteBufUtils.readUTF8String(buf);
            long size = buf.readLong();
            long mod = buf.readLong();
            list.add(new SchematicFileEntry(name, size, mod));
        }
        entries = list;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(permitted);
        ByteBufUtils.writeUTF8String(buf, saveDirHint);
        buf.writeBoolean(hasClipboard);
        ByteBufUtils.writeUTF8String(buf, currentClipboardName);
        buf.writeBoolean(hasSelection);

        int approxBytes = 64 + saveDirHint.length() + currentClipboardName.length();
        List<SchematicFileEntry> bounded = new ArrayList<SchematicFileEntry>(entries.size());
        for (SchematicFileEntry entry : entries) {
            int entryBytes = 20 + entry.getRelativeName()
                .getBytes(StandardCharsets.UTF_8).length;
            if (approxBytes + entryBytes > MAX_WIRE_BYTES) {
                break;
            }
            approxBytes += entryBytes;
            bounded.add(entry);
        }

        buf.writeInt(bounded.size());
        for (SchematicFileEntry entry : bounded) {
            ByteBufUtils.writeUTF8String(buf, entry.getRelativeName());
            buf.writeLong(entry.getSizeBytes());
            buf.writeLong(entry.getLastModified());
        }
    }

    public static class Handler implements IMessageHandler<PacketSchematicList, IMessage> {

        @Override
        public IMessage onMessage(PacketSchematicList message, MessageContext ctx) {
            ForgeWorldEdit.proxy.onSchematicListPacket(message);
            return null;
        }
    }
}
