package dev.lone.pocketmobs;

import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class MobDataCodecTest
{
    private static final String ID = "minecraft:pig";
    private static final String OLD = "{id:'minecraft:pig',ArmorItems:[],HandItems:[],Health:5.5f,CustomName:'中文'}";

    private static byte[] oldBytes() throws IOException
    {
        return MobDataCodec.encodeAt(MobDataCodec.legacy(OLD, ID, 4325), 2056.5, 90, -1032.5);
    }

    private static boolean valid(byte[] data, String type, int version)
    {
        return MobDataCodec.decode(data, type, version) != null;
    }

    @Test
    void convertsUnversionedEquipmentFormatAndPreservesTags() throws IOException
    {
        byte[] bytes = oldBytes();
        assertTrue(valid(bytes, ID, 4189));
        var tag = BinaryTagIO.reader().read(new ByteArrayInputStream(bytes), BinaryTagIO.Compression.GZIP);
        assertEquals(4189, tag.getInt("DataVersion"));
        assertEquals("中文", tag.getString("CustomName"));
        assertEquals(5.5f, tag.getFloat("Health"));
        assertEquals(2056.5, tag.getList("Pos").getDouble(0));
        assertEquals(90, tag.getList("Pos").getDouble(1));
        assertEquals(-1032.5, tag.getList("Pos").getDouble(2));
    }

    @Test
    void onlyPatchesTheKnownLegacySchema() throws IOException
    {
        assertEquals(4325, MobDataCodec.legacy("{id:'minecraft:pig',equipment:{}}", ID, 4325).getInt("DataVersion"));
        assertEquals(4325, MobDataCodec.legacy("{id:'minecraft:pig',CustomName:'ArmorItems HandItems'}", ID, 4325)
                .getInt("DataVersion"));
        assertThrows(IOException.class, () -> MobDataCodec.legacy(OLD, "minecraft:cow", 4325));
        assertThrows(IOException.class, () -> MobDataCodec.legacy(OLD.replace("}", ",Passengers:[]}"), ID, 4325));
        assertThrows(IOException.class, () -> MobDataCodec.legacy(OLD.replace("}", ",DataVersion:9999}"), ID, 4325));
        assertEquals(4190, MobDataCodec.legacy(OLD.replace("}", ",DataVersion:4190}"), ID, 4325).getInt("DataVersion"));
    }

    @Test
    void nativeDataMustMatchBothTypeAndVersion() throws IOException
    {
        byte[] bytes = oldBytes();
        assertFalse(valid(bytes, "minecraft:horse", 4189));
        assertFalse(valid(bytes, ID, 4190));
        assertFalse(valid(bytes, ID, 0));
        assertFalse(valid(null, ID, 4189));
        assertFalse(valid(new byte[0], ID, 4189));
        assertFalse(valid(new byte[Constants.MAX_DATA_SIZE + 1], ID, 4189));
    }

    @Test
    void rejectIncompleteAndCorruptGzip() throws IOException
    {
        byte[] bytes = oldBytes();
        assertFalse(valid(Arrays.copyOf(bytes, bytes.length - 1), ID, 4189));
        bytes[bytes.length - 8] ^= 1;
        assertFalse(valid(bytes, ID, 4189));
    }

    @Test
    void compressedLimitAloneIsInsufficient() throws IOException
    {
        var tag = CompoundBinaryTag.builder().putString("id", ID).putInt("DataVersion", 4189)
                .putByteArray("payload", new byte[Constants.MAX_UNCOMPRESSED_SIZE + 1]).build();
        var out = new ByteArrayOutputStream();
        BinaryTagIO.writer().write(tag, out, BinaryTagIO.Compression.GZIP);
        assertTrue(out.size() < Constants.MAX_DATA_SIZE);
        assertFalse(valid(out.toByteArray(), ID, 4189));
    }
}
