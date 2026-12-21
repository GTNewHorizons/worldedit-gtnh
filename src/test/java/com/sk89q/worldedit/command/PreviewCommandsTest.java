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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.Before;
import org.junit.Test;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalConfiguration;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.TestEditSessions;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldVector;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.transform.BlockTransformHook;
import com.sk89q.worldedit.forge.preview.PreviewSnapshot;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.math.transform.Identity;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.PreviewSyncHandler;
import com.sk89q.worldedit.util.operation.DirectOperationScheduler;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.registry.LegacyBlockRegistry;
import com.sk89q.worldedit.world.registry.WorldData;

public class PreviewCommandsTest {

    private static final int STONE = 1;
    private static final int DIRT = 3;
    private static final int GLASS = 20;

    private final Map<String, BaseBlock> worldBlocks = new HashMap<String, BaseBlock>();
    private final UUID playerId = UUID.randomUUID();

    private Player player;
    private World world;
    private LocalSession session;
    private WorldEdit worldEdit;
    private PreviewSyncHandler syncHandler;

    @Before
    public void setUp() throws Exception {
        player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(playerId);

        world = mock(World.class, withSettings().stubOnly());
        when(world.getName()).thenReturn("world");
        when(world.isValidBlockType(anyInt())).thenReturn(true);
        when(world.getMaxY()).thenReturn(255);
        when(world.getBlock(any(Vector.class))).thenAnswer(call -> getWorldBlock(call.getArgument(0)));
        when(world.getLazyBlock(any(Vector.class))).thenAnswer(call -> getWorldBlock(call.getArgument(0)));
        when(world.setBlock(any(Vector.class), any(BaseBlock.class))).thenAnswer(call -> {
            setWorldBlock(call.getArgument(0), call.getArgument(1));
            return true;
        });
        when(world.setBlock(any(Vector.class), any(BaseBlock.class), anyBoolean())).thenAnswer(call -> {
            setWorldBlock(call.getArgument(0), call.getArgument(1));
            return true;
        });

        WorldData worldData = mock(WorldData.class);
        when(worldData.getBlockRegistry()).thenReturn(new LegacyBlockRegistry());
        BlockTransformHook hook = mock(BlockTransformHook.class);
        when(hook.transformBlock(any(), any())).thenAnswer(returnsFirstArg());
        when(worldData.getBlockTransformHook()).thenReturn(hook);
        when(world.getWorldData()).thenReturn(worldData);

        when(player.getWorld()).thenReturn(world);
        when(player.getBlockIn()).thenReturn(new WorldVector(world, 0, 64, 0));

        session = spy(new LocalSession());
        doReturn(new Vector(0, 64, 0)).when(session)
            .getPlacementPosition(player);

        syncHandler = mock(PreviewSyncHandler.class);
        worldEdit = mock(WorldEdit.class);
        when(worldEdit.getOperationScheduler()).thenReturn(new DirectOperationScheduler());
        when(worldEdit.getPreviewSyncHandler()).thenReturn(syncHandler);

        CuboidRegion region = new CuboidRegion(new Vector(0, 0, 0), new Vector(2, 0, 0));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(new Vector(0, 0, 0));
        clipboard.setBlock(new Vector(0, 0, 0), new BaseBlock(STONE));
        // (1,0,0) remains AIR
        clipboard.setBlock(new Vector(2, 0, 0), new BaseBlock(DIRT));
        session.setClipboard(new ClipboardHolder(clipboard, worldData));
        session.setClipboardName("test_schem");
    }

    private static String key(Vector v) {
        return v.getBlockX() + "," + v.getBlockY() + "," + v.getBlockZ();
    }

    private BaseBlock getWorldBlock(Vector v) {
        BaseBlock b = worldBlocks.get(key(v));
        return b != null ? b : new BaseBlock(0);
    }

    private void setWorldBlock(Vector v, BaseBlock b) {
        worldBlocks.put(key(v), new BaseBlock(b));
    }

    private EditSession newEditSession() {
        EditSession es = TestEditSessions.create(world);
        es.enableQueue();
        return es;
    }

    @Test
    public void buildWithoutActivePreviewReportsErrorAndWritesNothing() throws Exception {
        EditSession es = newEditSession();
        PreviewCommands.build(worldEdit, player, session, es, false, false);
        es.flushQueue();

        verify(player).printError(contains("No active schematic preview"));
        assertTrue(worldBlocks.isEmpty());
    }

