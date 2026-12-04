package paradox.dl;
import java.io.*; import java.nio.ByteBuffer; import java.nio.channels.FileChannel; import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.AtomicLong;
/** v10.22: multi-core MP3. The decoded PCM is cut into frame-aligned segments and every segment is encoded by its own LAME instance on
 *  its own core, then the frames are joined in order. This is what makes MP3 conversion several times faster (LAME itself is one thread).
 *
 *  Why the joins are seamless: an MP3 frame k always covers input samples [k*1152 - delay, ...), so an encoder that starts at a sample that is a
 *  multiple of 1152 produces frames on the same grid as one continuous encoder. Each segment starts {@link #PRE} frames early (warm-up of the
 *  filter bank and psychoacoustic model, those frames are thrown away) and runs {@link #POST} frames late, and the bit reservoir is off so every
 *  frame is self-contained. The first segment's encoder also makes LAME's Info frame, which is rewritten at the end with the real totals
 *  (frame count, byte count, seek table, gapless padding, both CRCs), so players see exact duration and seek correctly.
 *  Pure Java + the JNI encoder: runs on a desktop JVM in module/test (mp3.sh). */
public final class Mp3Par {
  public interface Progress { void at(int percent); boolean cancelled(); }
  public static final int SPF=1152, PRE=8, POST=4, MIN_SECONDS_PER_WORKER=15;
  public static final class Failed extends IOException { Failed(String m){ super(m); } }

  /** Workers for this much audio: one per core (at most 8), but each with at least ~15 s of audio. */
  public static int workers(long samples, int rate){ int cores=Math.max(1, Runtime.getRuntime().availableProcessors()); long secs=samples/Math.max(1,rate);
    return (int)Math.max(1, Math.min(Math.min(cores, 8), secs/MIN_SECONDS_PER_WORKER)); }

  /** pcm: interleaved samples (16-bit, or 32-bit float when isFloat). Writes id3 + Info frame + audio frames to out. Returns the worker count used. */
  public static int encode(final File pcm, final int rate, final int ch, final boolean isFloat, final int kbps, final int quality, byte[] id3, File out, File work, int nw, final Progress p) throws IOException {
    final int frameBytes=(isFloat?4:2)*Math.max(1,ch); final long samples=pcm.length()/frameBytes; if (samples<=0) throw new Failed("no audio samples");
    final long blocks=(samples+SPF-1)/SPF; nw=(int)Math.max(1, Math.min(nw, blocks/(PRE+POST+8))); if (nw<1) nw=1;
    final long[] b=new long[nw+1]; for (int k=0;k<=nw;k++) b[k]=blocks*k/nw;
    final boolean parallel=nw>1; work.mkdirs(); final File[] parts=new File[nw]; final byte[][] info=new byte[1][]; final AtomicLong doneSamples=new AtomicLong();
    ExecutorService ex=Executors.newFixedThreadPool(nw, r -> { Thread t=new Thread(r,"paradox-mp3"); t.setPriority(Thread.NORM_PRIORITY); return t; });
    List<Future<?>> fs=new ArrayList<>(); final int fnw=nw;
    try {
      for (int k=0;k<nw;k++) { final int kk=k; parts[k]=new File(work, "seg"+k+".mp3");
        fs.add(ex.submit(new Callable<Void>(){ public Void call() throws Exception {
          long s0=Math.max(0, b[kk]-(kk==0? 0: PRE)), e0=Math.min(blocks, b[kk+1]+(kk==fnw-1? 0: POST));
          long from=s0*SPF, to=Math.min(samples, e0*SPF);
          long h=Mp3.nOpen2(rate, Math.max(1,Math.min(2,ch)), kbps, quality, (parallel? 1: 0) | (kk==0? 2: 0));
          if (h==0) throw new Failed("MP3 encoder can't take "+rate+" Hz / "+ch+" ch at "+kbps+" kbps");
          FileChannel in=new FileInputStream(pcm).getChannel(); OutputStream o=new BufferedOutputStream(new FileOutputStream(parts[kk]), 1<<20);
          try { int chunk=SPF*32; ByteBuffer d=ByteBuffer.allocateDirect(chunk*frameBytes); byte[] buf=new byte[chunk*5/4+7200];
            long pos=from; long kept0=b[kk]*SPF, kept1=Math.min(samples, b[kk+1]*SPF);
            while (pos<to) { if (p!=null && p.cancelled()) throw new InterruptedIOException("cancelled");
              int n=(int)Math.min(chunk, to-pos); d.clear(); d.limit(n*frameBytes); long at=pos*frameBytes; while (d.hasRemaining()) { int r=in.read(d, at+d.position()); if (r<0) throw new EOFException("PCM ended early"); }
              int m=Mp3.nEncode(h, d, 0, n*frameBytes, ch, isFloat, buf); if (m<0) throw new Failed("MP3 encoder error "+m); if (m>0) o.write(buf,0,m);
              long a0=Math.max(pos,kept0), a1=Math.min(pos+n,kept1); if (a1>a0 && p!=null) doneSamples.addAndGet(a1-a0);
              pos+=n; }
            int m=Mp3.nFlush(h, buf); if (m<0) throw new Failed("MP3 encoder error "+m); if (m>0) o.write(buf,0,m);
            if (kk==0) info[0]=Mp3.nInfoFrame(h);
          } finally { Mp3.nClose(h); in.close(); o.close(); }
          return null; } })); }
      long last=-1; while (true) { boolean all=true; for (Future<?> f: fs) if (!f.isDone()) all=false;
        if (p!=null) { int pc=(int)(doneSamples.get()*97/samples); if (pc!=last) { last=pc; p.at(pc); } if (p.cancelled()) { for (Future<?> f: fs) f.cancel(true); throw new InterruptedIOException("cancelled"); } }
        if (all) break; try { Thread.sleep(40); } catch (InterruptedException e){ throw new InterruptedIOException("cancelled"); } }
      for (Future<?> f: fs) { try { f.get(); } catch (ExecutionException e){ Throwable c=e.getCause(); if (c instanceof IOException) throw (IOException)c; throw new IOException(String.valueOf(c), c); } catch (InterruptedException e){ throw new InterruptedIOException("cancelled"); } }
    } finally { ex.shutdownNow(); }
    join(parts, b, nw, info[0], id3, out, samples);
    for (File f: parts) f.delete();
    if (p!=null) p.at(100);
    return nw; }

