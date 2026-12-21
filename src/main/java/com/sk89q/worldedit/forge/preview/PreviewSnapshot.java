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
import java.util.function.BooleanSupplier;

import javax.annotation.Nullable;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.transform.BlockTransformExtent;
import com.sk89q.worldedit.extent.transform.BlockTransformHook;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.world.registry.BlockRegistry;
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

    public int getWorldMinX() {
        return anchorX + minRelX;
    }

    public int getWorldMinY() {
        return anchorY + minRelY;
    }

    public int getWorldMinZ() {
        return anchorZ + minRelZ;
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

    public int getTotalVolumeInt() {
        return sizeX * sizeY * sizeZ;
    }

    public int getPaletteIndexLinear(int linearIndex) {
        if (!blocksIncluded) {
            return 0;
        }
        if (shortIndices != null) {
            return shortIndices[linearIndex] & 0xFFFF;
        }
        if (intIndices != null) {
            return intIndices[linearIndex];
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
        return fromClipboard(holder, worldData, name, anchor, revision, dimensionId, maxBlocks, null);
    }

    /**
     * Bakes the clipboard and its current transform into a paletted snapshot anchored at {@code anchor}.
     * Returns {@code null} if {@code cancelled} returns {@code true} during construction.
     */
    @Nullable
    public static PreviewSnapshot fromClipboard(ClipboardHolder holder, WorldData worldData, String name, Vector anchor,
        int revision, int dimensionId, int maxBlocks, @Nullable BooleanSupplier cancelled) {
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
        boolean identity = transform.isIdentity();
        boolean isAffine = !identity && (transform instanceof AffineTransform);
        BlockRegistry registry = worldData.getBlockRegistry();
        BlockTransformHook hook = worldData.getBlockTransformHook();

        PaletteBuilder palette = new PaletteBuilder(total, identity, transform, registry, hook);

        if (clipboard instanceof BlockArrayClipboard) {
            BlockArrayClipboard arrayClipboard = (BlockArrayClipboard) clipboard;
            int minX = min.getBlockX();
            int minY = min.getBlockY();
            int minZ = min.getBlockZ();
            int dimX = max.getBlockX() - minX + 1;
            int dimY = max.getBlockY() - minY + 1;
            int dimZ = max.getBlockZ() - minZ + 1;
            double originX = origin.getX();
            double originY = origin.getY();
            double originZ = origin.getZ();

            double m00 = 0, m01 = 0, m02 = 0, m03 = 0;
            double m10 = 0, m11 = 0, m12 = 0, m13 = 0;
            double m20 = 0, m21 = 0, m22 = 0, m23 = 0;
            if (isAffine) {
                double[] c = ((AffineTransform) transform).coefficients();
                m00 = c[0];
                m01 = c[1];
                m02 = c[2];
                m03 = c[3];
                m10 = c[4];
                m11 = c[5];
                m12 = c[6];
                m13 = c[7];
                m20 = c[8];
                m21 = c[9];
                m22 = c[10];
                m23 = c[11];
            }

            for (int x = 0; x < dimX; x++) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    return null;
                }
                double dx = (minX + x) - originX;
                int idLx = identity ? ((int) Math.round(dx) - minRelX) : 0;
                if (identity && (idLx < 0 || idLx >= sizeX)) {
                    continue;
                }

                for (int y = 0; y < dimY; y++) {
                    double dy = (minY + y) - originY;
                    int idLy = identity ? ((int) Math.round(dy) - minRelY) : 0;
                    if (identity && (idLy < 0 || idLy >= sizeY)) {
                        continue;
                    }

                    double bx = 0, by = 0, bz = 0;
                    int idRowBase = 0;
                    if (isAffine) {
                        bx = dx * m00 + dy * m01 + m03;
                        by = dx * m10 + dy * m11 + m13;
                        bz = dx * m20 + dy * m21 + m23;
                    } else if (identity) {
                        idRowBase = idLy * sizeZ * sizeX + idLx;
                    }

                    for (int z = 0; z < dimZ; z++) {
                        BaseBlock raw = arrayClipboard.getRawBlock(x, y, z);
                        if (raw == null || raw.getId() == 0) {
                            continue;
                        }
                        int pIdx = palette.resolve(raw);
                        if (pIdx == 0) {
                            continue;
                        }

                        if (identity) {
                            int lz = (int) Math.round((minZ + z) - originZ) - minRelZ;
                            if (lz < 0 || lz >= sizeZ) {
                                continue;
                            }
                            palette.put(idRowBase + lz * sizeX, pIdx);
                        } else if (isAffine) {
                            double dz = (minZ + z) - originZ;
                            int lx = (int) Math.round(bx + dz * m02) - minRelX;
                            int ly = (int) Math.round(by + dz * m12) - minRelY;
                            int lz = (int) Math.round(bz + dz * m22) - minRelZ;
                            if (lx < 0 || ly < 0 || lz < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
                                continue;
                            }
                            palette.put((ly * sizeZ + lz) * sizeX + lx, pIdx);
                        } else {
                            Vector rel = transform.apply(new Vector(dx, dy, (minZ + z) - originZ));
                            int lx = rel.getBlockX() - minRelX;
                            int ly = rel.getBlockY() - minRelY;
                            int lz = rel.getBlockZ() - minRelZ;
                            if (lx < 0 || ly < 0 || lz < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
                                continue;
                            }
                            palette.put((ly * sizeZ + lz) * sizeX + lx, pIdx);
                        }
                    }
                }
            }
        } else {
            int seen = 0;
            for (BlockVector pt : region) {
                if (cancelled != null && (seen++ & 0xFFF) == 0 && cancelled.getAsBoolean()) {
                    return null;
                }
                BaseBlock raw = clipboard.getBlock(pt);
                if (raw.getId() == 0) {
                    continue;
                }
                int pIdx = palette.resolve(raw);
                if (pIdx == 0) {
                    continue;
                }

                Vector rel = identity ? pt.subtract(origin) : transform.apply(pt.subtract(origin));
                int lx = rel.getBlockX() - minRelX;
                int ly = rel.getBlockY() - minRelY;
                int lz = rel.getBlockZ() - minRelZ;
                if (lx < 0 || ly < 0 || lz < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
                    continue;
                }
                palette.put((ly * sizeZ + lz) * sizeX + lx, pIdx);
            }
        }

        int palSize = palette.palIds.size();
        int[] finalIds = new int[palSize];
        int[] finalData = new int[palSize];
        for (int i = 0; i < palSize; i++) {
            finalIds[i] = palette.palIds.get(i);
            finalData[i] = palette.palData.get(i);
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
            palette.nonAir,
            true,
            finalIds,
            finalData,
            palette.shortIdx,
            palette.intIdx);
    }

    private static final class PaletteBuilder {

        private final int total;
        private final boolean identity;
        private final Transform transform;
        @Nullable
        private final BlockRegistry registry;
        @Nullable
        private final BlockTransformHook hook;

        private final List<Integer> palIds = new ArrayList<Integer>();
        private final List<Integer> palData = new ArrayList<Integer>();
        private final Map<Long, Integer> paletteMap = new HashMap<Long, Integer>();
        private final Map<Long, Integer> rawToPalette = new HashMap<Long, Integer>();

        private long lastRawKey = Long.MIN_VALUE;
        private int lastRawPIdx = 0;
        private short[] shortIdx;
        private int[] intIdx;
        private int nonAir = 0;

        PaletteBuilder(int total, boolean identity, Transform transform, @Nullable BlockRegistry registry,
            @Nullable BlockTransformHook hook) {
            this.total = total;
            this.identity = identity;
            this.transform = transform;
            this.registry = registry;
            this.hook = hook;
            this.shortIdx = new short[total];
            this.palIds.add(0);
            this.palData.add(0);
            this.paletteMap.put(0L, 0);
        }

        int resolve(BaseBlock raw) {
            int rawId = raw.getId();
            if (rawId == 0) {
                return 0;
            }
            if (identity || !raw.hasNbtData()) {
                int rawData = raw.getData();
                long rawKey = (((long) rawId) << 32) | (rawData & 0xFFFFFFFFL);
                if (rawKey == lastRawKey) {
                    return lastRawPIdx;
                }
                Integer cached = rawToPalette.get(rawKey);
                if (cached != null) {
                    lastRawKey = rawKey;
                    lastRawPIdx = cached;
                    return cached;
                }

                int id = rawId;
                int data = rawData;
                if (!identity) {
                    BaseBlock copy = new BaseBlock(rawId, rawData);
                    try {
                        if (registry != null) {
                            BlockTransformExtent.transform(copy, transform, registry);
                        }
                        if (hook != null) {
                            copy = hook.transformBlock(copy, transform);
                        }
                        id = copy.getId();
                        data = copy.getData();
                    } catch (Throwable ignored) {
                        id = rawId;
                        data = rawData;
                    }
                }

                int pIdx = id == 0 ? 0 : registerPalette(id, data);
                rawToPalette.put(rawKey, pIdx);
                lastRawKey = rawKey;
                lastRawPIdx = pIdx;
                return pIdx;
            }

            BaseBlock block = new BaseBlock(raw);
            try {
                if (registry != null) {
                    BlockTransformExtent.transform(block, transform, registry);
                }
                if (hook != null) {
                    block = hook.transformBlock(block, transform);
                }
            } catch (Throwable ignored) {
                return registerPalette(rawId, raw.getData());
            }
            int id = block.getId();
            return id == 0 ? 0 : registerPalette(id, block.getData());
        }

        private int registerPalette(int id, int data) {
            long key = (((long) id) << 32) | (data & 0xFFFFFFFFL);
            Integer existingIdx = paletteMap.get(key);
            if (existingIdx != null) {
                return existingIdx;
            }
            int pIdx = palIds.size();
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
            return pIdx;
        }

        void put(int gridIdx, int pIdx) {
            if (shortIdx != null) {
                if ((shortIdx[gridIdx] & 0xFFFF) == 0) {
                    nonAir++;
                }
                shortIdx[gridIdx] = (short) pIdx;
            } else {
                if (intIdx[gridIdx] == 0) {
                    nonAir++;
                }
                intIdx[gridIdx] = pIdx;
            }
        }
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
