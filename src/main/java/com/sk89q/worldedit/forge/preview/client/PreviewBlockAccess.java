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
 */
public class PreviewBlockAccess implements IBlockAccess {

    private static final int FULL_BRIGHT = (14 << 20) | (14 << 4);

    private final PreviewSnapshot snapshot;
    private final ClientPreviewManager.LayerMode layerMode;
    private final int layerY;

    public PreviewBlockAccess(PreviewSnapshot snapshot, ClientPreviewManager.LayerMode layerMode, int layerY) {
        this.snapshot = snapshot;
        this.layerMode = layerMode;
        this.layerY = layerY;
    }

    private boolean isVisible(int x, int y, int z) {
        if (!snapshot.isBlocksIncluded()) {
            return false;
        }
        if (x < 0 || y < 0
            || z < 0
            || x >= snapshot.getSizeX()
            || y >= snapshot.getSizeY()
            || z >= snapshot.getSizeZ()) {
            return false;
        }
        if (layerMode == ClientPreviewManager.LayerMode.SINGLE) {
            return y == layerY;
        }
        if (layerMode == ClientPreviewManager.LayerMode.BELOW_AND_CURRENT) {
            return y <= layerY;
        }
        return true;
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        if (!isVisible(x, y, z)) {
            return Blocks.air;
        }
        int id = snapshot.getBlockId(x, y, z);
        if (id <= 0) {
            return Blocks.air;
        }
        Block block = Block.getBlockById(id);
        return block != null ? block : Blocks.air;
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
        return snapshot.getBlockData(x, y, z);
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
        return Math.max(256, snapshot.getSizeY());
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean _default) {
        Block block = getBlock(x, y, z);
        if (block == Blocks.air) {
            return _default;
        }
        return block.isOpaqueCube();
    }
}
