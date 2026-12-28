package com.mucar.player.player

/**
 * 混音交接的纯逻辑策略（可单测）。
 *
 * 1.4.47 修复「自动切到下一首没声音」：次级重试耗掉曲线时间后，
 * 曲线在剩余时间小于交接提前量时直接退出，次级增益仍为 0，
 * 交接又把主增益关到 0，两路同时静音；随后 emergencyHold 又让
 * 轮询永久停摆。以下策略把五处兜底收敛成可验证的判定：
 * 交接增益顺序、曲线退出补齐、次级重试截止、出声判定、hold 出口。
 */
internal object CrossfadeHandoffPolicy {

    /** 次级等待出声的最短可用窗口：比这更短就不值得再重试混音，直接直切。 */
    const val MIN_SECONDARY_WAIT_MS = 300L

    /** 同一对歌次级出声失败的最大尝试次数，超过后本曲不再重试、等自然直切。 */
    const val MAX_SECONDARY_ATTEMPTS = 2

    /** 次级失败后的重试冷却，避免 80ms 轮询立刻重开次级反复耗掉曲尾。 */
    const val SECONDARY_RETRY_COOLDOWN_MS = 1_500L

    /**
     * 次级等待出声的实际超时：不得越过交接点（剩余 = leadMs）。
     * 返回 <=0 表示已无重试窗口，调用方应放弃混音、保持主增益直切。
     */
    fun secondaryWaitTimeoutMs(
        remainingMs: Long,
        leadMs: Long,
        baseTimeoutMs: Long,
    ): Long {
        val budget = remainingMs - leadMs
        if (budget < MIN_SECONDARY_WAIT_MS) return 0L
        return minOf(baseTimeoutMs, budget)
    }

    /** 是否还能为同一对歌再尝试启动次级。 */
    fun canRetrySecondary(
        failedAttempts: Int,
        lastFailureAtMs: Long,
        nowMs: Long,
        remainingMs: Long,
        leadMs: Long,
    ): Boolean {
        if (remainingMs <= leadMs) return false
        if (failedAttempts >= MAX_SECONDARY_ATTEMPTS) return false
        if (lastFailureAtMs > 0L && nowMs - lastFailureAtMs < SECONDARY_RETRY_COOLDOWN_MS) {
            return false
        }
        return true
    }

    /**
     * 出声判定（主/次共用）：READY + 有播放意图 + 位置越过目标且
     * 相对观察起点真实前进 + 增益链路有新样本。
     *
     * 不再要求 isPlaying：真机日志里主播放器 READY、位置持续前进、
     * 增益帧持续增加，isPlaying 却为 false（疑似 playbackSuppression），
     * 旧判定因此等满 12s 误报「未出声」。位置前进 + 新样本才是
     * 音频真正在走的证据；isPlaying 只进诊断日志。
     */
    fun isAudibleSample(
        playbackStateReady: Boolean,
        playWhenReady: Boolean,
        positionMs: Long,
        afterPositionMs: Long,
        firstObservedPositionMs: Long,
        hasNewFrames: Boolean,
    ): Boolean {
        if (!playbackStateReady || !playWhenReady || !hasNewFrames) return false
        if (positionMs <= afterPositionMs) return false
        if (firstObservedPositionMs < 0L) return false
        return positionMs - firstObservedPositionMs >= MIN_POSITION_ADVANCE_MS
    }

    /** 位置至少前进这么多才算真在走，过滤 seek 落点抖动。 */
    const val MIN_POSITION_ADVANCE_MS = 40L

    /**
     * emergencyHold 出口：次级播完/停下、主已切到别的条目、
     * 或用户暂停时，必须恢复主增益并解除 hold，
     * 不能让衔接引擎永久停摆、下一首继续无声。
     */
    fun shouldExitEmergencyHold(
        mainIndex: Int,
        heldIndex: Int,
        secondaryEndedOrIdle: Boolean,
        mainPlayWhenReady: Boolean,
    ): Boolean {
        if (!mainPlayWhenReady) return true
        if (heldIndex >= 0 && mainIndex != heldIndex) return true
        return secondaryEndedOrIdle
    }
}
