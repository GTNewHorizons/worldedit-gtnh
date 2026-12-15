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

import static com.google.common.base.Preconditions.checkNotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.transform.BlockTransformExtent;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.world.registry.WorldData;

/**
 * Immutable paletted snapshot of a transformed clipboard for fast client preview rendering and network transfer.
 *
 * <p>
 * Safe to construct on background threads and on dedicated servers (no client or OpenGL imports).
 * </p>
 */
public final class PreviewSnapshot {

    private final String name;
    private final String transformSummary;
    private final int revision;
    private final int dimensionId;
    private final int minRelX;
    private final int minRelY;
    private final int minRelZ;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final int anchorX;
    private final int anchorY;
    private final int anchorZ;
    private final int nonAirBlockCount;
    private final boolean blocksIncluded;
    private final int[] paletteBlockIds;
    private final int[] paletteBlockData;
    @Nullable
    private final short[] shortIndices;
    @Nullable
    private final int[] intIndices;

    PreviewSnapshot(String name, String transformSummary, int revision, int dimensionId, int minRelX, int minRelY,
        int minRelZ, int sizeX, int sizeY, int sizeZ, int anchorX, int anchorY, int anchorZ, int nonAirBlockCount,
        boolean blocksIncluded, int[] paletteBlockIds, int[] paletteBlockData, @Nullable short[] shortIndices,
        @Nullable int[] intIndices) {
        this.name = checkNotNull(name);
        this.transformSummary = checkNotNull(transformSummary);
        this.revision = revision;
        this.dimensionId = dimensionId;
        this.minRelX = minRelX;
        this.minRelY = minRelY;
        this.minRelZ = minRelZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
        this.nonAirBlockCount = nonAirBlockCount;
        this.blocksIncluded = blocksIncluded;
        this.paletteBlockIds = checkNotNull(paletteBlockIds);
        this.paletteBlockData = checkNotNull(paletteBlockData);
        this.shortIndices = shortIndices;
        this.intIndices = intIndices;
    }

    public String getName() {
        return name;
    }

    public String getTransformSummary() {
        return transformSummary;
    }

    public int getRevision() {
        return revision;
    }

    public int getDimensionId() {
        return dimensionId;
    }

    public int getMinRelX() {
        return minRelX;
    }

    public int getMinRelY() {
        return minRelY;
    }

    public int getMinRelZ() {
        return minRelZ;
    }

    public int getSizeX() {
        return sizeX;
    }

    public int getSizeY() {
        return sizeY;
    }

    public int getSizeZ() {
        return sizeZ;
    }

    public int getAnchorX() {
        return anchorX;
    }

    public int getAnchorY() {
        return anchorY;
    }

    public int getAnchorZ() {
        return anchorZ;
    }

    public int getNonAirBlockCount() {
        return nonAirBlockCount;
    }

    public boolean isBlocksIncluded() {
        return blocksIncluded;
    }

    public int getPaletteSize() {
        return paletteBlockIds.length;
    }

    public int getPaletteBlockId(int paletteIndex) {
        return paletteBlockIds[paletteIndex];
    }

    public int getPaletteBlockData(int paletteIndex) {
        return paletteBlockData[paletteIndex];
    }

    public long getVolume() {
        return (long) sizeX * (long) sizeY * (long) sizeZ;
    }

    public int indexOf(int lx, int ly, int lz) {
        return (ly * sizeZ + lz) * sizeX + lx;
    }

    public int getPaletteIndex(int lx, int ly, int lz) {
        if (!blocksIncluded || lx < 0 || ly < 0 || lz < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
            return 0;
        }
        int idx = indexOf(lx, ly, lz);
        if (shortIndices != null) {
            return shortIndices[idx] & 0xFFFF;
        }
        if (intIndices != null) {
            return intIndices[idx];
        }
        return 0;
    }

    public int getBlockId(int lx, int ly, int lz) {
        return paletteBlockIds[getPaletteIndex(lx, ly, lz)];
    }

    public int getBlockData(int lx, int ly, int lz) {
        return paletteBlockData[getPaletteIndex(lx, ly, lz)];
    }

    public PreviewSnapshot withAnchor(int newAnchorX, int newAnchorY, int newAnchorZ, int newDimensionId) {
        return new PreviewSnapshot(
            name,
            transformSummary,
            revision,
            newDimensionId,
            minRelX,
            minRelY,
            minRelZ,
            sizeX,
            sizeY,
            sizeZ,
            newAnchorX,
            newAnchorY,
            newAnchorZ,
            nonAirBlockCount,
            blocksIncluded,
            paletteBlockIds,
            paletteBlockData,
            shortIndices,
            intIndices);
    }

