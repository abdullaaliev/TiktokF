// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import java.io.IOException;
import java.nio.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Scale decoded frames on the GPU. All GL calls stay on the transfer thread. */
final class ResizeSurface implements AutoCloseable {
    private final Semaphore available=new Semaphore(0);
    private final FloatBuffer frame=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] transform=new float[16];
    private EGLDisplay display=EGL14.EGL_NO_DISPLAY;
    private EGLContext context=EGL14.EGL_NO_CONTEXT;
    private EGLSurface target=EGL14.EGL_NO_SURFACE;
    private int program,tex;
    private SurfaceTexture frames;
    private Surface output;

    Surface start(Surface encoder,int width,int height) throws IOException {
        display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] v=new int[2];
        if(display==EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display,v,0,v,1)) throw new IOException();
        int[] attributes={
                EGL14.EGL_RED_SIZE,8, EGL14.EGL_GREEN_SIZE,8, EGL14.EGL_BLUE_SIZE,8,
                EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,0x3142,1,EGL14.EGL_NONE};
        EGLConfig[] profiles=new EGLConfig[1];
        if(!EGL14.eglChooseConfig(display,attributes,0,profiles,0,1,v,0) || v[0]<=0) throw new IOException();
        context=EGL14.eglCreateContext(display,profiles[0],EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        if(context==EGL14.EGL_NO_CONTEXT) throw new IOException();
        target=EGL14.eglCreateWindowSurface(display,profiles[0],encoder,new int[]{EGL14.EGL_NONE},0);
        if(target==EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display,target,target,context)) throw new IOException();
        program=GLES20.glCreateProgram();
        shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 pos; attribute vec2 uv; uniform mat4 matrix; varying vec2 tex;"
                +"void main(){gl_Position=vec4(pos,0.,1.);tex=(matrix*vec4(uv,0.,1.)).xy;}");
        shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\n"
                +"precision mediump float; varying vec2 tex; uniform samplerExternalOES image;"
                +"void main(){gl_FragColor=texture2D(image,tex);}");
        GLES20.glLinkProgram(program);
        GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,v,0);
        if(v[0]!=GLES20.GL_TRUE) throw new IOException();
        GLES20.glUseProgram(program);
        GLES20.glViewport(0,0,width,height);
        frame.put(new float[]{-1,-1,0,0, 1,-1,1,0, -1,1,0,1, 1,1,1,1});
        bind("pos",0);
        bind("uv",2);
        GLES20.glGenTextures(1,v,0);
        tex=v[0];
        int external=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(external,tex);
        GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(external,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"image"),0);
        if(GLES20.glGetError()!=GLES20.GL_NO_ERROR) throw new IOException();
        frames=new SurfaceTexture(tex);
        frames.setOnFrameAvailableListener(ignored->available.release(),new Handler(Looper.getMainLooper()));
        output=new Surface(frames);
        return output;
    }
    private void bind(String name,int offset) {
        int attr=GLES20.glGetAttribLocation(program,name);
        frame.position(offset);
        GLES20.glEnableVertexAttribArray(attr);
        GLES20.glVertexAttribPointer(attr,2,GLES20.GL_FLOAT,false,16,frame);
    }
    private void shader(int type,String source) throws IOException {
        int shader=GLES20.glCreateShader(type);
        try {
            GLES20.glShaderSource(shader,source);
            GLES20.glCompileShader(shader);
            int[] status=new int[1];
            GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,status,0);
            if(status[0]!=GLES20.GL_TRUE) throw new IOException();
            GLES20.glAttachShader(program,shader);
        } finally { GLES20.glDeleteShader(shader); }
    }
    void render(long pts) throws IOException,InterruptedException {
        if(!available.tryAcquire(3500,TimeUnit.MILLISECONDS)) throw new IOException();
        frames.updateTexImage();
        frames.getTransformMatrix(transform);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"matrix"),1,false,transform,0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        if(GLES20.glGetError()!=GLES20.GL_NO_ERROR || !EGLExt.eglPresentationTimeANDROID(display,target,pts*1000)
                || !EGL14.eglSwapBuffers(display,target)) throw new IOException();
    }
    @Override public void close() {
        if(output!=null) output.release();
        if(frames!=null) frames.release();
        if(display!=EGL14.EGL_NO_DISPLAY) {
            if(program!=0) GLES20.glDeleteProgram(program);
            if(tex!=0) GLES20.glDeleteTextures(1,new int[]{tex},0);
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            if(target!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,target);
            if(context!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(display);
        }
    }
}
