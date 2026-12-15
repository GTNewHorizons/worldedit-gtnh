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

package com.sk89q.worldedit.forge.preview.client;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;

import com.sk89q.worldedit.forge.ForgeWorldEdit;
import com.sk89q.worldedit.forge.WorldEditConfig;
import com.sk89q.worldedit.forge.gui.GuiHandler;
import com.sk89q.worldedit.forge.preview.PreviewSnapshot;
import com.sk89q.worldedit.forge.preview.PreviewSnapshotCodec;
import com.sk89q.worldedit.forge.preview.SchematicFileEntry;
import com.sk89q.worldedit.forge.preview.net.PacketLoadSchematic;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewAction;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewAnchor;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewChunk;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewHello;
import com.sk89q.worldedit.forge.preview.net.PacketRequestSchematicList;
import com.sk89q.worldedit.forge.preview.net.PacketSchematicList;
import com.sk89q.worldedit.forge.preview.net.PreviewNetwork;
import com.sk89q.worldedit.session.PreviewSyncHandler;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;

/**
 * Client-side state manager for the schematic viewer, chunk reassembly, GUI actions, and server handshake.
 */
public class ClientPreviewManager {

    public enum RenderMode {
        BLOCKS,
        WIREFRAME
    }

    public enum LayerMode {
        ALL,
        SINGLE,
        BELOW_AND_CURRENT
    }

    private static final Logger logger = Logger.getLogger(ClientPreviewManager.class.getCanonicalName());
    private static final ClientPreviewManager INSTANCE = new ClientPreviewManager();

    private final Queue<Runnable> clientTasks = new ConcurrentLinkedQueue<Runnable>();

    private boolean helloSent;
    private PreviewSnapshot activeSnapshot;
    private boolean visible = true;
    private RenderMode renderMode = RenderMode.BLOCKS;
    private LayerMode layerMode = LayerMode.ALL;
    private int layerY = 0;
    private float opacity = clampOpacity(WorldEditConfig.Preview.defaultOpacity / 100.0F);
    private boolean ignoreAir = false;
    private boolean selectPasted = false;
    private int renderGeneration = 0;

    // Chunk reassembly state
    private int incomingRevision = -1;
    private int incomingDimension = 0;
    private byte[][] incomingChunks;
    private int incomingReceived = 0;

    // Schematic browser cache
    private boolean schematicListLoaded = false;
    private boolean schematicsPermitted = true;
    private String saveDirHint = "schematics";
    private List<SchematicFileEntry> schematics = Collections.emptyList();
    private boolean hasClipboard = false;
    private String currentClipboardName = "";
    private int schematicListVersion = 0;

    private ClientPreviewManager() {}

    public static ClientPreviewManager getInstance() {
        return INSTANCE;
    }

    private static float clampOpacity(float raw) {
        if (raw <= 0.0F || Float.isNaN(raw)) {
            return 0.70F;
        }
        return Math.max(0.20F, Math.min(1.00F, raw));
    }

