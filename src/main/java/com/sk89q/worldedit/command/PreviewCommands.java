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

package com.sk89q.worldedit.command;

import static com.sk89q.worldedit.command.brigadier.CommandRunner.run;
import static com.sk89q.worldedit.command.brigadier.Nodes.integer;
import static com.sk89q.worldedit.command.brigadier.Nodes.literal;

import javax.annotation.Nullable;

import net.minecraft.command.ICommandSender;

import com.mojang.brigadier.CommandDispatcher;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.command.brigadier.LogMode;
import com.sk89q.worldedit.command.brigadier.Nodes;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.math.transform.Identity;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.PreviewSyncHandler;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.world.World;

/**
 * Commands for controlling the in-world schematic preview and building at the preview anchor.
 */
public final class PreviewCommands {

    private static final String PREVIEW_PERM = "worldedit.clipboard.paste|worldedit.schematic.load|worldedit.clipboard.load";

    private PreviewCommands() {}

    // spotless:off
    public static void register(CommandDispatcher<ICommandSender> dispatcher) {
        Nodes.registerWithFlags(dispatcher, literal("/build", "Paste the clipboard at the active schematic preview")
                .executes(run("worldedit.clipboard.paste", LogMode.PLACEMENT, c ->
                        build(c.worldEdit(), c.player(), c.session(), c.queuedEditSession(), c.flag('a'), c.flag('s')))),
                "as");

        Nodes.register(dispatcher, literal("/preview", "View and position a schematic preview before building")
                .executes(run(PREVIEW_PERM, c -> toggle(c.worldEdit(), c.player(), c.session())))
                .then(literal("on", "Show preview of the current clipboard")
                        .executes(run(PREVIEW_PERM, c -> turnOn(c.worldEdit(), c.player(), c.session()))))
                .then(literal("off", "Hide the active preview")
                        .executes(run(PREVIEW_PERM, c -> clearPreview(c.worldEdit(), c.player(), c.session(), true))))
                .then(literal("gui", "Open the schematic control GUI")
                        .executes(run(PREVIEW_PERM, c -> openGui(c.worldEdit(), c.player(), PreviewSyncHandler.GUI_SMART))))
                .then(literal("browse", "Open the schematic browser GUI")
                        .executes(run("worldedit.schematic.load|worldedit.clipboard.load",
                                c -> openGui(c.worldEdit(), c.player(), PreviewSyncHandler.GUI_BROWSER))))
                .then(literal("here", "Move the active preview to your current position")
                        .executes(run(PREVIEW_PERM, c -> moveHere(c.worldEdit(), c.player(), c.session(), true))))
                .then(literal("move", "Move the active preview by an offset").executes(Nodes.USAGE)
                        .then(integer("dx").executes(Nodes.USAGE)
                                .then(integer("dy").executes(Nodes.USAGE)
                                        .then(integer("dz")
                                                .executes(run(PREVIEW_PERM, c -> moveBy(c.worldEdit(), c.player(), c.session(),
                                                        c.integer("dx"), c.integer("dy"), c.integer("dz"), true)))))))
                .then(literal("pos", "Set the active preview anchor coordinates").executes(Nodes.USAGE)
                        .then(integer("x").executes(Nodes.USAGE)
                                .then(integer("y").executes(Nodes.USAGE)
                                        .then(integer("z")
                                                .executes(run(PREVIEW_PERM, c -> setPosition(c.worldEdit(), c.player(), c.session(),
                                                        c.integer("x"), c.integer("y"), c.integer("z"), true))))))),
                "/prev");
    }
    // spotless:on

    public static void build(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession,
        boolean ignoreAirBlocks, boolean selectPasted) throws WorldEditException {
        if (session.isLoadingClipboard()) {
            player.printError("Your schematic is still loading. Wait for it to finish, or use //cancel.");
            return;
        }
        if (!session.hasActivePreview()) {
            player
                .printError("No active schematic preview. Load a schematic or run //preview on first, or use //paste.");
            return;
        }

        SchematicPreviewState state = session.getPreviewState();
        World world = player.getWorld();
        String currentWorld = world != null ? world.getName() : null;
        if (state.getWorldName() != null && !state.getWorldName()
            .isEmpty()
            && currentWorld != null
            && !currentWorld.isEmpty()
            && !state.getWorldName()
                .equals(currentWorld)) {
            player.printError(
                "The active preview is in another world (" + state.getWorldName()
                    + "). Run //preview here to move it to this world.");
            return;
        }

        ClipboardCommands.pasteAt(
            worldEdit,
            player,
            session,
            editSession,
            state.getAnchor(),
            ignoreAirBlocks,
            selectPasted,
            true,
            "built");
    }

