package com.mealmind.controller.session;

import com.mealmind.dto.recommend.RecommendRequest;
import com.mealmind.dto.recommend.RecommendResponse;
import com.mealmind.dto.recommend.ResumeRequest;
import com.mealmind.exception.MealException;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.recommend.RecommendRateLimiter;
import com.mealmind.service.recommend.RecommendationService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sessions/{sessionId}/recommend")
public class RecommendController {

    private final RecommendationService recommendationService;
    private final RecommendRateLimiter rateLimiter;

    public RecommendController(RecommendationService recommendationService, RecommendRateLimiter rateLimiter) {
        this.recommendationService = recommendationService;
        this.rateLimiter = rateLimiter;
    }

    /**
     * mode=rules skips the agent for this one request (handy for comparing the two paths); there is deliberately no
     * way to turn the agent ON per request: that is the server's feature flag (mealmind.agent.enabled).
     */
    @PostMapping
    public RecommendResponse recommend(
            @CurrentUserId Long userId,
            @PathVariable String sessionId,
            @RequestParam(defaultValue = "auto") String mode,
            @RequestBody RecommendRequest request) {
        if (!mode.equals("auto") && !mode.equals("rules")) {
            throw new MealException("mode must be auto or rules");
        }
        if (request == null) {
            throw new MealException("Request body is required");
        }
        rateLimiter.check(userId);
        return recommendationService.recommend(sessionId, userId, request.message(), mode.equals("rules"));
    }

    /**
     * The user's answer to a question of the agent (RecommendResponse.question). It counts like a normal message for
     * the rate limit, because it costs model calls too. 404: not this user's session or not its question. 409: the
     * question was already answered, replaced by a newer message, or has expired.
     */
    @PostMapping("/resume")
    public RecommendResponse resume(
            @CurrentUserId Long userId,
            @PathVariable String sessionId,
            @RequestBody ResumeRequest request) {
        rateLimiter.check(userId);
        return recommendationService.resume(sessionId, userId, request);
    }
}
