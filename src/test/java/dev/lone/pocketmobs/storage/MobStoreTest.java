package dev.lone.pocketmobs.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class MobStoreTest
{
    @TempDir Path root;
    private final byte[] item = {1, 3, 9, 27};

    private Path file(UUID id, String extension)
    {
        return root.resolve(id.toString().substring(0, 2)).resolve(id + extension);
    }

    @Test
    void reloadRollbackAndCommitArePersistent() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        assertEquals(4, id.version());
        assertArrayEquals(item, new MobStore(root).read(id));
        try (var claim = store.claim(id))
        {
            assertArrayEquals(item, claim.data());
            assertFalse(Files.exists(file(id, ".mob")));
            assertThrows(IOException.class, () -> store.read(id));
            assertThrows(IOException.class, () -> store.claim(id));
        }
        try (var claim = new MobStore(root).claim(id))
        {
            assertArrayEquals(item, claim.data());
            claim.commit();
            assertThrows(IOException.class, claim::commit);
        }
        assertThrows(IOException.class, () -> new MobStore(root).claim(id));
        assertThrows(IOException.class, () -> store.read(id));
        try (var entries = Files.list(file(id, ".mob").getParent()))
        {
            assertEquals(0, entries.count());
        }
    }

    @Test
    void abandonedClaimStaysUnavailableEvenIfAnOldCopyAppears() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        Path available = file(id, ".mob");
        Path held = file(id, ".claim");
        Files.move(available, held);
        MobStore restart = new MobStore(root);
        assertThrows(IOException.class, () -> restart.read(id));
        assertThrows(IOException.class, () -> restart.claim(id));
        Files.copy(held, available);
        assertThrows(IOException.class, () -> restart.read(id));
        assertThrows(IOException.class, () -> restart.claim(id));
        assertTrue(Files.exists(held));
    }

    @Test
    void failedCommitNeverRollsBack() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        Path held = file(id, ".claim");
        try (var claim = store.claim(id))
        {
            // Make deletion fail portably, including on systems where read-only files are deletable.
            Files.move(held, root.resolve("pending"));
            Files.createDirectory(held);
            Files.move(root.resolve("pending"), held.resolve("record"));
            assertThrows(IOException.class, claim::commit);
        }
        assertTrue(Files.isDirectory(held));
        assertFalse(Files.exists(file(id, ".mob")));
        assertThrows(IOException.class, () -> new MobStore(root).claim(id));
    }

    @Test
    void failedRollbackDoesNotOverwriteAnExistingRecord() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        MobStore.Claim claim = store.claim(id);
        Path available = file(id, ".mob");
        Files.writeString(available, "conflict");
        assertThrows(IOException.class, claim::close);
        assertEquals("conflict", Files.readString(available));
        assertTrue(Files.isRegularFile(file(id, ".claim")));
        assertThrows(IOException.class, () -> store.read(id));
    }

    @Test
    void rejectsMissingCorruptTruncatedOversizedAndSwappedRecords() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        Path available = file(id, ".mob");
        byte[] original = Files.readAllBytes(available);
        Files.delete(available);
        assertThrows(IOException.class, () -> store.read(id));
        assertThrows(IOException.class, () -> store.claim(id));
        for (int offset : new int[]{0, 4, 8, 16, 24, 28, 32})
        {
            byte[] corrupt = original.clone();
            corrupt[offset] ^= 1;
            reject(store, id, corrupt);
        }
        reject(store, id, Arrays.copyOf(original, 12));
        reject(store, id, Arrays.copyOf(original, original.length - 1));
        reject(store, id, Arrays.copyOf(original, original.length + 1));
        reject(store, id, ByteBuffer.wrap(original.clone()).putInt(24, Integer.MAX_VALUE).array());
        reject(store, id, Files.readAllBytes(file(store.save(item), ".mob")));
    }

    private void reject(MobStore store, UUID id, byte[] bytes) throws IOException
    {
        Path available = file(id, ".mob");
        Files.write(available, bytes);
        assertThrows(IOException.class, () -> store.read(id));
        assertThrows(IOException.class, () -> store.claim(id));
        assertArrayEquals(bytes, Files.readAllBytes(available));
        assertFalse(Files.exists(file(id, ".claim")));
    }

    @Test
    void enforcesLimitsBeforeWritingAndReportsStorageErrors() throws IOException
    {
        MobStore store = new MobStore(root);
        assertThrows(IOException.class, () -> store.save(null));
        assertThrows(IOException.class, () -> store.save(new byte[0]));
        assertThrows(IOException.class, () -> store.save(new byte[256 * 1024 + 1]));
        byte[] largest = new byte[256 * 1024];
        assertArrayEquals(largest, store.read(store.save(largest)));
        Path occupied = Files.write(root.resolve("occupied"), item);
        assertThrows(IOException.class, () -> new MobStore(occupied).save(item));
        assertArrayEquals(item, Files.readAllBytes(occupied));
    }

    @Test
    void changedSnapshotCannotSpendReplacement() throws IOException
    {
        MobStore store = new MobStore(root);
        UUID id = store.save(item);
        MobStore.Snapshot snapshot = store.snapshot(id);
        snapshot.data()[0] = 0;
        assertArrayEquals(item, snapshot.data());
        byte[] changed = {4, 5};
        byte[] record = Files.readAllBytes(file(store.save(changed), ".mob"));
        ByteBuffer.wrap(record).putLong(8, id.getMostSignificantBits()).putLong(16, id.getLeastSignificantBits());
        Files.write(file(id, ".mob"), record);
        assertThrows(IOException.class, snapshot::claim);
        assertArrayEquals(changed, store.read(id));
        try (var claim = store.snapshot(id).claim()) { claim.commit(); }
        assertThrows(IOException.class, snapshot::claim);
    }

    @Test
    void concurrentClaimantsHaveExactlyOneWinner() throws Exception
    {
        UUID id = new MobStore(root).save(item);
        int workers = 12;
        CountDownLatch start = new CountDownLatch(1);
        var futures = new ArrayList<Future<MobStore.Claim>>();
        try (var executor = Executors.newFixedThreadPool(workers))
        {
            for (int i = 0; i < workers; i++)
                futures.add(executor.submit(() -> {
                    start.await();
                    try { return new MobStore(root).claim(id); }
                    catch (IOException denied) { return null; }
                }));
            start.countDown();
            int successes = 0;
            for (var future : futures)
            {
                try (var claim = future.get(10, TimeUnit.SECONDS))
                {
                    if (claim == null) continue;
                    assertArrayEquals(item, claim.data());
                    claim.commit();
                    successes++;
                }
            }
            assertEquals(1, successes);
            assertThrows(IOException.class, () -> new MobStore(root).claim(id));
        }
    }
}
