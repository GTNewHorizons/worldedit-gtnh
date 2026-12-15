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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GLContext;

import com.sk89q.worldedit.forge.KeyHandler;
import com.sk89q.worldedit.forge.preview.PreviewSnapshot;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Renders the active schematic hologram, wireframe bounding box, pivot marker, layer outline, and top-left HUD badge.
 */
public class PreviewRenderer {

    private static final long COMPILE_BUDGET_NANOS = 4L * 1000L * 1000L;

    private final Set<Integer> brokenRenderBlockIds = new HashSet<Integer>();
    private final List<PreviewRenderSection> sections = new ArrayList<PreviewRenderSection>();

    private int renderedGeneration = -1;
    private ClientPreviewManager.LayerMode lastLayerMode = ClientPreviewManager.LayerMode.ALL;
    private int lastLayerY = -1;

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        PreviewSnapshot snapshot = manager.getActiveSnapshot();

        if (snapshot == null || mc.theWorld == null || mc.renderViewEntity == null) {
            disposeSections();
            renderedGeneration = manager.getRenderGeneration();
            return;
        }

        if (!manager.isVisible() || snapshot.getDimensionId() != mc.theWorld.provider.dimensionId) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * event.partialTicks;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * event.partialTicks;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * event.partialTicks;

        int currentGen = manager.getRenderGeneration();
        if (renderedGeneration != currentGen) {
            rebuildSections(snapshot);
            renderedGeneration = currentGen;
            lastLayerMode = manager.getLayerMode();
            lastLayerY = manager.getLayerY();
        } else if (lastLayerMode != manager.getLayerMode() || lastLayerY != manager.getLayerY()) {
            lastLayerMode = manager.getLayerMode();
            lastLayerY = manager.getLayerY();
            for (PreviewRenderSection section : sections) {
                section.markDirty();
            }
        }

        double originWorldX = snapshot.getAnchorX() + snapshot.getMinRelX();
        double originWorldY = snapshot.getAnchorY() + snapshot.getMinRelY();
        double originWorldZ = snapshot.getAnchorZ() + snapshot.getMinRelZ();

        if (manager.getRenderMode() == ClientPreviewManager.RenderMode.BLOCKS && snapshot.isBlocksIncluded()
            && !sections.isEmpty()) {
            compileDirtySections(snapshot, manager, camX - originWorldX, camY - originWorldY, camZ - originWorldZ);
            renderHologramBlocks(mc, snapshot, manager, camX, camY, camZ, originWorldX, originWorldY, originWorldZ);
        }

