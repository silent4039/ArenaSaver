package me.silent.arenasaver.reset;

import org.bukkit.ChunkSnapshot;
import org.bukkit.block.data.BlockData;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Encodes the part of one chunk that lies inside an arena as
 * palette + packed indices, then gzips it. Safe to run off the main thread.
 *
 * Layout: magic, version, x0, z0, dx, dz, minY, height, palette, width, indices
 * Index order: ((y - minY) * dz + (z - z0)) * dx + (x - x0)
 */
public final class SnapshotCodec {

    private static final int MAGIC = 0x41534156; // "ASAV"
    private static final byte VERSION = 1;

    private SnapshotCodec() {
    }

    public static byte[] encode(ChunkSnapshot snap, int cx, int cz, Region region) throws IOException {
        int x0 = Math.max(region.minX(), cx << 4);
        int x1 = Math.min(region.maxX(), (cx << 4) + 15);
        int z0 = Math.max(region.minZ(), cz << 4);
        int z1 = Math.min(region.maxZ(), (cz << 4) + 15);
        int dx = x1 - x0 + 1;
        int dz = z1 - z0 + 1;
        int minY = region.minY();
        int height = region.maxY() - minY + 1;

        Map<BlockData, Integer> lookup = new HashMap<>();
        List<BlockData> palette = new ArrayList<>();
        int[] indices = new int[dx * dz * height];
        int k = 0;
        for (int y = minY; y <= region.maxY(); y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    BlockData data = snap.getBlockData(x & 15, y, z & 15);
                    Integer id = lookup.get(data);
                    if (id == null) {
                        id = palette.size();
                        lookup.put(data, id);
                        palette.add(data);
                    }
                    indices[k++] = id;
                }
            }
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes, 8192) {
            {
                def.setLevel(Deflater.BEST_SPEED);
            }
        })) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeInt(x0);
            out.writeInt(z0);
            out.writeInt(dx);
            out.writeInt(dz);
            out.writeInt(minY);
            out.writeInt(height);
            out.writeInt(palette.size());
            for (BlockData data : palette) out.writeUTF(data.getAsString());
            int width = widthFor(palette.size());
            out.writeByte(width);
            byte[] packed = new byte[indices.length * width];
            int p = 0;
            for (int id : indices) {
                if (width == 1) {
                    packed[p++] = (byte) id;
                } else if (width == 2) {
                    packed[p++] = (byte) (id >>> 8);
                    packed[p++] = (byte) id;
                } else {
                    packed[p++] = (byte) (id >>> 24);
                    packed[p++] = (byte) (id >>> 16);
                    packed[p++] = (byte) (id >>> 8);
                    packed[p++] = (byte) id;
                }
            }
            out.write(packed);
        }
        return bytes.toByteArray();
    }

    private static int widthFor(int paletteSize) {
        if (paletteSize <= 256) return 1;
        if (paletteSize <= 65536) return 2;
        return 4;
    }

    public static Decoded decode(byte[] data) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(data), 8192))) {
            if (in.readInt() != MAGIC) throw new IOException("Not an ArenaSaver snapshot");
            byte version = in.readByte();
            if (version != VERSION) throw new IOException("Unsupported snapshot version " + version);
            int x0 = in.readInt();
            int z0 = in.readInt();
            int dx = in.readInt();
            int dz = in.readInt();
            int minY = in.readInt();
            int height = in.readInt();
            int size = in.readInt();
            String[] palette = new String[size];
            for (int i = 0; i < size; i++) palette[i] = in.readUTF();
            int width = in.readUnsignedByte();
            byte[] packed = new byte[dx * dz * height * width];
            in.readFully(packed);
            return new Decoded(x0, z0, dx, dz, minY, height, palette, width, packed);
        }
    }

    public record Decoded(int x0, int z0, int dx, int dz, int minY, int height,
                          String[] palette, int width, byte[] packed) {

        public int index(int k) {
            int p = k * width;
            return switch (width) {
                case 1 -> packed[p] & 0xff;
                case 2 -> ((packed[p] & 0xff) << 8) | (packed[p + 1] & 0xff);
                default -> ((packed[p] & 0xff) << 24) | ((packed[p + 1] & 0xff) << 16)
                        | ((packed[p + 2] & 0xff) << 8) | (packed[p + 3] & 0xff);
            };
        }
    }
}
