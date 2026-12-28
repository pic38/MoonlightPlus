package com.limelight.ui;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import com.limelight.LimeLog;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

/**
 * MoonlightPlus: draws the decoded video onto the StreamView surface with OpenGL, so we
 * control the scaling filter (nearest = sharp pixels, or linear) and do zoom/pan with
 * texture coordinates instead of an oversized SurfaceView.
 *
 * Decoder -> SurfaceTexture (OES texture) -> textured quad -> StreamView surface.
 */
public class VideoScaler implements SurfaceTexture.OnFrameAvailableListener {
    private static final String VERTEX_SHADER =
            "attribute vec2 aPos;\n" +
            "attribute vec2 aTex;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "varying vec2 vTex;\n" +
            "void main() {\n" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "  vTex = (uTexMatrix * vec4(aTex, 0.0, 1.0)).xy;\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n" +
            // mediump (16 bits) can't address every pixel of a 1080p image
            "precision highp float;\n" +
            "varying vec2 vTex;\n" +
            "uniform samplerExternalOES uTex;\n" +
            "void main() {\n" +
            "  gl_FragColor = texture2D(uTex, vTex);\n" +
            "}\n";

    private final int streamW, streamH;
    private final boolean nearest;

    private HandlerThread thread;
    private Handler handler;

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLConfig eglConfig;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;     // window; none while detached
    private EGLSurface idleSurface = EGL14.EGL_NO_SURFACE;    // 1x1 off-screen surface used while detached

    private int program, texId, aPosLoc, aTexLoc, uTexMatrixLoc;
    private SurfaceTexture surfaceTexture;
    private Surface inputSurface;
    private final float[] texMatrix = new float[16];
    private final FloatBuffer vertices = ByteBuffer.allocateDirect(4 * 4 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private boolean haveFrame;

    // Destination rectangle of the whole stream, in surface pixels (may exceed the surface)
    private float dstX, dstY, dstW, dstH;

    public VideoScaler(int streamW, int streamH, boolean nearest) {
        this.streamW = streamW;
        this.streamH = streamH;
        this.nearest = nearest;
    }

    /** Sets up GL on the given output surface and returns the surface the decoder must render to. */
    public Surface start(final Surface output) {
        thread = new HandlerThread("VideoScaler");
        thread.start();
        handler = new Handler(thread.getLooper());

        final CountDownLatch latch = new CountDownLatch(1);
        handler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    initGl(output);
                } catch (RuntimeException e) {
                    LimeLog.severe("VideoScaler init failed: " + e);
                    releaseGl();
                }
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return inputSurface;
    }