        renderWireframeOverlays(snapshot, manager, camX, camY, camZ, originWorldX, originWorldY, originWorldZ);
    }

    @SubscribeEvent
    public void onRenderGameOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.TEXT) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.thePlayer == null || mc.theWorld == null) {
            return;
        }

        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        PreviewSnapshot snapshot = manager.getActiveSnapshot();
        if (snapshot == null || snapshot.getDimensionId() != mc.theWorld.provider.dimensionId) {
            return;
        }

        FontRenderer font = mc.fontRenderer;
        String line1 = "\u00a7b[WE Preview] \u00a7f" + snapshot.getName()
            + " \u00a77("
            + snapshot.getSizeX()
            + "x"
            + snapshot.getSizeY()
            + "x"
            + snapshot.getSizeZ()
            + ", "
            + snapshot.getTransformSummary()
            + ")"
            + (manager.isVisible() ? "" : " \u00a7c[HIDDEN]");
        String line2 = "\u00a77Anchor: \u00a7f" + snapshot.getAnchorX()
            + ", "
            + snapshot.getAnchorY()
            + ", "
            + snapshot.getAnchorZ()
            + "  \u00a77[\u00a7e"
            + KeyHandler.getSchematicViewerKeyDisplay()
            + "\u00a77] Controls  \u00a7a//build";

        int boxWidth = Math.max(font.getStringWidth(line1), font.getStringWidth(line2)) + 10;
        Gui.drawRect(4, 4, 4 + boxWidth, 28, 0x9010141A);
        font.drawStringWithShadow(line1, 9, 7, 0xFFFFFF);
        font.drawStringWithShadow(line2, 9, 17, 0xDDDDDD);
    }

    private void rebuildSections(PreviewSnapshot snapshot) {
        disposeSections();
        if (!snapshot.isBlocksIncluded()) {
            return;
        }
        int sx = snapshot.getSizeX();
        int sy = snapshot.getSizeY();
        int sz = snapshot.getSizeZ();
        for (int y = 0; y < sy; y += 16) {
            int h = Math.min(16, sy - y);
            for (int z = 0; z < sz; z += 16) {
                int d = Math.min(16, sz - z);
                for (int x = 0; x < sx; x += 16) {
                    int w = Math.min(16, sx - x);
                    sections.add(new PreviewRenderSection(x, y, z, w, h, d));
                }
            }
        }
    }

    private void disposeSections() {
        for (PreviewRenderSection section : sections) {
            section.dispose();
        }
        sections.clear();
    }

    private void compileDirtySections(PreviewSnapshot snapshot, ClientPreviewManager manager, final double localCamX,
        final double localCamY, final double localCamZ) {
        List<PreviewRenderSection> dirtyList = new ArrayList<PreviewRenderSection>();
        for (PreviewRenderSection section : sections) {
            if (section.isDirty()) {
                dirtyList.add(section);
            }
        }
        if (dirtyList.isEmpty()) {
            return;
        }

        Collections.sort(dirtyList, new Comparator<PreviewRenderSection>() {

            @Override
            public int compare(PreviewRenderSection a, PreviewRenderSection b) {
                return Double.compare(
                    a.distanceSqTo(localCamX, localCamY, localCamZ),
                    b.distanceSqTo(localCamX, localCamY, localCamZ));
            }
        });

        PreviewBlockAccess access = new PreviewBlockAccess(snapshot, manager.getLayerMode(), manager.getLayerY());
        RenderBlocks renderBlocks = new RenderBlocks(access);

        long deadline = System.nanoTime() + COMPILE_BUDGET_NANOS;
        int compiled = 0;
        for (PreviewRenderSection section : dirtyList) {
            section.compile(access, renderBlocks, brokenRenderBlockIds);
            compiled++;
            if (compiled >= 1 && System.nanoTime() >= deadline) {
                break;
            }
        }
    }

    private void renderHologramBlocks(Minecraft mc, PreviewSnapshot snapshot, ClientPreviewManager manager, double camX,
        double camY, double camZ, double originWorldX, double originWorldY, double originWorldZ) {
        Frustrum frustum = new Frustrum();
        frustum.setPosition(camX, camY, camZ);

        double maxRenderDist = Math.max(64.0D, mc.gameSettings.renderDistanceChunks * 16.0D + 32.0D);
        double maxDistSq = maxRenderDist * maxRenderDist;
        double localCamX = camX - originWorldX;
        double localCamY = camY - originWorldY;
        double localCamZ = camZ - originWorldZ;

        List<PreviewRenderSection> visibleSections = new ArrayList<PreviewRenderSection>(sections.size());
        for (PreviewRenderSection section : sections) {
            if (section.distanceSqTo(localCamX, localCamY, localCamZ) > maxDistSq) {
                continue;
            }
            double minX = originWorldX + section.getOriginX();
            double minY = originWorldY + section.getOriginY();
            double minZ = originWorldZ + section.getOriginZ();
            if (frustum.isBoxInFrustum(
                minX,
                minY,
                minZ,
                minX + section.getSizeX(),
                minY + section.getSizeY(),
                minZ + section.getSizeZ())) {
                visibleSections.add(section);
            }
        }

        if (visibleSections.isEmpty()) {
            return;
        }

        mc.getTextureManager()
            .bindTexture(TextureMap.locationBlocksTexture);

        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_POLYGON_BIT);
        try {
            GL11.glTranslated(originWorldX - camX, originWorldY - camY, originWorldZ - camZ);
            RenderHelper.disableStandardItemLighting();

            float opacity = manager.getOpacity();
            boolean useConstantAlpha = opacity < 0.99F && GLContext.getCapabilities().OpenGL14;

            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);

            if (useConstantAlpha) {
                // Depth pre-pass prevents overlapping internal hologram faces from blending over each other.
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glColorMask(false, false, false, false);
                GL11.glDepthMask(true);
                renderSectionPass(visibleSections, 0);

                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(false);
                GL11.glDepthFunc(GL11.GL_LEQUAL);
                GL11.glEnable(GL11.GL_BLEND);
                GL14.glBlendColor(1.0F, 1.0F, 1.0F, opacity);
                GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
                GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(-1.0F, -1.0F);
                renderSectionPass(visibleSections, 0);
                renderSectionPass(visibleSections, 1);
            } else {
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(true);
                GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(-1.0F, -1.0F);
                renderSectionPass(visibleSections, 0);

                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glDepthMask(false);
                renderSectionPass(visibleSections, 1);
            }
        } finally {
            GL11.glPolygonOffset(0.0F, 0.0F);
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void renderSectionPass(List<PreviewRenderSection> visibleSections, int pass) {
        for (PreviewRenderSection section : visibleSections) {
            section.renderPass(pass);
        }
    }

    private void renderWireframeOverlays(PreviewSnapshot snapshot, ClientPreviewManager manager, double camX,
        double camY, double camZ, double originWorldX, double originWorldY, double originWorldZ) {
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_LINE_BIT);
        try {
            GL11.glTranslated(-camX, -camY, -camZ);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDepthMask(false);

            // Outer schematic bounds (cyan)
            GL11.glLineWidth(2.0F);
            drawBoxOutline(
                originWorldX - 0.005D,
                originWorldY - 0.005D,
                originWorldZ - 0.005D,
                originWorldX + snapshot.getSizeX() + 0.005D,
                originWorldY + snapshot.getSizeY() + 0.005D,
                originWorldZ + snapshot.getSizeZ() + 0.005D,
                0.20F,
                0.90F,
                1.00F,
                0.85F);

            // Anchor / paste pivot block (gold)
            double ax = snapshot.getAnchorX();
            double ay = snapshot.getAnchorY();
            double az = snapshot.getAnchorZ();
            GL11.glLineWidth(2.5F);
            drawBoxOutline(
                ax - 0.01D,
                ay - 0.01D,
                az - 0.01D,
                ax + 1.01D,
                ay + 1.01D,
                az + 1.01D,
                1.00F,
                0.82F,
                0.15F,
                0.95F);

            // Active Y-layer plane (green) when slicing
            if (manager.getLayerMode() != ClientPreviewManager.LayerMode.ALL) {
                double ly = originWorldY + manager.getLayerY();
                GL11.glLineWidth(2.0F);
                drawBoxOutline(
                    originWorldX - 0.01D,
                    ly,
                    originWorldZ - 0.01D,
                    originWorldX + snapshot.getSizeX() + 0.01D,
                    ly + 1.0D,
                    originWorldZ + snapshot.getSizeZ() + 0.01D,
                    0.25F,
                    1.00F,
                    0.40F,
                    0.85F);
            }
        } finally {
            GL11.glLineWidth(1.0F);
            GL11.glDepthMask(true);
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void drawBoxOutline(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
        float r, float g, float b, float a) {
        Tessellator tess = Tessellator.instance;
        tess.startDrawing(GL11.GL_LINES);
        tess.setColorRGBA_F(r, g, b, a);

        // Bottom rectangle
        tess.addVertex(minX, minY, minZ);
        tess.addVertex(maxX, minY, minZ);
        tess.addVertex(maxX, minY, minZ);
        tess.addVertex(maxX, minY, maxZ);
        tess.addVertex(maxX, minY, maxZ);
        tess.addVertex(minX, minY, maxZ);
        tess.addVertex(minX, minY, maxZ);
        tess.addVertex(minX, minY, minZ);

        // Top rectangle
        tess.addVertex(minX, maxY, minZ);
        tess.addVertex(maxX, maxY, minZ);
        tess.addVertex(maxX, maxY, minZ);
        tess.addVertex(maxX, maxY, maxZ);
        tess.addVertex(maxX, maxY, maxZ);
        tess.addVertex(minX, maxY, maxZ);
        tess.addVertex(minX, maxY, maxZ);
        tess.addVertex(minX, maxY, minZ);

        // Vertical edges
        tess.addVertex(minX, minY, minZ);
        tess.addVertex(minX, maxY, minZ);
        tess.addVertex(maxX, minY, minZ);
        tess.addVertex(maxX, maxY, minZ);
        tess.addVertex(maxX, minY, maxZ);
        tess.addVertex(maxX, maxY, maxZ);
        tess.addVertex(minX, minY, maxZ);
        tess.addVertex(minX, maxY, maxZ);

        tess.draw();
    }
}
