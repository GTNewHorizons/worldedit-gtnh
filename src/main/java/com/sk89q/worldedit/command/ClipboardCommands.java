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
import static com.sk89q.worldedit.command.brigadier.Nodes.decimal;
import static com.sk89q.worldedit.command.brigadier.Nodes.literal;
import static com.sk89q.worldedit.command.brigadier.Nodes.word;

import net.minecraft.command.ICommandSender;

import com.mojang.brigadier.CommandDispatcher;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.EmptyClipboardException;
import com.sk89q.worldedit.LocalConfiguration;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.command.brigadier.CommandCall;
import com.sk89q.worldedit.command.brigadier.Flags;
import com.sk89q.worldedit.command.brigadier.LogMode;
import com.sk89q.worldedit.command.brigadier.Nodes;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.function.block.BlockReplace;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.PreviewSyncHandler;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.util.operation.OperationCompletion;
import com.sk89q.worldedit.world.World;

/**
 * Clipboard commands.
 */
public final class ClipboardCommands {

    private ClipboardCommands() {}

    // spotless:off
    public static void register(CommandDispatcher<ICommandSender> dispatcher) {
        Nodes.registerWithFlags(dispatcher, literal("/copy", "Copy the selection to the clipboard")
                .executes(run("worldedit.clipboard.copy", c ->
                        copy(c.worldEdit(), c.player(), c.session(), c.queuedEditSession(), c.region(), c.flag('e'), c.maskFlag('m')))),
                Flags.of("e").value('m', "mask"));

        Nodes.registerWithFlags(dispatcher, literal("/cut", "Cut the selection to the clipboard")
                .executes(run("worldedit.clipboard.cut", LogMode.REGION, c ->
                        cut(c.worldEdit(), c.player(), c.session(), c.queuedEditSession(), c.region(), c.parsePattern("air"), c.flag('e'), c.maskFlag('m'))))
                .then(word("leave-pattern")
                        .executes(run("worldedit.clipboard.cut", LogMode.REGION, c ->
                                cut(c.worldEdit(), c.player(), c.session(), c.queuedEditSession(), c.region(), c.pattern("leave-pattern"), c.flag('e'), c.maskFlag('m'))))),
                Flags.of("e").value('m', "mask"));

        Nodes.registerWithFlags(dispatcher, literal("/paste", "Paste the clipboard's contents")
                .executes(run("worldedit.clipboard.paste", LogMode.PLACEMENT, c ->
                        paste(c.worldEdit(), c.player(), c.session(), c.queuedEditSession(), c.flag('a'), c.flag('o'), c.flag('s')))),
                "sao");

        Nodes.register(dispatcher, literal("/rotate", "Rotate the contents of the clipboard").executes(Nodes.USAGE)
                .then(decimal("y-axis")
                        .executes(run("worldedit.clipboard.rotate", ClipboardCommands::rotate))
                        .then(decimal("x-axis")
                                .executes(run("worldedit.clipboard.rotate", ClipboardCommands::rotate))
                                .then(decimal("z-axis")
                                        .executes(run("worldedit.clipboard.rotate", ClipboardCommands::rotate))))));

        Nodes.register(dispatcher, literal("/flip", "Flip the contents of the clipboard")
                .executes(run("worldedit.clipboard.flip", c -> flip(c.worldEdit(), c.player(), c.session(), c.direction("direction", "me"))))
                .then(word("direction")
                        .executes(run("worldedit.clipboard.flip", c -> flip(c.worldEdit(), c.player(), c.session(), c.direction("direction"))))));

        Nodes.register(dispatcher, literal("/clearclipboard", "Clear your clipboard")
                .executes(run("worldedit.clipboard.clear", c -> clearClipboard(c.worldEdit(), c.player(), c.session()))));
    }
    // spotless:on

    public static void copy(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession,
        Region region, boolean copyEntities, Mask mask) throws WorldEditException {
        copy(worldEdit, player, session, editSession, region, copyEntities, mask, false, false);
    }

    public static void copy(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession,
        Region region, boolean copyEntities, Mask mask, boolean forcePreview, boolean openControlGuiOnSuccess)
        throws WorldEditException {
        copyToClipboard(
            worldEdit,
            player,
            session,
            editSession,
            region,
            null,
            mask,
            forcePreview,
            openControlGuiOnSuccess);
    }

