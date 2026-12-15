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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Binary RLE + Deflate codec and packet chunk splitter for {@link PreviewSnapshot}.
 */
public final class PreviewSnapshotCodec {

    public static final int CHUNK_SIZE = 24 * 1024;
    private static final int MAGIC = 0x57455056; // "WEPV"
    private static final byte VERSION = 1;

    private PreviewSnapshotCodec() {}

    public static byte[] encode(PreviewSnapshot snapshot) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(baos, deflater))) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            writeString(out, snapshot.getName());
            writeString(out, snapshot.getTransformSummary());
            out.writeInt(snapshot.getRevision());
            out.writeInt(snapshot.getDimensionId());
            out.writeInt(snapshot.getMinRelX());
            out.writeInt(snapshot.getMinRelY());
            out.writeInt(snapshot.getMinRelZ());
            out.writeInt(snapshot.getSizeX());
            out.writeInt(snapshot.getSizeY());
            out.writeInt(snapshot.getSizeZ());
            out.writeInt(snapshot.getAnchorX());
            out.writeInt(snapshot.getAnchorY());
            out.writeInt(snapshot.getAnchorZ());
            out.writeInt(snapshot.getNonAirBlockCount());
            out.writeBoolean(snapshot.isBlocksIncluded());

            if (snapshot.isBlocksIncluded()) {
                int paletteSize = snapshot.getPaletteSize();
                writeVarInt(out, paletteSize);
                for (int i = 0; i < paletteSize; i++) {
                    out.writeInt(snapshot.getPaletteBlockId(i));
                    out.writeInt(snapshot.getPaletteBlockData(i));
                }

                int sizeX = snapshot.getSizeX();
                int sizeY = snapshot.getSizeY();
                int sizeZ = snapshot.getSizeZ();
                int currentPalette = -1;
                int runLength = 0;

                for (int ly = 0; ly < sizeY; ly++) {
                    for (int lz = 0; lz < sizeZ; lz++) {
                        for (int lx = 0; lx < sizeX; lx++) {
                            int pIdx = snapshot.getPaletteIndex(lx, ly, lz);
                            if (pIdx == currentPalette) {
                                runLength++;
                            } else {
                                if (runLength > 0) {
                                    writeVarInt(out, currentPalette);
                                    writeVarInt(out, runLength);
                                }
                                currentPalette = pIdx;
                                runLength = 1;
                            }
                        }
                    }
                }
                if (runLength > 0) {
                    writeVarInt(out, currentPalette);
                    writeVarInt(out, runLength);
                }
            }
        } finally {
            deflater.end();
        }
        return baos.toByteArray();
    }

    public static PreviewSnapshot decode(byte[] compressed) throws IOException {
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(compressed)))) {
            int magic = in.readInt();
            if (magic != MAGIC) {
                throw new IOException("Invalid preview snapshot magic: 0x" + Integer.toHexString(magic));
            }
            byte version = in.readByte();
            if (version != VERSION) {
                throw new IOException("Unsupported preview snapshot version: " + version);
            }

            String name = readString(in);
            String transformSummary = readString(in);
            int revision = in.readInt();
            int dimensionId = in.readInt();
            int minRelX = in.readInt();
            int minRelY = in.readInt();
            int minRelZ = in.readInt();
            int sizeX = in.readInt();
            int sizeY = in.readInt();
            int sizeZ = in.readInt();
            int anchorX = in.readInt();
            int anchorY = in.readInt();
            int anchorZ = in.readInt();
            int nonAirBlockCount = in.readInt();
            boolean blocksIncluded = in.readBoolean();

            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
                throw new IOException("Invalid preview dimensions: " + sizeX + "x" + sizeY + "x" + sizeZ);
            }

            if (!blocksIncluded) {
                return new PreviewSnapshot(
                    name,
                    transformSummary,
                    revision,
                    dimensionId,
                    minRelX,
                    minRelY,
                    minRelZ,
                    sizeX,
                    sizeY,
                    sizeZ,
                    anchorX,
                    anchorY,
                    anchorZ,
                    nonAirBlockCount,
                    false,
                    new int[] { 0 },
                    new int[] { 0 },
                    null,
                    null);
            }

            long areaXZ = (long) sizeX * (long) sizeZ;
            if (areaXZ > Integer.MAX_VALUE || areaXZ * (long) sizeY > Integer.MAX_VALUE) {
                throw new IOException("Preview volume exceeds integer bounds");
            }
            int total = (int) (areaXZ * (long) sizeY);

            int paletteSize = readVarInt(in);
            if (paletteSize < 1 || paletteSize > total + 1) {
                throw new IOException("Invalid preview palette size: " + paletteSize);
            }

            int[] paletteIds = new int[paletteSize];
            int[] paletteData = new int[paletteSize];
            for (int i = 0; i < paletteSize; i++) {
                paletteIds[i] = in.readInt();
                paletteData[i] = in.readInt();
            }

            short[] shortIdx = paletteSize <= 65536 ? new short[total] : null;
            int[] intIdx = shortIdx == null ? new int[total] : null;

            int cursor = 0;
            while (cursor < total) {
                int pIdx = readVarInt(in);
                int runLen = readVarInt(in);
                if (pIdx < 0 || pIdx >= paletteSize) {
                    throw new IOException("Invalid palette index in RLE stream: " + pIdx);
                }
                if (runLen <= 0 || cursor + (long) runLen > total) {
                    throw new IOException("Invalid RLE run length: " + runLen + " at cursor " + cursor);
                }
                if (shortIdx != null) {
                    short val = (short) pIdx;
                    for (int k = 0; k < runLen; k++) {
                        shortIdx[cursor++] = val;
                    }
                } else {
                    for (int k = 0; k < runLen; k++) {
                        intIdx[cursor++] = pIdx;
                    }
                }
            }

            return new PreviewSnapshot(
                name,
                transformSummary,
                revision,
                dimensionId,
                minRelX,
                minRelY,
                minRelZ,
                sizeX,
                sizeY,
                sizeZ,
                anchorX,
                anchorY,
                anchorZ,
                nonAirBlockCount,
                true,
                paletteIds,
                paletteData,
                shortIdx,
                intIdx);
        }
    }

    public static byte[][] splitIntoChunks(byte[] payload) {
        if (payload.length == 0) {
            return new byte[1][0];
        }
        int totalChunks = (payload.length + CHUNK_SIZE - 1) / CHUNK_SIZE;
        byte[][] chunks = new byte[totalChunks][];
        for (int i = 0; i < totalChunks; i++) {
            int offset = i * CHUNK_SIZE;
            int len = Math.min(CHUNK_SIZE, payload.length - offset);
            byte[] slice = new byte[len];
            System.arraycopy(payload, offset, slice, 0, len);
            chunks[i] = slice;
        }
        return chunks;
    }

    public static byte[] reassembleChunks(byte[][] chunks) throws IOException {
        if (chunks == null || chunks.length == 0) {
            throw new IOException("No preview chunks to reassemble");
        }
        int totalLen = 0;
        for (int i = 0; i < chunks.length; i++) {
            if (chunks[i] == null) {
                throw new IOException("Missing preview chunk " + i);
            }
            totalLen += chunks[i].length;
        }
        byte[] result = new byte[totalLen];
        int offset = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, result, offset, chunk.length);
            offset += chunk.length;
        }
        return result;
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = readVarInt(in);
        if (len < 0 || len > 1024 * 1024) {
            throw new IOException("Invalid string length: " + len);
        }
        byte[] bytes = new byte[len];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void writeVarInt(OutputStream out, int value) throws IOException {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static int readVarInt(InputStream in) throws IOException {
        int result = 0;
        int shift = 0;
        while (true) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("Unexpected EOF while reading VarInt");
            }
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
            shift += 7;
            if (shift >= 32) {
                throw new IOException("VarInt overflow");
            }
        }
    }
}
