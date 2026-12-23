package com.ta7weel.engine.media

import android.content.Context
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

/** How an HDR video stores brightness. */
internal enum class Curve { Hlg, Pq }

/**
 * Turns the colours of HDR into standard ones, for phones whose graphics chip cannot read HDR.
 *
 * It gets the values as they are stored: BT.2020 colours on the [curve]. White on paper, at 203 nits as ITU-R
 * BT.2408 has it, becomes almost white. What is brighter is squeezed into the rest.
 */
@OptIn(UnstableApi::class)
internal class StandardColors(private val curve: Curve) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program(curve)

    private class Program(curve: Curve) : BaseGlShaderProgram(false, 1) {
        private val program = try {
            GlProgram(VERTEX, FRAGMENT).apply {
                setBufferAttribute(
                    "aPosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
                setIntUniform("uIsPq", if (curve == Curve.Pq) 1 else 0)
            }
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }

        override fun configure(inputWidth: Int, inputHeight: Int) = Size(inputWidth, inputHeight)

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = try {
            program.use()
            program.setSamplerTexIdUniform("uPicture", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }

        override fun release() {
            super.release()
            try {
                program.delete()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }

    private companion object {
        const val VERTEX = """
            attribute vec4 aPosition;
            varying vec2 vPlace;
            void main() {
              gl_Position = aPosition;
              vPlace = aPosition.xy * 0.5 + 0.5;
            }
        """

        const val FRAGMENT = """
            precision highp float;
            uniform sampler2D uPicture;
            uniform int uIsPq;
            varying vec2 vPlace;

            // SMPTE ST 2084, in nits.
            vec3 fromPq(vec3 stored) {
              vec3 p = pow(stored, vec3(1.0 / 78.84375));
              return 10000.0 * pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578125));
            }

            // ITU-R BT.2100, in nits on a screen that reaches 1000.
            vec3 fromHlg(vec3 stored) {
              vec3 low = stored * stored / 3.0;
              vec3 high = (exp((stored - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
              vec3 scene = mix(low, high, step(vec3(0.5), stored));
              float brightness = dot(scene, vec3(0.2627, 0.6780, 0.0593));
              return 1000.0 * pow(max(brightness, 0.000001), 0.2) * scene;
            }

            void main() {
              vec3 stored = clamp(texture2D(uPicture, vPlace).rgb, 0.0, 1.0);
              vec3 wide = (uIsPq == 1 ? fromPq(stored) : fromHlg(stored)) / 203.0;
              // From BT.2020 to BT.709.
              vec3 color = max(vec3(
                  dot(wide, vec3(1.660491, -0.587641, -0.072850)),
                  dot(wide, vec3(-0.124550, 1.132900, -0.008349)),
                  dot(wide, vec3(-0.018151, -0.100579, 1.118730))), 0.0);
              // The same factor for all three keeps the colour.
              float most = max(max(color.r, color.g), max(color.b, 0.000001));
              float squeezed = most < 0.8 ? most : 0.8 + 0.2 * (1.0 - exp((0.8 - most) / 0.2));
              color *= squeezed / most;
              // ITU-R BT.1886, how screens read BT.709. The curve of cameras would make shadows too dark.
              gl_FragColor = vec4(pow(color, vec3(1.0 / 2.4)), 1.0);
            }
        """
    }
}
