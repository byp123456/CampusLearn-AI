package com.campuslearn.common.ratelimit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private RedisRateLimiter limiter;

    /** 与生产默认值一致的构造参数（登录 5 / 注册 10 / 管理写 30 / 学习 120 / 推荐 120 / 质量台读 120）。 */
    private static RateLimitService service(RedisRateLimiter limiter) {
        return new RateLimitService(limiter, 5, 10, 30, 120, 120, 120, 60, 120, 60);
    }

    @Test
    void loginShouldUseIpAndAccountWindow() {
        when(limiter.trySlidingWindow(org.mockito.ArgumentMatchers.contains("rate:login:1.2.3.0"),
                org.mockito.ArgumentMatchers.eq(5), org.mockito.ArgumentMatchers.eq(60))).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkLogin("1.2.3.0", "alice")).doesNotThrowAnyException();
        verify(limiter).trySlidingWindow("rate:login:1.2.3.0:alice", 5, 60);
    }

    @Test
    void loginShouldThrowWithMetadataWhenLimited() {
        when(limiter.trySlidingWindow(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(false);
        RateLimitService rateLimitService = service(limiter);

        assertThatThrownBy(() -> rateLimitService.checkLogin("1.2.3.0", "alice"))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> {
                    RateLimitExceededException rate = (RateLimitExceededException) ex;
                    org.assertj.core.api.Assertions.assertThat(rate.getLimit()).isEqualTo(5);
                    org.assertj.core.api.Assertions.assertThat(rate.getRetryAfterSeconds()).isPositive();
                });
    }

    @Test
    void registerShouldUseHourlyWindow() {
        when(limiter.trySlidingWindow(org.mockito.ArgumentMatchers.eq("rate:register:9.9.9.0"),
                org.mockito.ArgumentMatchers.eq(10), org.mockito.ArgumentMatchers.eq(3600))).thenReturn(false);
        RateLimitService rateLimitService = service(limiter);

        assertThatThrownBy(() -> rateLimitService.checkRegister("9.9.9.0"))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void learningProgressShouldUseTokenBucket() {
        when(limiter.tryTokenBucket("rate:learning:progress:7", 120, 2.0)).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkLearningProgress(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:learning:progress:7", 120, 2.0);
    }

    @Test
    void adminWriteShouldUseTokenBucket() {
        when(limiter.tryTokenBucket("rate:admin:7", 30, 0.5)).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkAdminWrite(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:admin:7", 30, 0.5);
    }

    // ------------------------------------------------------------------ M4 T4.4 新接口限流

    @Test
    void recommendListShouldUsePerUserTokenBucketAndConfiguredThreshold() {
        when(limiter.tryTokenBucket("rate:recommend:list:7", 120, 2.0)).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkRecommendList(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:recommend:list:7", 120, 2.0);
    }

    @Test
    void recommendEventsShouldUseIndependentKeyFromList() {
        when(limiter.tryTokenBucket("rate:recommend:events:7", 120, 2.0)).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkRecommendEvents(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:recommend:events:7", 120, 2.0);
    }

    @Test
    void aiAdminReadShouldUsePerUserTokenBucket() {
        when(limiter.tryTokenBucket("rate:admin-ai:read:7", 120, 2.0)).thenReturn(true);
        RateLimitService rateLimitService = service(limiter);

        assertThatCode(() -> rateLimitService.checkAiAdminRead(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:admin-ai:read:7", 120, 2.0);
    }

    @Test
    void newInterfaceLimitsShouldExposeConfiguredThresholdsAndWindows() {
        // 阈值/窗口可配：推荐列表 30 次/120 秒（补充速率 0.25/s）；质量台读 6 次/30 秒（0.2/s）
        when(limiter.tryTokenBucket("rate:recommend:list:8", 30, 0.25)).thenReturn(true);
        when(limiter.tryTokenBucket("rate:admin-ai:read:8", 6, 0.2)).thenReturn(true);
        RateLimitService rateLimitService = new RateLimitService(
                limiter, 5, 10, 30, 120, 30, 15, 120, 6, 30);

        assertThatCode(() -> rateLimitService.checkRecommendList(8L)).doesNotThrowAnyException();
        assertThatCode(() -> rateLimitService.checkAiAdminRead(8L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:recommend:list:8", 30, 0.25);
        verify(limiter).tryTokenBucket("rate:admin-ai:read:8", 6, 0.2);
    }

    @Test
    void recommendLimitExceededShouldCarryConfiguredLimitAndRetryAfter() {
        when(limiter.tryTokenBucket("rate:recommend:list:9", 2, 2.0 / 60.0)).thenReturn(false);
        RateLimitService rateLimitService = new RateLimitService(
                limiter, 5, 10, 30, 120, 2, 2, 60, 120, 60);

        assertThatThrownBy(() -> rateLimitService.checkRecommendList(9L))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> {
                    RateLimitExceededException rate = (RateLimitExceededException) ex;
                    org.assertj.core.api.Assertions.assertThat(rate.getLimit()).isEqualTo(2);
                    org.assertj.core.api.Assertions.assertThat(rate.getRetryAfterSeconds())
                            .isBetween(1, 60);
                });
    }

    @Test
    void aiAdminReadLimitExceededShouldCarryConfiguredLimit() {
        when(limiter.tryTokenBucket("rate:admin-ai:read:9", 3, 3.0 / 60.0)).thenReturn(false);
        RateLimitService rateLimitService = new RateLimitService(
                limiter, 5, 10, 30, 120, 120, 120, 60, 3, 60);

        assertThatThrownBy(() -> rateLimitService.checkAiAdminRead(9L))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> org.assertj.core.api.Assertions.assertThat(
                        ((RateLimitExceededException) ex).getLimit()).isEqualTo(3));
    }

    @Test
    void nonPositiveConfigurationShouldFallBackToDefaults() {
        RateLimitService rateLimitService = new RateLimitService(limiter, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(limiter.tryTokenBucket("rate:recommend:list:10", 120, 2.0)).thenReturn(true);

        assertThatCode(() -> rateLimitService.checkRecommendList(10L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:recommend:list:10", 120, 2.0);
    }
}
