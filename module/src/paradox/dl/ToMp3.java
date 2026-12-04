package paradox.dl;
import android.media.*; import android.os.Build; import java.io.*; import java.nio.ByteBuffer;
/** Decodes the downloaded audio stream (Opus/WebM or AAC/M4A) with the phone's MediaCodec and encodes it to MP3 with LAME. */
public final class ToMp3 {
  public interface Progress { void at(int percent); boolean cancelled(); }
  /** Thrown with a message that is shown to the user as-is. */
  public static final class Failed extends IOException { public Failed(String m){ super(m); } public Failed(String m, Throwable c){ super(m, c); } }
  static final long STALL_MS=20000;
  /** Speed (v10.22): the audio is decoded once to a PCM file in the app's cache (fast: MediaCodec, input and output drained without waiting),
   *  then encoded by {@link Mp3Par} on all cores. When there's no room for the PCM file, or the parallel encoder fails, it falls back to the
   *  v10.21 one-thread streaming encoder. id3 is asked for only at the end, so the cover download never holds up the conversion. */
  public static void convert(String src, File out, int kbps, java.util.concurrent.Callable<byte[]> id3, long durationUs, final Progress p) throws IOException {
    if (!Mp3.load()) throw new Failed("MP3 conversion failed: the MP3 encoder is missing for this phone's CPU");
    File dir=out.getAbsoluteFile().getParentFile(); final File pcm=new File(dir, "pcm.raw"); boolean ok=false;
    try {
      final int[] fmt={0,0,0};   // rate, channels, float
      final java.nio.channels.FileChannel[] fc={null};
      boolean room=true;
      try { long est= durationUs>0? (durationUs/1000000L+2)*48000L*2*4: 0; if (est>0 && dir.getUsableSpace()>0 && dir.getUsableSpace()<est+(64L<<20)) room=false; } catch (Throwable t){}
      if (room) {
        fc[0]=new FileOutputStream(pcm).getChannel();
        try { decode(src, durationUs, p, 25, new Sink(){ public void pcm(ByteBuffer b, int off, int size, int rate, int ch, boolean fl) throws IOException {
              if (fmt[0]==0) { fmt[0]=rate; fmt[1]=ch; fmt[2]=fl?1:0; } else if (fmt[0]!=rate || fmt[1]!=ch || (fmt[2]==1)!=fl) throw new Failed("MP3 conversion failed: the audio format changed midway");
              ByteBuffer d=b.duplicate(); d.position(off); d.limit(off+size); while (d.hasRemaining()) fc[0].write(d); } });
        } finally { fc[0].close(); }
        if (fmt[0]==0) throw new Failed("MP3 conversion failed: the download had no audio samples");
        byte[] tag=id3(id3); long t0=System.currentTimeMillis();
        Mp3Par.Progress pp= p==null? null: new Mp3Par.Progress(){ public void at(int pc){ p.at(Math.min(99, 25+pc*74/100)); } public boolean cancelled(){ return p.cancelled(); } };
        try { int n=Mp3Par.encode(pcm, fmt[0], fmt[1], fmt[2]==1, kbps, Mp3.QUALITY, tag, out, new File(dir,"mp3par"), Mp3Par.workers(pcm.length()/((fmt[2]==1?4:2)*Math.max(1,fmt[1])), fmt[0]), pp);
          android.util.Log.i("ParadoxDL", "MP3 "+kbps+"k: "+n+" encoders, "+(System.currentTimeMillis()-t0)+" ms"); }
        catch (InterruptedIOException e){ throw e; }
        catch (IOException e){ android.util.Log.w("ParadoxDL","parallel MP3 failed, one encoder instead",e); encodeFile(pcm, fmt[0], fmt[1], fmt[2]==1, kbps, tag, out, p); }
      } else {
        final Mp3.Encoder[] enc={null}; final byte[][] tag={null};
        try { decode(src, durationUs, p, 99, new Sink(){ public void pcm(ByteBuffer b, int off, int size, int rate, int ch, boolean fl) throws IOException {
              if (enc[0]==null) { tag[0]=id3(id3); enc[0]=new Mp3.Encoder(out, rate, ch, kbps, tag[0]); } enc[0].pcm(b, off, size, ch, fl); } });
          if (enc[0]==null) throw new Failed("MP3 conversion failed: the download had no audio samples");
          enc[0].finish(); } finally { if (enc[0]!=null) try { enc[0].close(); } catch (Exception e){} }
      }
      if (p!=null) p.at(100); ok=true;
    } catch (Failed | InterruptedIOException e){ throw e; }
    catch (IOException e){ throw new Failed("MP3 conversion failed: "+e.getMessage(), e); }
    catch (Exception e){ throw new Failed("MP3 conversion failed: "+e.getClass().getSimpleName()+(e.getMessage()==null? "": " ("+e.getMessage()+")"), e); }
    finally { pcm.delete(); if (!ok) out.delete(); }
  }
  static byte[] id3(java.util.concurrent.Callable<byte[]> c){ try { return c==null? null: c.call(); } catch (Throwable t){ return null; } }
  /** One encoder over the PCM file (fallback). */
  static void encodeFile(File pcm, int rate, int ch, boolean fl, int kbps, byte[] tag, File out, Progress p) throws IOException {
    Mp3.Encoder enc=new Mp3.Encoder(out, rate, ch, kbps, tag); java.nio.channels.FileChannel in=new FileInputStream(pcm).getChannel();
    try { int fb=(fl?4:2)*Math.max(1,ch); ByteBuffer d=ByteBuffer.allocateDirect(fb*1152*32); long total=Math.max(1,in.size()), done=0;
      while (true) { if (p!=null && p.cancelled()) throw new InterruptedIOException("cancelled"); d.clear(); int r=in.read(d); if (r<=0) break; int use=d.position()/fb*fb; enc.pcm(d, 0, use, ch, fl); done+=r; if (p!=null) p.at((int)Math.min(99, 25+done*74/total)); }
      enc.finish(); } finally { try { enc.close(); } catch (Exception e){} in.close(); } }

