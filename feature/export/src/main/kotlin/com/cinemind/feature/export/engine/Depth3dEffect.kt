package com.cinemind.feature.export.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.cinemind.core.common.CineMindLogger
import java.io.File

/** Depth maps of photos (from the depth model), one grey PNG per media file: near = white. */
object DepthStore {
    private const val DIR = "depth"

    fun file(context: Context, assetId: String): File = File(File(context.filesDir, DIR).apply { mkdirs() }, "$assetId.png")

    fun existing(context: Context, assetId: String): File? = file(context, assetId).takeIf { it.isFile && it.length() > 0 }
}

/**
 * 3D photo zoom: the camera moves in and near things (bright in the depth map) come forward more
 * than the background, so a still photo gets depth. Runs on the source picture, before crop and
 * fit, so the depth map lines up pixel for pixel. Preview and export share it.
 */
@OptIn(UnstableApi::class)
internal class Depth3dEffect(
    private val depth: File,
    private val startUs: Long,
    private val lengthUs: Long,
    private val strength: Float,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program(useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = strength <= 0f

    private inner class Program(useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {

        private val program: GlProgram = try {
            GlProgram(VERTEX, FRAGMENT)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
        private val depthTex: Int = runCatching {
            val bmp = BitmapFactory.decodeFile(depth.path) ?: error("no depth picture")
            GlUtil.createTexture(bmp).also { bmp.recycle() }
        }.onFailure { CineMindLogger.w("Depth map unreadable: ${it.message}") }.getOrDefault(0)

        init {
            program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                val t = ((presentationTimeUs - startUs).toFloat() / lengthUs.coerceAtLeast(1)).coerceIn(0f, 1f)
                program.use()
                program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                program.setSamplerTexIdUniform("uDepth", if (depthTex != 0) depthTex else inputTexId, 1)
                program.setFloatUniform("uHasDepth", if (depthTex != 0) 1f else 0f)
                // Smooth start and finish of the camera move.
                program.setFloatUniform("uT", t * t * (3f - 2f * t))
                program.setFloatUniform("uStrength", strength.coerceIn(0f, 1f))
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try {
                program.delete()
                if (depthTex != 0) GlUtil.deleteTexture(depthTex)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }

    private companion object {
        const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""

        // zoom(d): how much a point at depth d (1 = nearest) is magnified at time t. The source
        // point for each output pixel is found by a few fixed-point steps (depth is read where the
        // point came from, so near objects really move over the background).
        const val FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform sampler2D uDepth;
uniform float uHasDepth;
uniform float uT;
uniform float uStrength;
varying vec2 vTexSamplingCoord;

float zoomAt(float d) {
  return 1.0 + uT * uStrength * (0.06 + 0.22 * d);
}
void main() {
  vec2 c = vec2(0.5, 0.5);
  vec2 uv = vTexSamplingCoord;
  vec2 src = c + (uv - c) / zoomAt(0.0);
  if (uHasDepth > 0.5) {
    for (int i = 0; i < 4; i++) {
      // The depth picture was uploaded top row first, so its y runs the other way.
      float d = texture2D(uDepth, vec2(src.x, 1.0 - src.y)).r;
      src = c + (uv - c) / zoomAt(d);
    }
  }
  gl_FragColor = texture2D(uTexSampler, clamp(src, 0.0, 1.0));
}
"""
    }
}
