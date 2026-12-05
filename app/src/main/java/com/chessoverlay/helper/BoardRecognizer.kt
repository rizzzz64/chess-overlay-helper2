package com.chessoverlay.helper

import android.graphics.Bitmap
import com.github.bhlangonijr.chesslib.Board
import kotlin.math.abs
import kotlin.math.sqrt

data class RecognizedPosition(val fen: String, val whiteBelow: Boolean, val id: Long)

class BoardRecognizer(private val storedTemplates: String? = null) {
    var reliable = false
        private set
    private data class Patch(val shape: FloatArray, val histogram: FloatArray, val density: Float, val tone: Float) {
        fun distance(other: Patch): Float {
            val silhouette = shape.indices.sumOf { abs(shape[it] - other.shape[it]).toDouble() } / shape.size
            val colors = histogram.indices.sumOf { abs(histogram[it] - other.histogram[it]).toDouble() }
            return (0.65 * silhouette + 0.10 * colors +
                0.72 * abs(density - other.density) + 0.14 * abs(tone - other.tone)).toFloat()
        }
    }

    private val board = Board()
    private val templates = mutableMapOf<Pair<Char, Int>, MutableList<Patch>>()
    private var whiteBelow = true
    private var previousGrid: IntArray? = null
    private var candidate = ""
    private var repeats = 0
    private var revision = 0L
    private val start = "rnbqkbnrpppppppp................................PPPPPPPPRNBQKBNR"

