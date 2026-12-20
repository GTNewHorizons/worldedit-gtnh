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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.TestEditSessions;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.blocks.BlockID;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.transform.BlockTransformHook;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.math.transform.Identity;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.registry.LegacyBlockRegistry;
import com.sk89q.worldedit.world.registry.WorldData;

public class PreviewSnapshotTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private static WorldData mockWorldData() {
        WorldData worldData = mock(WorldData.class);
        when(worldData.getBlockRegistry()).thenReturn(new LegacyBlockRegistry());
        BlockTransformHook hook = mock(BlockTransformHook.class);
        when(hook.transformBlock(any(), any())).thenAnswer(returnsFirstArg());
        when(worldData.getBlockTransformHook()).thenReturn(hook);
        return worldData;
    }

    @Test
    public void snapshotMatchesPasteBuilderAcrossRotationsAndFlips() throws Exception {
        WorldData worldData = mockWorldData();
        CuboidRegion region = new CuboidRegion(new Vector(10, 5, 20), new Vector(13, 7, 22));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(new Vector(11, 5, 20));

        // Put distinct blocks + stairs (whose metadata rotates)
        clipboard.setBlock(new Vector(10, 5, 20), new BaseBlock(BlockID.STONE, 0));
        clipboard.setBlock(new Vector(13, 6, 20), new BaseBlock(BlockID.OAK_WOOD_STAIRS, 0));
        clipboard.setBlock(new Vector(11, 7, 22), new BaseBlock(BlockID.CLOTH, 5));

        Transform[] transforms = new Transform[] { new Identity(), new AffineTransform().rotateY(-90),
            new AffineTransform().rotateY(-180), new AffineTransform().rotateY(-270),
            new AffineTransform().scale(-1, 1, 1), new AffineTransform().scale(1, 1, -1),
            new AffineTransform().scale(-1, 1, 1)
                .combine(new AffineTransform().rotateY(-90)) };

        Vector anchor = new Vector(200, 70, -50);

        for (Transform transform : transforms) {
            ClipboardHolder holder = new ClipboardHolder(clipboard, worldData);
            holder.setTransform(transform);

            PreviewSnapshot snap = PreviewSnapshot.fromClipboard(holder, worldData, "factory", anchor, 3, 0, 100000);
            assertTrue(snap.isBlocksIncluded());
            assertEquals(3, snap.getNonAirBlockCount());

            // Paste into an in-memory world and compare every single block inside snapshot bounds
            Map<Vector, BaseBlock> pasted = new HashMap<Vector, BaseBlock>();
            World world = mock(World.class);
            when(world.isValidBlockType(org.mockito.ArgumentMatchers.anyInt())).thenReturn(true);
            when(world.getMaxY()).thenReturn(255);
            when(world.getWorldData()).thenReturn(worldData);
            when(world.getBlock(any())).thenAnswer(c -> pasted.getOrDefault(round(c.getArgument(0)), new BaseBlock(0)));
            when(world.getLazyBlock(any()))
                .thenAnswer(c -> pasted.getOrDefault(round(c.getArgument(0)), new BaseBlock(0)));
            when(world.setBlock(any(), any(), org.mockito.ArgumentMatchers.anyBoolean())).thenAnswer(c -> {
                pasted.put(round(c.getArgument(0)), new BaseBlock(c.<BaseBlock>getArgument(1)));
                return true;
            });

            EditSession es = TestEditSessions.create(world);
            Operations.completeLegacy(
                holder.createPaste(es, worldData)
                    .to(anchor)
                    .build());
            es.flushQueue();

            for (int lx = 0; lx < snap.getSizeX(); lx++) {
                for (int ly = 0; ly < snap.getSizeY(); ly++) {
                    for (int lz = 0; lz < snap.getSizeZ(); lz++) {
                        Vector worldPos = new Vector(
                            snap.getAnchorX() + snap.getMinRelX() + lx,
                            snap.getAnchorY() + snap.getMinRelY() + ly,
                            snap.getAnchorZ() + snap.getMinRelZ() + lz);
                        BaseBlock expected = pasted.getOrDefault(worldPos, new BaseBlock(0));
                        assertEquals(
                            "Block ID mismatch at " + worldPos + " for " + snap.getTransformSummary(),
                            expected.getId(),
                            snap.getBlockId(lx, ly, lz));
                        assertEquals(
                            "Block data mismatch at " + worldPos + " for " + snap.getTransformSummary(),
                            expected.getData(),
                            snap.getBlockData(lx, ly, lz));
                    }
                }
            }
        }
    }

    private static Vector round(Vector v) {
        return new Vector(v.getBlockX(), v.getBlockY(), v.getBlockZ());
    }

    @Test
    public void codecRoundtripPreservesEndlessIdsAndChunks() throws Exception {
        int[] paletteIds = new int[] { 0, 1, 100000, 16777215 };
        int[] paletteData = new int[] { 0, 3, 4095, 65535 };
        short[] indices = new short[] { 0, 1, 1, 2, 3, 0, 0, 2 };

        PreviewSnapshot original = new PreviewSnapshot(
            "MegaFactoryAntiGTNH_worldedit",
            "90\u00b0",
            42,
            -1,
            -5,
            0,
            -3,
            2,
            2,
            2,
            100,
            64,
            200,
            5,
            true,
            paletteIds,
            paletteData,
            indices,
            null);

        byte[] encoded = PreviewSnapshotCodec.encode(original);
        byte[][] chunks = PreviewSnapshotCodec.splitIntoChunks(encoded);
        byte[] reassembled = PreviewSnapshotCodec.reassembleChunks(chunks);
        PreviewSnapshot decoded = PreviewSnapshotCodec.decode(reassembled);

        assertEquals(original.getName(), decoded.getName());
        assertEquals(original.getTransformSummary(), decoded.getTransformSummary());
        assertEquals(42, decoded.getRevision());
        assertEquals(-1, decoded.getDimensionId());
        assertEquals(100, decoded.getAnchorX());
        assertEquals(64, decoded.getAnchorY());
        assertEquals(200, decoded.getAnchorZ());
        assertEquals(5, decoded.getNonAirBlockCount());
        assertTrue(decoded.isBlocksIncluded());
        assertEquals(4, decoded.getPaletteSize());
        assertEquals(100000, decoded.getBlockId(1, 0, 1));
        assertEquals(4095, decoded.getBlockData(1, 0, 1));
        assertEquals(16777215, decoded.getBlockId(0, 1, 0));
        assertEquals(65535, decoded.getBlockData(0, 1, 0));
    }

    @Test
    public void multiChunkSplitReassemblyPreservesLargePayloads() throws Exception {
        byte[] payload = new byte[PreviewSnapshotCodec.CHUNK_SIZE * 3 + 123];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) ((i * 31) & 0xFF);
        }
        byte[][] chunks = PreviewSnapshotCodec.splitIntoChunks(payload);
        assertEquals(4, chunks.length);
        byte[] restored = PreviewSnapshotCodec.reassembleChunks(chunks);
        org.junit.Assert.assertArrayEquals(payload, restored);
    }

    @Test
    public void oversizedClipboardFallsBackToWireframeOnlySnapshot() throws Exception {
        WorldData worldData = mockWorldData();
        CuboidRegion region = new CuboidRegion(new Vector(0, 0, 0), new Vector(9, 9, 9));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setBlock(new Vector(0, 0, 0), new BaseBlock(1));
        ClipboardHolder holder = new ClipboardHolder(clipboard, worldData);

        PreviewSnapshot snap = PreviewSnapshot.fromClipboard(holder, worldData, "huge", Vector.ZERO, 1, 0, 100);
        assertFalse(snap.isBlocksIncluded());
        assertEquals(10, snap.getSizeX());
        assertEquals(10, snap.getSizeY());
        assertEquals(10, snap.getSizeZ());
        assertEquals(0, snap.getBlockId(0, 0, 0));

        byte[] encoded = PreviewSnapshotCodec.encode(snap);
        PreviewSnapshot decoded = PreviewSnapshotCodec.decode(encoded);
        assertFalse(decoded.isBlocksIncluded());
        assertEquals(10, decoded.getSizeX());
    }

    @Test
    public void scanSchematicsFindsNestedSchematicFilesSortedCaseInsensitively() throws Exception {
        File root = temp.newFolder("schematics");
        Files.write(new File(root, "Zebra.schematic").toPath(), new byte[] { 1 });
        Files.write(new File(root, "notes.txt").toPath(), new byte[] { 2 });
        File sub = new File(root, "gtnh");
        assertTrue(sub.mkdirs());
        Files.write(new File(sub, "MegaFactory.SCHEMATIC").toPath(), new byte[] { 1, 2, 3 });
        Files.write(new File(root, "alpha.schematic").toPath(), new byte[] { 4 });

        List<SchematicFileEntry> entries = SchematicFileEntry.scanSchematics(root);
        assertEquals(3, entries.size());
        assertEquals(
            "alpha",
            entries.get(0)
                .getRelativeName());
        assertEquals(
            "gtnh/MegaFactory",
            entries.get(1)
                .getRelativeName());
        assertEquals(
            3L,
            entries.get(1)
                .getSizeBytes());
        assertEquals(
            "Zebra",
            entries.get(2)
                .getRelativeName());
    }

    @Test
    public void summarizeTransformCoversStandardAnglesAndFlips() {
        assertEquals("0\u00b0", SchematicPreviewState.summarizeTransform(new Identity()));
        assertEquals("90\u00b0", SchematicPreviewState.summarizeTransform(new AffineTransform().rotateY(-90)));
        assertEquals("180\u00b0", SchematicPreviewState.summarizeTransform(new AffineTransform().rotateY(-180)));
        assertEquals("270\u00b0", SchematicPreviewState.summarizeTransform(new AffineTransform().rotateY(-270)));
        assertEquals("Flipped (E/W)", SchematicPreviewState.summarizeTransform(new AffineTransform().scale(-1, 1, 1)));
        assertEquals("Flipped (N/S)", SchematicPreviewState.summarizeTransform(new AffineTransform().scale(1, 1, -1)));
        assertEquals("Flipped (U/D)", SchematicPreviewState.summarizeTransform(new AffineTransform().scale(1, -1, 1)));
    }

    @Test
    public void fromClipboardReturnsNullWhenCancelled() throws Exception {
        WorldData worldData = mockWorldData();
        CuboidRegion region = new CuboidRegion(new Vector(0, 0, 0), new Vector(3, 3, 3));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setBlock(new Vector(0, 0, 0), new BaseBlock(BlockID.STONE, 0));
        ClipboardHolder holder = new ClipboardHolder(clipboard, worldData);

        PreviewSnapshot snap = PreviewSnapshot
            .fromClipboard(holder, worldData, "cancelled", new Vector(0, 64, 0), 1, 0, 10000, () -> true);
        assertEquals(null, snap);
    }

    @Test
    public void largeGridRoundtripMatchesAndCompletesQuickly() throws Exception {
        WorldData worldData = mockWorldData();
        // 128 x 64 x 128 = 1,048,576 blocks
        CuboidRegion region = new CuboidRegion(new Vector(0, 0, 0), new Vector(127, 63, 127));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(new Vector(0, 0, 0));

        // Populate a realistic sparse shell + floor + a few rotated stairs
        for (int x = 0; x < 128; x++) {
            for (int z = 0; z < 128; z++) {
                clipboard.setBlock(new Vector(x, 0, z), new BaseBlock(BlockID.STONE, 0));
            }
        }
        clipboard.setBlock(new Vector(10, 20, 30), new BaseBlock(BlockID.OAK_WOOD_STAIRS, 0));
        clipboard.setBlock(new Vector(127, 63, 127), new BaseBlock(BlockID.CLOTH, 14));

        ClipboardHolder holder = new ClipboardHolder(clipboard, worldData);
        holder.setTransform(new AffineTransform().rotateY(-90));

        long startMs = System.currentTimeMillis();
        PreviewSnapshot snap = PreviewSnapshot
            .fromClipboard(holder, worldData, "LargeFactory", new Vector(0, 64, 0), 7, 0, 2000000);
        byte[] encoded = PreviewSnapshotCodec.encode(snap);
        PreviewSnapshot decoded = PreviewSnapshotCodec.decode(encoded);
        long elapsedMs = System.currentTimeMillis() - startMs;

        assertTrue("Large grid snapshot + codec roundtrip took too long: " + elapsedMs + "ms", elapsedMs < 5000L);
        assertTrue(decoded.isBlocksIncluded());
        assertEquals(128 * 128 + 2, decoded.getNonAirBlockCount());
        assertEquals(128, decoded.getSizeX());
        assertEquals(64, decoded.getSizeY());
        assertEquals(128, decoded.getSizeZ());

        // Under rotateY(-90): (x, y, z) -> (-z, y, x), minRelX=-127, minRelY=0, minRelZ=0
        assertEquals(BlockID.OAK_WOOD_STAIRS, decoded.getBlockId(-30 - decoded.getMinRelX(), 20, 10));
        assertEquals(BlockID.CLOTH, decoded.getBlockId(-127 - decoded.getMinRelX(), 63, 127));
        assertEquals(14, decoded.getBlockData(-127 - decoded.getMinRelX(), 63, 127));
        assertEquals(BlockID.STONE, decoded.getBlockId(0 - decoded.getMinRelX(), 0, 0));
    }

    @Test
    public void blockArrayClipboardStoresNullForAirAndSupportsSetRawBlock() throws Exception {
        CuboidRegion region = new CuboidRegion(new Vector(5, 10, 15), new Vector(6, 11, 16));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);

        clipboard.setBlock(new Vector(5, 10, 15), new BaseBlock(BlockID.STONE, 0));
        assertEquals(
            BlockID.STONE,
            clipboard.getRawBlock(0, 0, 0)
                .getId());

        clipboard.setBlock(new Vector(5, 10, 15), new BaseBlock(0));
        assertEquals(null, clipboard.getRawBlock(0, 0, 0));
        assertEquals(
            0,
            clipboard.getBlock(new Vector(5, 10, 15))
                .getId());

        clipboard.setRawBlock(1, 1, 1, new BaseBlock(BlockID.CLOTH, 5));
        assertEquals(
            BlockID.CLOTH,
            clipboard.getBlock(new Vector(6, 11, 16))
                .getId());
        assertEquals(
            5,
            clipboard.getBlock(new Vector(6, 11, 16))
                .getData());

        clipboard.setRawBlock(1, 1, 1, new BaseBlock(0));
        assertEquals(null, clipboard.getRawBlock(1, 1, 1));
    }

    @Test
    public void cube200RoundtripMatchesAndCompletesQuickly() throws Exception {
        WorldData worldData = mockWorldData();
        // 200 x 200 x 200 = 8,000,000 blocks
        CuboidRegion region = new CuboidRegion(new Vector(0, 0, 0), new Vector(199, 199, 199));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(new Vector(0, 0, 0));

        // Realistic sparse GTNH mega-base: floor + pillars + roof frame + NBT block
        for (int x = 0; x < 200; x++) {
            for (int z = 0; z < 200; z++) {
                clipboard.setRawBlock(x, 0, z, new BaseBlock(BlockID.STONE, 0));
                if (x % 16 == 0 && z % 16 == 0) {
                    for (int y = 1; y < 200; y++) {
                        clipboard.setRawBlock(x, y, z, new BaseBlock(BlockID.CLOTH, 3));
                    }
                }
            }
        }
        BaseBlock nbtBlock = new BaseBlock(BlockID.CHEST, 2);
        nbtBlock.setNbtData(new com.sk89q.jnbt.CompoundTag(java.util.Collections.emptyMap()));
        clipboard.setRawBlock(16, 100, 16, nbtBlock);

        ClipboardHolder holder = new ClipboardHolder(clipboard, worldData);
        long startMs = System.currentTimeMillis();
        PreviewSnapshot snap = PreviewSnapshot
            .fromClipboard(holder, worldData, "Mega200", new Vector(0, 4, 0), 1, 0, 33554432);
        byte[] encoded = PreviewSnapshotCodec.encode(snap);
        PreviewSnapshot decoded = PreviewSnapshotCodec.decode(encoded);
        long elapsedMs = System.currentTimeMillis() - startMs;

        assertTrue("200x200x200 snapshot + codec roundtrip took too long: " + elapsedMs + "ms", elapsedMs < 5000L);
        assertTrue(decoded.isBlocksIncluded());
        assertEquals(200, decoded.getSizeX());
        assertEquals(200, decoded.getSizeY());
        assertEquals(200, decoded.getSizeZ());
        assertEquals(BlockID.STONE, decoded.getBlockId(199, 0, 199));
        assertEquals(BlockID.CLOTH, decoded.getBlockId(0, 199, 0));
        assertEquals(BlockID.CHEST, decoded.getBlockId(16, 100, 16));
        assertEquals(2, decoded.getBlockData(16, 100, 16));
    }
}
