package com.mealmind.controller.session;

import com.mealmind.dto.session.CreateSessionResponse;
import com.mealmind.enums.SourceMode;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.session.SessionStateService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sessions")
public class SessionController {

    private final SessionStateService sessionStateService;

    public SessionController(SessionStateService sessionStateService) {
        this.sessionStateService = sessionStateService;
    }

    @PostMapping
    public CreateSessionResponse create(
            @CurrentUserId Long userId,
            @RequestParam(defaultValue = "PUBLIC") SourceMode sourceMode) {
        return new CreateSessionResponse(sessionStateService.create(userId, sourceMode).sessionId());
    }
}
