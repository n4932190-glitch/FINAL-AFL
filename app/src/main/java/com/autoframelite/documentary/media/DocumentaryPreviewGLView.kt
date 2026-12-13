package com.autoframelite.documentary.media

import android.content.Context
import android.opengl.GLSurfaceView
import com.autoframelite.documentary.domain.models.ImportedImage
import com.autoframelite.documentary.domain.models.TimelinePlan
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware OpenGL ES 2.0 preview view that renders frames using the exact same [OpenGLRenderer],
 * [ZoomEngine], and 32-transition shaders used by the MP4 [VideoEncoder].
 */
class DocumentaryPreviewGLView(context: Context) : GLSurfaceView(context) {

    private val rendererRef = AtomicReference<OpenGLRenderer?>()
    private val planRef = AtomicReference<TimelinePlan?>()
    private val imagesRef = AtomicReference<List<ImportedImage>>(emptyList())
    private val timeMsRef = AtomicLong(0L)

    @Volatile
    private var viewportWidth: Int = 1280

    @Volatile
    private var viewportHeight: Int = 720

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                val r = OpenGLRenderer(context.applicationContext, maxCachedTextures = 6)
                r.initialize()
                rendererRef.set(r)
            }

            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                viewportWidth = width.coerceAtLeast(1)
                viewportHeight = height.coerceAtLeast(1)
            }

            override fun onDrawFrame(gl: GL10?) {
                val renderer = rendererRef.get() ?: return
                val plan = planRef.get() ?: return
                val images = imagesRef.get() ?: return
                renderer.drawFrame(
                    plan = plan,
                    images = images,
                    timeMs = timeMsRef.get(),
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                )
            }
        })
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updateScene(plan: TimelinePlan?, images: List<ImportedImage>, timeMs: Long) {
        val prevImages = imagesRef.get()
        planRef.set(plan)
        if (prevImages !== images) {
            imagesRef.set(images)
            queueEvent { rendererRef.get()?.clearTextures() }
        }
        timeMsRef.set(timeMs)
        requestRender()
    }

    fun releaseRenderer() {
        queueEvent {
            rendererRef.getAndSet(null)?.release()
        }
    }
}