    public void setDestination(final float x, final float y, final float w, final float h) {
        if (handler == null) {
            return;
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                dstX = x;
                dstY = y;
                dstW = w;
                dstH = h;
                draw();
            }
        });
    }

    /** Redraw after the output surface size changed (rotation). */
    public void requestRedraw() {
        if (handler != null) {
            handler.post(this::draw);
        }
    }

    /**
     * The window is going away but the stream continues: keep consuming the frames without drawing
     * them. When this returns, the output surface isn't used any more. Returns false if it failed.
     */
    public boolean detachOutput() {
        return runAndWait(() -> {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return false;
            }
            if (idleSurface == EGL14.EGL_NO_SURFACE) {
                idleSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig,
                        new int[] { EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE }, 0);
            }
            boolean ok = idleSurface != EGL14.EGL_NO_SURFACE &&
                    EGL14.eglMakeCurrent(eglDisplay, idleSurface, idleSurface, eglContext);
            if (ok && eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface);
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
            return ok;
        });
    }

    /** Draw to a new window after detachOutput(), starting with the latest frame. */
    public boolean attachOutput(final Surface output) {
        return runAndWait(() -> {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return false;
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                return true; // still attached
            }
            EGLSurface window = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, output,
                    new int[] { EGL14.EGL_NONE }, 0);
            if (window == EGL14.EGL_NO_SURFACE) {
                return false;
            }
            if (!EGL14.eglMakeCurrent(eglDisplay, window, window, eglContext)) {
                EGL14.eglDestroySurface(eglDisplay, window);
                return false;
            }
            eglSurface = window;
            EGL14.eglSwapInterval(eglDisplay, 0);
            draw();
            return true;
        });
    }

    private boolean runAndWait(final Callable<Boolean> task) {
        if (handler == null) {
            return false;
        }
        final boolean[] result = new boolean[1];
        final CountDownLatch latch = new CountDownLatch(1);
        handler.post(() -> {
            try {
                result[0] = task.call();
            } catch (Exception e) {
                LimeLog.warning("VideoScaler surface error: " + e);
            }
            latch.countDown();
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return result[0];
    }

    public void stop() {
        if (handler == null) {
            return;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        handler.post(new Runnable() {
            @Override
            public void run() {
                releaseGl();
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        thread.quitSafely();
        handler = null;
    }

    @Override
    public void onFrameAvailable(SurfaceTexture st) {
        // Called on our handler thread
        if (surfaceTexture == null) {
            return;
        }
        try {
            surfaceTexture.updateTexImage();
            surfaceTexture.getTransformMatrix(texMatrix);
            undoCropShrink(0, streamW);
            undoCropShrink(5, streamH);
            haveFrame = true;
            draw();
        } catch (RuntimeException e) {
            LimeLog.warning("VideoScaler frame error: " + e);
        }
    }

    /**
     * When the decoder buffer is larger than the image (e.g. 1088 lines for 1080), SurfaceTexture
     * shrinks the crop by up to one pixel on each side for bilinear filtering. That stretches the
     * image slightly and breaks the pixel-perfect scales, so restore the exact crop.
     */
    private void undoCropShrink(int i, int size) {
        if (!nearest) {
            return;
        }
        float s = texMatrix[i];
        int t = 12 + i / 5;
        if (Math.abs(s) >= 0.99999f || Math.abs(s) < 0.1f) {
            return; // no crop (or a rotated image)
        }
        float[] shrinks = { 2f, 1f };
        for (float shrink : shrinks) {
            double buffer = (size - shrink) / Math.abs(s);
            // Buffers have an even size
            if (Math.abs(buffer - 2 * Math.rint(buffer / 2)) < 0.003) {
                float exact = Math.copySign((float) (size / buffer), s);
                texMatrix[t] += (s - exact) / 2; // same center
                texMatrix[i] = exact;
                return;
            }
        }
    }

    private void initGl(Surface output) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw new RuntimeException("eglInitialize failed");
        }

        int[] attribs = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
            throw new RuntimeException("eglChooseConfig failed");
        }

        eglConfig = configs[0];

        int[] ctxAttribs = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            throw new RuntimeException("eglCreateContext failed");
        }

        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], output, new int[] { EGL14.EGL_NONE }, 0);
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("eglCreateWindowSurface failed");
        }
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw new RuntimeException("eglMakeCurrent failed");
        }

        // Don't block on vsync: lowest latency, the compositor picks the latest frame
        EGL14.eglSwapInterval(eglDisplay, 0);

        program = buildProgram();
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
        aTexLoc = GLES20.glGetAttribLocation(program, "aTex");
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix");

        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        texId = tex[0];
        int filter = nearest ? GLES20.GL_NEAREST : GLES20.GL_LINEAR;
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, filter);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, filter);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        surfaceTexture = new SurfaceTexture(texId);
        surfaceTexture.setDefaultBufferSize(streamW, streamH);
        surfaceTexture.setOnFrameAvailableListener(this, handler);
        inputSurface = new Surface(surfaceTexture);

        draw();
    }

    private static int compile(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new RuntimeException("Shader compile failed: " + log);
        }
        return shader;
    }

    private static int buildProgram() {
        int vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            throw new RuntimeException("Program link failed: " + GLES20.glGetProgramInfoLog(prog));
        }
        return prog;
    }

    private void draw() {
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            return;
        }

        int[] size = new int[2];
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, size, 0);
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, size, 1);
        int w = size[0], h = size[1];
        if (w <= 0 || h <= 0) {
            return;
        }

        GLES20.glViewport(0, 0, w, h);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        if (haveFrame && dstW > 0 && dstH > 0) {
            // Visible part of the destination rectangle
            float x0 = Math.max(dstX, 0), x1 = Math.min(dstX + dstW, w);
            float y0 = Math.max(dstY, 0), y1 = Math.min(dstY + dstH, h);

            if (x1 > x0 && y1 > y0) {
                // Matching part of the video (u to the right, v from the top)
                float u0 = (x0 - dstX) / dstW, u1 = (x1 - dstX) / dstW;
                float v0 = (y0 - dstY) / dstH, v1 = (y1 - dstY) / dstH;

                // Clip space (y up)
                float nx0 = x0 / w * 2 - 1, nx1 = x1 / w * 2 - 1;
                float nyTop = 1 - y0 / h * 2, nyBottom = 1 - y1 / h * 2;

                // SurfaceTexture coordinates have v = 1 at the top of the image
                vertices.clear();
                vertices.put(new float[] {
                        nx0, nyBottom, u0, 1 - v1,
                        nx1, nyBottom, u1, 1 - v1,
                        nx0, nyTop,    u0, 1 - v0,
                        nx1, nyTop,    u1, 1 - v0,
                });

                GLES20.glUseProgram(program);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
                GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0);

                vertices.position(0);
                GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 16, vertices);
                GLES20.glEnableVertexAttribArray(aPosLoc);
                vertices.position(2);
                GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 16, vertices);
                GLES20.glEnableVertexAttribArray(aTexLoc);

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            }
        }

        EGL14.eglSwapBuffers(eglDisplay, eglSurface);
    }

    private void releaseGl() {
        if (surfaceTexture != null) {
            surfaceTexture.setOnFrameAvailableListener(null);
            surfaceTexture.release();
            surfaceTexture = null;
        }
        if (inputSurface != null) {
            inputSurface.release();
            inputSurface = null;
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface);
            }
            if (idleSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, idleSurface);
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext);
            }
            EGL14.eglReleaseThread();
        }
        eglSurface = EGL14.EGL_NO_SURFACE;
        idleSurface = EGL14.EGL_NO_SURFACE;
        eglContext = EGL14.EGL_NO_CONTEXT;
        eglDisplay = EGL14.EGL_NO_DISPLAY;
    }
}