    @Test
    public void buildPlacesAtMovedPreviewAnchorInsteadOfPlayerPositionAndClearsPreview() throws Exception {
        PreviewCommands.turnOn(worldEdit, player, session);
        assertTrue(session.hasActivePreview());
        assertEquals(
            new Vector(0, 64, 0),
            session.getPreviewState()
                .getAnchor());

        PreviewCommands.moveBy(worldEdit, player, session, 100, 10, -20, false);
        assertEquals(
            new Vector(100, 74, -20),
            session.getPreviewState()
                .getAnchor());

        // Pre-populate target cell at (100, 74, -19) to verify -a ignores air
        setWorldBlock(new Vector(100, 74, -19), new BaseBlock(GLASS));

        // Rotate +90° (clockwise around Y: +X -> +Z)
        PreviewCommands.rotateY(worldEdit, player, session, 90, false);
        assertTrue(
            session.getClipboard()
                .getTransform() instanceof AffineTransform);

        EditSession es = newEditSession();
        PreviewCommands.build(worldEdit, player, session, es, true, true);
        es.flushQueue();

        assertEquals(STONE, getWorldBlock(new Vector(100, 74, -20)).getType());
        assertEquals(GLASS, getWorldBlock(new Vector(100, 74, -19)).getType());
        assertEquals(DIRT, getWorldBlock(new Vector(100, 74, -18)).getType());
        assertEquals(0, getWorldBlock(new Vector(2, 64, 0)).getType());

        Region selected = session.getRegionSelector(world)
            .getRegion();
        assertEquals(new Vector(100, 74, -20), selected.getMinimumPoint());
        assertEquals(new Vector(100, 74, -18), selected.getMaximumPoint());

        assertFalse(session.hasActivePreview());
        verify(syncHandler).clearClientPreview(player);
    }

    @Test
    public void rotateAndFlipKeepFlatAffineTransformAndResetClearsToIdentity() throws Exception {
        PreviewCommands.turnOn(worldEdit, player, session);
        PreviewCommands.rotateY(worldEdit, player, session, 90, false);
        assertTrue(
            session.getClipboard()
                .getTransform() instanceof AffineTransform);

        PreviewCommands.flipAxis(worldEdit, player, session, 0, false);
        assertTrue(
            session.getClipboard()
                .getTransform() instanceof AffineTransform);

        // World E/W flip after +90° rotation flips X (still 0 because blocks sit on Z axis after +90°),
        // then +90° rotation moves (0,0,2) -> (-2,0,0)
        PreviewCommands.rotateY(worldEdit, player, session, 90, false);
        assertTrue(
            session.getClipboard()
                .getTransform() instanceof AffineTransform);
        Vector mapped = session.getClipboard()
            .getTransform()
            .apply(new Vector(2, 0, 0));
        assertEquals(new Vector(-2, 0, 0), mapped.round());

        PreviewCommands.resetTransform(worldEdit, player, session, false);
        assertTrue(
            session.getClipboard()
                .getTransform() instanceof Identity);
        verify(syncHandler, times(5)).syncFullPreview(player, session);
    }

    @Test
    public void movePosHereAndClearUpdateAnchorAndClearState() throws Exception {
        PreviewCommands.turnOn(worldEdit, player, session);
        assertNotNull(session.getPreviewState());

        PreviewCommands.setPosition(worldEdit, player, session, 50, 80, -30, false);
        assertEquals(
            new Vector(50, 80, -30),
            session.getPreviewState()
                .getAnchor());

        when(player.getBlockIn()).thenReturn(new WorldVector(world, -12, 70, 44));
        PreviewCommands.moveHere(worldEdit, player, session, false);
        assertEquals(
            new Vector(-12, 70, 44),
            session.getPreviewState()
                .getAnchor());
        verify(syncHandler, times(2)).syncPreviewAnchor(player, session);

        PreviewCommands.clearPreview(worldEdit, player, session, true);
        assertFalse(session.hasActivePreview());
        assertNull(session.getPreviewState());
        verify(syncHandler).clearClientPreview(player);

        // Toggle when clipboard is empty opens the schematic browser
        session.setClipboard(null);
        PreviewCommands.toggle(worldEdit, player, session);
        verify(syncHandler, never()).syncFullPreview(player, null);
        verify(syncHandler).openPreviewGui(player, PreviewSyncHandler.GUI_BROWSER);
    }

