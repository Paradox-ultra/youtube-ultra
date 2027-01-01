package paradox.dl;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Automated reliability & performance-regression tests for Watch Later, Queue, SeenShorts, Resolve, and TranscriptRepo. */
public class PerfReliabilityTest {
  static int pass, fail;
  static void check(boolean ok, String what) {
    if (ok) pass++;
    else { fail++; System.out.println("FAIL: " + what); }
  }

  static void deleteRec(File f) {
    File[] fs = f.listFiles();
    if (fs != null) for (File c : fs) deleteRec(c);
    f.delete();
  }

  public static void main(String[] args) throws Exception {
    Path tmp = Files.createTempDirectory("ytultra_perf_rel_");
    try {
      // 1. QueueStore.validId edge cases
      check(QueueStore.validId("dQw4w9WgXcQ"), "validId accepts standard 11-char id");
      check(QueueStore.validId("aA0-_zZ9-_1"), "validId accepts dash/underscore/digits");
      check(!QueueStore.validId(null), "validId rejects null");
      check(!QueueStore.validId(""), "validId rejects empty");
      check(!QueueStore.validId("short"), "validId rejects short");
      check(!QueueStore.validId("toolong12345"), "validId rejects 12 chars");
      check(!QueueStore.validId("bad!char123"), "validId rejects !");
      check(!QueueStore.validId("space id123"), "validId rejects space");

      // 2. QueueStore Snapshot, isLoaded, version monotonicity, setTitle change detection
      File qDir = Files.createTempDirectory(tmp, "qs_").toFile();
      QueueStore qs = new QueueStore(qDir);
      check(!qs.isLoaded(), "QueueStore starts unloaded");
      QueueStore.Snapshot s0 = qs.snapshot(QueueStore.LATER);
      check(qs.isLoaded() && s0.entries.isEmpty() && s0.laterSize == 0 && s0.queueSize == 0, "empty Watch later snapshot loads cleanly");
      long v0 = s0.version;
      check(qs.add(QueueStore.LATER, "aaaaaaaaaaa", "First", "ChanA"), "Watch later insert succeeds");
      check(!qs.add(QueueStore.LATER, "aaaaaaaaaaa", "Dup", "ChanA"), "Watch later duplicate click rejected");
      QueueStore.Snapshot s1 = qs.snapshot(QueueStore.LATER);
      check(s1.laterSize == 1 && s1.version > v0, "snapshot reflects insert and bumps version");
      check(!qs.setTitle(QueueStore.LATER, "aaaaaaaaaaa", "First", "ChanA"), "setTitle returns false when unchanged");
      check(qs.setTitle(QueueStore.LATER, "aaaaaaaaaaa", "First Updated", "ChanA"), "setTitle returns true when changed");
      check(qs.all(QueueStore.LATER).get(0).title.equals("First Updated"), "updated title persisted in memory");

      // 3. Restart persistence
      QueueStore qs2 = new QueueStore(qDir);
      QueueStore.Snapshot s2 = qs2.snapshot(QueueStore.LATER);
      check(s2.laterSize == 1 && s2.entries.get(0).title.equals("First Updated"), "Watch later survives restart");
      check(qs2.remove(QueueStore.LATER, "aaaaaaaaaaa"), "Watch later deletion succeeds");
      check(!qs2.remove(QueueStore.LATER, "aaaaaaaaaaa"), "double delete returns false");
      check(new QueueStore(qDir).size(QueueStore.LATER) == 0, "deletion persisted across restart");

      // 4. Concurrent Watch Later additions (no duplicates, no lost writes)
      File cDir = Files.createTempDirectory(tmp, "conc_").toFile();
      final QueueStore cqs = new QueueStore(cDir);
      ExecutorService pool = Executors.newFixedThreadPool(4);
      final CountDownLatch start = new CountDownLatch(1);
      final AtomicInteger addedCount = new AtomicInteger();
      List<Future<?>> futs = new ArrayList<>();
      for (int i = 0; i < 20; i++) {
        final String id = String.format(Locale.US, "conc%07d", i % 10); // 10 unique ids, each submitted twice concurrently
        futs.add(pool.submit(() -> {
          try { start.await(); } catch (InterruptedException ignored) {}
          if (cqs.add(QueueStore.LATER, id, "Title " + id, "Chan")) addedCount.incrementAndGet();
        }));
      }
      start.countDown();
      for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
      pool.shutdownNow();
      check(addedCount.get() == 10 && cqs.size(QueueStore.LATER) == 10, "concurrent add deduplicates strictly (" + addedCount.get() + ")");
      check(new QueueStore(cDir).size(QueueStore.LATER) == 10, "concurrent adds all persisted cleanly");

      // 5. SeenShorts.validLine edge cases
      check(SeenShorts.validLine("abcdef"), "validLine accepts 6 chars");
      check(SeenShorts.validLine("0123456789abcdefghij"), "validLine accepts 20 chars");
      check(!SeenShorts.validLine("abcde"), "validLine rejects 5 chars");
      check(!SeenShorts.validLine("0123456789abcdefghijk"), "validLine rejects 21 chars");
      check(!SeenShorts.validLine("bad line!!"), "validLine rejects invalid chars");

      // 6. Resolve.videoId fast path & URL parsing
      check("dQw4w9WgXcQ".equals(Resolve.videoId("dQw4w9WgXcQ")), "bare id fast path");
      check("dQw4w9WgXcQ".equals(Resolve.videoId("  dQw4w9WgXcQ  ")), "trimmed bare id fast path");
      check("dQw4w9WgXcQ".equals(Resolve.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12")), "watch url");
      check("AbCdEf01234".equals(Resolve.videoId("https://youtu.be/AbCdEf01234")), "youtu.be url");
      check("XyZ_1234567".equals(Resolve.videoId("https://www.youtube.com/shorts/XyZ_1234567")), "shorts url");
      check(Resolve.videoId(null) == null, "null url returns null");

      // 7. TranscriptRepo in-flight dedup & non-caching of errors
      TranscriptRepo.clearCache();
      final AtomicInteger calls = new AtomicInteger();
      final TranscriptRepo.TextHttp origHttp = TranscriptRepo.textHttp;
      try {
        TranscriptRepo.textHttp = (url, headers) -> {
          int n = calls.incrementAndGet();
          try { Thread.sleep(120); } catch (InterruptedException ignored) {}
          throw new IOException("simulated timeout #" + n);
        };
        final CountDownLatch done = new CountDownLatch(2);
        final TranscriptRepo.Result[] out = new TranscriptRepo.Result[2];
        TranscriptRepo.loadAsync("dedupTest01", null, false, r -> { out[0] = r; done.countDown(); });
        TranscriptRepo.loadAsync("dedupTest01", null, false, r -> { out[1] = r; done.countDown(); });
        check(done.await(10, TimeUnit.SECONDS), "concurrent transcript requests both complete");
        check(out[0] != null && out[0].status == TranscriptRepo.Status.ERROR, "error result returned to caller 1");
        check(out[1] != null && out[1].status == TranscriptRepo.Status.ERROR, "error result returned to caller 2");
        check(TranscriptRepo.getCached("dedupTest01") == null, "error result is not cached");
      } finally {
        TranscriptRepo.textHttp = origHttp;
        TranscriptRepo.clearCache();
      }

      // 8. Resolve.CACHE LRU behavior (retains recent entries past old 16-entry cliff)
      synchronized (Resolve.CACHE) {
        Resolve.CACHE.clear();
        for (int i = 0; i < 20; i++) {
          Resolve.CACHE.put("k" + i, new Object[]{System.nanoTime() / 1000000L, null});
        }
        check(Resolve.CACHE.size() == 20, "Resolve.CACHE grows smoothly to 20 without wipe");
        for (int i = 20; i < 40; i++) {
          Resolve.CACHE.put("k" + i, new Object[]{System.nanoTime() / 1000000L, null});
        }
        check(Resolve.CACHE.size() == 32 && !Resolve.CACHE.containsKey("k0") && Resolve.CACHE.containsKey("k39"),
            "Resolve.CACHE evicts oldest LRU entry at cap 32");
        Resolve.CACHE.clear();
      }

      // 9. QueueRun.NET saturation must NEVER block QueueRun.IO local store loads (v10.28 head-of-line fix)
      {
        final CountDownLatch releaseNet = new CountDownLatch(1);
        final CountDownLatch netStarted = new CountDownLatch(2);
        for (int i = 0; i < 2; i++) {
          QueueRun.NET.execute(() -> {
            netStarted.countDown();
            try { releaseNet.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
          });
        }
        check(netStarted.await(2, TimeUnit.SECONDS), "both QueueRun.NET workers occupied");
        final CountDownLatch ioDone = new CountDownLatch(1);
        long t0 = System.nanoTime();
        QueueRun.IO.execute(() -> {
          qs.snapshot(QueueStore.LATER);
          ioDone.countDown();
        });
        boolean completedFast = ioDone.await(1, TimeUnit.SECONDS);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        releaseNet.countDown();
        check(completedFast && elapsedMs < 1000, "QueueRun.IO snapshot load completes immediately while QueueRun.NET is saturated (" + elapsedMs + "ms)");
      }

      // 10. QueueRun.meta handles null/empty video IDs safely without network calls
      {
        String[] mNull = QueueRun.meta(null);
        String[] mEmpty = QueueRun.meta("");
        check(mNull != null && mNull.length == 2 && mNull[0] == null && mNull[1] == null, "QueueRun.meta(null) returns {null,null}");
        check(mEmpty != null && mEmpty.length == 2 && mEmpty[0] == null && mEmpty[1] == null, "QueueRun.meta(\"\") returns {null,null}");
      }

      // 11. Rapid concurrent Watch Later add/remove/snapshot/reload (no deadlock, persists across reload)
      {
        QueueStore cqs2 = new QueueStore(Files.createTempDirectory(tmp, "conc").toFile());
        final CountDownLatch start2 = new CountDownLatch(1);
        final CountDownLatch allDone = new CountDownLatch(4);
        final AtomicInteger errors = new AtomicInteger();
        for (int t = 0; t < 2; t++) {
          final int tid = t;
          new Thread(() -> {
            try {
              start2.await();
              for (int i = 0; i < 15; i++) {
                String id = String.format("WlTest%02d_%02d", tid, i);
                cqs2.add(QueueStore.LATER, id, "Title " + i, "Ch");
                if (i % 3 == 0) cqs2.remove(QueueStore.LATER, id);
              }
            } catch (Throwable ex) { errors.incrementAndGet(); }
            finally { allDone.countDown(); }
          }).start();
        }
        for (int t = 0; t < 2; t++) {
          new Thread(() -> {
            try {
              start2.await();
              for (int i = 0; i < 20; i++) {
                QueueStore.Snapshot sn = cqs2.snapshot(QueueStore.LATER);
                if (sn.laterSize != sn.entries.size()) errors.incrementAndGet();
              }
            } catch (Throwable ex) { errors.incrementAndGet(); }
            finally { allDone.countDown(); }
          }).start();
        }
        start2.countDown();
        check(allDone.await(10, TimeUnit.SECONDS), "concurrent QueueStore add/remove/snapshot finished without deadlock");
        check(errors.get() == 0, "concurrent QueueStore operations had zero errors/inconsistencies");
        int beforeReload = cqs2.size(QueueStore.LATER);
        cqs2.reload();
        check(cqs2.size(QueueStore.LATER) == beforeReload && beforeReload == 20, "concurrent QueueStore state persists across reload (" + beforeReload + ")");
      }

      System.out.println("PerfReliabilityTest: " + pass + " passed, " + fail + " failed");
      if (fail > 0) System.exit(1);
    } finally {
      deleteRec(tmp.toFile());
    }
  }
}
