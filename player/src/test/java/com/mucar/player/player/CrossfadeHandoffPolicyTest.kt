package com.mucar.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadeHandoffPolicyTest {

    @Test
    fun secondaryWaitNeverCrossesHandoffPoint() {
        // 剩余 8s、提前量 2.4s：冷启动等待上限 1.5s 不受影响
        assertEquals(
            1_500L,
            CrossfadeHandoffPolicy.secondaryWaitTimeoutMs(8_000L, 2_400L, 1_500L),
        )
        // 剩余 3s：等待被截到交接点之前（600ms）
        assertEquals(
            600L,
            CrossfadeHandoffPolicy.secondaryWaitTimeoutMs(3_000L, 2_400L, 1_500L),
        )
        // 日志现场：次级成功时只剩 1.92s < 提前量 2.4s，无重试窗口
        assertEquals(
            0L,
            CrossfadeHandoffPolicy.secondaryWaitTimeoutMs(1_920L, 2_400L, 1_500L),
        )
        // 窗口太短（<300ms）同样放弃，不做注定越界的尝试
        assertEquals(
            0L,
            CrossfadeHandoffPolicy.secondaryWaitTimeoutMs(2_600L, 2_400L, 1_500L),
        )
    }

    @Test
    fun secondaryRetryHasDeadlineAndCap() {
        // 首次失败、冷却未过：不立刻重试
        assertFalse(
            CrossfadeHandoffPolicy.canRetrySecondary(
                failedAttempts = 1, lastFailureAtMs = 10_000L, nowMs = 10_500L,
                remainingMs = 8_000L, leadMs = 2_400L,
            ),
        )
        // 冷却过后、次数未满、剩余充足：可重试
        assertTrue(
            CrossfadeHandoffPolicy.canRetrySecondary(
                failedAttempts = 1, lastFailureAtMs = 10_000L, nowMs = 12_000L,
                remainingMs = 8_000L, leadMs = 2_400L,
            ),
        )
        // 失败两次封顶：本曲不再重试，等自然直切
        assertFalse(
            CrossfadeHandoffPolicy.canRetrySecondary(
                failedAttempts = 2, lastFailureAtMs = 10_000L, nowMs = 20_000L,
                remainingMs = 8_000L, leadMs = 2_400L,
            ),
        )
        // 剩余已小于提前量：绝不重试
        assertFalse(
            CrossfadeHandoffPolicy.canRetrySecondary(
                failedAttempts = 0, lastFailureAtMs = 0L, nowMs = 20_000L,
                remainingMs = 1_920L, leadMs = 2_400L,
            ),
        )
    }

    @Test
    fun audibleNeedsPositionAdvanceAndNewFramesNotIsPlaying() {
        // 日志现场：READY、位置前进、增益帧增加 —— 即使 isPlaying=false 也算出声
        assertTrue(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = true, playWhenReady = true,
                positionMs = 1_227L, afterPositionMs = 535L,
                firstObservedPositionMs = 586L, hasNewFrames = true,
            ),
        )
        // 位置没越过 seek 目标：不算
        assertFalse(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = true, playWhenReady = true,
                positionMs = 500L, afterPositionMs = 535L,
                firstObservedPositionMs = 400L, hasNewFrames = true,
            ),
        )
        // 位置只抖动几毫秒：不算真在走
        assertFalse(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = true, playWhenReady = true,
                positionMs = 560L, afterPositionMs = 535L,
                firstObservedPositionMs = 545L, hasNewFrames = true,
            ),
        )
        // 增益链路无新样本：不算
        assertFalse(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = true, playWhenReady = true,
                positionMs = 1_227L, afterPositionMs = 535L,
                firstObservedPositionMs = 586L, hasNewFrames = false,
            ),
        )
        // 非 READY / 无播放意图：不算
        assertFalse(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = false, playWhenReady = true,
                positionMs = 1_227L, afterPositionMs = 535L,
                firstObservedPositionMs = 586L, hasNewFrames = true,
            ),
        )
        assertFalse(
            CrossfadeHandoffPolicy.isAudibleSample(
                playbackStateReady = true, playWhenReady = false,
                positionMs = 1_227L, afterPositionMs = 535L,
                firstObservedPositionMs = 586L, hasNewFrames = true,
            ),
        )
    }

    @Test
    fun emergencyHoldAlwaysHasExit() {
        // 次级还在播、主还在同一条：继续 hold
        assertFalse(
            CrossfadeHandoffPolicy.shouldExitEmergencyHold(
                mainIndex = 2562, heldIndex = 2562,
                secondaryEndedOrIdle = false, mainPlayWhenReady = true,
            ),
        )
        // 次级播完：退出并恢复主增益
        assertTrue(
            CrossfadeHandoffPolicy.shouldExitEmergencyHold(
                mainIndex = 2562, heldIndex = 2562,
                secondaryEndedOrIdle = true, mainPlayWhenReady = true,
            ),
        )
        // 主已自动切到再下一首：退出，不能让下一首继续静音
        assertTrue(
            CrossfadeHandoffPolicy.shouldExitEmergencyHold(
                mainIndex = 2563, heldIndex = 2562,
                secondaryEndedOrIdle = false, mainPlayWhenReady = true,
            ),
        )
        // 用户暂停：退出
        assertTrue(
            CrossfadeHandoffPolicy.shouldExitEmergencyHold(
                mainIndex = 2562, heldIndex = 2562,
                secondaryEndedOrIdle = false, mainPlayWhenReady = false,
            ),
        )
    }
}
