package com.mealmind.controller.feedback;

import com.mealmind.dto.feedback.FeedbackRequest;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.feedback.FeedbackService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping
    public void save(
            @CurrentUserId Long userId,
            @RequestBody FeedbackRequest request) {
        feedbackService.save(userId, request);
    }
}