    fun scan(bitmap: Bitmap, orientation: Int, saveTemplates: (String) -> Unit): RecognizedPosition? {
        val grid = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(grid, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val old = previousGrid
        if (old != null && old.size == grid.size && repeats >= 2) {
            if (!cellsChanged(grid, old, bitmap.width, bitmap.height)) return null
        }
        previousGrid = grid
        reliable = false
        val patches = List(64) { patch(grid, bitmap.width, bitmap.height, it) }
        if (templates.isEmpty()) {
            if (!looksLikeStart(patches)) return null
            whiteBelow = when (orientation) {
                1 -> true
                2 -> false
                else -> inferWhiteBelow(patches)
            }
            val squares = if (whiteBelow) start else start.reversed()
            if (!confirm("start")) return null
            for (index in patches.indices) {
                templates.getOrPut(squares[index] to parity(index), ::mutableListOf).add(patches[index])
            }
            restoreCompatibleTemplates()
            saveTemplates(encode())
            reliable = true
            return RecognizedPosition(board.fen, whiteBelow, ++revision)
        }
        val ordered = if (whiteBelow) patches else patches.reversed()
        val current = placement(board.fen)
        val costs = List(64) { i ->
            ".prnbqkPRNBQK".associateWith { piece ->
                val matching = templates[piece to parity(i)] ?: templates[piece to (1 - parity(i))]
                matching?.minOf { it.distance(ordered[i]) } ?: 2f
            }
        }
        fun loss(squares: String) = squares.indices.sumOf { costs[it].getValue(squares[it]).toDouble() }
        val currentLoss = loss(current)
        var bestMove: com.github.bhlangonijr.chesslib.move.Move? = null
        var best = currentLoss
        var second = Double.POSITIVE_INFINITY
        val moves = board.legalMoves()
        for (move in moves) {
            board.doMove(move)
            val score = loss(placement(board.fen))
            board.undoMove()
            if (score < best) {
                second = best
                best = score
                bestMove = move
            } else if (score < second) {
                second = score
            }
        }
        val move = bestMove
        if (move == null || currentLoss - best < 0.25 || second - best < 0.065 || best / 64 > 0.16) {
            reliable = currentLoss / 64 < 0.14 && currentLoss - best < 0.25
            repeats = 2
            candidate = ""
            return null
        }
        if (!confirm(move.toString())) return null
        board.doMove(move)
        val next = placement(board.fen)
        for (index in next.indices) {
            val piece = next[index]
            if (piece == '.' || piece == current[index]) continue
            val key = piece to parity(index)
            val excerpts = templates.getOrPut(key, ::mutableListOf)
            if (excerpts.size < 6 && excerpts.none { it.distance(ordered[index]) < 0.045f }) {
                excerpts.add(ordered[index])
            }
        }
        reliable = true
        return RecognizedPosition(board.fen, whiteBelow, ++revision)
    }

    private fun cellsChanged(current: IntArray, previous: IntArray, width: Int, height: Int): Boolean {
        val cellWidth = width / 8
        val cellHeight = height / 8
        for (row in 0..7) for (column in 0..7) {
            var difference = 0f
            var samples = 0
            for (y in 2 until cellHeight - 2 step 3) for (x in 2 until cellWidth - 2 step 3) {
                val index = (row * cellHeight + y) * width + column * cellWidth + x
                difference += colorDistance(current[index], previous[index])
                samples++
            }
            if (difference / samples.coerceAtLeast(1) >= 0.015f) return true
        }
        return false
    }

    private fun confirm(key: String): Boolean {
        repeats = if (key == candidate) repeats + 1 else 1
        candidate = key
        return repeats >= 2
    }

    private fun looksLikeStart(patches: List<Patch>): Boolean {
        val empty = patches.subList(16, 48).map { it.density }.sorted()[24]
        return patches.indices.count { i ->
            (i in 16..47) == (patches[i].density < empty + 0.07f)
        } >= 60 &&
            patches.subList(8, 16).count { it.density > empty + 0.07f } >= 7 &&
            patches.subList(48, 56).count { it.density > empty + 0.07f } >= 7 &&
            listOf(8, 9, 48, 49).all { first ->
                (first + 2..first + 6 step 2).count { patches[first].distance(patches[it]) <= 0.19f } >= 2
            }
    }

    private fun inferWhiteBelow(patches: List<Patch>) =
        patches.subList(48, 56).sumOf { it.tone.toDouble() } >=
            patches.subList(8, 16).sumOf { it.tone.toDouble() }

    private fun patch(grid: IntArray, width: Int, height: Int, index: Int): Patch {
        val originX = index % 8 * width / 8
        val originY = index / 8 * height / 8
        val cellWidth = width / 8
        val cellHeight = height / 8
        fun sample(x: Int, y: Int) = grid[(originY + y * cellHeight / 20) * width + originX + x * cellWidth / 20]
        val corners = listOf(sample(1, 1), sample(18, 1), sample(1, 18), sample(18, 18))
        val background = corners.minBy { point -> corners.sumOf { colorDistance(point, it).toDouble() } }
        val shape = FloatArray(256)
        val histogram = FloatArray(8)
        var luminance = 0f
        var foreground = 0
        for (y in 2..17) for (x in 2..17) {
            val pixel = sample(x, y)
            val contrast = colorDistance(pixel, background)
            val at = (y - 2) * 16 + x - 2
            shape[at] = (contrast * 5f - 0.2f).coerceIn(0f, 1f)
            if (contrast > 0.13f) {
                val brightness = ((pixel shr 16 and 255) * 0.21f + (pixel shr 8 and 255) * 0.72f + (pixel and 255) * 0.07f) / 255
                histogram[(brightness * 8).toInt().coerceAtMost(7)]++
                luminance += brightness
                foreground++
            }
        }
        for (i in histogram.indices) histogram[i] /= foreground.coerceAtLeast(1).toFloat()
        return Patch(shape, histogram, foreground / 256f, luminance / foreground.coerceAtLeast(1))
    }

    private fun restoreCompatibleTemplates() {
        for (entry in storedTemplates.orEmpty().lineSequence()) {
            val values = entry.substringAfter(':').substringBefore(';').split(',')
            val piece = entry.getOrNull(0) ?: continue
            val background = entry.getOrNull(1)?.digitToIntOrNull() ?: continue
            val exemplars = templates[piece to background] ?: continue
            if (values.size != 266) continue
            val data = values.mapNotNull(String::toFloatOrNull)
            if (data.size != 266 || data.any { !it.isFinite() || it !in 0f..1f }) continue
            val patch = Patch(
                data.subList(0, 256).toFloatArray(), data.subList(256, 264).toFloatArray(),
                data[264], data[265]
            )
            if (exemplars.any { it.distance(patch) < .075f }) exemplars.add(0, patch)
        }
    }

    private fun encode() = templates.entries.joinToString("\n") { (key, patches) ->
        val values = patches.joinToString(";") { (shape, histogram, density, tone) ->
            (shape.asList() + histogram.asList() + listOf(density, tone)).joinToString(",")
        }
        "${key.first}${key.second}:$values"
    }

    private fun parity(index: Int) = (index / 8 + index % 8) % 2

    private fun placement(fen: String) = buildString {
        for (symbol in fen.substringBefore(' ')) {
            if (symbol in '1'..'8') repeat(symbol - '0') { append('.') }
            else if (symbol != '/') append(symbol)
        }
    }

    private fun colorDistance(a: Int, b: Int): Float {
        val r = (a shr 16 and 255) - (b shr 16 and 255)
        val g = (a shr 8 and 255) - (b shr 8 and 255)
        val blue = (a and 255) - (b and 255)
        return sqrt((r * r + g * g + blue * blue) / (3f * 255 * 255))
    }
}