    // ------------------------------------------------------------------ Forge Events

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null && mc.theWorld != null && !helloSent) {
            helloSent = true;
            opacity = clampOpacity(WorldEditConfig.Preview.defaultOpacity / 100.0F);
            PreviewNetwork.CHANNEL.sendToServer(new PacketPreviewHello(PreviewNetwork.PROTOCOL_VERSION));
        }

        Runnable task;
        while ((task = clientTasks.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "Client preview task failed", e);
            }
        }
    }

    @SubscribeEvent
    public void onClientDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        helloSent = false;
        clientTasks.clear();
        activeSnapshot = null;
        incomingRevision = -1;
        incomingChunks = null;
        incomingReceived = 0;
        schematicListLoaded = false;
        schematics = Collections.emptyList();
        hasClipboard = false;
        currentClipboardName = "";
        renderGeneration++;
    }

    // ------------------------------------------------------------------ S2C Packet Handlers (Netty thread)

    public void handleSchematicList(final PacketSchematicList packet) {
        clientTasks.offer(() -> {
            schematicListLoaded = true;
            schematicsPermitted = packet.isPermitted();
            saveDirHint = packet.getSaveDirHint();
            schematics = packet.getEntries();
            hasClipboard = packet.hasClipboard();
            currentClipboardName = packet.getCurrentClipboardName();
            schematicListVersion++;
        });
    }

    public void handlePreviewChunk(final PacketPreviewChunk packet) {
        clientTasks.offer(() -> acceptChunk(packet));
    }

    public void handlePreviewAnchor(final PacketPreviewAnchor packet) {
        clientTasks.offer(() -> {
            if (!packet.isActive()) {
                activeSnapshot = null;
                incomingRevision = -1;
                incomingChunks = null;
                incomingReceived = 0;
                renderGeneration++;
                return;
            }
            if (activeSnapshot != null) {
                activeSnapshot = activeSnapshot
                    .withAnchor(packet.getAnchorX(), packet.getAnchorY(), packet.getAnchorZ(), packet.getDimensionId());
            }
        });
    }

    public void handleOpenGui(final int guiMode) {
        clientTasks.offer(() -> openGui(guiMode));
    }

    private void acceptChunk(PacketPreviewChunk packet) {
        int total = packet.getTotalChunks();
        int idx = packet.getChunkIndex();
        if (total <= 0 || idx < 0 || idx >= total) {
            return;
        }

        if (packet.getRevision() != incomingRevision || packet.getDimensionId() != incomingDimension
            || incomingChunks == null
            || incomingChunks.length != total) {
            incomingRevision = packet.getRevision();
            incomingDimension = packet.getDimensionId();
            incomingChunks = new byte[total][];
            incomingReceived = 0;
        }

        if (incomingChunks[idx] == null) {
            incomingReceived++;
        }
        incomingChunks[idx] = packet.getData();

        if (incomingReceived == total) {
            try {
                byte[] full = PreviewSnapshotCodec.reassembleChunks(incomingChunks);
                PreviewSnapshot decoded = PreviewSnapshotCodec.decode(full);
                incomingChunks = null;
                incomingReceived = 0;

                String previousName = activeSnapshot != null ? activeSnapshot.getName() : null;
                activeSnapshot = decoded;
                visible = true;
                if (previousName == null || !previousName.equals(decoded.getName())) {
                    layerY = Math.max(0, decoded.getSizeY() - 1);
                } else {
                    layerY = Math.max(0, Math.min(layerY, decoded.getSizeY() - 1));
                }
                renderGeneration++;
            } catch (IOException e) {
                logger.log(Level.WARNING, "Failed to decode incoming schematic preview", e);
                incomingChunks = null;
                incomingReceived = 0;
            }
        }
    }

    // ------------------------------------------------------------------ Getters & View Options

    public boolean hasActivePreview() {
        return activeSnapshot != null;
    }

    @Nullable
    public PreviewSnapshot getActiveSnapshot() {
        return activeSnapshot;
    }

    public int getRenderGeneration() {
        return renderGeneration;
    }

    public boolean isVisible() {
        return visible;
    }

    public void toggleVisibility() {
        visible = !visible;
    }

    public RenderMode getRenderMode() {
        return renderMode;
    }

    public void toggleRenderMode() {
        renderMode = renderMode == RenderMode.BLOCKS ? RenderMode.WIREFRAME : RenderMode.BLOCKS;
    }

    public LayerMode getLayerMode() {
        return layerMode;
    }

    public void cycleLayerMode() {
        if (layerMode == LayerMode.ALL) {
            layerMode = LayerMode.SINGLE;
        } else if (layerMode == LayerMode.SINGLE) {
            layerMode = LayerMode.BELOW_AND_CURRENT;
        } else {
            layerMode = LayerMode.ALL;
        }
        if (activeSnapshot != null) {
            layerY = Math.max(0, Math.min(layerY, activeSnapshot.getSizeY() - 1));
        }
    }

    public int getLayerY() {
        return layerY;
    }

    public void stepLayerY(int delta) {
        if (activeSnapshot == null) {
            return;
        }
        int maxY = Math.max(0, activeSnapshot.getSizeY() - 1);
        layerY = Math.max(0, Math.min(maxY, layerY + delta));
    }

    public float getOpacity() {
        return opacity;
    }

    public int getOpacityPercent() {
        return Math.round(opacity * 100.0F);
    }

    public void cycleOpacity() {
        int pct = getOpacityPercent();
        if (pct < 35) {
            opacity = 0.50F;
        } else if (pct < 60) {
            opacity = 0.70F;
        } else if (pct < 78) {
            opacity = 0.85F;
        } else if (pct < 95) {
            opacity = 1.00F;
        } else {
            opacity = 0.25F;
        }
    }

    public boolean isIgnoreAir() {
        return ignoreAir;
    }

    public void toggleIgnoreAir() {
        ignoreAir = !ignoreAir;
    }

    public boolean isSelectPasted() {
        return selectPasted;
    }

    public void toggleSelectPasted() {
        selectPasted = !selectPasted;
    }

    public boolean isSchematicListLoaded() {
        return schematicListLoaded;
    }

    public boolean isSchematicsPermitted() {
        return schematicsPermitted;
    }

    public String getSaveDirHint() {
        return saveDirHint;
    }

    public List<SchematicFileEntry> getSchematics() {
        return schematics;
    }

    public boolean hasClipboard() {
        return hasClipboard;
    }

    public String getCurrentClipboardName() {
        return currentClipboardName;
    }

    public int getSchematicListVersion() {
        return schematicListVersion;
    }

    // ------------------------------------------------------------------ Actions (C2S)

    public void openGui(int guiMode) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        int guiId;
        if (guiMode == PreviewSyncHandler.GUI_BROWSER) {
            guiId = GuiHandler.SCHEMATIC_BROWSER_ID;
        } else if (guiMode == PreviewSyncHandler.GUI_CONTROL) {
            guiId = GuiHandler.SCHEMATIC_CONTROL_ID;
        } else {
            guiId = hasActivePreview() ? GuiHandler.SCHEMATIC_CONTROL_ID : GuiHandler.SCHEMATIC_BROWSER_ID;
        }
        mc.thePlayer.openGui(ForgeWorldEdit.inst, guiId, mc.theWorld, 0, 0, 0);
    }

    public void requestSchematicList() {
        PreviewNetwork.CHANNEL.sendToServer(new PacketRequestSchematicList());
    }

    public void loadSchematic(String filename) {
        PreviewNetwork.CHANNEL.sendToServer(new PacketLoadSchematic(filename));
    }

    public void previewCurrentClipboard() {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_ACTIVATE_CLIPBOARD, 0, 0, 0, (byte) 0));
    }

    public void moveDelta(int dx, int dy, int dz) {
        if (activeSnapshot != null) {
            activeSnapshot = activeSnapshot.withAnchor(
                activeSnapshot.getAnchorX() + dx,
                activeSnapshot.getAnchorY() + dy,
                activeSnapshot.getAnchorZ() + dz,
                activeSnapshot.getDimensionId());
        }
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_MOVE_DELTA, dx, dy, dz, (byte) 0));
    }

    public void setAnchor(int x, int y, int z) {
        if (activeSnapshot != null) {
            activeSnapshot = activeSnapshot.withAnchor(x, y, z, activeSnapshot.getDimensionId());
        }
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_SET_ANCHOR, x, y, z, (byte) 0));
    }

    public void moveHere() {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_MOVE_HERE, 0, 0, 0, (byte) 0));
    }

    public void rotateY(int degrees) {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_ROTATE_Y, degrees, 0, 0, (byte) 0));
    }

    public void flip(int axis) {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_FLIP, axis, 0, 0, (byte) 0));
    }

    public void resetTransform() {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_RESET_TRANSFORM, 0, 0, 0, (byte) 0));
    }

    public void build() {
        byte flags = 0;
        if (ignoreAir) {
            flags |= PacketPreviewAction.BUILD_FLAG_IGNORE_AIR;
        }
        if (selectPasted) {
            flags |= PacketPreviewAction.BUILD_FLAG_SELECT_PASTED;
        }
        PreviewNetwork.CHANNEL.sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_BUILD, 0, 0, 0, flags));
    }

    public void clearPreview() {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_CLEAR, 0, 0, 0, (byte) 0));
        activeSnapshot = null;
        renderGeneration++;
    }
}
