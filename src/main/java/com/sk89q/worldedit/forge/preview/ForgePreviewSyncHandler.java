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

package com.sk89q.worldedit.forge.preview;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalConfiguration;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.command.ClipboardCommands;
import com.sk89q.worldedit.command.PreviewCommands;
import com.sk89q.worldedit.command.SchematicCommands;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.forge.ForgeWorldEdit;
import com.sk89q.worldedit.forge.preview.net.PacketLoadSchematic;
import com.sk89q.worldedit.forge.preview.net.PacketOpenPreviewGui;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewAction;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewAnchor;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewChunk;
import com.sk89q.worldedit.forge.preview.net.PacketPreviewHello;
import com.sk89q.worldedit.forge.preview.net.PacketSchematicList;
import com.sk89q.worldedit.forge.preview.net.PreviewNetwork;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.PreviewSyncHandler;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.session.request.Request;
import com.sk89q.worldedit.util.operation.OperationScheduler;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Server-side coordinator for building compressed schematic preview snapshots off-thread, streaming chunks to
 * capable clients without flooding Netty, and handling GUI action packets on the server thread.
 *
 * <p>
 * Safe on dedicated servers (zero client or OpenGL imports).
 * </p>
 */
public class ForgePreviewSyncHandler implements PreviewSyncHandler {

    private static final int MAX_CHUNKS_PER_TICK = 32;
    private static final String PERM_LOAD = "worldedit.clipboard.load|worldedit.schematic.load";
    private static final String PERM_PREVIEW = "worldedit.clipboard.paste|worldedit.schematic.load|worldedit.clipboard.load";
    private static final String PERM_TRANSFORM = "worldedit.clipboard.paste|worldedit.schematic.load|worldedit.clipboard.load|worldedit.clipboard.rotate|worldedit.clipboard.flip";
    private static final Logger logger = Logger.getLogger(ForgePreviewSyncHandler.class.getCanonicalName());

    private static volatile ForgePreviewSyncHandler activeInstance;

