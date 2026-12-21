// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.media.*;
import android.os.SystemClock;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;

/** Re-encode only if the source actually exceeds the selected short edge. */
final class Resize {
    private static final int END=MediaCodec.BUFFER_FLAG_END_OF_STREAM;
    private static final int CONFIG=MediaCodec.BUFFER_FLAG_CODEC_CONFIG;

    static File prepare(File input,File smaller,int cap,Fetch.Progress progress) throws Exception {
        VideoFile source=new VideoFile(input);
        if(cap<=0 || source.shortSide<=cap) return input;
        if(smaller.getParentFile().getUsableSpace()<input.length()+16777216) throw new Fetch.NoSpace();
        try {
            convert(input,smaller,cap,source.duration,progress);
            VideoFile copy=new VideoFile(smaller);
            if(copy.shortSide>cap || copy.shortSide<cap-16 || (source.sound && !copy.sound)
                    || Math.abs(source.duration-copy.duration)>Math.max(300,source.duration/100))
                throw new IOException();
            return smaller;
        } catch(Exception failure) {
            smaller.delete();
            throw failure;
        }
    }
    private static int key(MediaFormat f,String name,int fallback) {
        return f.containsKey(name)?f.getInteger(name):fallback;
    }
    private static void convert(File file,File smaller,int cap,long duration,Fetch.Progress progress)
            throws Exception {
        MediaExtractor video=new MediaExtractor();
        MediaExtractor sound=new MediaExtractor();
        MediaCodec decoder=null,encoder=null;
        MediaMuxer mux=null;
        Surface sink=null;
        ResizeSurface gl=new ResizeSurface();
        try {
            video.setDataSource(file.getAbsolutePath());
            int track=-1,audio=-1;
            for(int i=0;i<video.getTrackCount();i++) {
                String mime=video.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if(mime.startsWith("video/") && track<0) track=i;
                if(mime.startsWith("audio/") && audio<0) audio=i;
            }
            if(track<0) throw new IOException();
            video.selectTrack(track);
            MediaFormat in=video.getTrackFormat(track);
            int width=in.getInteger(MediaFormat.KEY_WIDTH),height=in.getInteger(MediaFormat.KEY_HEIGHT);
            int rotation=key(in,MediaFormat.KEY_ROTATION,0);
            in.setInteger(MediaFormat.KEY_ROTATION,0);
            int fps=Math.max(1,Math.min(60,key(in,MediaFormat.KEY_FRAME_RATE,30)));
            int longEdge=(int)Math.round((double)cap*Math.max(width,height)/Math.min(width,height)/2)*2;
            int w=width>height?longEdge:cap, h=width>height?cap:longEdge;
            MediaFormat out=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,w,h);
            out.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            out.setInteger(MediaFormat.KEY_FRAME_RATE,fps);
            out.setInteger(MediaFormat.KEY_BIT_RATE,(int)Math.min(8000000L,Math.max(550000L,(long)w*h*Math.max(24,fps)/8)));
            out.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2);
            mux=new MediaMuxer(smaller.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if(rotation!=0) mux.setOrientationHint(rotation);
            int audioOut=-1;
            if(audio>=0) {
                sound.setDataSource(file.getAbsolutePath());
                sound.selectTrack(audio);
                audioOut=mux.addTrack(sound.getTrackFormat(audio));
            }
            encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            encoder.configure(out,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            sink=encoder.createInputSurface();
            encoder.start();
            Surface image=gl.start(sink,w,h);
            decoder=MediaCodec.createDecoderByType(in.getString(MediaFormat.KEY_MIME));
            decoder.configure(in,image,null,0);
            decoder.start();
            transcode(video,decoder,encoder,gl,mux,duration,progress);
            if(audioOut>=0) copyAudio(sound,mux,audioOut,progress);
            progress.check();
            mux.stop();
        } finally {
            if(decoder!=null) try { decoder.release(); } catch(RuntimeException ignored) {}
            try { gl.close(); } catch(RuntimeException ignored) {}
            if(sink!=null) sink.release();
            if(encoder!=null) try { encoder.release(); } catch(RuntimeException ignored) {}
            if(mux!=null) try { mux.release(); } catch(RuntimeException ignored) {}
            video.release();
            sound.release();
        }
    }
    private static void transcode(MediaExtractor input,MediaCodec decoder,MediaCodec encoder,
                                   ResizeSurface gl,MediaMuxer mux,long duration,Fetch.Progress progress)
            throws Exception {
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        int dest=-1,frames=0;
        boolean fed=false,decoded=false,done=false;
        long last=SystemClock.elapsedRealtime();
        while(!done) {
            progress.check();
            if(SystemClock.elapsedRealtime()-last>15000) throw new IOException();
            if(!fed) {
                int index=decoder.dequeueInputBuffer(2000);
                if(index>=0) {
                    // At EOF MediaExtractor returns -1 for both track and flags.
                    if(input.getSampleTrackIndex()<0) {
                        decoder.queueInputBuffer(index,0,0,0,END);
                        fed=true;
                    } else {
                        if((input.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0) throw new IOException();
                        int length=input.readSampleData(decoder.getInputBuffer(index),0);
                        if(length<0) throw new IOException();
                        decoder.queueInputBuffer(index,0,length,input.getSampleTime(),0);
                        input.advance();
                    }
                }
            }
            if(!decoded) {
                int frame=decoder.dequeueOutputBuffer(info,3000);
                if(frame>=0) {
                    boolean render=info.size>0 && (info.flags&CONFIG)==0;
                    decoder.releaseOutputBuffer(frame,render);
                    if(render) gl.render(info.presentationTimeUs);
                    if((info.flags&END)!=0) {
                        encoder.signalEndOfInputStream();
                        decoded=true;
                    }
                }
            }
            for(;;) {
                int index=encoder.dequeueOutputBuffer(info,decoded?10000:0);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if(dest!=-1) throw new IOException();
                    dest=mux.addTrack(encoder.getOutputFormat());
                    mux.start();
                    continue;
                }
                if(index<0) break;
                if(info.size>0 && (info.flags&CONFIG)==0) {
                    if(dest<0) throw new IOException();
                    ByteBuffer data=encoder.getOutputBuffer(index);
                    data.position(info.offset);
                    data.limit(info.offset+info.size);
                    mux.writeSampleData(dest,data,info);
                    last=SystemClock.elapsedRealtime();
                    frames++;
                    progress.update((int)Math.max(0,Math.min(99,info.presentationTimeUs/(10*duration))));
                }
                encoder.releaseOutputBuffer(index,false);
                if((info.flags&END)!=0) { done=true; break; }
            }
        }
        if(frames==0) throw new IOException();
    }
    private static void copyAudio(MediaExtractor input,MediaMuxer mux,int track,Fetch.Progress progress)
            throws IOException {
        ByteBuffer b=ByteBuffer.allocateDirect(1024*1024);
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        while(true) {
            progress.check();
            b.clear();
            int n=input.readSampleData(b,0);
            if(n<0) return;
            int flags=input.getSampleFlags();
            if((flags&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0) throw new IOException();
            info.set(0,n,input.getSampleTime(),flags&MediaExtractor.SAMPLE_FLAG_SYNC);
            mux.writeSampleData(track,b,info);
            input.advance();
        }
    }
}