  /** Keeps each segment's own frames (global index in [b[k], b[k+1])), writes id3 + patched Info frame + frames. */
  static void join(File[] parts, long[] b, int nw, byte[] infoTpl, byte[] id3, File out, long samples) throws IOException {
    RandomAccessFile o=new RandomAccessFile(out,"rw"); o.setLength(0);
    try { if (id3!=null) o.write(id3); long infoAt=o.getFilePointer(); int infoLen= infoTpl!=null? infoTpl.length: 0; if (infoLen>0) o.write(new byte[infoLen]);
      OutputStream w=new BufferedOutputStream(new FileOutputStream(o.getFD()), 1<<20); long frames=0, bytes=0; int crc=0;
      for (int k=0;k<nw;k++) { long s0=Math.max(0, b[k]-(k==0? 0: PRE)); long keep0=b[k], keep1= k==nw-1? Long.MAX_VALUE: b[k+1];
        InputStream in=new BufferedInputStream(new FileInputStream(parts[k]), 1<<20); long idx=0; boolean skipInfo= k==0 && infoLen>0; byte[] hdr=new byte[4]; byte[] fb=new byte[8192];
        try { while (true) { int r=readFully(in, hdr, 4); if (r==0) break; if (r<4) throw new Failed("segment "+k+": cut frame");
            int len=frameLen(hdr); if (len<=4) throw new Failed("segment "+k+": bad MP3 frame header");
            if (fb.length<len) fb=new byte[len]; System.arraycopy(hdr,0,fb,0,4); if (readFully(in, fb, 4, len-4)!=len-4) throw new Failed("segment "+k+": cut frame");
            if (skipInfo) { skipInfo=false; continue; }
            long g=s0+idx; idx++;
            if (g>=keep0 && g<keep1) { w.write(fb,0,len); frames++; bytes+=len; crc=crc16(crc, fb, 0, len); } }
        } finally { in.close(); }
        long want= k==nw-1? -1: b[k+1]-b[k]; if (want>=0 && idx< (b[k+1]-s0)) throw new Failed("segment "+k+" made too few frames"); }
      w.flush();
      if (infoLen>0) { patchInfo(infoTpl, frames, infoLen+bytes, samples, crc); o.seek(infoAt); o.write(infoTpl); }
    } finally { o.close(); } }