    public static void toggle(WorldEdit worldEdit, Player player, LocalSession session) throws WorldEditException {
        if (session.isLoadingClipboard()) {
            player.printError("Your schematic is still loading. Wait for it to finish, or use //cancel.");
            return;
        }
        if (session.hasActivePreview()) {
            clearPreview(worldEdit, player, session, true);
            return;
        }

        try {
            session.getClipboard();
        } catch (EmptyClipboardException e) {
            openGui(worldEdit, player, PreviewSyncHandler.GUI_BROWSER);
            return;
        }

        activateAtDefaultAnchor(worldEdit, player, session, null, true);
        player.print(
            "Preview enabled at " + effectivePosition(session) + ". Move it with //preview gui or build with //build.");
    }

    public static void turnOn(WorldEdit worldEdit, Player player, LocalSession session) throws WorldEditException {
        if (session.isLoadingClipboard()) {
            player.printError("Your schematic is still loading. Wait for it to finish, or use //cancel.");
            return;
        }
        session.getClipboard();
        activateAtDefaultAnchor(worldEdit, player, session, null, true);
        player.print("Preview enabled at " + effectivePosition(session) + ". Build with //build.");
    }

    public static void openGui(WorldEdit worldEdit, Player player, int guiMode) {
        PreviewSyncHandler handler = worldEdit.getPreviewSyncHandler();
        if (handler != null) {
            handler.openPreviewGui(player, guiMode);
        }
    }

    public static Vector defaultAnchor(Player player, LocalSession session) {
        try {
            return session.getPlacementPosition(player);
        } catch (IncompleteRegionException e) {
            return player.getBlockIn();
        }
    }

    private static Vector currentMinOffset(LocalSession session) {
        try {
            return SchematicPreviewState.computeMinOffset(session.getClipboard());
        } catch (EmptyClipboardException e) {
            return Vector.ZERO;
        }
    }

    public static Vector effectivePosition(LocalSession session) {
        SchematicPreviewState state = session.getPreviewState();
        if (state == null) {
            return Vector.ZERO;
        }
        return state.getAnchor()
            .add(currentMinOffset(session));
    }

    public static void activateAtDefaultAnchor(WorldEdit worldEdit, Player player, LocalSession session,
        @Nullable String name) {
        activateAtDefaultAnchor(worldEdit, player, session, name, false);
    }

    public static void activateAtDefaultAnchor(WorldEdit worldEdit, Player player, LocalSession session,
        @Nullable String name, boolean alignMinCornerToTarget) {
        if (name != null) {
            session.setClipboardName(name);
        }
        String resolvedName = name != null ? name
            : (session.getClipboardName() != null ? session.getClipboardName() : "Clipboard");
        Vector target = defaultAnchor(player, session);
        Vector anchor = alignMinCornerToTarget ? target.subtract(currentMinOffset(session)) : target;
        World world = player.getWorld();
        String worldName = world != null && world.getName() != null ? world.getName() : "";

        SchematicPreviewState state = session.getPreviewState();
        if (state == null) {
            state = new SchematicPreviewState(resolvedName, anchor, worldName);
            session.setPreviewState(state);
        } else {
            state.setName(resolvedName);
            state.setAnchor(anchor);
            state.setWorldName(worldName);
        }
        state.setActive(true);
        state.setRevision(session.nextPreviewRevision());
        syncFull(worldEdit, player, session);
    }

    public static boolean moveBy(WorldEdit worldEdit, Player player, LocalSession session, int dx, int dy, int dz,
        boolean announce) {
        if (!session.hasActivePreview()) {
            if (announce) {
                player.printError("No active schematic preview. Load a schematic or run //preview on first.");
            }
            return false;
        }
        SchematicPreviewState state = session.getPreviewState();
        state.move(dx, dy, dz);
        syncAnchor(worldEdit, player, session);
        if (announce) {
            player.print("Preview moved to " + effectivePosition(session) + ".");
        }
        return true;
    }

    public static boolean setPosition(WorldEdit worldEdit, Player player, LocalSession session, int x, int y, int z,
        boolean announce) {
        if (!session.hasActivePreview()) {
            if (announce) {
                player.printError("No active schematic preview. Load a schematic or run //preview on first.");
            }
            return false;
        }
        SchematicPreviewState state = session.getPreviewState();
        state.setAnchor(new Vector(x, y, z).subtract(currentMinOffset(session)));
        World world = player.getWorld();
        if (world != null && world.getName() != null) {
            state.setWorldName(world.getName());
        }
        syncAnchor(worldEdit, player, session);
        if (announce) {
            player.print("Preview moved to " + effectivePosition(session) + ".");
        }
        return true;
    }

    public static boolean moveHere(WorldEdit worldEdit, Player player, LocalSession session, boolean announce) {
        if (!session.hasActivePreview()) {
            if (announce) {
                player.printError("No active schematic preview. Load a schematic or run //preview on first.");
            }
            return false;
        }
        Vector target = player.getBlockIn();
        SchematicPreviewState state = session.getPreviewState();
        state.setAnchor(target.subtract(currentMinOffset(session)));
        World world = player.getWorld();
        if (world != null && world.getName() != null) {
            state.setWorldName(world.getName());
        }
        syncAnchor(worldEdit, player, session);
        if (announce) {
            player.print("Preview moved to " + effectivePosition(session) + ".");
        }
        return true;
    }

