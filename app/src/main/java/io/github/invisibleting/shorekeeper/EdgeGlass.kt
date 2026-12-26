package io.github.invisibleting.shorekeeper

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity

/*
 * Borde de vidrio para las filas que se deslizan: lo que entra o sale por los lados se estira, se curva
 * y se difumina, como visto a través del canto de un vidrio grueso.
 * Adaptado de «EdgeRefraction» de AETHER (GPL-3.0).
 */
private const val EDGE = """
    uniform shader content;
    uniform float2 size;
    uniform float edge;
    uniform float pull;
    uniform float lift;
    uniform float chroma;
    uniform float smear;
    uniform float leftOn;
    uniform float rightOn;

    half4 main(float2 p) {
        float w = size.x;
        float tl = (1.0 - clamp(p.x / edge, 0.0, 1.0)) * leftOn;
        float tr = (1.0 - clamp((w - p.x) / edge, 0.0, 1.0)) * rightOn;
        float t = max(tl, tr);
        if (t <= 0.0) { return content.eval(p); }
        float dir = tl > tr ? 1.0 : -1.0;
        float k = t * t * (3.0 - 2.0 * t);
        float inner = dir > 0.0 ? edge : w - edge;
        float2 q = float2(mix(p.x, inner, k * pull), 0.0);
        float cy = size.y * 0.5;
        q.y = cy + (p.y - cy) / (1.0 + lift * k);
        float ca = chroma * k * dir;
        float bl = smear * k;
        half4 acc = half4(0.0);
        for (int i = -3; i <= 3; i++) {
            acc += content.eval(q + float2(float(i) * bl * 0.34, 0.0));
        }
        acc *= 0.142857;
        acc.r = mix(acc.r, content.eval(q + float2(ca, 0.0)).r, 0.25);
        acc.b = mix(acc.b, content.eval(q - float2(ca, 0.0)).b, 0.25);
        acc.rgb += half3(0.05 * k * k) * acc.a;
        return acc;
    }
"""

/** ¿Se puede usar el borde de vidrio? (Android 13+ y cristal líquido encendido). */
val edgeGlassOn: Boolean get() = Build.VERSION.SDK_INT >= 33 && Live.liquid

/**
 * Dale a la fila unos 8 dp de aire arriba y abajo: lo que pasa por el borde crece un poco.
 * Donde ya no hay más que deslizar, el borde queda limpio.
 */
@Composable
fun Modifier.edgeGlass(state: ScrollableState, edge: Float = 0.16f, pull: Float = 0.62f, lift: Float = 0.12f, smear: Float = 9f): Modifier =
    if (Build.VERSION.SDK_INT >= 33 && Live.liquid) this.then(edgeGlass33(state, edge, pull, lift, smear)) else this

@RequiresApi(33)
@Composable
private fun edgeGlass33(state: ScrollableState, edge: Float, pull: Float, lift: Float, smear: Float): Modifier {
    val density = LocalDensity.current.density
    val back by remember(state) { derivedStateOf { state.canScrollBackward } }
    val fwd by remember(state) { derivedStateOf { state.canScrollForward } }
    val left by animateFloatAsState(if (back) 1f else 0f, tween(260), label = "izquierda")
    val right by animateFloatAsState(if (fwd) 1f else 0f, tween(260), label = "derecha")
    val shader = remember { RuntimeShader(EDGE) }
    val cache = remember { arrayOfNulls<Any>(2) }
    return Modifier.graphicsLayer {
        val s = size
        if (s.width <= 0f || s.height <= 0f || (left <= 0.001f && right <= 0.001f)) { renderEffect = null; return@graphicsLayer }
        val key = listOf(s.width, s.height, left, right)
        if (cache[0] != key) {
            shader.setFloatUniform("size", s.width, s.height)
            shader.setFloatUniform("edge", s.width * edge)
            shader.setFloatUniform("pull", pull)
            shader.setFloatUniform("lift", lift)
            shader.setFloatUniform("chroma", 3.5f * density)
            shader.setFloatUniform("smear", smear * density)
            shader.setFloatUniform("leftOn", left)
            shader.setFloatUniform("rightOn", right)
            cache[0] = key
            cache[1] = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
        renderEffect = cache[1] as androidx.compose.ui.graphics.RenderEffect
    }
}
