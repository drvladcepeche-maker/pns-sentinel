package com.psurvival.worker

/**
 * Finds the unique bright-yellow guide marker on the game world map and returns
 * a tap point just below its tip. If the marker is absent or ambiguous, it fails
 * closed. It does not infer a target from a fixed screen coordinate.
 */
internal object DailyQuestGuideTargetResolver {
    data class Target(val x: Int, val y: Int)

    fun resolve(width: Int, height: Int, pixels: IntArray): Target? {
        if (width < 20 || height < 20 || pixels.size != width * height) return null
        val left = width / 5
        val right = width * 4 / 5
        val top = height * 3 / 10
        val bottom = height * 3 / 5
        val regionWidth = right - left
        val regionHeight = bottom - top
        if (regionWidth <= 0 || regionHeight <= 0) return null

        val visited = BooleanArray(regionWidth * regionHeight)
        val queue = IntArray(regionWidth * regionHeight)
        data class Component(val area: Int, val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)
        val components = mutableListOf<Component>()

        for (ry in 0 until regionHeight) {
            for (rx in 0 until regionWidth) {
                val local = ry * regionWidth + rx
                if (visited[local]) continue
                val x = left + rx
                val y = top + ry
                if (!isGuideYellow(pixels[y * width + x])) {
                    visited[local] = true
                    continue
                }

                var head = 0
                var tail = 0
                queue[tail++] = local
                visited[local] = true
                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var area = 0
                while (head < tail) {
                    val current = queue[head++]
                    val cx = current % regionWidth
                    val cy = current / regionWidth
                    val px = left + cx
                    val py = top + cy
                    area++
                    minX = minOf(minX, px)
                    maxX = maxOf(maxX, px)
                    minY = minOf(minY, py)
                    maxY = maxOf(maxY, py)

                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx !in 0 until regionWidth || ny !in 0 until regionHeight) continue
                        val next = ny * regionWidth + nx
                        if (visited[next]) continue
                        visited[next] = true
                        if (isGuideYellow(pixels[(top + ny) * width + left + nx])) {
                            queue[tail++] = next
                        }
                    }
                }
                val boxWidth = maxX - minX + 1
                val boxHeight = maxY - minY + 1
                val ratio = boxWidth.toDouble() / boxHeight.toDouble()
                if (area >= 24 && area <= 5000 && boxWidth >= 4 && boxHeight >= 4 && ratio in 0.25..3.5) {
                    components.add(Component(area, minX, minY, maxX, maxY))
                }
            }
        }

        val ranked = components.sortedByDescending { it.area }
        val best = ranked.firstOrNull() ?: return null
        if (ranked.size > 1 && ranked[1].area >= best.area * 0.5) return null
        val centerX = (best.minX + best.maxX) / 2
        val tapY = (best.maxY + (height * 4 / 100)).coerceAtMost(height - 1)
        return Target(
            x = (centerX * 10000 / width).coerceIn(0, 10000),
            y = (tapY * 10000 / height).coerceIn(0, 10000)
        )
    }

    private fun isGuideYellow(color: Int): Boolean {
        val red = (color shr 16 and 0xff) / 255.0
        val green = (color shr 8 and 0xff) / 255.0
        val blue = (color and 0xff) / 255.0
        val max = maxOf(red, green, blue)
        val min = minOf(red, green, blue)
        val delta = max - min
        if (max < 0.78 || delta < 0.28) return false
        val saturation = if (max == 0.0) 0.0 else delta / max
        if (saturation < 0.68) return false
        var hue = when {
            max == red -> 60.0 * (((green - blue) / delta) % 6.0)
            max == green -> 60.0 * (((blue - red) / delta) + 2.0)
            else -> 60.0 * (((red - green) / delta) + 4.0)
        }
        if (hue < 0) hue += 360.0
        return hue in 38.0..68.0
    }
}