    @Test
    public void copyAutoActivatesPreviewAndSupportsMoveRotateBuild() throws Exception {
        session.setClipboard(null);
        session.clearPreview();

        setWorldBlock(new Vector(10, 64, 10), new BaseBlock(STONE));
        setWorldBlock(new Vector(12, 64, 10), new BaseBlock(DIRT));
        doReturn(new Vector(10, 64, 10)).when(session)
            .getPlacementPosition(player);

        CuboidRegion selection = new CuboidRegion(new Vector(10, 64, 10), new Vector(12, 64, 10));
        EditSession copyEs = newEditSession();
        ClipboardCommands.copy(worldEdit, player, session, copyEs, selection, false, null);
        copyEs.flushQueue();

        assertTrue(session.hasActivePreview());
        assertEquals(
            "Clipboard (3x1x1)",
            session.getPreviewState()
                .getName());
        assertEquals(
            new Vector(10, 64, 10),
            session.getPreviewState()
                .getAnchor());
        verify(syncHandler).syncFullPreview(player, session);

        // Move and rotate, then build at the preview anchor
        PreviewCommands.setPosition(worldEdit, player, session, 50, 70, 50, false);
        PreviewCommands.rotateY(worldEdit, player, session, 90, false);

        EditSession buildEs = newEditSession();
        PreviewCommands.build(worldEdit, player, session, buildEs, true, false);
        buildEs.flushQueue();

        assertEquals(STONE, getWorldBlock(new Vector(50, 70, 50)).getType());
        assertEquals(DIRT, getWorldBlock(new Vector(50, 70, 52)).getType());
        assertFalse(session.hasActivePreview());
        verify(syncHandler).clearClientPreview(player);
    }

    @Test
    public void copyRespectsAutoPreviewOnCopyFlagUnlessForced() throws Exception {
        session.setClipboard(null);
        session.clearPreview();

        LocalConfiguration config = mock(LocalConfiguration.class);
        config.autoPreviewOnCopy = false;
        when(worldEdit.getConfiguration()).thenReturn(config);

        CuboidRegion selection = new CuboidRegion(new Vector(0, 64, 0), new Vector(1, 64, 0));
        setWorldBlock(new Vector(0, 64, 0), new BaseBlock(STONE));

        EditSession copyEs = newEditSession();
        ClipboardCommands.copy(worldEdit, player, session, copyEs, selection, false, null);
        copyEs.flushQueue();

        assertFalse(session.hasActivePreview());
        verify(syncHandler, never()).syncFullPreview(player, session);
        verify(syncHandler, never()).openPreviewGui(player, PreviewSyncHandler.GUI_CONTROL);

        // Forced copy (from Browser "Copy Wand" button) overrides autoPreviewOnCopy=false and opens Controls
        EditSession forcedEs = newEditSession();
        ClipboardCommands.copy(worldEdit, player, session, forcedEs, selection, false, null, true, true);
        forcedEs.flushQueue();

        assertTrue(session.hasActivePreview());
        verify(syncHandler).syncFullPreview(player, session);
        verify(syncHandler).openPreviewGui(player, PreviewSyncHandler.GUI_CONTROL);
    }

    @Test
    public void dismissingSchematicThenCopyingReplacesPreviewWithCopyAndMonotonicRevision() throws Exception {
        // Step 1: Load/activate schematic A
        PreviewCommands.activateAtDefaultAnchor(worldEdit, player, session, "MegaFactory");
        assertTrue(session.hasActivePreview());
        int schemRevision = session.getPreviewState()
            .getRevision();

        // Step 2: Dismiss with GUI X (clearPreview)
        PreviewCommands.clearPreview(worldEdit, player, session, false);
        assertFalse(session.hasActivePreview());
        assertTrue(session.isPreviewDismissed());

        // Step 3: Copy a new wand selection
        setWorldBlock(new Vector(20, 64, 20), new BaseBlock(STONE));
        setWorldBlock(new Vector(21, 64, 20), new BaseBlock(DIRT));
        doReturn(new Vector(20, 64, 20)).when(session)
            .getPlacementPosition(player);

        CuboidRegion selection = new CuboidRegion(new Vector(20, 64, 20), new Vector(21, 64, 20));
        EditSession copyEs = newEditSession();
        ClipboardCommands.copy(worldEdit, player, session, copyEs, selection, false, null);
        copyEs.flushQueue();

        // Step 4: Active preview is the new copied selection (NOT MegaFactory) with strictly higher revision
        assertFalse(session.isPreviewDismissed());
        assertTrue(session.hasActivePreview());
        assertEquals(
            "Clipboard (2x1x1)",
            session.getPreviewState()
                .getName());
        assertTrue(
            session.getPreviewState()
                .getRevision() > schemRevision);
    }

