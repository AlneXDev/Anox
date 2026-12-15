package dev.anox.remote.ui.screen

/** Fast mode only. A static desktop produces no frames, so FPS alone is not a load signal. */
internal class StreamPacing {
    private var slowSeconds = 0
    private var healthySeconds = 0
    private var reduced = false

    fun sample(fps: Int, latencyMs: Float?, interacting: Boolean): Boolean {
        if (interacting || fps <= 0 || latencyMs == null) {
            slowSeconds = 0
            healthySeconds = 0
            return reduced
        }
        slowSeconds = if (latencyMs >= 125f) slowSeconds + 1 else 0
        healthySeconds = if (latencyMs <= 60f && fps >= 15) healthySeconds + 1 else 0
        if (slowSeconds >= 3) reduced = true
        if (healthySeconds >= 10) reduced = false
        return reduced
    }
}
