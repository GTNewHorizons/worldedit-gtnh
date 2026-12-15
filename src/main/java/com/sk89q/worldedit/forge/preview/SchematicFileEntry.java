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

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Metadata for a schematic file available in WorldEdit's schematics folder.
 */
public final class SchematicFileEntry {

    private static final String EXTENSION = ".schematic";

    private final String relativeName;
    private final long sizeBytes;
    private final long lastModified;

    public SchematicFileEntry(String relativeName, long sizeBytes, long lastModified) {
        this.relativeName = relativeName;
        this.sizeBytes = sizeBytes;
        this.lastModified = lastModified;
    }

    public String getRelativeName() {
        return relativeName;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public long getLastModified() {
        return lastModified;
    }

    /**
     * Scans {@code saveDir} recursively for {@code .schematic} files, returning entries sorted by name.
     */
    public static List<SchematicFileEntry> scanSchematics(File saveDir) {
        if (saveDir == null || !saveDir.isDirectory()) {
            return Collections.emptyList();
        }
        List<SchematicFileEntry> entries = new ArrayList<SchematicFileEntry>();
        collect(saveDir, "", entries, 0);
        Collections.sort(entries, new Comparator<SchematicFileEntry>() {

            @Override
            public int compare(SchematicFileEntry a, SchematicFileEntry b) {
                int cmp = String.CASE_INSENSITIVE_ORDER.compare(a.relativeName, b.relativeName);
                return cmp != 0 ? cmp : a.relativeName.compareTo(b.relativeName);
            }
        });
        return entries;
    }

    private static void collect(File dir, String prefix, List<SchematicFileEntry> out, int depth) {
        if (depth > 16) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            String name = file.getName();
            if (file.isDirectory()) {
                collect(file, prefix.isEmpty() ? name : prefix + "/" + name, out, depth + 1);
            } else if (file.isFile() && name.toLowerCase(Locale.ROOT)
                .endsWith(EXTENSION)) {
                    String stem = name.substring(0, name.length() - EXTENSION.length());
                    String rel = prefix.isEmpty() ? stem : prefix + "/" + stem;
                    out.add(new SchematicFileEntry(rel, file.length(), file.lastModified()));
                }
        }
    }
}
