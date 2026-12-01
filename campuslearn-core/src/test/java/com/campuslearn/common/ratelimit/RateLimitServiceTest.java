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

    @Test
    void loginShouldUseIpAndAccountWindow() {
        when(limiter.trySlidingWindow(org.mockito.ArgumentMatchers.contains("rate:login:1.2.3.0"),
                org.mockito.ArgumentMatchers.eq(5), org.mockito.ArgumentMatchers.eq(60))).thenReturn(true);
        RateLimitService service = new RateLimitService(limiter, 5, 10, 30, 120);

        assertThatCode(() -> service.checkLogin("1.2.3.0", "alice")).doesNotThrowAnyException();
        verify(limiter).trySlidingWindow("rate:login:1.2.3.0:alice", 5, 60);
    }

    @Test
    void loginShouldThrowWithMetadataWhenLimited() {
        when(limiter.trySlidingWindow(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(false);
        RateLimitService service = new RateLimitService(limiter, 5, 10, 30, 120);

        assertThatThrownBy(() -> service.checkLogin("1.2.3.0", "alice"))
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
        RateLimitService service = new RateLimitService(limiter, 5, 10, 30, 120);

        assertThatThrownBy(() -> service.checkRegister("9.9.9.0"))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void learningProgressShouldUseTokenBucket() {
        when(limiter.tryTokenBucket("rate:learning:progress:7", 120, 2.0)).thenReturn(true);
        RateLimitService service = new RateLimitService(limiter, 5, 10, 30, 120);

        assertThatCode(() -> service.checkLearningProgress(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:learning:progress:7", 120, 2.0);
    }

    @Test
    void adminWriteShouldUseTokenBucket() {
        when(limiter.tryTokenBucket("rate:admin:7", 30, 0.5)).thenReturn(true);
        RateLimitService service = new RateLimitService(limiter, 5, 10, 30, 120);

        assertThatCode(() -> service.checkAdminWrite(7L)).doesNotThrowAnyException();
        verify(limiter).tryTokenBucket("rate:admin:7", 30, 0.5);
    }
}

