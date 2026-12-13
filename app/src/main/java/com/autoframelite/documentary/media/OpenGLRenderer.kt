package com.autoframelite.documentary.media

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import com.autoframelite.documentary.domain.models.ImportedImage
import com.autoframelite.documentary.domain.models.TimelinePlan
import com.autoframelite.documentary.domain.timeline.FrameRenderState
import com.autoframelite.documentary.domain.timeline.TimelineBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Shared OpenGL ES 2.0 renderer used identically by BOTH the real-time Preview surface
 * and the offline MediaCodec Export surface.
 *
 * Implements:
 * - Aspect-ratio-preserving crop-to-fill UV mapping with ZoomEngine (16-image pattern)
 * - Genuine distinct GLSL visual implementations for all 32 TransitionType effects
 * - Bounded LRU GPU texture cache so large image collections never exhaust GPU/heap memory
 */
class OpenGLRenderer(
    private val context: Context,
    private val maxCachedTextures: Int = 5,
) {
    private data class TextureEntry(
        val textureId: Int,
        val width: Int,
        val height: Int,
    )

    private val textureCache = object : LinkedHashMap<Int, TextureEntry>(maxCachedTextures + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, TextureEntry>): Boolean {
            if (size > maxCachedTextures) {
                deleteTexture(eldest.value.textureId)
                return true
            }
            return false
        }
    }

    private var programId: Int = 0
    private var aPositionLoc: Int = -1
    private var aTexCoordLoc: Int = -1
    private var uTexALoc: Int = -1
    private var uTexBLoc: Int = -1
    private var uUvRectALoc: Int = -1
    private var uUvRectBLoc: Int = -1
    private var uIsTransitionLoc: Int = -1
    private var uTransitionTypeLoc: Int = -1
    private var uProgressLoc: Int = -1
    private var uAspectLoc: Int = -1

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    fun initialize() {
        if (programId != 0) return
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)

        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            throw IllegalStateException("OpenGL shader program link failed: $log")
        }

        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        programId = prog
        aPositionLoc = GLES20.glGetAttribLocation(prog, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(prog, "aTexCoord")
        uTexALoc = GLES20.glGetUniformLocation(prog, "uTexA")
        uTexBLoc = GLES20.glGetUniformLocation(prog, "uTexB")
        uUvRectALoc = GLES20.glGetUniformLocation(prog, "uUvRectA")
        uUvRectBLoc = GLES20.glGetUniformLocation(prog, "uUvRectB")
        uIsTransitionLoc = GLES20.glGetUniformLocation(prog, "uIsTransition")
        uTransitionTypeLoc = GLES20.glGetUniformLocation(prog, "uTransitionType")
        uProgressLoc = GLES20.glGetUniformLocation(prog, "uProgress")
        uAspectLoc = GLES20.glGetUniformLocation(prog, "uAspect")
    }

    fun clearTextures() {
        textureCache.values.forEach { deleteTexture(it.textureId) }
        textureCache.clear()
    }

    fun release() {
        clearTextures()
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    fun drawFrame(
        plan: TimelinePlan,
        images: List<ImportedImage>,
        timeMs: Long,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        if (programId == 0) initialize()

        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES20.glClearColor(0.04f, 0.05f, 0.08f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        val state = TimelineBuilder.resolveFrameState(plan, timeMs) ?: return
        GLES20.glUseProgram(programId)

        val aspect = viewportWidth.coerceAtLeast(1).toFloat() / viewportHeight.coerceAtLeast(1).toFloat()
        GLES20.glUniform1f(uAspectLoc, aspect)

        when (state) {
            is FrameRenderState.Single -> {
                val img = images.getOrNull(state.segment.imageIndexZeroBased) ?: return
                val tex = obtainTexture(img, viewportWidth, viewportHeight) ?: return
                val uv = ZoomEngine.computeUVRect(
                    spec = state.segment.zoomSpec,
                    rawProgress = state.zoomProgress,
                    imageWidth = tex.width,
                    imageHeight = tex.height,
                    canvasWidth = viewportWidth,
                    canvasHeight = viewportHeight,
                )

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex.textureId)
                GLES20.glUniform1i(uTexALoc, 0)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex.textureId)
                GLES20.glUniform1i(uTexBLoc, 1)

                GLES20.glUniform4f(uUvRectALoc, uv.uMin, uv.vMin, uv.uMax, uv.vMax)
                GLES20.glUniform4f(uUvRectBLoc, uv.uMin, uv.vMin, uv.uMax, uv.vMax)
                GLES20.glUniform1i(uIsTransitionLoc, 0)
                GLES20.glUniform1i(uTransitionTypeLoc, 0)
                GLES20.glUniform1f(uProgressLoc, 0f)
            }

            is FrameRenderState.Transition -> {
                val imgA = images.getOrNull(state.fromSegment.imageIndexZeroBased) ?: return
                val imgB = images.getOrNull(state.toSegment.imageIndexZeroBased) ?: return
                val texA = obtainTexture(imgA, viewportWidth, viewportHeight) ?: return
                val texB = obtainTexture(imgB, viewportWidth, viewportHeight) ?: return

                val uvA = ZoomEngine.computeUVRect(
                    spec = state.fromSegment.zoomSpec,
                    rawProgress = state.fromZoomProgress,
                    imageWidth = texA.width,
                    imageHeight = texA.height,
                    canvasWidth = viewportWidth,
                    canvasHeight = viewportHeight,
                )
                val uvB = ZoomEngine.computeUVRect(
                    spec = state.toSegment.zoomSpec,
                    rawProgress = state.toZoomProgress,
                    imageWidth = texB.width,
                    imageHeight = texB.height,
                    canvasWidth = viewportWidth,
                    canvasHeight = viewportHeight,
                )

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texA.textureId)
                GLES20.glUniform1i(uTexALoc, 0)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texB.textureId)
                GLES20.glUniform1i(uTexBLoc, 1)

                GLES20.glUniform4f(uUvRectALoc, uvA.uMin, uvA.vMin, uvA.uMax, uvA.vMax)
                GLES20.glUniform4f(uUvRectBLoc, uvB.uMin, uvB.vMin, uvB.uMax, uvB.vMax)
                GLES20.glUniform1i(uIsTransitionLoc, 1)
                GLES20.glUniform1i(uTransitionTypeLoc, state.boundary.transitionType.id)
                GLES20.glUniform1f(uProgressLoc, state.transitionProgress.coerceIn(0f, 1f))
            }
        }

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)
    }

    private fun obtainTexture(image: ImportedImage, viewportW: Int, viewportH: Int): TextureEntry? {
        textureCache[image.indexOneBased]?.let { return it }

        val decoded = ImageDecoder.decodeForRender(
            context = context,
            uri = image.uri,
            targetCanvasWidth = viewportW,
            targetCanvasHeight = viewportH,
        ) ?: return null

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        if (texId == 0) {
            decoded.bitmap.recycle()
            return null
        }

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, decoded.bitmap, 0)
        decoded.bitmap.recycle()

        val entry = TextureEntry(texId, decoded.width, decoded.height)
        textureCache[image.indexOneBased] = entry
        return entry
    }

    private fun deleteTexture(texId: Int) {
        if (texId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(texId), 0)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader compile failed: $log")
        }
        return shader
    }

    companion object {
        // Interleaved X, Y, U, V for a full-screen quad; V=0 is top of image, V=1 is bottom
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f,
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = aTexCoord;
            }
        """

        // Genuine GLSL implementations for all 32 TransitionType effects (ids 0..31)
        internal const val FRAGMENT_SHADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif

            varying vec2 vTexCoord;
            uniform sampler2D uTexA;
            uniform sampler2D uTexB;
            uniform vec4 uUvRectA;
            uniform vec4 uUvRectB;
            uniform int uIsTransition;
            uniform int uTransitionType;
            uniform float uProgress;
            uniform float uAspect;

            float hash12(vec2 p) {
                vec3 p3 = fract(vec3(p.xyx) * 0.1031);
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.x + p3.y) * p3.z);
            }

            float noise2D(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                vec2 u = f * f * (3.0 - 2.0 * f);
                float a = hash12(i);
                float b = hash12(i + vec2(1.0, 0.0));
                float c = hash12(i + vec2(0.0, 1.0));
                float d = hash12(i + vec2(1.0, 1.0));
                return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
            }

            vec4 sampleA(vec2 uv) {
                vec2 mapped = mix(uUvRectA.xy, uUvRectA.zw, clamp(uv, 0.0, 1.0));
                return texture2D(uTexA, mapped);
            }

            vec4 sampleB(vec2 uv) {
                vec2 mapped = mix(uUvRectB.xy, uUvRectB.zw, clamp(uv, 0.0, 1.0));
                return texture2D(uTexB, mapped);
            }

            vec4 sampleAClampedOrBlack(vec2 uv) {
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    return vec4(0.0, 0.0, 0.0, 1.0);
                }
                return sampleA(uv);
            }

            vec4 sampleBClampedOrBlack(vec2 uv) {
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    return vec4(0.0, 0.0, 0.0, 1.0);
                }
                return sampleB(uv);
            }

            vec2 rotateAroundCenter(vec2 uv, float angle) {
                vec2 centered = uv - vec2(0.5);
                centered.x *= uAspect;
                float s = sin(angle);
                float c = cos(angle);
                vec2 rot = vec2(centered.x * c - centered.y * s, centered.x * s + centered.y * c);
                rot.x /= uAspect;
                return rot + vec2(0.5);
            }

            vec4 blurSampleA(vec2 uv, float radius) {
                vec4 acc = vec4(0.0);
                float total = 0.0;
                for (int x = -2; x <= 2; x++) {
                    for (int y = -2; y <= 2; y++) {
                        float w = 1.0 / (1.0 + float(x * x + y * y));
                        vec2 off = vec2(float(x), float(y)) * radius;
                        acc += sampleA(uv + off) * w;
                        total += w;
                    }
                }
                return acc / total;
            }

            vec4 blurSampleB(vec2 uv, float radius) {
                vec4 acc = vec4(0.0);
                float total = 0.0;
                for (int x = -2; x <= 2; x++) {
                    for (int y = -2; y <= 2; y++) {
                        float w = 1.0 / (1.0 + float(x * x + y * y));
                        vec2 off = vec2(float(x), float(y)) * radius;
                        acc += sampleB(uv + off) * w;
                        total += w;
                    }
                }
                return acc / total;
            }

            void main() {
                vec2 uv = vTexCoord;
                if (uIsTransition == 0) {
                    gl_FragColor = sampleA(uv);
                    return;
                }

                float p = clamp(uProgress, 0.0, 1.0);
                float ep = p * p * (3.0 - 2.0 * p);
                vec4 outColor = sampleA(uv);

                if (uTransitionType == 0) {
                    // 0. Cross Dissolve
                    outColor = mix(sampleA(uv), sampleB(uv), ep);
                } else if (uTransitionType == 1) {
                    // 1. Fade to Black
                    if (p < 0.5) {
                        outColor = mix(sampleA(uv), vec4(0.0, 0.0, 0.0, 1.0), p * 2.0);
                    } else {
                        outColor = mix(vec4(0.0, 0.0, 0.0, 1.0), sampleB(uv), (p - 0.5) * 2.0);
                    }
                } else if (uTransitionType == 2) {
                    // 2. Fade to White
                    if (p < 0.5) {
                        outColor = mix(sampleA(uv), vec4(1.0), p * 2.0);
                    } else {
                        outColor = mix(vec4(1.0), sampleB(uv), (p - 0.5) * 2.0);
                    }
                } else if (uTransitionType == 3) {
                    // 3. Flash
                    float intensity = exp(-pow((p - 0.5) * 5.0, 2.0));
                    vec4 base = (p < 0.5) ? sampleA(uv) : sampleB(uv);
                    outColor = clamp(base + vec4(intensity * 1.15, intensity * 1.1, intensity * 0.95, 0.0), 0.0, 1.0);
                } else if (uTransitionType == 4) {
                    // 4. Slide Left
                    float offset = ep;
                    if (uv.x < 1.0 - offset) {
                        outColor = sampleA(vec2(uv.x + offset, uv.y));
                    } else {
                        outColor = sampleB(vec2(uv.x - (1.0 - offset), uv.y));
                    }
                } else if (uTransitionType == 5) {
                    // 5. Slide Right
                    float offset = ep;
                    if (uv.x > offset) {
                        outColor = sampleA(vec2(uv.x - offset, uv.y));
                    } else {
                        outColor = sampleB(vec2(uv.x + (1.0 - offset), uv.y));
                    }
                } else if (uTransitionType == 6) {
                    // 6. Slide Up
                    float offset = ep;
                    if (uv.y < 1.0 - offset) {
                        outColor = sampleA(vec2(uv.x, uv.y + offset));
                    } else {
                        outColor = sampleB(vec2(uv.x, uv.y - (1.0 - offset)));
                    }
                } else if (uTransitionType == 7) {
                    // 7. Slide Down
                    float offset = ep;
                    if (uv.y > offset) {
                        outColor = sampleA(vec2(uv.x, uv.y - offset));
                    } else {
                        outColor = sampleB(vec2(uv.x, uv.y + (1.0 - offset)));
                    }
                } else if (uTransitionType == 8) {
                    // 8. Linear Wipe
                    float mask = smoothstep(ep - 0.015, ep + 0.015, uv.x);
                    outColor = mix(sampleB(uv), sampleA(uv), mask);
                } else if (uTransitionType == 9) {
                    // 9. Circle Wipe
                    vec2 d = (uv - vec2(0.5)) * vec2(uAspect, 1.0);
                    float maxR = length(vec2(0.5 * uAspect, 0.5));
                    float dist = length(d) / maxR;
                    float mask = smoothstep(ep - 0.02, ep + 0.02, dist);
                    outColor = mix(sampleB(uv), sampleA(uv), mask);
                } else if (uTransitionType == 10) {
                    // 10. Diagonal Wipe
                    float diag = (uv.x + uv.y) * 0.5;
                    float mask = smoothstep(ep - 0.02, ep + 0.02, diag);
                    outColor = mix(sampleB(uv), sampleA(uv), mask);
                } else if (uTransitionType == 11) {
                    // 11. Clock Wipe
                    vec2 d = (uv - vec2(0.5)) * vec2(uAspect, 1.0);
                    float angle = atan(d.x, -d.y); // 0 at 12 o'clock, clockwise
                    float normAngle = mod(angle + 6.2831853, 6.2831853) / 6.2831853;
                    float mask = smoothstep(ep - 0.015, ep + 0.015, normAngle);
                    outColor = mix(sampleB(uv), sampleA(uv), mask);
                } else if (uTransitionType == 12) {
                    // 12. Zoom In Transition
                    float scaleA = 1.0 + ep * 0.65;
                    float scaleB = 0.72 + ep * 0.28;
                    vec2 uvA = (uv - 0.5) / scaleA + 0.5;
                    vec2 uvB = (uv - 0.5) / scaleB + 0.5;
                    outColor = mix(sampleA(uvA), sampleB(uvB), ep);
                } else if (uTransitionType == 13) {
                    // 13. Zoom Out Transition
                    float scaleA = 1.0 - ep * 0.35;
                    float scaleB = 1.45 - ep * 0.45;
                    vec2 uvA = (uv - 0.5) / scaleA + 0.5;
                    vec2 uvB = (uv - 0.5) / scaleB + 0.5;
                    outColor = mix(sampleA(uvA), sampleB(uvB), ep);
                } else if (uTransitionType == 14) {
                    // 14. Zoom Blur
                    float strength = sin(p * 3.1415926) * 0.14;
                    vec2 dir = uv - vec2(0.5);
                    vec4 accA = vec4(0.0);
                    vec4 accB = vec4(0.0);
                    for (int i = 0; i < 8; i++) {
                        float f = float(i) / 7.0;
                        vec2 sampleUv = uv - dir * f * strength;
                        accA += sampleA(sampleUv);
                        accB += sampleB(sampleUv);
                    }
                    outColor = mix(accA / 8.0, accB / 8.0, ep);
                } else if (uTransitionType == 15) {
                    // 15. Zoom Through
                    float scaleA = 1.0 + pow(ep, 1.5) * 2.2;
                    float scaleB = 0.25 + ep * 0.75;
                    vec2 uvA = (uv - 0.5) / scaleA + 0.5;
                    vec2 uvB = (uv - 0.5) / scaleB + 0.5;
                    float blend = smoothstep(0.15, 0.85, ep);
                    outColor = mix(sampleA(uvA), sampleB(uvB), blend);
                } else if (uTransitionType == 16) {
                    // 16. Whip Pan
                    float blurAmt = sin(p * 3.1415926) * 0.06;
                    float shift = ep;
                    vec4 acc = vec4(0.0);
                    for (int i = -2; i <= 2; i++) {
                        float xOff = float(i) * blurAmt * 0.35;
                        float x = uv.x + shift + xOff;
                        if (x < 1.0) {
                            acc += sampleA(vec2(x, uv.y));
                        } else {
                            acc += sampleB(vec2(x - 1.0, uv.y));
                        }
                    }
                    outColor = acc / 5.0;
                } else if (uTransitionType == 17) {
                    // 17. Spin
                    float spinPower = sin(p * 3.1415926);
                    float angleA = p * 3.1415926;
                    float angleB = (p - 1.0) * 3.1415926;
                    vec2 uvA = rotateAroundCenter(uv, angleA * (0.5 + 0.5 * spinPower));
                    vec2 uvB = rotateAroundCenter(uv, angleB * (0.5 + 0.5 * spinPower));
                    outColor = mix(sampleA(uvA), sampleB(uvB), ep);
                } else if (uTransitionType == 18) {
                    // 18. Cube (3D perspective Y-axis rotation)
                    float angle = ep * 1.5707963; // 0 .. pi/2
                    float persp = 0.35;
                    if (uv.x < 1.0 - ep) {
                        float xNorm = uv.x / max(1.0 - ep, 0.0001);
                        float yScale = mix(1.0, 1.0 - persp * (1.0 - xNorm), ep);
                        float yCoord = (uv.y - 0.5) / max(yScale, 0.1) + 0.5;
                        if (yCoord >= 0.0 && yCoord <= 1.0) {
                            float shade = 1.0 - 0.35 * ep * (1.0 - xNorm * 0.5);
                            outColor = sampleA(vec2(xNorm, yCoord)) * vec4(shade, shade, shade, 1.0);
                        } else {
                            outColor = vec4(0.03, 0.04, 0.06, 1.0);
                        }
                    } else {
                        float xNorm = (uv.x - (1.0 - ep)) / max(ep, 0.0001);
                        float yScale = mix(1.0 - persp * xNorm, 1.0, ep);
                        float yCoord = (uv.y - 0.5) / max(yScale, 0.1) + 0.5;
                        if (yCoord >= 0.0 && yCoord <= 1.0) {
                            float shade = 1.0 - 0.35 * (1.0 - ep) * (0.5 + 0.5 * xNorm);
                            outColor = sampleB(vec2(xNorm, yCoord)) * vec4(shade, shade, shade, 1.0);
                        } else {
                            outColor = vec4(0.03, 0.04, 0.06, 1.0);
                        }
                    }
                } else if (uTransitionType == 19) {
                    // 19. Push (solid push with contact seam shadow)
                    float seam = 1.0 - ep;
                    float distSeam = abs(uv.x - seam);
                    float shadow = smoothstep(0.0, 0.04, distSeam) * 0.3 + 0.7;
                    if (uv.x < seam) {
                        outColor = sampleA(vec2(uv.x + ep, uv.y)) * vec4(shadow, shadow, shadow, 1.0);
                    } else {
                        outColor = sampleB(vec2(uv.x - seam, uv.y)) * vec4(shadow, shadow, shadow, 1.0);
                    }
                } else if (uTransitionType == 20) {
                    // 20. Motion Blur (diagonal directional streak)
                    float mag = sin(p * 3.1415926) * 0.035;
                    vec2 dir = normalize(vec2(1.0, 0.4)) * mag;
                    vec4 accA = vec4(0.0);
                    vec4 accB = vec4(0.0);
                    for (int i = -3; i <= 3; i++) {
                        vec2 o = dir * float(i);
                        accA += sampleA(uv + o);
                        accB += sampleB(uv + o);
                    }
                    outColor = mix(accA / 7.0, accB / 7.0, ep);
                } else if (uTransitionType == 21) {
                    // 21. Gaussian Blur
                    float radius = sin(p * 3.1415926) * 0.012;
                    outColor = mix(blurSampleA(uv, radius), blurSampleB(uv, radius), ep);
                } else if (uTransitionType == 22) {
                    // 22. Focus Blur (bokeh defocus disc rack)
                    float radius = sin(p * 3.1415926) * 0.025;
                    vec4 accA = vec4(0.0);
                    vec4 accB = vec4(0.0);
                    for (int i = 0; i < 8; i++) {
                        float ang = float(i) * 0.785398;
                        vec2 ring = vec2(cos(ang), sin(ang) * uAspect) * radius;
                        accA += sampleA(uv + ring);
                        accB += sampleB(uv + ring);
                    }
                    outColor = mix(accA / 8.0, accB / 8.0, ep);
                } else if (uTransitionType == 23) {
                    // 23. Glitch
                    float strength = sin(p * 3.1415926);
                    float band = floor(uv.y * 28.0);
                    float jitter = (hash12(vec2(band, floor(p * 24.0))) - 0.5) * 0.14 * strength;
                    float rgbSplit = 0.028 * strength;
                    vec2 gUv = vec2(uv.x + jitter, uv.y);
                    float r = mix(sampleA(gUv + vec2(rgbSplit, 0.0)).r, sampleB(gUv + vec2(rgbSplit, 0.0)).r, ep);
                    float g = mix(sampleA(gUv).g, sampleB(gUv).g, ep);
                    float b = mix(sampleA(gUv - vec2(rgbSplit, 0.0)).b, sampleB(gUv - vec2(rgbSplit, 0.0)).b, ep);
                    outColor = vec4(r, g, b, 1.0);
                } else if (uTransitionType == 24) {
                    // 24. Pixelate
                    float strength = sin(p * 3.1415926);
                    float cells = mix(420.0, 22.0, strength);
                    vec2 grid = vec2(cells, cells / uAspect);
                    vec2 pUv = (floor(uv * grid) + 0.5) / grid;
                    outColor = mix(sampleA(pUv), sampleB(pUv), ep);
                } else if (uTransitionType == 25) {
                    // 25. Split (vertical parting doors)
                    float halfGap = ep * 0.5;
                    if (abs(uv.x - 0.5) < halfGap) {
                        outColor = sampleB(uv);
                    } else if (uv.x < 0.5) {
                        outColor = sampleA(vec2(uv.x + halfGap, uv.y));
                    } else {
                        outColor = sampleA(vec2(uv.x - halfGap, uv.y));
                    }
                } else if (uTransitionType == 26) {
                    // 26. Mask Reveal (expanding diamond geometric iris)
                    vec2 d = abs(uv - vec2(0.5));
                    float diamond = (d.x + d.y);
                    float mask = smoothstep(ep - 0.02, ep + 0.02, diamond);
                    outColor = mix(sampleB(uv), sampleA(uv), mask);
                } else if (uTransitionType == 27) {
                    // 27. Shatter (polygonal shards flying outward)
                    vec2 grid = vec2(8.0, 5.0);
                    vec2 cell = floor(uv * grid);
                    float rnd = hash12(cell);
                    float localP = clamp((ep - rnd * 0.35) / 0.65, 0.0, 1.0);
                    vec2 cellCenter = (cell + 0.5) / grid;
                    vec2 dir = normalize(cellCenter - vec2(0.5) + vec2(0.001));
                    vec2 shardUv = uv - dir * localP * 0.45 - vec2(0.0, localP * localP * 0.2);
                    if (localP < 0.85 && shardUv.x >= 0.0 && shardUv.x <= 1.0 && shardUv.y >= 0.0 && shardUv.y <= 1.0) {
                        outColor = mix(sampleA(shardUv), sampleB(uv), smoothstep(0.55, 0.85, localP));
                    } else {
                        outColor = sampleB(uv);
                    }
                } else if (uTransitionType == 28) {
                    // 28. Mosaic (staggered tile wave reveal)
                    vec2 grid = vec2(12.0, 7.0);
                    vec2 cell = floor(uv * grid);
                    float order = (cell.x / grid.x + cell.y / grid.y) * 0.4 + hash12(cell) * 0.2;
                    float tileP = smoothstep(order, order + 0.18, ep);
                    outColor = mix(sampleA(uv), sampleB(uv), tileP);
                } else if (uTransitionType == 29) {
                    // 29. Film Dissolve (warm S-curve contrast + subtle film grain)
                    float grain = (hash12(uv * 500.0 + vec2(p * 97.0)) - 0.5) * 0.08 * sin(p * 3.1415926);
                    vec4 colA = sampleA(uv);
                    vec4 colB = sampleB(uv);
                    vec4 mixed = mix(colA, colB, ep);
                    mixed.rgb = mixed.rgb * mixed.rgb * (3.0 - 2.0 * mixed.rgb);
                    outColor = clamp(mix(mix(colA, colB, ep), mixed, 0.5) + vec4(grain), 0.0, 1.0);
                } else if (uTransitionType == 30) {
                    // 30. Film Burn (animated amber/crimson scorched wave)
                    float n = noise2D(uv * 6.0 + vec2(p * 2.5, p * 1.4)) * 0.35 + (uv.x * 0.65);
                    float edge = ep * 1.35;
                    float mask = smoothstep(edge - 0.12, edge + 0.12, n);
                    float burnBand = exp(-pow((n - edge) * 14.0, 2.0));
                    vec4 base = mix(sampleB(uv), sampleA(uv), mask);
                    vec3 fire = vec3(1.0, 0.42, 0.06) * burnBand * 1.6 + vec3(1.0, 0.88, 0.45) * pow(burnBand, 2.0);
                    outColor = clamp(base + vec4(fire, 0.0), 0.0, 1.0);
                } else {
                    // 31. Light Leak (warm anamorphic flare sweep across frame)
                    float sweep = exp(-pow((uv.x - (1.2 - ep * 1.4)) * 3.2, 2.0));
                    float flare = sin(p * 3.1415926) * (0.65 + 0.55 * sweep);
                    vec3 leakColor = mix(vec3(1.0, 0.58, 0.15), vec3(1.0, 0.25, 0.55), uv.y);
                    vec4 base = mix(sampleA(uv), sampleB(uv), ep);
                    outColor = clamp(vec4(base.rgb + leakColor * flare * 0.85, 1.0), 0.0, 1.0);
                }

                gl_FragColor = outColor;
            }
        """
    }
}
