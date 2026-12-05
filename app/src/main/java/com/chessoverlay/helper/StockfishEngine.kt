package com.chessoverlay.helper

import android.content.Context
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class EngineLine(val move: String, val score: Int, val mate: Boolean, val depth: Int)
data class EngineAnalysis(val best: EngineLine, val alternative: EngineLine?)

class StockfishEngine(private val context: Context) : AutoCloseable {
    private var process: Process? = null
    private val output = LinkedBlockingQueue<String>()
    private val end = "\u0000"

    private fun start() {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
        check(binary.canExecute()) { "Stockfish доступен на ARM64 и ARMv7" }
        val engine = ProcessBuilder(binary.absolutePath).directory(context.filesDir)
            .redirectErrorStream(true).start()
        process = engine
        thread(name = "Stockfish UCI", isDaemon = true) {
            try {
                engine.inputStream.bufferedReader().useLines { lines -> lines.forEach(output::offer) }
            } catch (_: java.io.IOException) {
            } finally {
                output.offer(end)
            }
        }
        send("uci")
        await("uciok")
        send("setoption name Threads value 1")
        send("setoption name Hash value 16")
    }

    fun analyze(fen: String, depth: Int, skill: Int, multiPv: Boolean): EngineAnalysis? {
        if (process == null) start()
        send("setoption name Skill Level value $skill")
        send("setoption name MultiPV value ${if (multiPv) 2 else 1}")
        send("isready")
        await("readyok")
        send("position fen $fen")
        send("go depth $depth")
        val lines = mutableMapOf<Int, EngineLine>()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40)
        while (true) {
            val line = receive(deadline)
            if (line.startsWith("bestmove ")) {
                val bestMove = line.split(' ').getOrNull(1) ?: return null
                if (bestMove == "(none)" || bestMove == "0000") return null
                val best = lines.values.firstOrNull { it.move == bestMove }
                    ?: (lines[1]?.copy(move = bestMove) ?: EngineLine(bestMove, 0, false, 0))
                return EngineAnalysis(best, lines[2]?.takeUnless { it.move == bestMove })
            }
            if (!line.startsWith("info ") || " lowerbound " in line || " upperbound " in line) continue
            val fields = line.split(' ')
            fun after(key: String, offset: Int = 1): String? =
                fields.indexOf(key).takeIf { it >= 0 }?.let { fields.getOrNull(it + offset) }
            val move = after("pv") ?: continue
            val score = after("score", 2)?.toIntOrNull() ?: continue
            val lineDepth = after("depth")?.toIntOrNull() ?: continue
            val variation = after("multipv")?.toIntOrNull() ?: 1
            lines[variation] = EngineLine(move, score, after("score") == "mate", lineDepth)
        }
    }

    private fun send(command: String) {
        val stream = checkNotNull(process).outputStream
        stream.write((command + "\n").toByteArray(Charsets.UTF_8))
        stream.flush()
    }

    private fun await(expected: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (receive(deadline) != expected) Unit
    }

    private fun receive(deadline: Long): String {
        val line = output.poll((deadline - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
        check(line != null && line != end) { "Движок остановился или не ответил вовремя" }
        return line
    }

    override fun close() {
        process?.destroyForcibly()
    }
}
