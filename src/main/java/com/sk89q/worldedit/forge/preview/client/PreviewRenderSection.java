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

import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.material.MapColor;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraftforge.client.ForgeHooksClient;

import org.lwjgl.opengl.GL11;

import com.sk89q.worldedit.forge.preview.PreviewSnapshot;

/**
 * One 16x16x16 compiled OpenGL display-list chunk of a schematic preview.
 */
public final class PreviewRenderSection {

    private final int originX;
    private final int originY;
    private final int originZ;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final boolean[] skipPass = new boolean[] { true, true };

    private int displayListBase = -1;
    private boolean dirty = true;

    public PreviewRenderSection(int originX, int originY, int originZ, int sizeX, int sizeY, int sizeZ) {
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
    }

    public int getOriginX() {
        return originX;
    }

    public int getOriginY() {
        return originY;
    }

    public int getOriginZ() {
        return originZ;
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

    public double distanceSqTo(double localCamX, double localCamY, double localCamZ) {
        double dx = (originX + sizeX * 0.5D) - localCamX;
        double dy = (originY + sizeY * 0.5D) - localCamY;
        double dz = (originZ + sizeZ * 0.5D) - localCamZ;
        return dx * dx + dy * dy + dz * dz;
    }

    public boolean intersectsLayer(ClientPreviewManager.LayerMode mode, int layerY) {
        if (mode == ClientPreviewManager.LayerMode.SINGLE) {
            return layerY >= originY && layerY < originY + sizeY;
        }
        if (mode == ClientPreviewManager.LayerMode.BELOW_AND_CURRENT) {
            return originY <= layerY;
        }
        return true;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markDirty() {
        dirty = true;
    }

    public void compile(PreviewBlockAccess access, RenderBlocks renderBlocks, Set<Integer> brokenRenderBlockIds) {
        dirty = false;
        skipPass[0] = true;
        skipPass[1] = true;

        PreviewSnapshot snapshot = access.getSnapshot();
        int snapSizeX = snapshot.getSizeX();
        int snapSizeZ = snapshot.getSizeZ();
        int strideY = snapSizeZ * snapSizeX;

        int endX = originX + sizeX;
        int endY = originY + sizeY;
        int endZ = originZ + sizeZ;

        ForgeHooksClient.setWorldRendererRB(renderBlocks);
        try {
            for (int pass = 0; pass < 2; pass++) {
                boolean hasMorePasses = false;
                boolean listOpen = false;
                boolean drewAny = false;
                Tessellator tess = Tessellator.instance;

                try {
                    for (int y = originY; y < endY; y++) {
                        if (!access.isYLayerVisible(y)) {
                            continue;
                        }
                        int yBase = y * strideY;
                        for (int z = originZ; z < endZ; z++) {
                            int rowBase = yBase + z * snapSizeX;
                            for (int x = originX; x < endX; x++) {
                                int pIdx = snapshot.getPaletteIndexLinear(rowBase + x);
                                if (pIdx == 0) {
                                    continue;
                                }
                                Block block = access.getPaletteBlock(pIdx);
                                if (block == Blocks.air) {
                                    continue;
                                }
                                if (access.getPaletteRenderBlockPass(pIdx) > pass) {
                                    hasMorePasses = true;
                                }
                                if (!access.canRenderPaletteInPass(pIdx, pass)) {
                                    continue;
                                }
                                if (access.isPaletteOpaque(pIdx) && access.isFullyOccluded(x, y, z)) {
                                    continue;
                                }

                                if (!listOpen) {
                                    if (displayListBase < 0) {
                                        displayListBase = GLAllocation.generateDisplayLists(2);
                                    }
                                    listOpen = true;
                                    GL11.glNewList(displayListBase + pass, GL11.GL_COMPILE);
                                    tess.startDrawingQuads();
                                    tess.setTranslation(0.0D, 0.0D, 0.0D);
                                }

                                int blockId = snapshot.getPaletteBlockId(pIdx);
                                int renderType = access.getPaletteRenderType(pIdx);
                                if (renderType == -1 || brokenRenderBlockIds.contains(blockId)) {
                                    if (pass == 0 || !access.canRenderPaletteInPass(pIdx, 0)) {
                                        drawFallbackCube(tess, block, snapshot.getPaletteBlockData(pIdx), x, y, z);
                                        drewAny = true;
                                    }
                                    continue;
                                }

                                try {
                                    drewAny |= renderBlocks.renderBlockByRenderType(block, x, y, z);
                                } catch (Throwable t) {
                                    brokenRenderBlockIds.add(blockId);
                                    try {
                                        tess.draw();
                                    } catch (IllegalStateException ignored) {}
                                    tess.setTranslation(0.0D, 0.0D, 0.0D);
                                    GL11.glEndList();
                                    listOpen = false;
                                    skipPass[pass] = true;
                                    dirty = true;
                                    return;
                                }
                            }
                        }
                    }

                    if (listOpen) {
                        int bytes = tess.draw();
                        tess.setTranslation(0.0D, 0.0D, 0.0D);
                        GL11.glEndList();
                        listOpen = false;
                        skipPass[pass] = !drewAny && bytes <= 0;
                    }
                } finally {
                    if (listOpen) {
                        try {
                            tess.draw();
                        } catch (IllegalStateException ignored) {}
                        tess.setTranslation(0.0D, 0.0D, 0.0D);
                        GL11.glEndList();
                    }
                }

                if (!hasMorePasses) {
                    break;
                }
            }
        } finally {
            ForgeHooksClient.setWorldRendererRB(null);
        }
    }

    public void renderPass(int pass) {
        if (displayListBase >= 0 && !skipPass[pass]) {
            GL11.glCallList(displayListBase + pass);
        }
    }

    public void dispose() {
        if (displayListBase >= 0) {
            GLAllocation.deleteDisplayLists(displayListBase);
            displayListBase = -1;
        }
        skipPass[0] = true;
        skipPass[1] = true;
    }

    private static void drawFallbackCube(Tessellator tess, Block block, int meta, int x, int y, int z) {
        int rgb = 0x99AACC;
        try {
            MapColor mapColor = block.getMapColor(meta);
            if (mapColor != null && mapColor.colorValue != 0) {
                rgb = mapColor.colorValue;
            }
        } catch (Throwable ignored) {}

        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;

        IIcon icon = Blocks.wool.getIcon(0, 0);
        double u0 = icon != null ? icon.getMinU() : 0.0D;
        double u1 = icon != null ? icon.getMaxU() : 1.0D;
        double v0 = icon != null ? icon.getMinV() : 0.0D;
        double v1 = icon != null ? icon.getMaxV() : 1.0D;

        double x0 = x + 0.04D;
        double x1 = x + 0.96D;
        double y0 = y + 0.04D;
        double y1 = y + 0.96D;
        double z0 = z + 0.04D;
        double z1 = z + 0.96D;

        tess.setBrightness((14 << 20) | (14 << 4));

        // Top (+Y)
        tess.setColorOpaque_F(r, g, b);
        tess.addVertexWithUV(x0, y1, z1, u0, v1);
        tess.addVertexWithUV(x1, y1, z1, u1, v1);
        tess.addVertexWithUV(x1, y1, z0, u1, v0);
        tess.addVertexWithUV(x0, y1, z0, u0, v0);

        // Bottom (-Y)
        tess.setColorOpaque_F(r * 0.5F, g * 0.5F, b * 0.5F);
        tess.addVertexWithUV(x0, y0, z0, u0, v0);
        tess.addVertexWithUV(x1, y0, z0, u1, v0);
        tess.addVertexWithUV(x1, y0, z1, u1, v1);
        tess.addVertexWithUV(x0, y0, z1, u0, v1);

        // North (-Z)
        tess.setColorOpaque_F(r * 0.8F, g * 0.8F, b * 0.8F);
        tess.addVertexWithUV(x0, y0, z0, u1, v1);
        tess.addVertexWithUV(x0, y1, z0, u1, v0);
        tess.addVertexWithUV(x1, y1, z0, u0, v0);
        tess.addVertexWithUV(x1, y0, z0, u0, v1);

        // South (+Z)
        tess.setColorOpaque_F(r * 0.8F, g * 0.8F, b * 0.8F);
        tess.addVertexWithUV(x0, y0, z1, u0, v1);
        tess.addVertexWithUV(x1, y0, z1, u1, v1);
        tess.addVertexWithUV(x1, y1, z1, u1, v0);
        tess.addVertexWithUV(x0, y1, z1, u0, v0);

        // West (-X)
        tess.setColorOpaque_F(r * 0.6F, g * 0.6F, b * 0.6F);
        tess.addVertexWithUV(x0, y0, z0, u0, v1);
        tess.addVertexWithUV(x0, y0, z1, u1, v1);
        tess.addVertexWithUV(x0, y1, z1, u1, v0);
        tess.addVertexWithUV(x0, y1, z0, u0, v0);

        // East (+X)
        tess.setColorOpaque_F(r * 0.6F, g * 0.6F, b * 0.6F);
        tess.addVertexWithUV(x1, y0, z1, u0, v1);
        tess.addVertexWithUV(x1, y0, z0, u1, v1);
        tess.addVertexWithUV(x1, y1, z0, u1, v0);
        tess.addVertexWithUV(x1, y1, z1, u0, v0);
    }
}
