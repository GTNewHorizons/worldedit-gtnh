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

import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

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

    private static final long AWAITING_TIMEOUT_MS = 120000L;
    private static final long STALLED_CHUNK_MS = 15000L;
    private static final Logger logger = Logger.getLogger(ClientPreviewManager.class.getCanonicalName());
    private static final ClientPreviewManager INSTANCE = new ClientPreviewManager();

    private final Queue<Runnable> clientTasks = new ConcurrentLinkedQueue<Runnable>();
    private final AtomicInteger decodeGeneration = new AtomicInteger();
    private final ExecutorService decoderExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {

        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r, "WorldEdit-Preview-Decoder");
            thread.setDaemon(true);
            return thread;
        }
    });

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

    // Chunk reassembly & loading status state
    private int incomingRevision = -1;
    private int incomingDimension = 0;
    private byte[][] incomingChunks;
    private int incomingReceived = 0;
    private int incomingTotal = 0;
    private long incomingLastChunkMs = 0L;
    private int pendingAnchorRevision = -1;
    private int pendingAnchorX = 0;
    private int pendingAnchorY = 0;
    private int pendingAnchorZ = 0;
    private int pendingAnchorDimension = 0;
    private volatile boolean decodingInProgress = false;
    private boolean awaitingServerResponse = false;
    private long awaitingSinceMs = 0L;
    private String pendingStatusLabel = "Loading preview...";

    // Schematic browser cache
    private boolean schematicListLoaded = false;
    private boolean schematicsPermitted = true;
    private String saveDirHint = "schematics";
    private List<SchematicFileEntry> schematics = Collections.emptyList();
    private boolean hasClipboard = false;
    private String currentClipboardName = "";
    private boolean hasSelection = false;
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

    private void markAwaiting(String label) {
        awaitingServerResponse = true;
        awaitingSinceMs = System.currentTimeMillis();
        pendingStatusLabel = label != null ? label : "Loading preview...";
    }

    private void clearLoadingState() {
        decodeGeneration.incrementAndGet();
        decodingInProgress = false;
        awaitingServerResponse = false;
        incomingRevision = -1;
        incomingChunks = null;
        incomingReceived = 0;
        incomingTotal = 0;
        incomingLastChunkMs = 0L;
        pendingAnchorRevision = -1;
    }

    private static void notifyChatError(String message) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("\u00a7c[WE Preview] " + message));
        }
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

        if (awaitingServerResponse && !isTransferring()
            && !decodingInProgress
            && (System.currentTimeMillis() - awaitingSinceMs) > AWAITING_TIMEOUT_MS) {
            awaitingServerResponse = false;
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
        clearLoadingState();
        schematicListLoaded = false;
        schematics = Collections.emptyList();
        hasClipboard = false;
        currentClipboardName = "";
        hasSelection = false;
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
            hasSelection = packet.hasSelection();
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
                clearLoadingState();
                renderGeneration++;
                return;
            }
            pendingAnchorRevision = packet.getRevision();
            pendingAnchorX = packet.getAnchorX();
            pendingAnchorY = packet.getAnchorY();
            pendingAnchorZ = packet.getAnchorZ();
            pendingAnchorDimension = packet.getDimensionId();
            if (activeSnapshot != null && (packet.getRevision() == activeSnapshot.getRevision() || !isLoading())) {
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
            decodeGeneration.incrementAndGet();
            decodingInProgress = false;
            incomingRevision = packet.getRevision();
            incomingDimension = packet.getDimensionId();
            incomingChunks = new byte[total][];
            incomingReceived = 0;
            incomingTotal = total;
            awaitingServerResponse = true;
            awaitingSinceMs = System.currentTimeMillis();
        }

        incomingLastChunkMs = System.currentTimeMillis();
        if (incomingChunks[idx] == null) {
            incomingReceived++;
        }
        incomingChunks[idx] = packet.getData();

        if (incomingReceived == total) {
            final byte[][] chunksCopy = incomingChunks;
            final int expectedGen = decodeGeneration.incrementAndGet();
            incomingChunks = null;
            incomingReceived = 0;
            incomingTotal = 0;
            incomingLastChunkMs = 0L;
            decodingInProgress = true;
            awaitingSinceMs = System.currentTimeMillis();

            decoderExecutor.submit(() -> {
                try {
                    byte[] full = PreviewSnapshotCodec.reassembleChunks(chunksCopy);
                    final PreviewSnapshot decoded = PreviewSnapshotCodec.decode(full);
                    clientTasks.offer(() -> {
                        if (decodeGeneration.get() != expectedGen) {
                            return;
                        }
                        decodingInProgress = false;
                        awaitingServerResponse = false;
                        PreviewSnapshot finalSnap = decoded;
                        if (pendingAnchorRevision == decoded.getRevision()) {
                            finalSnap = decoded
                                .withAnchor(pendingAnchorX, pendingAnchorY, pendingAnchorZ, pendingAnchorDimension);
                            pendingAnchorRevision = -1;
                        }
                        String previousName = activeSnapshot != null ? activeSnapshot.getName() : null;
                        activeSnapshot = finalSnap;
                        visible = true;
                        if (previousName == null || !previousName.equals(finalSnap.getName())) {
                            layerY = Math.max(0, finalSnap.getSizeY() - 1);
                        } else {
                            layerY = Math.max(0, Math.min(layerY, finalSnap.getSizeY() - 1));
                        }
                        renderGeneration++;
                    });
                } catch (Throwable e) {
                    logger.log(Level.WARNING, "Failed to decode incoming schematic preview", e);
                    final String detail = e.getMessage() != null ? e.getMessage()
                        : e.getClass()
                            .getSimpleName();
                    clientTasks.offer(() -> {
                        if (decodeGeneration.get() != expectedGen) {
                            return;
                        }
                        decodingInProgress = false;
                        awaitingServerResponse = false;
                        notifyChatError("Failed to decode schematic preview: " + detail);
                    });
                }
            });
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

    public boolean hasSelection() {
        return hasSelection;
    }

    public boolean isTransferring() {
        return incomingChunks != null && incomingTotal > 0;
    }

    public boolean isLoading() {
        return awaitingServerResponse || decodingInProgress || isTransferring();
    }

    public String getLoadingStatusText() {
        if (decodingInProgress) {
            return "Decoding preview...";
        }
        if (isTransferring()) {
            int pct = (incomingReceived * 100) / Math.max(1, incomingTotal);
            boolean stalled = incomingLastChunkMs > 0L
                && (System.currentTimeMillis() - incomingLastChunkMs) > STALLED_CHUNK_MS;
            if (stalled) {
                return "Stalled " + pct + "% (" + incomingReceived + "/" + incomingTotal + ")...";
            }
            return "Downloading " + pct + "% (" + incomingReceived + "/" + incomingTotal + ")...";
        }
        return pendingStatusLabel;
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
            guiId = (hasActivePreview() || isLoading()) ? GuiHandler.SCHEMATIC_CONTROL_ID
                : GuiHandler.SCHEMATIC_BROWSER_ID;
        }
        mc.thePlayer.openGui(ForgeWorldEdit.inst, guiId, mc.theWorld, 0, 0, 0);
    }

    public void handleSmartKey() {
        if (hasActivePreview() || isLoading()) {
            openGui(PreviewSyncHandler.GUI_CONTROL);
            return;
        }
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_SMART_OPEN, 0, 0, 0, (byte) 0));
    }

    public void requestSchematicList() {
        PreviewNetwork.CHANNEL.sendToServer(new PacketRequestSchematicList());
    }

    public void loadSchematic(String filename) {
        markAwaiting("Loading preview...");
        PreviewNetwork.CHANNEL.sendToServer(new PacketLoadSchematic(filename));
    }

    public void previewCurrentClipboard() {
        markAwaiting("Loading preview...");
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_ACTIVATE_CLIPBOARD, 0, 0, 0, (byte) 0));
    }

    public void copySelectionAndPreview() {
        markAwaiting("Copying selection...");
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_COPY_SELECTION, 0, 0, 0, (byte) 0));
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
            activeSnapshot = activeSnapshot.withAnchor(
                x - activeSnapshot.getMinRelX(),
                y - activeSnapshot.getMinRelY(),
                z - activeSnapshot.getMinRelZ(),
                activeSnapshot.getDimensionId());
        }
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_SET_ANCHOR, x, y, z, (byte) 0));
    }

    public void moveHere() {
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_MOVE_HERE, 0, 0, 0, (byte) 0));
    }

    public void rotateY(int degrees) {
        markAwaiting("Updating preview...");
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_ROTATE_Y, degrees, 0, 0, (byte) 0));
    }

    public void flip(int axis) {
        markAwaiting("Updating preview...");
        PreviewNetwork.CHANNEL
            .sendToServer(new PacketPreviewAction(PacketPreviewAction.ACTION_FLIP, axis, 0, 0, (byte) 0));
    }

    public void resetTransform() {
        markAwaiting("Updating preview...");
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
        clearLoadingState();
        renderGeneration++;
    }
}
