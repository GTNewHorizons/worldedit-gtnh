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

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

import com.sk89q.worldedit.forge.preview.PreviewSnapshot;

/**
 * Exposes a {@link PreviewSnapshot} in local schematic coordinates {@code (0..size-1)} to Minecraft's
 * {@code RenderBlocks} without touching the real world.
 *
 * <p>
 * Block lookups and properties are pre-resolved per palette entry once per snapshot so section meshing avoids
 * repeated ID table lookups.
 * </p>
 */
public class PreviewBlockAccess implements IBlockAccess {

    private static final int FULL_BRIGHT = (14 << 20) | (14 << 4);

    private final PreviewSnapshot snapshot;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final Block[] paletteBlocks;
    private final boolean[] paletteOpaque;
    private final int[] paletteRenderType;
    private final int[] paletteRenderBlockPass;
    private final boolean[] palettePass0;
    private final boolean[] palettePass1;

    private ClientPreviewManager.LayerMode layerMode;
    private int layerY;

    public PreviewBlockAccess(PreviewSnapshot snapshot, ClientPreviewManager.LayerMode layerMode, int layerY) {
        this.snapshot = snapshot;
        this.sizeX = snapshot.getSizeX();
        this.sizeY = snapshot.getSizeY();
        this.sizeZ = snapshot.getSizeZ();
        this.layerMode = layerMode;
        this.layerY = layerY;

        int palSize = snapshot.getPaletteSize();
        this.paletteBlocks = new Block[palSize];
        this.paletteOpaque = new boolean[palSize];
        this.paletteRenderType = new int[palSize];
        this.paletteRenderBlockPass = new int[palSize];
        this.palettePass0 = new boolean[palSize];
        this.palettePass1 = new boolean[palSize];

        this.paletteBlocks[0] = Blocks.air;
        for (int i = 1; i < palSize; i++) {
            int id = snapshot.getPaletteBlockId(i);
            Block block = id > 0 ? Block.getBlockById(id) : null;
            if (block == null) {
                block = Blocks.air;
            }
            this.paletteBlocks[i] = block;
            if (block != Blocks.air) {
                try {
                    this.paletteOpaque[i] = block.isOpaqueCube();
                } catch (Throwable ignored) {
                    this.paletteOpaque[i] = false;
                }
                try {
                    this.paletteRenderType[i] = block.getRenderType();
                } catch (Throwable ignored) {
                    this.paletteRenderType[i] = -1;
                }
                try {
                    this.paletteRenderBlockPass[i] = block.getRenderBlockPass();
                } catch (Throwable ignored) {
                    this.paletteRenderBlockPass[i] = 0;
                }
                try {
                    this.palettePass0[i] = block.canRenderInPass(0);
                } catch (Throwable ignored) {
                    this.palettePass0[i] = true;
                }
                try {
                    this.palettePass1[i] = block.canRenderInPass(1);
                } catch (Throwable ignored) {
                    this.palettePass1[i] = false;
                }
            }
        }
    }

    public PreviewSnapshot getSnapshot() {
        return snapshot;
    }

    public void setLayerSlice(ClientPreviewManager.LayerMode layerMode, int layerY) {
        this.layerMode = layerMode;
        this.layerY = layerY;
    }

    public boolean isYLayerVisible(int y) {
        if (layerMode == ClientPreviewManager.LayerMode.SINGLE) {
            return y == layerY;
        }
        if (layerMode == ClientPreviewManager.LayerMode.BELOW_AND_CURRENT) {
            return y <= layerY;
        }
        return true;
    }

    public Block getPaletteBlock(int pIdx) {
        return paletteBlocks[pIdx];
    }

    public boolean isPaletteOpaque(int pIdx) {
        return paletteOpaque[pIdx];
    }

    public int getPaletteRenderType(int pIdx) {
        return paletteRenderType[pIdx];
    }

    public int getPaletteRenderBlockPass(int pIdx) {
        return paletteRenderBlockPass[pIdx];
    }

    public boolean canRenderPaletteInPass(int pIdx, int pass) {
        return pass == 0 ? palettePass0[pIdx] : palettePass1[pIdx];
    }

    /**
     * Returns {@code true} when all 6 axis-aligned neighbors exist inside the visible slice and are opaque cubes,
     * meaning no face of an opaque cube at {@code (x, y, z)} can be seen.
     */
    public boolean isFullyOccluded(int x, int y, int z) {
        if (x <= 0 || y <= 0 || z <= 0 || x >= sizeX - 1 || y >= sizeY - 1 || z >= sizeZ - 1) {
            return false;
        }
        if (layerMode == ClientPreviewManager.LayerMode.SINGLE) {
            return false;
        }
        if (layerMode == ClientPreviewManager.LayerMode.BELOW_AND_CURRENT && y >= layerY) {
            return false;
        }
        int strideZ = sizeX;
        int strideY = sizeZ * sizeX;
        int idx = y * strideY + z * strideZ + x;
        return paletteOpaque[snapshot.getPaletteIndexLinear(idx - 1)]
            && paletteOpaque[snapshot.getPaletteIndexLinear(idx + 1)]
            && paletteOpaque[snapshot.getPaletteIndexLinear(idx - strideZ)]
            && paletteOpaque[snapshot.getPaletteIndexLinear(idx + strideZ)]
            && paletteOpaque[snapshot.getPaletteIndexLinear(idx - strideY)]
            && paletteOpaque[snapshot.getPaletteIndexLinear(idx + strideY)];
    }

    private boolean isVisible(int x, int y, int z) {
        if (!snapshot.isBlocksIncluded()) {
            return false;
        }
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) {
            return false;
        }
        return isYLayerVisible(y);
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        if (!isVisible(x, y, z)) {
            return Blocks.air;
        }
        int pIdx = snapshot.getPaletteIndexLinear((y * sizeZ + z) * sizeX + x);
        return paletteBlocks[pIdx];
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return null;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int minBlockBrightness) {
        return FULL_BRIGHT;
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        if (!isVisible(x, y, z)) {
            return 0;
        }
        return snapshot.getPaletteBlockData(snapshot.getPaletteIndexLinear((y * sizeZ + z) * sizeX + x));
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int directionIn) {
        return 0;
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        return getBlock(x, y, z) == Blocks.air;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return BiomeGenBase.plains;
    }

    @Override
    public int getHeight() {
        return Math.max(256, sizeY);
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean _default) {
        if (!isVisible(x, y, z)) {
            return _default;
        }
        int pIdx = snapshot.getPaletteIndexLinear((y * sizeZ + z) * sizeX + x);
        if (paletteBlocks[pIdx] == Blocks.air) {
            return _default;
        }
        return paletteOpaque[pIdx];
    }
}
