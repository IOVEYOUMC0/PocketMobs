package dev.lone.pocketmobs.storage;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.CRC32;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * Single-server store. A record is either available (.mob) or exclusively held (.claim).
 * A crash can leave a claim after the entity entered the world. Never replay it on startup.
 */
public final class MobStore
{
    public static final int MAX_BYTES = 256 * 1024;
    private static final int MAGIC = 0x504D4F42; // PMOB
    private static final int VERSION = 1;
    // Big endian: magic, version, UUID, payload byte count, CRC32 of payload.
    private static final int HEADER_BYTES = 32;
    // Windows can open multiple rename handles before the first move completes.
    // Serialize transitions within a shard across store instances in this JVM.
    private static final Object[] SHARDS = new Object[256];
    static { Arrays.setAll(SHARDS, ignored -> new Object()); }
    private final Path directory;

    public MobStore(Path directory)
    {
        this.directory = Objects.requireNonNull(directory).toAbsolutePath().normalize();
    }

    private Path record(UUID id) throws IOException
    {
        if (id == null) throw new IOException("Missing mob ID");
        String name = id.toString();
        return directory.resolve(name.substring(0, 2)).resolve(name + ".mob");
    }

    private static Object shard(UUID id)
    {
        return SHARDS[(int) (id.getMostSignificantBits() >>> 56)];
    }

    public UUID save(byte[] data) throws IOException
    {
        if (data == null || data.length == 0 || data.length > MAX_BYTES)
            throw new IOException("Mob payload must be 1 to " + MAX_BYTES + " bytes");

        UUID id = UUID.randomUUID();
        Path available = record(id);
        Path parent = Files.createDirectories(available.getParent());
        Path temp = Files.createTempFile(parent, id + "-", ".tmp");
        try
        {
            ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + data.length);
            buffer.putInt(MAGIC).putInt(VERSION).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
            buffer.putInt(data.length).putInt(checksum(data)).put(data).flip();
            try (FileChannel file = FileChannel.open(temp, WRITE, NOFOLLOW_LINKS))
            {
                while (buffer.hasRemaining()) file.write(buffer);
                file.force(true);
            }
            synchronized (shard(id))
            {
                requireAbsent(parent.resolve(id + ".claim"));
                move(temp, available);
            }
            return id;
        }
        catch (IOException | RuntimeException failure)
        {
            try { Files.deleteIfExists(temp); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    /** A read is a snapshot only. A release must acquire a fresh exclusive claim. */
    public byte[] read(UUID id) throws IOException
    {
        Path available = record(id);
        synchronized (shard(id))
        {
            requireAbsent(available.resolveSibling(id + ".claim"));
            return load(available, id);
        }
    }

    public Snapshot snapshot(UUID id) throws IOException
    {
        return new Snapshot(id, read(id));
    }

    /** A cached item can only spend the exact record that was inspected. */
    public final class Snapshot
    {
        private final UUID id;
        private final byte[] bytes;

        private Snapshot(UUID id, byte[] bytes)
        {
            this.id = id;
            this.bytes = bytes;
        }

        public byte[] data() { return bytes.clone(); }

        public Claim claim() throws IOException
        {
            Claim claim = MobStore.this.claim(id);
            if (Arrays.equals(bytes, claim.data)) return claim;
            claim.close();
            throw new IOException("Mob record changed before release");
        }
    }

    public Claim claim(UUID id) throws IOException
    {
        Path available = record(id);
        Path held = available.resolveSibling(id + ".claim");
        Object lock = shard(id);
        synchronized (lock)
        {
            // Release the shard before dispatching any Bukkit events or creating mobs.
            move(available, held);
            try
            {
                return new Claim(lock, available, held, load(held, id));
            }
            catch (IOException | RuntimeException failure)
            {
                try { move(held, available); }
                catch (IOException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        }
    }

    private static void requireAbsent(Path file) throws IOException
    {
        // ATOMIC_MOVE may replace an existing target on some platforms.
        if (!Files.notExists(file, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(file.toString());
    }

    private static void move(Path source, Path target) throws IOException
    {
        requireAbsent(target);
        Files.move(source, target, ATOMIC_MOVE);
    }

    private static void readFully(FileChannel file, ByteBuffer buffer, UUID id) throws IOException
    {
        while (buffer.hasRemaining())
            if (file.read(buffer) < 0) throw new EOFException("Truncated mob record " + id);
    }

    private static int checksum(byte[] data)
    {
        CRC32 crc = new CRC32();
        crc.update(data);
        return (int) crc.getValue();
    }

    private static byte[] load(Path path, UUID id) throws IOException
    {
        try (FileChannel file = FileChannel.open(path, READ, NOFOLLOW_LINKS))
        {
            ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
            readFully(file, header, id);
            header.flip();
            if (header.getInt() != MAGIC || header.getInt() != VERSION)
                throw new IOException("Unknown mob record format " + id);
            if (header.getLong() != id.getMostSignificantBits() || header.getLong() != id.getLeastSignificantBits())
                throw new IOException("Mob record ID mismatch " + id);
            int size = header.getInt();
            int expected = header.getInt();
            if (size <= 0 || size > MAX_BYTES || file.size() != HEADER_BYTES + size)
                throw new IOException("Invalid mob record size " + id);

            byte[] data = new byte[size];
            readFully(file, ByteBuffer.wrap(data), id);
            if (checksum(data) != expected) throw new IOException("Mob record checksum mismatch " + id);
            return data;
        }
    }

    /** Close rolls back unless commit has started. Use in a try-with-resources block. */
    public static final class Claim implements AutoCloseable
    {
        private final Object lock;
        private final Path available;
        private final Path held;
        private final byte[] data;
        private boolean finished;

        private Claim(Object lock, Path available, Path held, byte[] data)
        {
            this.lock = lock;
            this.available = available;
            this.held = held;
            this.data = data;
        }

        public byte[] data()
        {
            return data.clone();
        }

        /** The entity already exists. Even a failed deletion must leave the record spent. */
        public void commit() throws IOException
        {
            synchronized (lock)
            {
                if (finished) throw new IOException("Mob claim already closed " + held.getFileName());
                finished = true;
                Files.delete(held);
            }
        }

        @Override
        public void close() throws IOException
        {
            synchronized (lock)
            {
                if (finished) return;
                finished = true;
                move(held, available);
            }
        }
    }
}
