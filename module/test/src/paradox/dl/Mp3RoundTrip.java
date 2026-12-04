package paradox.dl;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** Drives the real LAME bridge (host build of libparadoxmp3.so) the way ToMp3 does after MediaCodec decoding.
 *  v10.22: by default through Mp3Par (the PCM file split across -Dworkers encoders, default 4) — the path the app uses;
 *  -Dworkers=0 uses the single streaming Mp3.Encoder (the fallback path).
 *  args: pcmFile rate channels float(0|1) out.mp3 kbps title artist [cover.jpg] */
public class Mp3RoundTrip {
  public static void main(String[] a) throws Exception {
    int rate=Integer.parseInt(a[1]), ch=Integer.parseInt(a[2]); boolean fl=a[3].equals("1");
    byte[] cover= a.length>8? Files.readAllBytes(Paths.get(a[8])): null; int kbps=Integer.parseInt(a[5]);
    if (!Mp3.load()) throw new IOException("load failed: "+Mp3.loadError);
    int workers=Integer.getInteger("workers", 4); byte[] tag=Id3.tag(a[6], a[7], null, cover);
    long t0=System.nanoTime(); int frame=(fl?4:2)*ch;
    if (workers>0) {
      File out=new File(a[4]); int n=Mp3Par.encode(new File(a[0]), rate, ch, fl, kbps, Mp3.QUALITY, tag, out, new File(out.getPath()+".work"), workers, null);
      System.out.println("encoded "+new File(a[0]).length()/frame+" samples in "+(System.nanoTime()-t0)/1_000_000+" ms with "+n+" encoders ("+Mp3.nVersion()+")");
      return; }
    byte[] pcm=Files.readAllBytes(Paths.get(a[0]));
    Mp3.Encoder e=new Mp3.Encoder(new File(a[4]), rate, ch, kbps, tag);
    int chunk=frame*4096; ByteBuffer d=ByteBuffer.allocateDirect(chunk+64);
    for (int off=0; off<pcm.length; off+=chunk){ int n=Math.min(chunk, pcm.length-off); d.clear(); d.position(16); d.put(pcm, off, n); e.pcm(d, 16, n, ch, fl); }   // non-zero offset like MediaCodec's BufferInfo.offset
    e.finish();
    System.out.println("encoded "+pcm.length/frame+" samples in "+(System.nanoTime()-t0)/1_000_000+" ms with 1 encoder ("+Mp3.nVersion()+")");
  }
}