    /**
     * Bakes the clipboard and its current transform into a paletted snapshot anchored at {@code anchor}.
     */
    public static PreviewSnapshot fromClipboard(ClipboardHolder holder, WorldData worldData, String name, Vector anchor,
        int revision, int dimensionId, int maxBlocks) {
        checkNotNull(holder);
        checkNotNull(worldData);
        checkNotNull(anchor);

        Clipboard clipboard = holder.getClipboard();
        Transform transform = holder.getTransform();
        Region region = clipboard.getRegion();
        Vector origin = clipboard.getOrigin();
        Vector min = region.getMinimumPoint();
        Vector max = region.getMaximumPoint();

        Vector[] corners = new Vector[] { new Vector(min.getX(), min.getY(), min.getZ()),
            new Vector(max.getX(), min.getY(), min.getZ()), new Vector(min.getX(), max.getY(), min.getZ()),
            new Vector(min.getX(), min.getY(), max.getZ()), new Vector(max.getX(), max.getY(), min.getZ()),
            new Vector(max.getX(), min.getY(), max.getZ()), new Vector(min.getX(), max.getY(), max.getZ()),
            new Vector(max.getX(), max.getY(), max.getZ()) };

        int minRelX = Integer.MAX_VALUE;
        int minRelY = Integer.MAX_VALUE;
        int minRelZ = Integer.MAX_VALUE;
        int maxRelX = Integer.MIN_VALUE;
        int maxRelY = Integer.MIN_VALUE;
        int maxRelZ = Integer.MIN_VALUE;

        for (Vector corner : corners) {
            Vector rel = transform.apply(corner.subtract(origin));
            int rx = rel.getBlockX();
            int ry = rel.getBlockY();
            int rz = rel.getBlockZ();
            if (rx < minRelX) minRelX = rx;
            if (ry < minRelY) minRelY = ry;
            if (rz < minRelZ) minRelZ = rz;
            if (rx > maxRelX) maxRelX = rx;
            if (ry > maxRelY) maxRelY = ry;
            if (rz > maxRelZ) maxRelZ = rz;
        }

        int sizeX = Math.max(1, maxRelX - minRelX + 1);
        int sizeY = Math.max(1, maxRelY - minRelY + 1);
        int sizeZ = Math.max(1, maxRelZ - minRelZ + 1);

        String resolvedName = name != null && !name.isEmpty() ? name : "Clipboard";
        String summary = SchematicPreviewState.summarizeTransform(transform);
        int ax = anchor.getBlockX();
        int ay = anchor.getBlockY();
        int az = anchor.getBlockZ();

        long areaXZ = (long) sizeX * (long) sizeZ;
        boolean fits = maxBlocks > 0 && areaXZ <= Integer.MAX_VALUE
            && areaXZ * (long) sizeY <= Math.min((long) maxBlocks, (long) Integer.MAX_VALUE);

        if (!fits) {
            return new PreviewSnapshot(
                resolvedName,
                summary,
                revision,
                dimensionId,
                minRelX,
                minRelY,
                minRelZ,
                sizeX,
                sizeY,
                sizeZ,
                ax,
                ay,
                az,
                0,
                false,
                new int[] { 0 },
                new int[] { 0 },
                null,
                null);
        }

        int total = (int) (areaXZ * (long) sizeY);
        short[] shortIdx = new short[total];
        int[] intIdx = null;

        List<Integer> palIds = new ArrayList<Integer>();
        List<Integer> palData = new ArrayList<Integer>();
        palIds.add(0);
        palData.add(0);
        Map<Long, Integer> paletteMap = new HashMap<Long, Integer>();
        paletteMap.put(0L, 0);

        boolean identity = transform.isIdentity();
        BlockTransformExtent transformExtent = identity ? null
            : new BlockTransformExtent(
                clipboard,
                transform,
                worldData.getBlockRegistry(),
                worldData.getBlockTransformHook());

        int nonAir = 0;
        for (BlockVector pt : region) {
            BaseBlock raw = clipboard.getBlock(pt);
            if (raw.getId() == 0) {
                continue;
            }
            BaseBlock block = identity ? raw : transformExtent.getBlock(pt);
            int id = block.getId();
            if (id == 0) {
                continue;
            }
            int data = block.getData();

            Vector rel = identity ? pt.subtract(origin) : transform.apply(pt.subtract(origin));
            int lx = rel.getBlockX() - minRelX;
            int ly = rel.getBlockY() - minRelY;
            int lz = rel.getBlockZ() - minRelZ;
            if (lx < 0 || ly < 0 || lz < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
                continue;
            }

            long key = (((long) id) << 32) | (data & 0xFFFFFFFFL);
            Integer existingIdx = paletteMap.get(key);
            int pIdx;
            if (existingIdx != null) {
                pIdx = existingIdx;
            } else {
                pIdx = palIds.size();
                palIds.add(id);
                palData.add(data);
                paletteMap.put(key, pIdx);

                if (shortIdx != null && pIdx > 65535) {
                    intIdx = new int[total];
                    for (int i = 0; i < total; i++) {
                        intIdx[i] = shortIdx[i] & 0xFFFF;
                    }
                    shortIdx = null;
                }
            }

            int gridIdx = (ly * sizeZ + lz) * sizeX + lx;
            int prev = shortIdx != null ? (shortIdx[gridIdx] & 0xFFFF) : intIdx[gridIdx];
            if (prev == 0) {
                nonAir++;
            }
            if (shortIdx != null) {
                shortIdx[gridIdx] = (short) pIdx;
            } else {
                intIdx[gridIdx] = pIdx;
            }
        }

        int[] finalIds = new int[palIds.size()];
        int[] finalData = new int[palData.size()];
        for (int i = 0; i < palIds.size(); i++) {
            finalIds[i] = palIds.get(i);
            finalData[i] = palData.get(i);
        }

        return new PreviewSnapshot(
            resolvedName,
            summary,
            revision,
            dimensionId,
            minRelX,
            minRelY,
            minRelZ,
            sizeX,
            sizeY,
            sizeZ,
            ax,
            ay,
            az,
            nonAir,
            true,
            finalIds,
            finalData,
            shortIdx,
            intIdx);
    }

    @Override
    public String toString() {
        return "PreviewSnapshot{" + name
            + " "
            + sizeX
            + "x"
            + sizeY
            + "x"
            + sizeZ
            + ", nonAir="
            + nonAirBlockCount
            + ", blocksIncluded="
            + blocksIncluded
            + ", palette="
            + Arrays.toString(new int[] { paletteBlockIds.length })
            + '}';
    }
}