    static void cut(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession, Region region,
        Pattern leavePattern, boolean copyEntities, Mask mask) throws WorldEditException {
        copyToClipboard(worldEdit, player, session, editSession, region, leavePattern, mask, false, false);
    }

    /**
     * Copy a region into a new clipboard on the scheduler, leaving the given pattern behind if there is one.
     *
     * <p>
     * The new clipboard becomes the player's clipboard straight away, empty, so that a //paste queued behind
     * this pastes it: the copy fills it in before the paste gets to run. If the copy doesn't finish, the
     * previous clipboard comes back.
     * </p>
     */
    private static void copyToClipboard(WorldEdit worldEdit, final Player player, final LocalSession session,
        EditSession editSession, Region selection, Pattern leavePattern, Mask mask, final boolean forcePreview,
        final boolean openControlGuiOnSuccess) throws WorldEditException {
        final Region region = selection.clone();
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(session.getPlacementPosition(player));
        Vector dims = clipboard.getDimensions();
        final String clipName = "Clipboard (" + dims
            .getBlockX() + "x" + dims.getBlockY() + "x" + dims.getBlockZ() + ")";
        ForwardExtentCopy copy = new ForwardExtentCopy(editSession, region, clipboard, region.getMinimumPoint());
        if (leavePattern != null) {
            copy.setSourceFunction(new BlockReplace(editSession, leavePattern));
        }
        if (mask != null) {
            copy.setSourceMask(mask);
        }

        final ClipboardHolder previous = currentClipboard(session);
        final String previousName = session.getClipboardName();
        final ClipboardHolder holder = new ClipboardHolder(
            clipboard,
            editSession.getWorld()
                .getWorldData());
        final int request = session.nextClipboardRequest();
        session.startCopyingClipboard(request);
        if (session.hasActivePreview()) {
            session.clearPreview();
            PreviewCommands.clearClient(worldEdit, player);
        }
        session.setClipboard(holder);
        session.setClipboardName(clipName);

        worldEdit.getOperationScheduler()
            .submit(player, editSession, copy, new OperationCompletion() {

                @Override
                public void onSuccess() {
                    session.finishCopyingClipboard(request);
                    if (!session.isLatestClipboardRequest(request)) {
                        return;
                    }
                    session.setClipboardName(clipName);
                    LocalConfiguration config = worldEdit.getConfiguration();
                    boolean autoPreview = forcePreview || (config == null || config.autoPreviewOnCopy);
                    if (autoPreview || session.hasActivePreview()) {
                        PreviewCommands.activateAtDefaultAnchor(worldEdit, player, session, clipName);
                        if (openControlGuiOnSuccess) {
                            PreviewCommands.openGui(worldEdit, player, PreviewSyncHandler.GUI_CONTROL);
                        }
                        player.print(
                            region.getArea()
                                + " block(s) were copied. Preview active \u2014 press V to move/rotate and build (or //preview off).");
                    } else {
                        player.print(region.getArea() + " block(s) were copied.");
                    }
                }

                @Override
                public void onFailure(WorldEditException e) {
                    session.finishCopyingClipboard(request);
                    putBack();
                    PreviewCommands.clearClient(worldEdit, player);
                    player.printError(OperationCompletion.messageOf(e));
                }

                @Override
                public void onCancelled(boolean started) {
                    session.finishCopyingClipboard(request);
                    putBack();
                    PreviewCommands.clearClient(worldEdit, player);
                }

                private void putBack() {
                    if (currentClipboard(session) == holder) {
                        session.setClipboard(previous);
                        session.setClipboardName(previousName);
                    }
                }
            });
    }

    private static ClipboardHolder currentClipboard(LocalSession session) {
        try {
            return session.getClipboard();
        } catch (EmptyClipboardException e) {
            return null;
        }
    }

    public static void paste(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession,
        boolean ignoreAirBlocks, boolean atOrigin, boolean selectPasted) throws WorldEditException {

        if (session.isLoadingClipboard()) {
            player.printError("Your schematic is still loading. Wait for it to finish, or use //cancel.");
            return;
        }

        ClipboardHolder holder = session.getClipboard();
        Clipboard clipboard = holder.getClipboard();
        Vector to = atOrigin ? clipboard.getOrigin() : session.getPlacementPosition(player);
        pasteAt(worldEdit, player, session, editSession, to, ignoreAirBlocks, selectPasted, false, "pasted");
    }