    private final ForgeWorldEdit mod;
    private final Set<UUID> capablePlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PlayerPipeline> pipelines = new ConcurrentHashMap<UUID, PlayerPipeline>();
    private final Queue<Runnable> serverTasks = new ConcurrentLinkedQueue<Runnable>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(new ThreadFactory() {

        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r, "WorldEdit-Preview-Builder");
            thread.setDaemon(true);
            return thread;
        }
    });
    private boolean registered;

    public ForgePreviewSyncHandler(ForgeWorldEdit mod) {
        this.mod = mod;
    }

    public void register() {
        if (!registered) {
            FMLCommonHandler.instance()
                .bus()
                .register(this);
            registered = true;
            activeInstance = this;
        }
    }

    public void shutdown() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        if (registered) {
            FMLCommonHandler.instance()
                .bus()
                .unregister(this);
            registered = false;
        }
        executor.shutdownNow();
        serverTasks.clear();
        pipelines.clear();
        capablePlayers.clear();
    }

    // ------------------------------------------------------------------ PreviewSyncHandler

    @Override
    public void syncFullPreview(Player player, LocalSession session) {
        UUID uuid = player.getUniqueId();
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null) {
            return;
        }
        if (!capablePlayers.contains(uuid)) {
            return;
        }
        if (!session.hasActivePreview()) {
            clearClientPreview(player);
            return;
        }

        ClipboardHolder holder;
        try {
            holder = session.getClipboard();
        } catch (EmptyClipboardException e) {
            clearClientPreview(player);
            return;
        }

        SchematicPreviewState state = session.getPreviewState();
        final String name = state.getName();
        final Vector anchor = state.getAnchor();
        final int revision = state.getRevision();
        final int dimensionId = mp.dimension;
        LocalConfiguration config = WorldEdit.getInstance()
            .getConfiguration();
        final int maxBlocks = config != null ? config.maxPreviewBlocks : 33554432;

        // Snapshot immutable transform reference before handing off to background thread.
        final ClipboardHolder snapshotHolder = new ClipboardHolder(holder.getClipboard(), holder.getWorldData());
        snapshotHolder.setTransform(holder.getTransform());

        final PlayerPipeline pipeline = pipelineFor(uuid);
        final int generation = pipeline.generation.incrementAndGet();
        pipeline.outboundChunks.clear();

        if (executor.isShutdown()) {
            return;
        }

        executor.submit(() -> {
            if (pipeline.generation.get() != generation) {
                return;
            }
            try {
                long t0 = System.currentTimeMillis();
                PreviewSnapshot snapshot = PreviewSnapshot.fromClipboard(
                    snapshotHolder,
                    snapshotHolder.getWorldData(),
                    name,
                    anchor,
                    revision,
                    dimensionId,
                    maxBlocks,
                    () -> pipeline.generation.get() != generation);
                if (snapshot == null || pipeline.generation.get() != generation) {
                    return;
                }
                long tSnap = System.currentTimeMillis();
                byte[] encoded = PreviewSnapshotCodec.encode(snapshot);
                final byte[][] chunks = PreviewSnapshotCodec.splitIntoChunks(encoded);
                long tDone = System.currentTimeMillis();

                if (snapshot.getVolume() >= 100000L) {
                    logger.log(
                        Level.INFO,
                        "Built preview snapshot for {0}: {1}x{2}x{3} (nonAir={4}, blocks={5}) in {6}ms, encoded to {7} bytes ({8} chunks) in {9}ms",
                        new Object[] { player.getName(), snapshot.getSizeX(), snapshot.getSizeY(), snapshot.getSizeZ(),
                            snapshot.getNonAirBlockCount(), snapshot.isBlocksIncluded(), (tSnap - t0), encoded.length,
                            chunks.length, (tDone - tSnap) });
                }

                if (pipeline.generation.get() != generation) {
                    return;
                }

                final boolean wireframeFallback = !snapshot.isBlocksIncluded();
                final long volume = snapshot.getVolume();

                serverTasks.offer(() -> {
                    if (pipeline.generation.get() != generation) {
                        return;
                    }
                    EntityPlayerMP target = findPlayer(uuid);
                    if (target == null || target.playerNetServerHandler == null) {
                        return;
                    }
                    if (wireframeFallback) {
                        wrapPlayer(target).print(
                            "Preview volume (" + volume
                                + " blocks) exceeds maxPreviewBlocks ("
                                + maxBlocks
                                + "); showing wireframe only. Adjust preview.maxPreviewBlocks in worldedit.cfg.");
                    }
                    pipeline.outboundChunks.clear();
                    for (int i = 0; i < chunks.length; i++) {
                        pipeline.outboundChunks
                            .offer(new PacketPreviewChunk(revision, dimensionId, i, chunks.length, chunks[i]));
                    }
                });
            } catch (Throwable e) {
                logger.log(Level.WARNING, "Failed to build schematic preview snapshot for " + player.getName(), e);
                final String detail = e.getMessage() != null ? e.getMessage()
                    : e.getClass()
                        .getSimpleName();
                serverTasks.offer(() -> {
                    if (pipeline.generation.get() != generation) {
                        return;
                    }
                    EntityPlayerMP target = findPlayer(uuid);
                    if (target != null && target.playerNetServerHandler != null) {
                        Player p = wrapPlayer(target);
                        p.printError("Failed to build schematic preview: " + detail);
                        clearClientPreview(p);
                    }
                });
            }
        });
    }

    @Override
    public void syncPreviewAnchor(Player player, LocalSession session) {
        UUID uuid = player.getUniqueId();
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null || !capablePlayers.contains(uuid)) {
            return;
        }
        if (!session.hasActivePreview()) {
            clearClientPreview(player);
            return;
        }
        SchematicPreviewState state = session.getPreviewState();
        Vector anchor = state.getAnchor();
        PreviewNetwork.CHANNEL.sendTo(
            new PacketPreviewAnchor(
                state.getRevision(),
                mp.dimension,
                anchor.getBlockX(),
                anchor.getBlockY(),
                anchor.getBlockZ(),
                true),
            mp);
    }

    @Override
    public void clearClientPreview(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerPipeline pipeline = pipelines.get(uuid);
        if (pipeline != null) {
            pipeline.generation.incrementAndGet();
            pipeline.outboundChunks.clear();
        }
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null || !capablePlayers.contains(uuid)) {
            return;
        }
        PreviewNetwork.CHANNEL.sendTo(new PacketPreviewAnchor(0, mp.dimension, 0, 0, 0, false), mp);
    }

    @Override
    public void openPreviewGui(Player player, int guiMode) {
        UUID uuid = player.getUniqueId();
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null) {
            return;
        }
        if (!capablePlayers.contains(uuid)) {
            player.printError("The schematic viewer GUI requires WorldEdit installed on your client.");
            return;
        }
        PreviewNetwork.CHANNEL.sendTo(new PacketOpenPreviewGui((byte) guiMode), mp);
    }

    // ------------------------------------------------------------------ Forge Events

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }

        Runnable task;
        while ((task = serverTasks.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.log(Level.WARNING, "Preview server task failed", e);
            }
        }

        for (Map.Entry<UUID, PlayerPipeline> entry : pipelines.entrySet()) {
            PlayerPipeline pipeline = entry.getValue();
            if (pipeline.outboundChunks.isEmpty()) {
                continue;
            }
            EntityPlayerMP mp = findPlayer(entry.getKey());
            if (mp == null || mp.playerNetServerHandler == null) {
                pipeline.outboundChunks.clear();
                continue;
            }
            int sent = 0;
            while (sent < MAX_CHUNKS_PER_TICK) {
                PacketPreviewChunk pkt = pipeline.outboundChunks.poll();
                if (pkt == null) {
                    break;
                }
                PreviewNetwork.CHANNEL.sendTo(pkt, mp);
                sent++;
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player == null) {
            return;
        }
        UUID uuid = event.player.getUniqueID();
        capablePlayers.remove(uuid);
        PlayerPipeline pipeline = pipelines.remove(uuid);
        if (pipeline != null) {
            pipeline.generation.incrementAndGet();
            pipeline.outboundChunks.clear();
        }
    }

    // ------------------------------------------------------------------ C2S Packet Entry Points (Netty thread)

    public static void handleHello(EntityPlayerMP mp, PacketPreviewHello msg) {
        ForgePreviewSyncHandler handler = activeInstance;
        if (handler == null || msg.getProtocolVersion() != PreviewNetwork.PROTOCOL_VERSION) {
            return;
        }
        final UUID uuid = mp.getUniqueID();
        handler.capablePlayers.add(uuid);
        handler.serverTasks.offer(() -> {
            if (activeInstance != handler) {
                return;
            }
            EntityPlayerMP online = findPlayer(uuid);
            if (online == null) {
                return;
            }
            Player player = handler.wrapPlayer(online);
            LocalSession session = WorldEdit.getInstance()
                .getSessionManager()
                .get(player);
            if (session.hasActivePreview()) {
                handler.syncFullPreview(player, session);
            }
        });
    }

    public static void handleRequestSchematicList(EntityPlayerMP mp) {
        ForgePreviewSyncHandler handler = activeInstance;
        if (handler == null) {
            return;
        }
        final UUID uuid = mp.getUniqueID();
        handler.capablePlayers.add(uuid);
        handler.serverTasks.offer(() -> {
            if (activeInstance == handler) {
                handler.processSchematicListRequest(uuid);
            }
        });
    }

    public static void handleLoadSchematic(EntityPlayerMP mp, PacketLoadSchematic msg) {
        ForgePreviewSyncHandler handler = activeInstance;
        if (handler == null) {
            return;
        }
        final UUID uuid = mp.getUniqueID();
        handler.capablePlayers.add(uuid);
        final String filename = msg.getFilename();
        handler.serverTasks.offer(() -> {
            if (activeInstance == handler) {
                handler.processLoadSchematic(uuid, filename);
            }
        });
    }

    public static void handleAction(EntityPlayerMP mp, PacketPreviewAction msg) {
        ForgePreviewSyncHandler handler = activeInstance;
        if (handler == null) {
            return;
        }
        final UUID uuid = mp.getUniqueID();
        handler.capablePlayers.add(uuid);
        handler.serverTasks.offer(() -> {
            if (activeInstance == handler) {
                handler.processAction(uuid, msg);
            }
        });
    }

    // ------------------------------------------------------------------ Server Thread Processing

    private void processSchematicListRequest(UUID uuid) {
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null) {
            return;
        }

        WorldEdit we = WorldEdit.getInstance();
        Player player = wrapPlayer(mp);
        LocalSession session = we.getSessionManager()
            .get(player);

        boolean hasClipboard = false;
        String clipboardName = "";
        try {
            session.getClipboard();
            hasClipboard = true;
            clipboardName = session.getClipboardName() != null ? session.getClipboardName() : "Clipboard";
        } catch (EmptyClipboardException ignored) {}

        boolean hasSelection = false;
        if (hasAnyPermission(player, "worldedit.clipboard.copy")) {
            try {
                session.getSelection(player.getWorld());
                hasSelection = true;
            } catch (IncompleteRegionException ignored) {}
        }

        if (!hasAnyPermission(player, PERM_LOAD)) {
            PreviewNetwork.CHANNEL.sendTo(
                new PacketSchematicList(false, "", Collections.emptyList(), hasClipboard, clipboardName, hasSelection),
                mp);
            return;
        }

        LocalConfiguration config = we.getConfiguration();
        final String saveDirHint = config != null ? config.saveDir : "schematics";
        final File saveDir = we.getWorkingDirectoryFile(saveDirHint);
        final boolean finalHasClipboard = hasClipboard;
        final String finalClipboardName = clipboardName;
        final boolean finalHasSelection = hasSelection;

        if (executor.isShutdown()) {
            return;
        }

        executor.submit(() -> {
            final List<SchematicFileEntry> entries = SchematicFileEntry.scanSchematics(saveDir);
            serverTasks.offer(() -> {
                EntityPlayerMP currentMp = findPlayer(uuid);
                if (currentMp == null || currentMp.playerNetServerHandler == null) {
                    return;
                }
                PreviewNetwork.CHANNEL.sendTo(
                    new PacketSchematicList(
                        true,
                        saveDirHint,
                        entries,
                        finalHasClipboard,
                        finalClipboardName,
                        finalHasSelection),
                    currentMp);
            });
        });
    }

    private void processLoadSchematic(UUID uuid, String filename) {
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null) {
            return;
        }
        WorldEdit we = WorldEdit.getInstance();
        Player player = wrapPlayer(mp);
        LocalSession session = we.getSessionManager()
            .get(player);

        if (filename == null || filename.isEmpty()) {
            if (!hasAnyPermission(player, PERM_PREVIEW)) {
                player.printError("You are not permitted to preview schematics.");
                clearClientPreview(player);
                return;
            }
            try {
                PreviewCommands.turnOn(we, player, session);
            } catch (WorldEditException e) {
                player.printError(describeError(e));
                clearClientPreview(player);
            }
            return;
        }

        if (!hasAnyPermission(player, PERM_LOAD)) {
            player.printError("You are not permitted to load schematics.");
            clearClientPreview(player);
            return;
        }

        OperationScheduler scheduler = we.getOperationScheduler();
        if (scheduler.queuedJobs(player.getUniqueId()) >= OperationScheduler.MAX_QUEUED_JOBS) {
            player.printError(OperationScheduler.TOO_MANY_QUEUED);
            clearClientPreview(player);
            return;
        }

        Request.reset();
        EditSession editSession = session.createEditSession(player);
        editSession.enableQueue();
        try {
            SchematicCommands.load(we, player, session, editSession, "schematic", filename, true);
        } catch (WorldEditException e) {
            player.printError(describeError(e));
            clearClientPreview(player);
        } finally {
            scheduler.whenFinished(player, editSession, () -> {
                session.remember(editSession);
                we.flushBlockBag(player, editSession);
            });
        }
    }

    private void processAction(UUID uuid, PacketPreviewAction msg) {
        EntityPlayerMP mp = findPlayer(uuid);
        if (mp == null || mp.playerNetServerHandler == null) {
            return;
        }
        WorldEdit we = WorldEdit.getInstance();
        Player player = wrapPlayer(mp);
        LocalSession session = we.getSessionManager()
            .get(player);

        try {
            switch (msg.getAction()) {
                case PacketPreviewAction.ACTION_SET_ANCHOR:
                    if (!checkAnyPermission(player, PERM_PREVIEW)) return;
                    PreviewCommands.setPosition(we, player, session, msg.getX(), msg.getY(), msg.getZ(), false);
                    break;

                case PacketPreviewAction.ACTION_MOVE_DELTA:
                    if (!checkAnyPermission(player, PERM_PREVIEW)) return;
                    PreviewCommands.moveBy(we, player, session, msg.getX(), msg.getY(), msg.getZ(), false);
                    break;

                case PacketPreviewAction.ACTION_MOVE_HERE:
                    if (!checkAnyPermission(player, PERM_PREVIEW)) return;
                    PreviewCommands.moveHere(we, player, session, false);
                    break;

                case PacketPreviewAction.ACTION_ROTATE_Y:
                    if (!checkAnyPermission(player, PERM_TRANSFORM)) return;
                    PreviewCommands.rotateY(we, player, session, msg.getX(), false);
                    break;

                case PacketPreviewAction.ACTION_FLIP:
                    if (!checkAnyPermission(player, PERM_TRANSFORM)) return;
                    PreviewCommands.flipAxis(we, player, session, msg.getX(), false);
                    break;

                case PacketPreviewAction.ACTION_RESET_TRANSFORM:
                    if (!checkAnyPermission(player, PERM_TRANSFORM)) return;
                    PreviewCommands.resetTransform(we, player, session, false);
                    break;

                case PacketPreviewAction.ACTION_BUILD:
                    if (!checkAnyPermission(player, "worldedit.clipboard.paste")) return;
                    executeBuildAction(we, player, session, msg.getFlags());
                    break;

                case PacketPreviewAction.ACTION_CLEAR:
                    if (!checkAnyPermission(player, PERM_PREVIEW)) return;
                    PreviewCommands.clearPreview(we, player, session, false);
                    break;

                case PacketPreviewAction.ACTION_ACTIVATE_CLIPBOARD:
                    if (!checkAnyPermission(player, PERM_PREVIEW)) return;
                    PreviewCommands.turnOn(we, player, session);
                    break;

                case PacketPreviewAction.ACTION_SMART_OPEN:
                    handleSmartOpenAction(we, player, session);
                    break;

                case PacketPreviewAction.ACTION_COPY_SELECTION:
                    if (!checkAnyPermission(player, "worldedit.clipboard.copy")) {
                        clearClientPreview(player);
                        return;
                    }
                    executeCopySelectionAction(we, player, session);
                    break;

                default:
                    break;
            }
        } catch (WorldEditException e) {
            player.printError(describeError(e));
        }
    }

    private void handleSmartOpenAction(WorldEdit we, Player player, LocalSession session) {
        if (session.hasActivePreview() || session.isCopyingClipboard() || session.isLoadingClipboard()) {
            openPreviewGui(player, PreviewSyncHandler.GUI_CONTROL);
            return;
        }
        if (!session.isPreviewDismissed() && hasAnyPermission(player, PERM_PREVIEW)) {
            try {
                session.getClipboard();
                PreviewCommands.activateAtDefaultAnchor(we, player, session, null, true);
                openPreviewGui(player, PreviewSyncHandler.GUI_CONTROL);
                return;
            } catch (EmptyClipboardException ignored) {}
        }
        openPreviewGui(player, PreviewSyncHandler.GUI_BROWSER);
    }

    private void executeCopySelectionAction(WorldEdit we, Player player, LocalSession session)
        throws WorldEditException {
        OperationScheduler scheduler = we.getOperationScheduler();
        if (scheduler.queuedJobs(player.getUniqueId()) >= OperationScheduler.MAX_QUEUED_JOBS) {
            player.printError(OperationScheduler.TOO_MANY_QUEUED);
            clearClientPreview(player);
            return;
        }
        Region selection;
        try {
            selection = session.getSelection(player.getWorld());
        } catch (IncompleteRegionException e) {
            player.printError("Make a wand selection first (left-click pos1, right-click pos2).");
            clearClientPreview(player);
            return;
        }

        Request.reset();
        EditSession editSession = session.createEditSession(player);
        editSession.enableQueue();
        try {
            ClipboardCommands.copy(we, player, session, editSession, selection, false, null, true, true);
        } finally {
            scheduler.whenFinished(player, editSession, () -> {
                session.remember(editSession);
                we.flushBlockBag(player, editSession);
            });
        }
    }

    private void executeBuildAction(WorldEdit we, Player player, LocalSession session, byte flags)
        throws WorldEditException {
        OperationScheduler scheduler = we.getOperationScheduler();
        if (scheduler.queuedJobs(player.getUniqueId()) >= OperationScheduler.MAX_QUEUED_JOBS) {
            player.printError(OperationScheduler.TOO_MANY_QUEUED);
            return;
        }
        if (session.isHistoryHeld()) {
            player.printError(OperationScheduler.HISTORY_HELD);
            return;
        }

        Request.reset();
        EditSession editSession = session.createEditSession(player);
        editSession.enableQueue();
        try {
            boolean ignoreAir = (flags & PacketPreviewAction.BUILD_FLAG_IGNORE_AIR) != 0;
            boolean selectPasted = (flags & PacketPreviewAction.BUILD_FLAG_SELECT_PASTED) != 0;
            PreviewCommands.build(we, player, session, editSession, ignoreAir, selectPasted);
        } finally {
            scheduler.whenFinished(player, editSession, () -> {
                session.remember(editSession);
                we.flushBlockBag(player, editSession);
            });
        }
    }

    // ------------------------------------------------------------------ Helpers

    private Player wrapPlayer(EntityPlayerMP mp) {
        Player raw = mod.wrap(mp);
        Actor actor = WorldEdit.getInstance()
            .getPlatformManager()
            .createProxyActor(raw);
        return actor instanceof Player ? (Player) actor : raw;
    }

    private PlayerPipeline pipelineFor(UUID uuid) {
        return pipelines.computeIfAbsent(uuid, k -> new PlayerPipeline());
    }

    private static boolean checkAnyPermission(Player player, String permissions) {
        if (hasAnyPermission(player, permissions)) {
            return true;
        }
        player.printError("You are not permitted to do that. Are you in the right mode?");
        return false;
    }

    private static boolean hasAnyPermission(Player player, String permissions) {
        for (String perm : permissions.split("\\|")) {
            if (player.hasPermission(perm)) {
                return true;
            }
        }
        return false;
    }

    private static String describeError(WorldEditException e) {
        if (e instanceof EmptyClipboardException) {
            return "Your clipboard is empty. Use //copy or //schem load first.";
        }
        return e.getMessage() != null ? e.getMessage()
            : e.getClass()
                .getSimpleName();
    }

    @Nullable
    private static EntityPlayerMP findPlayer(UUID uuid) {
        MinecraftServer server = FMLCommonHandler.instance()
            .getMinecraftServerInstance();
        if (server == null || server.getConfigurationManager() == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        for (EntityPlayerMP mp : players) {
            if (mp != null && uuid.equals(mp.getUniqueID())) {
                return mp;
            }
        }
        return null;
    }

    private static final class PlayerPipeline {

        private final AtomicInteger generation = new AtomicInteger();
        private final Queue<PacketPreviewChunk> outboundChunks = new ArrayDeque<PacketPreviewChunk>();
    }
}
