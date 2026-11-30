package com.framora.config;

import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.RevokedTokenRepository;
import com.framora.repository.VideoVersionRepository;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Housekeeping that runs in the background. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledJobs {

    private final RevokedTokenRepository revokedTokens;
    private final VideoVersionRepository versions;
    private final AppProperties props;

    /** Logged-out tokens are useless once they have expired, so the blacklist does not grow forever. */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    @Transactional
    public void purgeExpiredTokens() {
        int removed = revokedTokens.deleteExpired(Instant.now());
        if (removed > 0) {
            log.debug("Removed {} expired revoked tokens", removed);
        }
    }

    /**
     * A version that is still PROCESSING long after FFmpeg's time limit lost its worker (for example the
     * server restarted). It is marked as failed so the editor can upload it again.
     */
    @Scheduled(fixedDelay = 600_000, initialDelay = 120_000)
    @Transactional
    public void failStuckProcessing() {
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(props.ffmpeg().timeoutMinutes() * 4));
        for (VideoVersion v : versions.findByStatusAndCreatedAtBefore(VideoStatus.PROCESSING, cutoff)) {
            v.setStatus(VideoStatus.FAILED);
            v.setFailureReason("Processing was interrupted. Please upload the video again.");
            log.warn("Marked stuck version {} as failed", v.getId());
        }
    }
}