    public static void pasteAt(WorldEdit worldEdit, Player player, LocalSession session, EditSession editSession,
        Vector to, boolean ignoreAirBlocks, boolean selectPasted, boolean clearPreviewOnSuccess, String pastedVerb)
        throws WorldEditException {

        if (session.isLoadingClipboard()) {
            player.printError("Your schematic is still loading. Wait for it to finish, or use //cancel.");
            return;
        }

        ClipboardHolder holder = session.getClipboard();
        Clipboard clipboard = holder.getClipboard();
        Region region = clipboard.getRegion();

        Operation operation = holder.createPaste(
            editSession,
            editSession.getWorld()
                .getWorldData())
            .to(to)
            .ignoreAirBlocks(ignoreAirBlocks)
            .build();
        final World world = player.getWorld();
        // Read now: a //rotate typed while the paste waits must not change what it selects.
        final Transform transform = holder.getTransform();
        final Vector reportedPos = clearPreviewOnSuccess ? to.add(SchematicPreviewState.computeMinOffset(holder)) : to;

        // The selection and the message have to wait until the paste has actually happened.
        worldEdit.getOperationScheduler()
            .submit(player, editSession, operation, new OperationCompletion() {

                @Override
                public void onSuccess() {
                    if (selectPasted) {
                        // Where the paste actually went: the clipboard's corners relative to its origin,
                        // turned by //rotate or //flip.
                        Vector min = region.getMinimumPoint()
                            .subtract(clipboard.getOrigin());
                        Vector max = region.getMaximumPoint()
                            .subtract(clipboard.getOrigin());
                        RegionSelector selector = new CuboidRegionSelector(
                            world,
                            to.add(transform.apply(min))
                                .round(),
                            to.add(transform.apply(max))
                                .round());
                        session.setRegionSelector(world, selector);
                        selector.learnChanges();
                        selector.explainRegionAdjust(player, session);
                    }

                    if (clearPreviewOnSuccess) {
                        session.dismissPreview();
                        PreviewCommands.clearClient(worldEdit, player);
                    }

                    player.print("The clipboard has been " + pastedVerb + " at " + reportedPos);
                }

                @Override
                public void onFailure(WorldEditException e) {
                    player.printError(OperationCompletion.messageOf(e));
                }
            });
    }

    private static void rotate(CommandCall call) throws WorldEditException {
        Player player = call.player();
        LocalSession session = call.session();
        double yRotate = call.decimal("y-axis");
        double xRotate = call.decimal("x-axis", 0);
        double zRotate = call.decimal("z-axis", 0);
        if (Math.abs(yRotate % 90) > 0.001 || Math.abs(xRotate % 90) > 0.001 || Math.abs(zRotate % 90) > 0.001) {
            player.printDebug(
                "Note: Interpolation is not yet supported, so angles that are multiples of 90 is recommended.");
        }

        ClipboardHolder holder = session.getClipboard();
        AffineTransform transform = new AffineTransform();
        transform = transform.rotateY(-yRotate);
        transform = transform.rotateX(-xRotate);
        transform = transform.rotateZ(-zRotate);
        holder.setTransform(
            holder.getTransform()
                .combine(transform));
        if (session.hasActivePreview()) {
            session.getPreviewState()
                .setRevision(session.nextPreviewRevision());
            PreviewCommands.syncFull(call.worldEdit(), player, session);
        }
        player.print("The clipboard copy has been rotated.");
    }

    private static void flip(WorldEdit worldEdit, Player player, LocalSession session, Vector direction)
        throws WorldEditException {
        ClipboardHolder holder = session.getClipboard();
        AffineTransform transform = new AffineTransform();
        transform = transform.scale(
            direction.positive()
                .multiply(-2)
                .add(1, 1, 1));
        holder.setTransform(
            holder.getTransform()
                .combine(transform));
        if (session.hasActivePreview()) {
            session.getPreviewState()
                .setRevision(session.nextPreviewRevision());
            PreviewCommands.syncFull(worldEdit, player, session);
        }
        player.print("The clipboard copy has been flipped.");
    }

    private static void clearClipboard(WorldEdit worldEdit, Player player, LocalSession session)
        throws WorldEditException {
        session.nextClipboardRequest();
        session.setClipboard(null);
        session.clearPreview();
        session.setClipboardName(null);
        PreviewCommands.clearClient(worldEdit, player);
        player.print("Clipboard cleared.");
    }
}