    @Test
    public void clearPreviewInvalidatesPendingLoadAndBuildMarksClipboardDismissed() throws Exception {
        int loadReq = session.nextClipboardRequest();
        session.startLoadingClipboard(loadReq);
        assertTrue(session.isLoadingClipboard());

        PreviewCommands.clearPreview(worldEdit, player, session, false);
        assertFalse(session.isLoadingClipboard());
        assertFalse(session.isLatestClipboardRequest(loadReq));

        // Build marks the clipboard dismissed so pressing V won't resurrect it
        PreviewCommands.turnOn(worldEdit, player, session);
        EditSession buildEs = newEditSession();
        PreviewCommands.build(worldEdit, player, session, buildEs, true, false);
        buildEs.flushQueue();

        assertFalse(session.hasActivePreview());
        assertTrue(session.isPreviewDismissed());
    }

    @Test
    public void moveHereAndTransformKeepDistantWandCopyAlignedToPlayer() throws Exception {
        session.setClipboard(null);
        session.clearPreview();

        setWorldBlock(new Vector(100, 64, 100), new BaseBlock(STONE));
        setWorldBlock(new Vector(102, 65, 101), new BaseBlock(DIRT));

        // Player stands far away and elevated when running //copy
        when(player.getBlockIn()).thenReturn(new WorldVector(world, 80, 72, 90));
        doReturn(new Vector(80, 72, 90)).when(session)
            .getPlacementPosition(player);

        CuboidRegion selection = new CuboidRegion(new Vector(100, 64, 100), new Vector(102, 65, 101));
        EditSession copyEs = newEditSession();
        ClipboardCommands.copy(worldEdit, player, session, copyEs, selection, false, null);
        copyEs.flushQueue();

        // Initial preview sits right over the original copied structure
        assertTrue(session.hasActivePreview());
        assertEquals(new Vector(100, 64, 100), PreviewCommands.effectivePosition(session));

        // Move player elsewhere and click Move Here
        when(player.getBlockIn()).thenReturn(new WorldVector(world, 500, 64, 500));
        PreviewCommands.moveHere(worldEdit, player, session, false);
        assertEquals(new Vector(500, 64, 500), PreviewCommands.effectivePosition(session));

        PreviewSnapshot snap = PreviewSnapshot.fromClipboard(
            session.getClipboard(),
            world.getWorldData(),
            session.getPreviewState()
                .getName(),
            session.getPreviewState()
                .getAnchor(),
            session.getPreviewState()
                .getRevision(),
            0,
            10000);
        assertNotNull(snap);
        assertEquals(500, snap.getWorldMinX());
        assertEquals(64, snap.getWorldMinY());
        assertEquals(500, snap.getWorldMinZ());

        // Rotate +90°, flip E/W, and reset must keep the structure min corner pinned at (500, 64, 500)
        PreviewCommands.rotateY(worldEdit, player, session, 90, false);
        assertEquals(new Vector(500, 64, 500), PreviewCommands.effectivePosition(session));

        PreviewCommands.flipAxis(worldEdit, player, session, 0, false);
        assertEquals(new Vector(500, 64, 500), PreviewCommands.effectivePosition(session));

        PreviewCommands.resetTransform(worldEdit, player, session, false);
        assertEquals(new Vector(500, 64, 500), PreviewCommands.effectivePosition(session));

        // Build places blocks exactly where the preview min corner sits
        EditSession buildEs = newEditSession();
        PreviewCommands.build(worldEdit, player, session, buildEs, true, false);
        buildEs.flushQueue();

        assertEquals(STONE, getWorldBlock(new Vector(500, 64, 500)).getType());
        assertEquals(DIRT, getWorldBlock(new Vector(502, 65, 501)).getType());
    }

    @Test
    public void moveHereIgnoresTogglePlaceAndMovesToPlayerPosition() throws Exception {
        session
            .setRegionSelector(world, new CuboidRegionSelector(world, new Vector(10, 64, 10), new Vector(12, 65, 12)));
        assertTrue(session.togglePlacementPosition());
        doCallRealMethod().when(session)
            .getPlacementPosition(player);
        assertEquals(new Vector(10, 64, 10), session.getPlacementPosition(player));

        PreviewCommands.turnOn(worldEdit, player, session);
        assertEquals(new Vector(10, 64, 10), PreviewCommands.effectivePosition(session));

        when(player.getBlockIn()).thenReturn(new WorldVector(world, 300, 70, -40));
        PreviewCommands.moveHere(worldEdit, player, session, false);
        assertEquals(new Vector(300, 70, -40), PreviewCommands.effectivePosition(session));
    }
}
