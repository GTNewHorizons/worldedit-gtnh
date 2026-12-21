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

package com.sk89q.worldedit.session;

import static com.google.common.base.Preconditions.checkNotNull;

import javax.annotation.Nullable;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.transform.Transform;
import com.sk89q.worldedit.regions.Region;

/**
 * Tracks the server-side state of a player's active schematic preview.
 */
public class SchematicPreviewState {

    private String name;
    private Vector anchor;
    private String worldName;
    private boolean active;
    private int revision;

    public SchematicPreviewState() {
        this("Clipboard", Vector.ZERO, "");
    }

    public SchematicPreviewState(String name, Vector anchor, String worldName) {
        this.name = name != null ? name : "Clipboard";
        setAnchor(anchor);
        this.worldName = worldName != null ? worldName : "";
    }

    public String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name != null ? name : "Clipboard";
    }

    public Vector getAnchor() {
        return anchor;
    }

    public void setAnchor(Vector anchor) {
        checkNotNull(anchor);
        this.anchor = new Vector(anchor.getBlockX(), anchor.getBlockY(), anchor.getBlockZ());
    }

    public void move(int dx, int dy, int dz) {
        this.anchor = this.anchor.add(dx, dy, dz);
    }

    public String getWorldName() {
        return worldName;
    }

    public void setWorldName(@Nullable String worldName) {
        this.worldName = worldName != null ? worldName : "";
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public int getRevision() {
        return revision;
    }

    public int bumpRevision() {
        return ++revision;
    }

    public void setRevision(int revision) {
        this.revision = revision;
    }

    /**
     * Computes the minimum transformed corner offset relative to the clipboard origin (matching
     * {@code PreviewSnapshot.fromClipboard}).
     */
    public static Vector computeMinOffset(@Nullable ClipboardHolder holder) {
        if (holder == null) {
            return Vector.ZERO;
        }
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
        for (Vector corner : corners) {
            Vector rel = transform.apply(corner.subtract(origin));
            int rx = rel.getBlockX();
            int ry = rel.getBlockY();
            int rz = rel.getBlockZ();
            if (rx < minRelX) minRelX = rx;
            if (ry < minRelY) minRelY = ry;
            if (rz < minRelZ) minRelZ = rz;
        }
        return new Vector(minRelX, minRelY, minRelZ);
    }

    /**
     * Produces a concise human-readable summary of a clipboard transform (e.g. {@code "0°"}, {@code "90°"},
     * {@code "Flipped (E/W)"}, or {@code "90° + Flipped"}).
     */
    public static String summarizeTransform(@Nullable Transform transform) {
        if (transform == null || transform.isIdentity()) {
            return "0°";
        }

        Vector origin = transform.apply(Vector.ZERO);
        Vector ex = transform.apply(new Vector(1, 0, 0))
            .subtract(origin);
        Vector ey = transform.apply(new Vector(0, 1, 0))
            .subtract(origin);
        Vector ez = transform.apply(new Vector(0, 0, 1))
            .subtract(origin);

        double det = ex.dot(ey.cross(ez));
        boolean flipped = det < -0.5;

        boolean upright = Math.abs(ey.getX()) < 0.01 && Math.abs(ey.getY() - 1.0) < 0.01 && Math.abs(ey.getZ()) < 0.01;
        if (upright) {
            if (!flipped) {
                int deg = normalizeRightAngleOrRound(Math.toDegrees(Math.atan2(ex.getZ(), ex.getX())));
                return deg + "°";
            }
            if (isNear(ex, -1, 0, 0) && isNear(ez, 0, 0, 1)) {
                return "Flipped (E/W)";
            }
            if (isNear(ex, 1, 0, 0) && isNear(ez, 0, 0, -1)) {
                return "Flipped (N/S)";
            }
            int deg = normalizeRightAngleOrRound(Math.toDegrees(Math.atan2(ex.getZ(), ex.getX())));
            return deg == 0 ? "Flipped" : deg + "° + Flipped";
        }

        boolean upsideDown = Math.abs(ey.getX()) < 0.01 && Math.abs(ey.getY() + 1.0) < 0.01
            && Math.abs(ey.getZ()) < 0.01;
        if (upsideDown && flipped && isNear(ex, 1, 0, 0) && isNear(ez, 0, 0, 1)) {
            return "Flipped (U/D)";
        }

        return flipped ? "Transformed + Flipped" : "Transformed";
    }

    private static int normalizeRightAngleOrRound(double degrees) {
        long rounded = Math.round(degrees);
        int wrapped = (int) (((rounded % 360) + 360) % 360);
        return wrapped;
    }

    private static boolean isNear(Vector v, double x, double y, double z) {
        return Math.abs(v.getX() - x) < 0.01 && Math.abs(v.getY() - y) < 0.01 && Math.abs(v.getZ() - z) < 0.01;
    }
}
