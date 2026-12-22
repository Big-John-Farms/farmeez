package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import androidx.compose.material3.MaterialTheme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

// docs/02 §17 — shared map-look boundary canvas (canvas-first, no map SDK): a grid +
// green-tinted "satellite" backdrop with a GPS center pin, plus the drawn polygon
// (points normalized 0..1, top-left origin — the GPS pin sits at 0.5, 0.5 by the
// AddFieldViewModel buildPolygonJson convention). Used by Add Field and the field
// detail location editor; onTap == null renders a read-only preview.
@Composable
fun BoundaryCanvas(
    points: List<Pair<Float, Float>>,
    onTap: ((Float, Float) -> Unit)?,
    modifier: Modifier = Modifier,
    showCenterPin: Boolean = true,
    heightDp: Int = 220
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
            .onSizeChanged { canvasSize = it }
            .pointerInput(points, onTap) {
                if (onTap != null) {
                    detectTapGestures { offset ->
                        if (canvasSize.width > 0 && canvasSize.height > 0) {
                            onTap(offset.x / canvasSize.width, offset.y / canvasSize.height)
                        }
                    }
                }
            }
    ) {
        if (canvasSize != IntSize.Zero) {
            val accent = LocalFarmeezColors.current.statusOk
            val accentSoft = accent.copy(alpha = 0.06f)
            val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
            val pinCenter = LocalFarmeezColors.current.ink
            Canvas(Modifier.fillMaxWidth().height(heightDp.dp)) {
                // Satellite-look backdrop: green-tinted fill + subtle grid.
                drawRect(accentSoft)
                for (i in 1..4) {
                    val x = size.width * i / 5f
                    val y = size.height * i / 5f
                    drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                if (points.size >= 2) {
                    val path = Path()
                    points.forEachIndexed { i, (x, y) ->
                        val p = Offset(x * size.width, y * size.height)
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    drawPath(path, accent.copy(alpha = 0.20f))
                    drawPath(path, accent, style = Stroke(width = 2f))
                }
                points.forEach { (x, y) ->
                    drawCircle(
                        accent,
                        radius = 6f,
                        center = Offset(x * size.width, y * size.height)
                    )
                }
                if (showCenterPin) {
                    val pin = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(accent, radius = 14f, center = pin)
                    drawCircle(pinCenter, radius = 5f, center = pin)
                }
            }
        }
    }
}