  static int readFully(InputStream in, byte[] b, int n) throws IOException { return readFully(in, b, 0, n); }
  static int readFully(InputStream in, byte[] b, int off, int n) throws IOException { int got=0; while (got<n) { int r=in.read(b, off+got, n-got); if (r<0) break; got+=r; } return got; }

  static final int[] BR1={0,32,40,48,56,64,80,96,112,128,160,192,224,256,320,0}, BR2={0,8,16,24,32,40,48,56,64,80,96,112,128,144,160,0}, SR={44100,48000,32000,0};
  /** Length of a Layer III frame from its 4-byte header, or -1. */
  static int frameLen(byte[] h){ int b0=h[0]&255, b1=h[1]&255, b2=h[2]&255; if (b0!=0xFF || (b1&0xE0)!=0xE0) return -1; int ver=(b1>>3)&3, layer=(b1>>1)&3; if (ver==1 || layer!=1) return -1;
    int bi=b2>>4, si=(b2>>2)&3, pad=(b2>>1)&1; if (bi==0 || bi==15 || si==3) return -1; int sr=SR[si]>>(ver==3? 0: ver==2? 1: 2); int br=(ver==3? BR1: BR2)[bi]*1000;
    return (ver==3? 144*br/sr: 72*br/sr)+pad; }

  /** Rewrites the Xing/Info + LAME tag fields of LAME's own Info frame for the joined stream (offsets per the LAME tag spec). */
  static void patchInfo(byte[] f, long frames, long totalBytes, long samples, int musicCrc){
    int xo=-1; for (int i=4;i+4<=Math.min(f.length,64);i++) if ((f[i]=='I'&&f[i+1]=='n'&&f[i+2]=='f'&&f[i+3]=='o')||(f[i]=='X'&&f[i+1]=='i'&&f[i+2]=='n'&&f[i+3]=='g')) { xo=i; break; }
    if (xo<0) return; int flags=be(f,xo+4,4); int q=xo+8;
    if ((flags&1)!=0) { put(f,q,4,frames); q+=4; } if ((flags&2)!=0) { put(f,q,4,totalBytes); q+=4; }
    if ((flags&4)!=0) { for (int i=0;i<100;i++) f[q+i]=(byte)Math.min(255, (int)(i*256L/100)); q+=100; } if ((flags&8)!=0) q+=4;
    if (q+36>f.length || f[q]!='L' || f[q+1]!='A' || f[q+2]!='M' || f[q+3]!='E') return;   // no LAME extension: Xing fields are enough
    int delay=((f[q+21]&255)<<4)|((f[q+22]&255)>>4); long pad=frames*SPF-delay-samples; if (pad<0) pad=0; if (pad>4095) pad=4095;
    f[q+22]=(byte)((f[q+22]&0xF0)|((pad>>8)&0x0F)); f[q+23]=(byte)(pad&255);
    put(f,q+28,4,totalBytes); put(f,q+32,2,musicCrc&0xFFFF); put(f,q+34,2,crc16(0,f,0,q+34)&0xFFFF); }
  static int be(byte[] f,int o,int n){ int v=0; for (int i=0;i<n;i++) v=(v<<8)|(f[o+i]&255); return v; }
  static void put(byte[] f,int o,int n,long v){ for (int i=n-1;i>=0;i--) { f[o+i]=(byte)(v&255); v>>>=8; } }
  static final int[] CRC=new int[256]; static { for (int i=0;i<256;i++){ int c=i; for (int k=0;k<8;k++) c= (c&1)!=0? (c>>>1)^0xA001: c>>>1; CRC[i]=c; } }
  /** CRC-16 as LAME computes it for the LAME tag (reflected 0x8005, init 0). */
  static int crc16(int crc, byte[] b, int off, int len){ for (int i=off;i<off+len;i++) crc=(crc>>>8)^CRC[(crc^b[i])&255]; return crc&0xFFFF; }
}