    public static void rotateY(WorldEdit worldEdit, Player player, LocalSession session, double degrees,
        boolean announce) throws WorldEditException {
        ClipboardHolder holder = session.getClipboard();
        Vector prevWorldMin = null;
        if (session.hasActivePreview()) {
            prevWorldMin = session.getPreviewState()
                .getAnchor()
                .add(SchematicPreviewState.computeMinOffset(holder));
        }
        Transform current = holder.getTransform();
        AffineTransform delta = new AffineTransform().rotateY(-degrees);
        Transform next;
        if (current.isIdentity()) {
            next = delta;
        } else if (current instanceof AffineTransform) {
            next = delta.combine((AffineTransform) current);
        } else {
            next = current.combine(delta);
        }
        holder.setTransform(next);
        if (session.hasActivePreview()) {
            SchematicPreviewState state = session.getPreviewState();
            Vector newMinOffset = SchematicPreviewState.computeMinOffset(holder);
            state.setAnchor(prevWorldMin.subtract(newMinOffset));
            state.setRevision(session.nextPreviewRevision());
            syncFull(worldEdit, player, session);
        }
        if (announce) {
            player.print("The clipboard copy has been rotated.");
        }
    }

    /**
     * Flips the clipboard along a world axis: {@code 0 = X (E/W)}, {@code 1 = Z (N/S)}, {@code 2 = Y (U/D)}.
     */
    public static void flipAxis(WorldEdit worldEdit, Player player, LocalSession session, int axis, boolean announce)
        throws WorldEditException {
        ClipboardHolder holder = session.getClipboard();
        Vector prevWorldMin = null;
        if (session.hasActivePreview()) {
            prevWorldMin = session.getPreviewState()
                .getAnchor()
                .add(SchematicPreviewState.computeMinOffset(holder));
        }
        Transform current = holder.getTransform();
        AffineTransform delta;
        if (axis == 0) {
            delta = new AffineTransform().scale(-1, 1, 1);
        } else if (axis == 1) {
            delta = new AffineTransform().scale(1, 1, -1);
        } else {
            delta = new AffineTransform().scale(1, -1, 1);
        }
        Transform next;
        if (current.isIdentity()) {
            next = delta;
        } else if (current instanceof AffineTransform) {
            next = delta.combine((AffineTransform) current);
        } else {
            next = current.combine(delta);
        }
        holder.setTransform(next);
        if (session.hasActivePreview()) {
            SchematicPreviewState state = session.getPreviewState();
            Vector newMinOffset = SchematicPreviewState.computeMinOffset(holder);
            state.setAnchor(prevWorldMin.subtract(newMinOffset));
            state.setRevision(session.nextPreviewRevision());
            syncFull(worldEdit, player, session);
        }
        if (announce) {
            player.print("The clipboard copy has been flipped.");
        }
    }

    public static void resetTransform(WorldEdit worldEdit, Player player, LocalSession session, boolean announce)
        throws WorldEditException {
        ClipboardHolder holder = session.getClipboard();
        Vector prevWorldMin = null;
        if (session.hasActivePreview()) {
            prevWorldMin = session.getPreviewState()
                .getAnchor()
                .add(SchematicPreviewState.computeMinOffset(holder));
        }
        holder.setTransform(new Identity());
        if (session.hasActivePreview()) {
            SchematicPreviewState state = session.getPreviewState();
            Vector newMinOffset = SchematicPreviewState.computeMinOffset(holder);
            state.setAnchor(prevWorldMin.subtract(newMinOffset));
            state.setRevision(session.nextPreviewRevision());
            syncFull(worldEdit, player, session);
        }
        if (announce) {
            player.print("Clipboard transform reset.");
        }
    }

    public static void clearPreview(WorldEdit worldEdit, Player player, LocalSession session, boolean announce) {
        boolean wasActive = session.hasActivePreview();
        if (session.isLoadingClipboard()) {
            session.nextClipboardRequest();
        }
        session.dismissPreview();
        clearClient(worldEdit, player);
        if (announce) {
            if (wasActive) {
                player.print("Schematic preview cleared.");
            } else {
                player.print("No active schematic preview.");
            }
        }
    }

    public static void syncFull(WorldEdit worldEdit, Player player, LocalSession session) {
        PreviewSyncHandler handler = worldEdit.getPreviewSyncHandler();
        if (handler != null) {
            handler.syncFullPreview(player, session);
        }
    }

    public static void syncAnchor(WorldEdit worldEdit, Player player, LocalSession session) {
        PreviewSyncHandler handler = worldEdit.getPreviewSyncHandler();
        if (handler != null) {
            handler.syncPreviewAnchor(player, session);
        }
    }

    public static void clearClient(WorldEdit worldEdit, Player player) {
        PreviewSyncHandler handler = worldEdit.getPreviewSyncHandler();
        if (handler != null) {
            handler.clearClientPreview(player);
        }
    }
}