  interface Sink { void pcm(ByteBuffer b, int off, int size, int rate, int ch, boolean isFloat) throws IOException; }
  /** MediaCodec decode of the whole audio track into sink. Feeds every free input buffer and drains every ready output each turn
   *  (v10.21 handled one buffer at a time with 10 ms waits). Progress goes 0..span. */
  static void decode(String src, long durationUs, Progress p, int span, Sink sink) throws IOException {
    MediaExtractor ex=new MediaExtractor(); MediaCodec dec=null;
    try {
      try { ex.setDataSource(src); } catch (Exception e){ throw new Failed("MP3 conversion failed: the downloaded audio can't be read", e); }
      int track=-1; MediaFormat fmt=null;
      for (int t=0;t<ex.getTrackCount();t++){ MediaFormat f=ex.getTrackFormat(t); String m=f.getString(MediaFormat.KEY_MIME); if (m!=null && m.startsWith("audio/")) { track=t; fmt=f; break; } }
      if (track<0) throw new Failed("MP3 conversion failed: no audio track in the download");
      ex.selectTrack(track); String mime=fmt.getString(MediaFormat.KEY_MIME);
      if (durationUs<=0 && fmt.containsKey(MediaFormat.KEY_DURATION)) durationUs=fmt.getLong(MediaFormat.KEY_DURATION);
      try { dec=MediaCodec.createDecoderByType(mime); dec.configure(fmt, null, null, 0); dec.start(); }
      catch (Exception e){ throw new Failed("MP3 conversion failed: this phone can't decode "+mime, e); }
      int rate=fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE): 48000;
      int ch=fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT): 2;
      boolean isFloat=false; MediaCodec.BufferInfo bi=new MediaCodec.BufferInfo(); boolean inEos=false, outEos=false; int last=-1; long lastOut=System.currentTimeMillis();
      while (!outEos){
        if (p!=null && p.cancelled()) throw new InterruptedIOException("cancelled");
        boolean fed=false;
        while (!inEos) { int ii=dec.dequeueInputBuffer(0); if (ii<0) break; fed=true; ByteBuffer ib=dec.getInputBuffer(ii); int n=ex.readSampleData(ib,0);
          if (n<0){ dec.queueInputBuffer(ii,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos=true; }
          else { dec.queueInputBuffer(ii,0,n,Math.max(0,ex.getSampleTime()),0); ex.advance(); } }
        boolean drained=false; long wait= fed? 0: 5000;
        while (!outEos) { int oi=dec.dequeueOutputBuffer(bi, wait); wait=0;
          if (oi==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){ MediaFormat of=dec.getOutputFormat();
            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate=of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch=of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            if (Build.VERSION.SDK_INT>=24 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) isFloat= of.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_FLOAT; continue; }
          if (oi<0) break;
          drained=true; lastOut=System.currentTimeMillis();
          if (bi.size>0){ ByteBuffer ob=dec.getOutputBuffer(oi); if (ob!=null) sink.pcm(ob, bi.offset, bi.size, rate, ch, isFloat);
            if (durationUs>0 && p!=null){ int pc=(int)Math.min(span, Math.max(0, bi.presentationTimeUs*span/durationUs)); if (pc!=last){ last=pc; p.at(pc); } } }
          if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) outEos=true;
          dec.releaseOutputBuffer(oi,false); }
        if (!drained && !fed && System.currentTimeMillis()-lastOut>STALL_MS) throw new Failed("MP3 conversion failed: the phone's audio decoder stopped responding");
      }
    } finally {
      try { if (dec!=null){ dec.stop(); dec.release(); } } catch (Exception e){}
      try { ex.release(); } catch (Exception e){} }
  }
}
