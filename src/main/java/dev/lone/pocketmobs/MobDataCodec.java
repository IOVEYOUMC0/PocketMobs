package dev.lone.pocketmobs;

import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.DoubleBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.TagStringIO;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Validate the native format and bridge legacy 2.0 / 1.21.4 SNBT. */
final class MobDataCodec
{
    private static final int DATA_VERSION_1_21_4 = 4189;
    private static final BinaryTagIO.Reader READER = BinaryTagIO.reader(Constants.MAX_UNCOMPRESSED_SIZE);

    private MobDataCodec() {}

    // Paper reads trusted bytes with an unlimited NBT budget. The item may have come
    // from a different server. Reading through EOF also checks the gzip CRC.
    static CompoundBinaryTag decode(byte[] bytes, String id, int version)
    {
        if (bytes == null || bytes.length == 0 || bytes.length > Constants.MAX_DATA_SIZE || version <= 0) return null;
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes))))
        {
            CompoundBinaryTag tag = READER.read((DataInput) input);
            return input.read() < 0 && id.equals(tag.getString("id")) && tag.getInt("DataVersion") == version
                    && tag.get("Passengers") == null ? tag : null;
        }
        catch (IOException | RuntimeException e)
        {
            return null;
        }
    }

    static CompoundBinaryTag legacy(String snbt, String expectedId, int currentVersion) throws IOException
    {
        CompoundBinaryTag tag = TagStringIO.tagStringIO().asCompound(snbt);
        if (!expectedId.equals(tag.getString("id")) || tag.get("Passengers") != null)
            throw new IOException("Legacy mob type or passengers do not match");

        // 1.21.4 always wrote both lists, including for unequipped mobs. Modern
        // unversioned snapshots can only be interpreted in the current schema.
        if (tag.get("DataVersion") == null)
        {
            boolean oldEquipment = tag.get("ArmorItems") != null && tag.get("HandItems") != null;
            tag = tag.putInt("DataVersion", oldEquipment ? DATA_VERSION_1_21_4 : currentVersion);
        }
        int version = tag.getInt("DataVersion");
        if (version <= 0 || version > currentVersion) throw new IOException("Unsupported entity version");
        return tag;
    }

    // Detached entities are already region-checked by Folia before spawnAt. Point
    // the detached entity at the release region before invoking any entity methods.
    static byte[] encodeAt(CompoundBinaryTag tag, double x, double y, double z) throws IOException
    {
        ListBinaryTag position = ListBinaryTag.listBinaryTag(BinaryTagTypes.DOUBLE, List.of(
                DoubleBinaryTag.doubleBinaryTag(x), DoubleBinaryTag.doubleBinaryTag(y), DoubleBinaryTag.doubleBinaryTag(z)));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BinaryTagIO.writer().write(tag.put("Pos", position), bytes, BinaryTagIO.Compression.GZIP);
        return bytes.toByteArray();
    }
}
